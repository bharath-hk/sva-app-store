package com.bharathhk.sva.install

import android.content.Context
import com.bharathhk.sva.data.CatalogApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object ApkCache {
    fun dir(context: Context) = File(context.cacheDir, "apks").apply { mkdirs() }

    fun clear(context: Context, packageName: String) {
        dir(context).listFiles()?.filter { it.name.startsWith("$packageName-") }?.forEach { it.delete() }
    }
}

object Downloader {
    suspend fun download(context: Context, app: CatalogApp, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = ApkCache.dir(context)
            val target = File(dir, "${app.packageName}-${app.versionCode}.apk")
            if (target.exists() && ApkVerifier.sha256(target).equals(app.sha256, ignoreCase = true)) {
                return@withContext target
            }
            ApkCache.clear(context, app.packageName)
            val part = File(dir, "${target.name}.part")

            val conn = open(URL(app.apkUrl))
            try {
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: app.sizeBytes
                conn.inputStream.use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        var reported = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            done += n
                            if (total > 0 && done - reported >= 256 * 1024) {
                                reported = done
                                onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                            }
                            ensureActive()
                        }
                    }
                }
            } catch (e: Exception) {
                part.delete()
                throw e
            } finally {
                conn.disconnect()
            }
            if (!part.renameTo(target)) {
                part.delete()
                throw IOException("could not save the download")
            }
            target
        }

    /**
     * Opens [start], following redirects by hand: GitHub sends release downloads to another
     * host, and only HTTPS is ever accepted.
     */
    private fun open(start: URL): HttpURLConnection {
        var url = start
        repeat(6) {
            if (url.protocol != "https") throw IOException("refusing a non-HTTPS download")
            val conn = url.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_OK) return conn
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (code !in 300..399 || location == null) throw IOException("download returned HTTP $code")
            url = URL(url, location)
        }
        throw IOException("too many redirects")
    }
}
