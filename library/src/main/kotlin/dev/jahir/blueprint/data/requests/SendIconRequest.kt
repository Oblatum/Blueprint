@file:Suppress("RemoveExplicitTypeArguments")

package dev.jahir.blueprint.data.requests

import android.content.Context
import android.os.Build
import android.os.Environment
import android.util.Log
import androidx.core.graphics.drawable.toBitmap
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.models.RequestApp
import dev.jahir.blueprint.data.models.RequestManagerResponse
import dev.jahir.blueprint.data.requests.RequestStateManager.getRequestState
import dev.jahir.blueprint.data.requests.RequestStateManager.registerRequestAttempt
import dev.jahir.blueprint.data.requests.apptracker.AppTrackerHandler
import dev.jahir.blueprint.extensions.EmailBuilder
import dev.jahir.blueprint.extensions.clean
import dev.jahir.blueprint.extensions.normalizeShortcutKey
import dev.jahir.blueprint.extensions.safeDrawableName
import dev.jahir.blueprint.extensions.saveAll
import dev.jahir.blueprint.extensions.saveIcon
import dev.jahir.blueprint.extensions.shortActivityName
import dev.jahir.blueprint.extensions.zip
import dev.jahir.frames.extensions.context.getAppName
import dev.jahir.frames.extensions.context.string
import dev.jahir.frames.extensions.resources.createIfDidNotExist
import dev.jahir.frames.extensions.resources.deleteEverything
import dev.jahir.frames.extensions.resources.getUri
import dev.jahir.frames.extensions.resources.hasContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers.Companion.headersOf
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLConnection
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object SendIconRequest {
    private val requestInProgress = AtomicBoolean(false)
    private val httpClient: OkHttpClient by lazy { OkHttpClient() }

    /**
     * Builds the same multipart request the request manager received from the former Retrofit
     * service, including the headers its scalars converter added to the "apps" part
     */
    internal fun buildRequestManagerRequest(
        baseUrl: String,
        apiKey: String,
        apps: String,
        archive: MultipartBody.Part
    ): Request {
        val requestUrl = "${baseUrl.removeSuffix("/")}/v1/request"
        val appsPart = MultipartBody.Part.create(
            headersOf(
                "Content-Disposition", "form-data; name=\"apps\"",
                "Content-Transfer-Encoding", "binary"
            ),
            apps.toRequestBody("text/plain; charset=UTF-8".toMediaType())
        )
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addPart(appsPart)
            .addPart(archive)
            .build()
        return Request.Builder()
            .url(requestUrl)
            .header("Accept", "application/json")
            .header("User-Agent", "afollestad/icon-request")
            .header("TokenID", apiKey)
            .post(body)
            .build()
    }

    private suspend fun postToRequestManager(
        baseUrl: String,
        apiKey: String,
        apps: String,
        archive: MultipartBody.Part
    ): RequestManagerResponse {
        val request = buildRequestManagerRequest(baseUrl, apiKey, apps, archive)
        val call = httpClient.newCall(request)
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use { res ->
                            // Retrofit's HttpException.message() is the HTTP status text
                            if (!res.isSuccessful) throw RequestManagerException(res.message)
                            val json = JSONObject(res.body?.string().orEmpty())
                            RequestManagerResponse(json.stringOrNull("status"), json.stringOrNull("message"))
                        }
                        if (cont.isActive) cont.resume(result)
                    } catch (e: Exception) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                }
            })
        }
    }

    private fun JSONObject.stringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key)

    private class RequestManagerException(message: String) : Exception(message)

    private fun getRequestsLocationPath(basePath: File?, context: Context?): String? {
        basePath ?: return null
        context ?: return null
        return "$basePath/${context.getAppName().clean()}/Requests/"
    }

    @Suppress("DEPRECATION")
    private fun getRequestsLocation(context: Context?): File? {
        try {
            val externalStorage = try {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    Environment.getExternalStorageDirectory()
                } else {
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                }
            } catch (e: Exception) {
                null
            }
            val appStorage = context?.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
            val cacheDir = context?.cacheDir

            val possibleLocations: ArrayList<String?> = arrayListOf()
            possibleLocations.add(getRequestsLocationPath(externalStorage, context))
            possibleLocations.add(getRequestsLocationPath(appStorage, context))
            possibleLocations.add(getRequestsLocationPath(cacheDir, context))

            val possibleFolders = possibleLocations.map {
                it?.let { File(it).apply { createIfDidNotExist() } }
            }
            return possibleFolders.firstOrNull {
                it?.let { it.exists() && it.isDirectory && it.canWrite() } ?: false
            }
        } catch (e: Exception) {
            return null
        }
    }

    private suspend fun cleanFiles(context: Context?, everything: Boolean = false) =
        withContext(IO) {
            try {
                val files = getRequestsLocation(context)?.listFiles()
                files?.forEach {
                    if (!it.isDirectory &&
                        (everything || (it.name.endsWith(".png") || it.name.endsWith(".xml")))) {
                        it.delete()
                    }
                }
            } catch (_: Exception) {
            }
        }

    private suspend fun buildTextFiles(
        context: Context?,
        correctList: ArrayList<Pair<String, RequestApp>>,
        date: String,
        uploadToRequestManager: Boolean
    ): Pair<ArrayList<File>, String> = withContext(IO) {
        val requestLocation =
            getRequestsLocation(context)
                ?: return@withContext Pair<ArrayList<File>, String>(ArrayList<File>(), "")

        var xmlSb: StringBuilder? = null
        var amSb: StringBuilder? = null
        var trSb: StringBuilder? = null
        var jsonComponents: JSONArray? = null

        if (!uploadToRequestManager) {
            xmlSb = StringBuilder(
                "<resources>\n\t<iconback img1=\"iconback\"/>\n\t<iconmask " +
                        "img1=\"iconmask\"/>\n\t<iconupon img1=\"iconupon\"/>\n\t" +
                        "<scale factor=\"1.0\"/>"
            )
        }

        if (!uploadToRequestManager) amSb = StringBuilder("<appmap>")

        if (!uploadToRequestManager) {
            trSb = StringBuilder(
                "<Theme version=\"1\">\n\t<Label value=\"${escapeXmlAttr(context?.getAppName().orEmpty())}\"/>\n\t" +
                        "<Wallpaper image=\"wallpaper_01\"/>\n\t<LockScreenWallpaper " +
                        "image=\"wallpaper_02\"/>\n\t<ThemePreview image=\"preview1\"/>\n\t" +
                        "<ThemePreviewWork image=\"preview1\"/>\n\t<ThemePreviewMenu " +
                        "image=\"preview1\"/>\n\t<DockMenuAppIcon selector=\"drawer\"/>"
            )
        }

        if (uploadToRequestManager) jsonComponents = JSONArray()

        for ((iconName, app) in correctList) {
            if (xmlSb != null) {
                xmlSb.append("\n\n")
                xmlSb.append(formatAppFilterItem(app, iconName))
            }

            if (amSb != null) {
                amSb.append("\n\n")
                amSb.append("\t<!-- ${formatXmlCommentText(app)} -->\n")
                val rightCode = if (app.hasExplicitComponent) {
                    app.component.substringAfter('/', app.component)
                } else {
                    app.shortcutId?.takeIf { it.isNotBlank() }
                        ?: app.component.removePrefix("ShortcutInfo{").removeSuffix("}")
                }
                amSb.append(
                    "\t<item\n\t\tclass=\"${escapeXmlAttr(rightCode)}\"\n\t\tname=\"${escapeXmlAttr(iconName)}\"/>"
                )
            }

            if (trSb != null) {
                trSb.append("\n\n")
                trSb.append("\t<!-- ${formatXmlCommentText(app)} -->\n")
                trSb.append(
                    "\t<AppIcon\n\t\tname=\"${escapeXmlAttr(app.component)}\"\n\t\timage=\"${escapeXmlAttr(iconName)}\"/>"
                )
            }

            if (jsonComponents != null) {
                val entry = JSONObject().apply {
                    put("name", app.name)
                    put("pkg", app.packageName)
                    put("componentInfo", app.component)
                    put("drawable", iconName)
                    if (app.isShortcut && !app.shortcutId.isNullOrBlank()) {
                        put("shortcutId", app.shortcutId)
                    }
                }
                jsonComponents.put(entry)
            }
        }

        val textFiles = ArrayList<File>()
        if (xmlSb != null) {
            xmlSb.append("\n\n</resources>")
            val appfilter = File(requestLocation, "appfilter_$date.xml")
            if (appfilter.saveAll(xmlSb.toString())) textFiles.add(appfilter)
        }

        if (amSb != null) {
            amSb.append("\n\n</appmap>")
            val appmap = File(requestLocation, "appmap_$date.xml")
            if (appmap.saveAll(amSb.toString())) textFiles.add(appmap)
        }

        if (trSb != null) {
            trSb.append("\n\n</Theme>")
            val themeRes = File(requestLocation, "theme_resources_$date.xml")
            if (themeRes.saveAll(trSb.toString())) textFiles.add(themeRes)
        }

        val jsonOutput = jsonComponents?.let { arr ->
            JSONObject().put("components", arr).toString(2)
        }.orEmpty()
        Pair(textFiles, jsonOutput)
    }

    private suspend fun buildZipFile(date: String, location: File, files: ArrayList<File>): File? =
        withContext(IO) {
            if (files.isEmpty()) return@withContext null
            try {
                File(location, "IconRequest-$date.zip").zip(files)
            } catch (e: Exception) {
                null
            }
        }

    private suspend fun zipFiles(
        context: Context?,
        selectedApps: ArrayList<RequestApp>,
        uploadToRequestManager: Boolean
    ): Pair<File?, String> = withContext(IO) {
        context ?: return@withContext Pair(null, "")

        val requestLocation = getRequestsLocation(context) ?: return@withContext Pair(null, "")
        cleanFiles(context, true)
        requestLocation.deleteEverything()
        requestLocation.createIfDidNotExist()

        val emailZipFiles = ArrayList<File>()
        val correctList = ArrayList<Pair<String, RequestApp>>()
        val usedDrawableNames = HashSet<String>()
        val usedFileNames = HashSet<String>()
        val packageCounts = selectedApps.groupingBy { it.packageName }.eachCount()

        for (app in selectedApps) {
            app.icon ?: continue

            val iconName = resolveRequestDrawableBaseName(app)
            val correctIconName = deduplicateRequestName(iconName, usedDrawableNames)

            val hasDuplicatePackage = (packageCounts[app.packageName] ?: 0) > 1
            val desiredFileName = resolveRequestIconFileName(
                app = app,
                correctIconName = correctIconName,
                uploadToRequestManager = uploadToRequestManager,
                hasDuplicatePackage = hasDuplicatePackage
            )
            val uniqueFileName = deduplicateRequestFileName(desiredFileName, usedFileNames)
            val iconFile = File(requestLocation, uniqueFileName)

            try {
                val saved = iconFile.saveIcon(app.icon?.toBitmap())
                if (saved) iconFile.let { emailZipFiles.add(it) }
                correctList.add(Pair(correctIconName, app))
            } catch (e: Exception) {
                continue
            }
        }

        val date = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date()).clean()

        val (textFiles, jsonContent) =
            buildTextFiles(context, correctList, date, uploadToRequestManager)
        emailZipFiles.addAll(textFiles)

        val zipFile = buildZipFile(date, requestLocation, emailZipFiles)
        Pair(zipFile, jsonContent)
    }

    private suspend fun uploadToRequestManager(
        zipFile: File?,
        jsonContent: String,
        apiKey: String,
        baseUrl: String
    ): Pair<Boolean, String?> {
        zipFile ?: return false to "File does not exist!"
        return withContext(IO) {
            var fileType = URLConnection.guessContentTypeFromName(zipFile.name)
            if (fileType == null || !fileType.hasContent()) fileType = "application/zip"
            val requestBody: RequestBody = zipFile.asRequestBody(fileType.toMediaTypeOrNull())
            val fileToUpload =
                MultipartBody.Part.createFormData("archive", zipFile.name, requestBody)
            var succeeded = false
            val message = try {
                postToRequestManager(baseUrl, apiKey, jsonContent, fileToUpload).let {
                    succeeded = it.status != "error"
                    it.message
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                e.message
            }
            succeeded to message
        }
    }

    @Suppress("DEPRECATION")
    private fun buildEmailIntent(
        context: Context?,
        zipFile: File?,
        selectedApps: ArrayList<RequestApp>,
        callback: RequestCallback? = null
    ) {
        if (context == null || zipFile == null) {
            callback?.onRequestError("Unable to save files!")
            return
        }

        val email = context.string(R.string.email)
        val subject = context.string(R.string.request_title)
        if (!email.hasContent() || !subject.hasContent()) {
            callback?.onRequestError()
            return
        }

        val sb = StringBuilder()
        for (i in selectedApps.indices) {
            if (i > 0) sb.append("<br/><br/>")
            sb.append(formatEmailAppEntry(selectedApps[i]))
        }

        val body = sb.toString().trim()
        if (!body.hasContent()) {
            callback?.onRequestError()
            return
        }

        val zipUri = zipFile.getUri(context)

        val intent = EmailBuilder(email, subject, body).apply {
            formatAsHtml = true
            addAttachment(zipUri)
        }.buildIntent(context)

        registerRequestAttempt(context, selectedApps.size)
        callback?.onRequestEmailIntent(intent)
    }

    fun sendIconRequest(
        activity: FragmentActivity?,
        selectedApps: ArrayList<RequestApp>?,
        callback: RequestCallback? = null
    ) {
        val theCallback = callback ?: object : RequestCallback {}
        if (requestInProgress.get()) {
            theCallback.onRequestRunning()
            return
        }
        val email: String = activity?.string(R.string.email).orEmpty()
        if (activity == null || !email.hasContent()) {
            theCallback.onRequestError()
            return
        }
        if (selectedApps.isNullOrEmpty()) {
            theCallback.onRequestEmpty()
            return
        }
        if (!requestInProgress.compareAndSet(false, true)) {
            theCallback.onRequestRunning()
            return
        }
        val released = AtomicBoolean(false)
        fun releaseLock() {
            if (released.compareAndSet(false, true)) {
                requestInProgress.set(false)
            }
        }
        val job = try {
            activity.lifecycleScope.launch(start = CoroutineStart.LAZY) {
                try {
                    val state = getRequestState(activity, selectedApps, true)
                    if (state.state == RequestState.State.NORMAL) {
                        theCallback.onRequestStarted()

                        // ===== AppTracker Integration Start =====
                        // Priority 1: Check AppTracker (skip uninjected build-time placeholders)
                        val appTrackerKey = activity.string(R.string.apptracker_access_key).trim()
                        val appTrackerBaseUrl = activity.string(R.string.apptracker_base_url).trim()
                        val useAppTracker = appTrackerKey.hasContent() &&
                            !appTrackerKey.startsWith("INJECT_") &&
                            (appTrackerBaseUrl.startsWith("https://") || appTrackerBaseUrl.startsWith("http://")) &&
                            !appTrackerBaseUrl.contains("INJECT_")

                        Log.d("Blueprint-Request", "AppTracker key configured: $useAppTracker")

                        var appsForFallback = selectedApps
                        if (useAppTracker) {
                            val explicitApps = ArrayList(selectedApps.filter { it.hasExplicitComponent && it.component.contains('/') })
                            val implicitApps = ArrayList(selectedApps.filterNot { it.hasExplicitComponent && it.component.contains('/') })
                            if (explicitApps.isNotEmpty()) {
                                Log.d("Blueprint-Request", "Attempting AppTracker upload to: $appTrackerBaseUrl (${explicitApps.size} explicit, ${implicitApps.size} implicit)")

                                val (succeeded, message) = AppTrackerHandler.uploadToAppTracker(
                                    activity, explicitApps, appTrackerKey, appTrackerBaseUrl
                                )

                                Log.d("Blueprint-Request", "AppTracker upload result - Success: $succeeded, Message: $message")

                                if (succeeded) {
                                    registerRequestAttempt(activity, explicitApps.size)
                                    if (implicitApps.isEmpty()) {
                                        releaseLock()
                                        theCallback.onRequestUploadFinished(true)
                                        return@launch
                                    }
                                    // Only route unsupported implicit shortcuts through Pacific Manager / Email
                                    // so they are never silently dropped when mixed with normal apps.
                                    appsForFallback = implicitApps
                                } else {
                                    Log.w("Blueprint-Request", "AppTracker failed, falling back to Pacific Manager / Email")
                                }
                            }
                        }
                        // ===== AppTracker Integration End =====

                        // Priority 2: Check Pacific Manager
                        val apiKey = activity.string(R.string.request_manager_backend_api_key)
                        val uploadToRequestManager = apiKey.hasContent()

                        Log.d("Blueprint-Request", "Pacific Manager key configured: $uploadToRequestManager")

                        val (zipFile, jsonContent) =
                            zipFiles(activity, appsForFallback, uploadToRequestManager)
                        cleanFiles(activity)

                        if (uploadToRequestManager) {
                            val baseUrl = activity.string(R.string.request_manager_base_url)
                            val (succeeded, message) = try {
                                uploadToRequestManager(zipFile, jsonContent, apiKey, baseUrl)
                            } finally {
                                withContext(NonCancellable) {
                                    cleanFiles(activity, true)
                                }
                            }
                            if (succeeded) {
                                registerRequestAttempt(activity, appsForFallback.size)
                                releaseLock()
                                theCallback.onRequestUploadFinished(true)
                            } else {
                                releaseLock()
                                theCallback.onRequestError(message)
                            }
                        } else {
                            // Priority 3: Email fallback
                            Log.d("Blueprint-Request", "No backend configured, falling back to email")
                            releaseLock()
                            buildEmailIntent(activity, zipFile, appsForFallback, theCallback)
                        }
                    } else {
                        releaseLock()
                        theCallback.onRequestLimited(state, true)
                    }
                } finally {
                    releaseLock()
                }
            }
        } catch (t: Throwable) {
            releaseLock()
            throw t
        }
        job.invokeOnCompletion { releaseLock() }
        if (!job.start() && !job.isActive) {
            releaseLock()
        }
    }
}

