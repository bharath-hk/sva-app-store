package com.bharathhk.sva.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat

data class InstalledInfo(
    val versionCode: Long,
    val versionName: String?,
    /** True when this store installed the app, which is what allows silent updates. */
    val installedByStore: Boolean,
)

object InstalledApps {
    fun get(context: Context, packageName: String): InstalledInfo? {
        val pm = context.packageManager
        val info: PackageInfo = try {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
        } catch (e: PackageManager.NameNotFoundException) {
            return null
        }
        val installer: String? = try {
            if (Build.VERSION.SDK_INT >= 30) {
                pm.getInstallSourceInfo(packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(packageName)
            }
        } catch (e: Exception) {
            null
        }
        return InstalledInfo(
            versionCode = PackageInfoCompat.getLongVersionCode(info),
            versionName = info.versionName,
            installedByStore = installer == context.packageName,
        )
    }
}
