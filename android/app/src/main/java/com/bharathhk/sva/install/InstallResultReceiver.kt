package com.bharathhk.sva.install

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.bharathhk.sva.notify.Notifications

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pkg = intent.getStringExtra(SessionInstaller.EXTRA_PACKAGE) ?: return
        val name = intent.getStringExtra(SessionInstaller.EXTRA_NAME) ?: pkg
        val background = intent.getBooleanExtra(SessionInstaller.EXTRA_BACKGROUND, false)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm == null) {
                    InstallTracker.set(pkg, InstallStatus.Failed("Android did not show a confirmation screen"))
                    return
                }
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                InstallTracker.set(pkg, InstallStatus.WaitingForUser)
                // Android blocks starting screens from the background, so use a notification then.
                val inForeground = ProcessLifecycleOwner.get().lifecycle.currentState
                    .isAtLeast(Lifecycle.State.STARTED)
                if (inForeground) {
                    try {
                        context.startActivity(confirm)
                    } catch (e: Exception) {
                        Notifications.confirmInstall(context, pkg, name, confirm)
                    }
                } else {
                    Notifications.confirmInstall(context, pkg, name, confirm)
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                InstallTracker.set(pkg, null)
                InstallTracker.packagesChanged()
                Notifications.cancelConfirm(context, pkg)
                ApkCache.clear(context, pkg)
                if (background) Notifications.updated(context, name)
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                // The tester tapped Cancel.
                InstallTracker.set(pkg, null)
                Notifications.cancelConfirm(context, pkg)
            }

            else -> {
                val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                val message = friendlyError(status, detail)
                InstallTracker.set(pkg, InstallStatus.Failed(message))
                InstallTracker.packagesChanged()
                Notifications.cancelConfirm(context, pkg)
                if (background) Notifications.failed(context, name, message)
            }
        }
    }

    private fun friendlyError(status: Int, detail: String?): String = when (status) {
        PackageInstaller.STATUS_FAILURE_CONFLICT ->
            "The installed copy is signed with a different key or is newer. Uninstall it, then install from here."
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "This app doesn't support this phone."
        PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough storage space."
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "The phone blocked the install. Check that this store may install apps."
        PackageInstaller.STATUS_FAILURE_INVALID -> "The APK is not valid."
        else -> detail?.takeIf { it.isNotBlank() } ?: "Install failed (code $status)."
    }
}
