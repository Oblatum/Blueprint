/*
 * Copyright (c) 2025 Ding2FTW
 * This file is part of Blueprint and is licensed under CC-BY-SA 4.0.
 * See LICENSE.md for details.
 */
package dev.jahir.blueprint.data.models

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * Icon metadata returned by AppTracker icon endpoints
 */
@Parcelize
data class AppIconDTO(
    val objectKey: String,
    val url: String,
    val id: String? = null,
    val contentType: String? = null,
    val fileSize: Long? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null
) : Parcelable

/**
 * Response from /app-info/create endpoint
 */
@Parcelize
data class AppInfoDTO(
    val defaultName: String,
    val packageName: String,
    val mainActivity: String,
    val id: String? = null,
    val count: Long? = null,
    val icon: AppIconDTO? = null,
    val createdAt: String? = null
) : Parcelable

/**
 * Response from /app-icon/upload-url endpoint
 */
@Parcelize
data class AppIconUploadUrlResponse(
    val uploadURL: String,
    val objectKey: String,
    val requiredHeaders: Map<String, String>? = null
) : Parcelable
