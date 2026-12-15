package com.ailegr.storagexray

import android.app.Application
import com.ailegr.storagexray.data.Prefs
import com.ailegr.storagexray.work.Notifier
import com.ailegr.storagexray.work.SnapshotWorker

class XrayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifier.channels(this)
        if (Prefs(this).onboarded) SnapshotWorker.schedule(this)
    }
}
