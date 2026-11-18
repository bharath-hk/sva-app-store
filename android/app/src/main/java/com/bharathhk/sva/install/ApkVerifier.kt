package com.bharathhk.sva.install

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.bharathhk.sva.data.CatalogApp
import java.io.File
import java.security.MessageDigest

object ApkVerifier {
    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                md.update(buffer, 0, n)
            }
        }
        return md.digest().toHex()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    /** Throws [SecurityException] unless the file is exactly what the catalog describes. */
    fun verify(context: Context, file: File, app: CatalogApp) {
        if (!sha256(file).equals(app.sha256, ignoreCase = true)) {
            throw SecurityException("the download of ${app.name} is corrupted (checksum mismatch)")
        }
        val info = archiveInfo(context, file)
            ?: throw SecurityException("could not read the ${app.name} APK")
        if (info.packageName != app.packageName) {
            throw SecurityException("the APK is ${info.packageName}, not ${app.packageName}")
        }
        if (PackageInfoCompat.getLongVersionCode(info) != app.versionCode) {
            throw SecurityException("the APK version does not match the catalog")
        }
        if (app.signerSha256.isNotEmpty()) {
            val signers = signerDigests(info)
            // Some Android versions don't report signatures for APK files that aren't installed.
            // The checksum above already ties the file to the catalog, and Android itself
            // refuses an update signed with a different key, so only check when we can.
            if (signers.isNotEmpty() && signers.none { s -> app.signerSha256.any { it.equals(s, ignoreCase = true) } }) {
                throw SecurityException("${app.name} is signed with an unexpected key")
            }
        }
    }

    private fun archiveInfo(context: Context, file: File): PackageInfo? {
        val pm = context.packageManager
        return if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageArchiveInfo(
                file.path,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
            )
        } else if (Build.VERSION.SDK_INT >= 28) {
            pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNATURES)
        }
    }

    private fun signerDigests(info: PackageInfo): List<String> {
        val signatures: Array<Signature>? = if (Build.VERSION.SDK_INT >= 28) {
            val signingInfo = info.signingInfo
            when {
                signingInfo == null -> null
                signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                else -> signingInfo.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        return signatures?.map { sha256(it.toByteArray()) } ?: emptyList()
    }
}
