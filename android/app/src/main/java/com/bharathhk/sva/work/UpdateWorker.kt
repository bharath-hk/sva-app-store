package com.bharathhk.sva.work

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.bharathhk.sva.data.CatalogRepository
import com.bharathhk.sva.data.InstalledApps
import com.bharathhk.sva.data.StoreSettings
import com.bharathhk.sva.install.InstallTracker
import com.bharathhk.sva.install.UpdateEngine
import com.bharathhk.sva.notify.Notifications
import java.util.concurrent.TimeUnit

object UpdateScheduler {
    private const val WORK_NAME = "background-updates"

    fun schedule(context: Context, replace: Boolean = false) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (StoreSettings.wifiOnly(context)) NetworkType.UNMETERED else NetworkType.CONNECTED,
            )
            .setRequiresStorageNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<UpdateWorker>(3, TimeUnit.HOURS, 1, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }
}

/** Every few hours: fetch the catalog and update installed apps. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val catalog = try {
            CatalogRepository.fetch(context)
        } catch (e: Exception) {
            Log.w(TAG, "catalog fetch failed", e)
            return if (runAttemptCount < 3) Result.retry() else Result.success()
        }
        InstallTracker.packagesChanged()

        val outdated = catalog.apps
            .filter { Build.VERSION.SDK_INT >= it.minSdk }
            .mapNotNull { app ->
                val installed = InstalledApps.get(context, app.packageName) ?: return@mapNotNull null
                if (app.versionCode > installed.versionCode) app to installed else null
            }
        if (outdated.isEmpty()) {
            Notifications.cancelUpdatesAvailable(context)
            return Result.success()
        }

        // Silent updates need Android 12+, the install permission, and an app this store installed.
        // Everything else becomes one "updates available" notification instead of a stream of prompts.
        val canInstallSilently = StoreSettings.autoUpdate(context) &&
            Build.VERSION.SDK_INT >= 31 &&
            context.packageManager.canRequestPackageInstalls()
        val (silent, manual) = outdated.partition { (_, installed) ->
            canInstallSilently && installed.installedByStore
        }

        if (manual.isNotEmpty()) {
            Notifications.updatesAvailable(context, manual.map { it.first.name })
        } else {
            Notifications.cancelUpdatesAvailable(context)
        }

        // Update the store itself last: replacing it ends this process.
        val ordered = silent.map { it.first }.sortedBy { it.packageName == context.packageName }
        for (app in ordered) {
            try {
                UpdateEngine.install(context, app, background = true)
            } catch (e: Exception) {
                Log.w(TAG, "update of ${app.packageName} failed", e)
                Notifications.failed(context, app.name, e.message ?: "Update failed")
            }
        }
        return Result.success()
    }

    private companion object {
        const val TAG = "UpdateWorker"
    }
}
