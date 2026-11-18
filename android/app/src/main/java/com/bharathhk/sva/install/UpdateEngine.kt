package com.bharathhk.sva.install

import android.content.Context
import com.bharathhk.sva.data.CatalogApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Download → verify → install, one at a time per app. */
object UpdateEngine {
    private val locks = ConcurrentHashMap<String, Mutex>()

    /** Returns once the APK is handed to Android; the outcome arrives in [InstallResultReceiver]. */
    suspend fun install(context: Context, app: CatalogApp, background: Boolean) {
        val appContext = context.applicationContext
        val pkg = app.packageName
        val lock = locks.getOrPut(pkg) { Mutex() }
        if (!lock.tryLock()) return // already in progress
        try {
            InstallTracker.set(pkg, InstallStatus.Downloading(0f))
            val file = Downloader.download(appContext, app) { progress ->
                InstallTracker.set(pkg, InstallStatus.Downloading(progress))
            }
            InstallTracker.set(pkg, InstallStatus.Verifying)
            try {
                withContext(Dispatchers.IO) { ApkVerifier.verify(appContext, file, app) }
            } catch (e: SecurityException) {
                ApkCache.clear(appContext, pkg)
                throw e
            }
            InstallTracker.set(pkg, InstallStatus.Installing)
            withContext(Dispatchers.IO) { SessionInstaller.install(appContext, file, app, background) }
        } catch (e: CancellationException) {
            InstallTracker.set(pkg, null)
            throw e
        } catch (e: Exception) {
            InstallTracker.set(pkg, InstallStatus.Failed(e.message ?: e.javaClass.simpleName))
            throw e
        } finally {
            lock.unlock()
        }
    }
}
