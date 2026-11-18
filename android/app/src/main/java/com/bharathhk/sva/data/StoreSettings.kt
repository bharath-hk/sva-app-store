package com.bharathhk.sva.data

import android.content.Context
import com.bharathhk.sva.work.UpdateScheduler

object StoreSettings {
    private fun prefs(context: Context) =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun autoUpdate(context: Context): Boolean = prefs(context).getBoolean("auto_update", true)

    fun setAutoUpdate(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("auto_update", value).apply()
    }

    fun wifiOnly(context: Context): Boolean = prefs(context).getBoolean("wifi_only", true)

    fun setWifiOnly(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("wifi_only", value).apply()
        UpdateScheduler.schedule(context, replace = true)
    }
}
