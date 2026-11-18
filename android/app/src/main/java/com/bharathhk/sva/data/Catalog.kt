package com.bharathhk.sva.data

import kotlinx.serialization.Serializable

/** The list of apps, published as catalog.json by the catalog workflow. */
@Serializable
data class Catalog(
    val schemaVersion: Int = 1,
    val storeName: String = "",
    val generatedAt: String? = null,
    val apps: List<CatalogApp> = emptyList(),
)

@Serializable
data class CatalogApp(
    val id: String,
    val packageName: String,
    val name: String,
    val summary: String = "",
    val versionCode: Long,
    val versionName: String = "",
    val apkUrl: String,
    /** SHA-256 of the APK file; the download is rejected if it differs. */
    val sha256: String,
    /** SHA-256 of the signing certificate(s); the APK is rejected if none match. */
    val signerSha256: List<String> = emptyList(),
    val sizeBytes: Long = 0,
    val minSdk: Int = 1,
    val iconUrl: String? = null,
    val changelog: String = "",
    val releasedAt: String? = null,
)
