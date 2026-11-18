package com.bharathhk.sva.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.bharathhk.sva.R
import com.bharathhk.sva.ui.MainActivity

object Notifications {
    private const val CHANNEL_UPDATES = "updates"
    private const val CHANNEL_ACTION = "action"
    private const val ID_UPDATES_AVAILABLE = 1

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_UPDATES, "App updates", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CHANNEL_ACTION, "Needs your tap", NotificationManager.IMPORTANCE_HIGH),
            ),
        )
    }

    fun updatesAvailable(context: Context, names: List<String>) {
        val title = if (names.size == 1) "Update for ${names[0]}" else "${names.size} app updates"
        post(
            context, ID_UPDATES_AVAILABLE,
            builder(context, CHANNEL_UPDATES)
                .setContentTitle(title)
                .setContentText("Tap to update: ${names.joinToString(", ")}")
                .setContentIntent(openStore(context))
                .setAutoCancel(true)
                .build(),
        )
    }

    fun cancelUpdatesAvailable(context: Context) {
        NotificationManagerCompat.from(context).cancel(ID_UPDATES_AVAILABLE)
    }

    fun confirmInstall(context: Context, packageName: String, name: String, confirm: Intent) {
        val pending = PendingIntent.getActivity(
            context, idFor(packageName), confirm,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        post(
            context, idFor(packageName),
            builder(context, CHANNEL_ACTION)
                .setContentTitle("Tap to finish installing $name")
                .setContentText("Android needs your OK for this one.")
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build(),
        )
    }

    fun cancelConfirm(context: Context, packageName: String) {
        NotificationManagerCompat.from(context).cancel(idFor(packageName))
    }

    fun updated(context: Context, name: String) {
        post(
            context, idFor("updated:$name"),
            builder(context, CHANNEL_UPDATES)
                .setContentTitle("$name updated")
                .setContentIntent(openStore(context))
                .setAutoCancel(true)
                .setTimeoutAfter(6 * 60 * 60 * 1000L)
                .build(),
        )
    }

    fun failed(context: Context, name: String, message: String) {
        post(
            context, idFor("failed:$name"),
            builder(context, CHANNEL_UPDATES)
                .setContentTitle("Couldn't update $name")
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setContentIntent(openStore(context))
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun idFor(key: String) = 1000 + (key.hashCode() and 0xFFFF)

    private fun builder(context: Context, channel: String) =
        NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_notification)

    private fun openStore(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    @SuppressLint("MissingPermission") // checked in canPost()
    private fun post(context: Context, id: Int, notification: Notification) {
        if (!canPost(context)) return
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            // Permission withdrawn between the check and the call.
        }
    }

    private fun canPost(context: Context): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }
}
