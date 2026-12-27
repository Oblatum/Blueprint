/*
 * Copyright (c) 2025 Ding2FTW
 * This file is part of Blueprint and is licensed under CC-BY-SA 4.0.
 * See LICENSE.md for details.
 */
package dev.jahir.blueprint.data.requests.apptracker

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.graphics.drawable.toBitmap
import com.google.gson.GsonBuilder
import dev.jahir.blueprint.data.models.AppInfoDTO
import dev.jahir.blueprint.data.models.RequestApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.converter.scalars.ScalarsConverterFactory
import java.io.ByteArrayOutputStream

/**
 * Handler for uploading icon requests to AppTracker backend.
 * Manages both app metadata uploads and icon uploads to S3.
 */
object AppTrackerHandler {
    private const val ICON_CONTENT_TYPE = "image/png"

    private val serviceLock = Any()
    private var cachedAppTrackerBaseUrl: String? = null
    private var appTrackerService: AppTrackerService? = null
    private var s3UploadService: S3UploadService? = null

    /**
     * Gets or creates the AppTracker Retrofit service instance
     */
    private fun getAppTrackerService(baseUrl: String): AppTrackerService = synchronized(serviceLock) {
        val normalizedUrl = "${baseUrl.trim().trimEnd('/')}/"
        val existing = appTrackerService
        if (existing != null && cachedAppTrackerBaseUrl == normalizedUrl) {
            return@synchronized existing
        }
        Retrofit.Builder()
            .baseUrl(normalizedUrl)
            .addConverterFactory(ScalarsConverterFactory.create())
            .addConverterFactory(GsonConverterFactory.create(GsonBuilder().create()))
            .build()
            .create(AppTrackerService::class.java)
            .also {
                cachedAppTrackerBaseUrl = normalizedUrl
                appTrackerService = it
            }
    }

    /**
     * Gets or creates the S3 upload Retrofit service instance
     */
    private fun getS3UploadService(): S3UploadService = synchronized(serviceLock) {
        s3UploadService ?: Retrofit.Builder()
            .baseUrl("https://placeholder.com/") // Not used, URL provided in @Url parameter
            .addConverterFactory(ScalarsConverterFactory.create())
            .build()
            .create(S3UploadService::class.java)
            .also { s3UploadService = it }
    }

