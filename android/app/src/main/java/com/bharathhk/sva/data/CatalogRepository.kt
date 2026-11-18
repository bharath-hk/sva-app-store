package com.bharathhk.sva.data

import android.content.Context
import com.bharathhk.sva.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object CatalogRepository {
    private val json = Json { ignoreUnknownKeys = true }
    private const val CACHE_FILE = "catalog.json"

    /** Downloads the latest catalog and keeps a copy for offline start-up. */
    suspend fun fetch(context: Context): Catalog = withContext(Dispatchers.IO) {
        // GitHub Pages caches for up to 10 minutes; the query string skips that cache.
        val url = URL("${BuildConfig.CATALOG_URL}?t=${System.currentTimeMillis()}")
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.useCaches = false
        conn.setRequestProperty("Cache-Control", "no-cache")
        try {
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("catalog returned HTTP $code")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val catalog = json.decodeFromString(Catalog.serializer(), text)
            File(context.filesDir, CACHE_FILE).writeText(text)
            catalog
        } finally {
            conn.disconnect()
        }
    }

    fun cached(context: Context): Catalog? {
        val file = File(context.filesDir, CACHE_FILE)
        if (!file.exists()) return null
        return runCatching { json.decodeFromString(Catalog.serializer(), file.readText()) }.getOrNull()
    }
}
