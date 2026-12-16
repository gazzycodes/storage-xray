package io.github.gazzycodes.storagexray

import android.app.Application
import io.github.gazzycodes.storagexray.data.Prefs
import io.github.gazzycodes.storagexray.work.Notifier
import io.github.gazzycodes.storagexray.work.SnapshotWorker

class XrayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifier.channels(this)
        if (Prefs(this).onboarded) SnapshotWorker.schedule(this)
    }
}