private val NON_FILE_CHARS_REGEX = Regex("[^a-zA-Z0-9_]+")
private const val MAX_SLUG_LENGTH = 80

private fun sanitizeFileSlug(raw: String): String {
    val cleaned = NON_FILE_CHARS_REGEX.replace(raw.lowercase(Locale.ROOT), "_")
        .trim('_')
        .replace(Regex("_+"), "_")
    if (cleaned.length <= MAX_SLUG_LENGTH) return cleaned
    val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
    val hash = digest.take(4).joinToString("") { "%02x".format(it) }
    val prefix = cleaned.take(MAX_SLUG_LENGTH - hash.length - 1).trimEnd('_')
    return "${prefix}_$hash"
}

private fun escapeXmlAttr(raw: String): String = buildString(raw.length) {
    for (ch in raw) {
        when (ch) {
            '&' -> append("&amp;")
            '"' -> append("&quot;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            else -> append(ch)
        }
    }
}

private fun escapeHtmlText(raw: String): String = escapeXmlAttr(raw)

internal fun formatXmlCommentText(app: RequestApp): String {
    val safeName = app.name.replace(Regex("-{2,}"), "-").trimEnd('-')
    return if (app.isShortcut && !app.shortcutId.isNullOrBlank()) {
        val safeId = app.shortcutId.replace(Regex("-{2,}"), "-").trimEnd('-')
        "$safeName (Shortcut: $safeId)"
    } else {
        safeName
    }
}

internal fun formatAppFilterComponentAttr(app: RequestApp): String =
    if (app.hasExplicitComponent) {
        "ComponentInfo{${app.component}}"
    } else {
        normalizeShortcutKey(app.packageName, app.shortcutId) ?: "ComponentInfo{${app.component}}"
    }

internal fun formatAppFilterItem(app: RequestApp, iconName: String): String =
    "\t<!-- ${formatXmlCommentText(app)} -->\n" +
        "\t<item\n\t\tcomponent=\"${escapeXmlAttr(formatAppFilterComponentAttr(app))}\"\n\t\tdrawable=\"${escapeXmlAttr(iconName)}\"/>"

internal fun resolveRequestDrawableBaseName(app: RequestApp): String {
    if (app.isShortcut) {
        val targetPart = if (app.hasExplicitComponent) {
            shortActivityName(app.packageName, app.component)
        } else {
            app.shortcutId.orEmpty()
        }
        val slug = sanitizeFileSlug("${app.packageName}_$targetPart")
        if (slug.isNotEmpty()) return slug
    }
    val fromName = app.name.safeDrawableName()
    if (fromName.isNotEmpty()) return fromName
    return sanitizeFileSlug(app.component).ifEmpty { sanitizeFileSlug(app.packageName).ifEmpty { "icon" } }
}

internal fun resolveRequestIconFileName(
    app: RequestApp,
    correctIconName: String,
    uploadToRequestManager: Boolean,
    hasDuplicatePackage: Boolean = false
): String =
    if (uploadToRequestManager && !app.isShortcut && !hasDuplicatePackage) {
        "${app.packageName}.png"
    } else {
        "$correctIconName.png"
    }

internal fun deduplicateRequestName(
    baseName: String,
    usedLowerNames: MutableSet<String>,
): String {
    var candidate = baseName
    var suffix = 1
    while (!usedLowerNames.add(candidate.lowercase(Locale.ROOT))) {
        candidate = "${baseName}_$suffix"
        suffix += 1
    }
    return candidate
}

internal fun deduplicateRequestFileName(
    desiredFileName: String,
    usedLowerFileNames: MutableSet<String>,
): String {
    if (usedLowerFileNames.add(desiredFileName.lowercase(Locale.ROOT))) return desiredFileName
    val dot = desiredFileName.lastIndexOf('.')
    val stem = if (dot > 0) desiredFileName.substring(0, dot) else desiredFileName
    val ext = if (dot > 0) desiredFileName.substring(dot) else ""
    var suffix = 1
    while (true) {
        val candidate = "${stem}_$suffix$ext"
        if (usedLowerFileNames.add(candidate.lowercase(Locale.ROOT))) return candidate
        suffix += 1
    }
}

internal fun formatEmailAppEntry(app: RequestApp): String = buildString {
    append("Name: <b>${escapeHtmlText(app.name)}</b><br/>")
    if (app.hasExplicitComponent) {
        append("ComponentInfo: <b>${escapeHtmlText(app.component)}</b><br/>")
    } else {
        append("ShortcutInfo: <b>${escapeHtmlText(formatAppFilterComponentAttr(app))}</b><br/>")
    }
    if (app.isShortcut && !app.shortcutId.isNullOrBlank()) {
        append("ShortcutId: <b>${escapeHtmlText(app.shortcutId)}</b><br/>")
    }
    append("Link: https://play.google.com/store/apps/details?id=${escapeHtmlText(app.packageName)}<br/>")
}