    /**
     * Upload icon requests to AppTracker backend.
     * This performs a multi-step process:
     * 1. Upload app metadata to /app-info/create and collect returned appInfoIds
     * 2. For each app in parallel:
     *    a. Request a pre-signed upload URL via POST /app-icon/upload-url
     *    b. Upload PNG bytes to S3 with the returned requiredHeaders
     *    c. Confirm the upload via POST /app-icon/confirm
     *
     * @param context Android context
     * @param selectedApps List of apps to upload
     * @param accessKey AppTracker API access key
     * @param baseUrl AppTracker API base URL
     * @return Pair<Success: Boolean, ErrorMessage: String?>
     */
    suspend fun uploadToAppTracker(
        context: Context?,
        selectedApps: ArrayList<RequestApp>,
        accessKey: String,
        baseUrl: String
    ): Pair<Boolean, String?> {
        context ?: return false to "Context is null"

        Log.d("Blueprint-AppTracker", "Starting upload for ${selectedApps.size} apps to $baseUrl")

        return withContext(IO.limitedParallelism(5)) {
            try {
                val languageCode = getDeviceLanguageCode()
                val authHeader = "Bearer $accessKey"

                Log.d("Blueprint-AppTracker", "Device language: $languageCode")

                // Step 1: Create app info metadata in batches (max 25 per batch to avoid body size limits)
                // Only send entries with an explicit target Activity so AppTracker always receives a real mainActivity.
                val metadataTargets = selectAppTrackerMetadataTargets(selectedApps)
                if (metadataTargets.isEmpty()) {
                    Log.w("Blueprint-AppTracker", "No explicit-component entries available for AppTracker")
                    return@withContext false to "No explicit component entries for AppTracker"
                }

                val appInfoRequests = metadataTargets.map { app ->
                    val isSystem = try {
                        (context.packageManager.getApplicationInfo(
                            app.packageName, 0
                        ).flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    } catch (_: PackageManager.NameNotFoundException) {
                        false
                    }

                    AppInfoCreateRequest(
                        languageCode = languageCode,
                        localizedName = app.name,
                        packageName = app.packageName,
                        mainActivity = app.component.extractMainActivity(),
                        defaultName = app.name,
                        systemApp = isSystem
                    )
                }

                val service = getAppTrackerService(baseUrl)
                val batchSize = 25
                val batches = appInfoRequests.chunked(batchSize)
                val createdAppInfos = ArrayList<AppInfoDTO>(metadataTargets.size)
                Log.d("Blueprint-AppTracker", "Uploading metadata in ${batches.size} batch(es)")

                batches.forEachIndexed { index, batch ->
                    Log.d("Blueprint-AppTracker", "Uploading batch ${index + 1}/${batches.size} (${batch.size} apps)")
                    val response = service.createAppInfo(authHeader, batch)
                    createdAppInfos.addAll(response)
                    Log.d("Blueprint-AppTracker", "Batch ${index + 1} uploaded successfully (${response.size} DTOs)")
                }

                val appInfoIdByComponent = createdAppInfos.mapNotNull { dto ->
                    dto.id?.let { id -> (dto.packageName to dto.mainActivity) to id }
                }.toMap()
                val appInfoIdByPackage = createdAppInfos.mapNotNull { dto ->
                    dto.id?.let { id -> dto.packageName to id }
                }.toMap()

                Log.d("Blueprint-AppTracker", "All metadata uploaded, starting icon uploads")

                // Step 2: Upload icons in parallel (with throttling via limitedParallelism)
                val uploadResults = metadataTargets.map { app ->
                    async {
                        val mainActivity = app.component.extractMainActivity()
                        val appInfoId = appInfoIdByComponent[app.packageName to mainActivity]
                            ?: appInfoIdByPackage[app.packageName]
                        if (appInfoId == null) {
                            val errorMsg = "Missing appInfoId for ${app.packageName} ($mainActivity)"
                            Log.e("Blueprint-AppTracker", errorMsg)
                            false to errorMsg
                        } else {
                            uploadSingleIcon(app, appInfoId, authHeader, service)
                        }
                    }
                }.awaitAll()

                // Check if any uploads failed
                val failedUploads = uploadResults.filter { !it.first }
                if (failedUploads.isNotEmpty()) {
                    val errorMsg = failedUploads.firstOrNull()?.second
                    Log.e("Blueprint-AppTracker", "${failedUploads.size} icon(s) failed to upload: $errorMsg")
                    return@withContext false to "Some icons failed to upload: $errorMsg"
                }

                Log.d("Blueprint-AppTracker", "All ${metadataTargets.size} icon(s) uploaded successfully")
                true to null
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: HttpException) {
                val errorMsg = "HTTP Error: ${e.code()} - ${e.message()}"
                Log.e("Blueprint-AppTracker", errorMsg, e)
                false to errorMsg
            } catch (e: Exception) {
                val errorMsg = "Upload failed: ${e.message}"
                Log.e("Blueprint-AppTracker", errorMsg, e)
                false to errorMsg
            }
        }
    }

    /**
     * Upload a single app's icon to S3 and confirm with AppTracker.
     * Converts icon to PNG first to obtain contentLength, requests a signed URL,
     * uploads with requiredHeaders, and confirms via /app-icon/confirm.
     *
     * @param app The app whose icon to upload
     * @param appInfoId The UUID returned by /app-info/create for this app
     * @param authHeader Bearer authorization header
     * @param service AppTracker service instance
     * @return Pair<Success: Boolean, ErrorMessage: String?>
     */
    private suspend fun uploadSingleIcon(
        app: RequestApp,
        appInfoId: String,
        authHeader: String,
        service: AppTrackerService
    ): Pair<Boolean, String?> {
        return try {
            // Convert icon drawable to PNG bytes first so we can send exact contentLength
            val bitmap = app.icon?.toBitmap()
                ?: return (false to "Icon is null for ${app.packageName}").also {
                    Log.w("Blueprint-AppTracker", "Icon is null for ${app.packageName}")
                }
            val outputStream = ByteArrayOutputStream()
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, outputStream)
            val pngBytes = outputStream.toByteArray()
            Log.d("Blueprint-AppTracker", "Converted ${app.packageName} icon to PNG (${pngBytes.size} bytes)")

            // Step 2a: Request signed upload URL from AppTracker
            Log.d("Blueprint-AppTracker", "Requesting upload URL for ${app.packageName} (appInfoId=$appInfoId)")
            val urlResponse = service.generateUploadUrl(
                authHeader,
                AppIconUploadUrlRequest(
                    appInfoId = appInfoId,
                    contentLength = pngBytes.size.toLong(),
                    contentType = ICON_CONTENT_TYPE
                )
            )
            Log.d("Blueprint-AppTracker", "Got S3 upload URL for ${app.packageName} (objectKey=${urlResponse.objectKey})")

            // Step 2b: Upload to S3 using signed URL and required headers
            val requiredHeaders = urlResponse.requiredHeaders.orEmpty()
            val contentType = requiredHeaders.entries
                .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                ?.value ?: ICON_CONTENT_TYPE
            val uploadHeaders = if (requiredHeaders.keys.any { it.equals("Content-Type", ignoreCase = true) }) {
                requiredHeaders
            } else {
                requiredHeaders + ("Content-Type" to contentType)
            }
            val requestBody = pngBytes.toRequestBody(contentType.toMediaTypeOrNull())
            val s3Service = getS3UploadService()
            s3Service.uploadToS3(urlResponse.uploadURL, uploadHeaders, requestBody)
            Log.d("Blueprint-AppTracker", "Uploaded PNG to S3 for ${app.packageName}")

            // Step 2c: Confirm icon upload with AppTracker
            service.confirmIconUpload(
                authHeader,
                AppIconConfirmUploadRequest(
                    appInfoId = appInfoId,
                    objectKey = urlResponse.objectKey
                )
            )

            Log.d("Blueprint-AppTracker", "Successfully uploaded and confirmed icon for ${app.packageName}")
            true to null
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val errorMsg = "Failed to upload icon for ${app.packageName}: ${e.message}"
            Log.e("Blueprint-AppTracker", errorMsg, e)
            false to errorMsg
        }
    }
}

internal fun selectAppTrackerMetadataTargets(selectedApps: List<RequestApp>): List<RequestApp> =
    selectedApps.filter { it.hasExplicitComponent && it.component.contains('/') }

internal fun selectAppTrackerIconUploadTargets(selectedApps: List<RequestApp>): List<RequestApp> =
    selectedApps.groupBy { it.packageName }
        .values
        .map { entries ->
            entries.firstOrNull { !it.isShortcut && it.icon != null }
                ?: entries.firstOrNull { it.icon != null }
                ?: entries.firstOrNull { !it.isShortcut }
                ?: entries.first()
        }
