/*
 * Copyright (c) 2025 Ding2FTW
 * This file is part of Blueprint and is licensed under CC-BY-SA 4.0.
 * See LICENSE.md for details.
 */
package dev.jahir.blueprint.data.requests.apptracker

import com.google.gson.annotations.SerializedName

/**
 * Request body for /app-info/create endpoint
 */
data class AppInfoCreateRequest(
    @SerializedName("languageCode")
    val languageCode: String,

    @SerializedName("localizedName")
    val localizedName: String,

    @SerializedName("packageName")
    val packageName: String,

    @SerializedName("mainActivity")
    val mainActivity: String,

    @SerializedName("defaultName")
    val defaultName: String,

    @SerializedName("systemApp")
    val systemApp: Boolean
)

/**
 * Request body for /app-icon/upload-url endpoint
 */
data class AppIconUploadUrlRequest(
    @SerializedName("appInfoId")
    val appInfoId: String,

    @SerializedName("contentLength")
    val contentLength: Long,

    @SerializedName("contentType")
    val contentType: String
)

/**
 * Request body for /app-icon/confirm endpoint
 */
data class AppIconConfirmUploadRequest(
    @SerializedName("appInfoId")
    val appInfoId: String,

    @SerializedName("objectKey")
    val objectKey: String
)

/**
 * Extracts the main activity from a Blueprint component string.
 * Component format: "com.example.app/com.example.app.MainActivity"
 * Returns: "com.example.app.MainActivity"
 */
internal fun String.extractMainActivity(): String {
    return this.split("/").lastOrNull() ?: this
}

/**
 * Gets the device language code in IETF BCP 47 format.
 * Examples: "en", "en-US", "zh-CN", "ja"
 */
internal fun getDeviceLanguageCode(): String {
    return java.util.Locale.getDefault().toLanguageTag()
}
