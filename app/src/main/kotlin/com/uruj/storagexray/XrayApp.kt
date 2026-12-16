package com.uruj.storagexray

import android.app.Application
import com.uruj.storagexray.data.Prefs
import com.uruj.storagexray.work.Notifier
import com.uruj.storagexray.work.SnapshotWorker

class XrayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifier.channels(this)
        if (Prefs(this).onboarded) SnapshotWorker.schedule(this)
    }
}
