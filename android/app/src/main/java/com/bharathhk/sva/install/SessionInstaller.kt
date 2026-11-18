package com.bharathhk.sva.install

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import com.bharathhk.sva.data.CatalogApp
import java.io.File

/** Hands a verified APK to Android's PackageInstaller. The result arrives in [InstallResultReceiver]. */
object SessionInstaller {
    const val ACTION_STATUS = "com.bharathhk.sva.INSTALL_STATUS"
    const val EXTRA_PACKAGE = "package"
    const val EXTRA_NAME = "name"
    const val EXTRA_BACKGROUND = "background"

    fun install(context: Context, apk: File, app: CatalogApp, background: Boolean) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(apk.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= 31) {
                // Silent when Android allows it: an update to an app this store installed.
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            // Deliberately no setRequestUpdateOwnership(): it would make updates from anywhere
            // else (an app's own updater, Google Play later) ask the user every time.
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val intent = Intent(context, InstallResultReceiver::class.java).apply {
                    action = ACTION_STATUS
                    putExtra(EXTRA_PACKAGE, app.packageName)
                    putExtra(EXTRA_NAME, app.name)
                    putExtra(EXTRA_BACKGROUND, background)
                }
                // Mutable: the system adds the status extras to this intent.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val pending = PendingIntent.getBroadcast(context, sessionId, intent, flags)
                session.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            throw e
        }
    }
}
