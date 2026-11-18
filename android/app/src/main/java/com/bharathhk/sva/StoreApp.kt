package com.bharathhk.sva

import android.app.Application
import com.bharathhk.sva.notify.Notifications
import com.bharathhk.sva.work.UpdateScheduler

class StoreApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        UpdateScheduler.schedule(this)
    }
}
