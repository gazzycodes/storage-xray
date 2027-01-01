package com.uruj.storagexray.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.uruj.storagexray.data.Prefs
import com.uruj.storagexray.widget.XrayWidget
import java.util.concurrent.TimeUnit

/** Every 6 hours: a snapshot, the rules, bin expiry and alerts. No always-on service. */
class SnapshotWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (com.uruj.storagexray.BuildConfig.LEGACY && Prefs(ctx).handedOver) { schedule(ctx); return Result.success() }
        return try {
            val scan = Engine.backgroundSnapshot(ctx)
            if (scan != null) Engine.notifyRules(ctx, Engine.runRules(ctx, scan))
            Engine.maintenance(ctx)
            runCatching { XrayWidget.refresh(ctx) }
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            Prefs(ctx).lastSnapshotError = (e.message ?: e.toString()).take(200)
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val NAME = "snapshots"

        fun cancel(ctx: Context) { WorkManager.getInstance(ctx).cancelUniqueWork(NAME) }

        fun schedule(ctx: Context) {
            // The old app stays quiet once its data has moved to the new one.
            if (com.uruj.storagexray.BuildConfig.LEGACY && Prefs(ctx).handedOver) { WorkManager.getInstance(ctx).cancelUniqueWork(NAME); return }
            val req = PeriodicWorkRequestBuilder<SnapshotWorker>(6, TimeUnit.HOURS, 1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiresStorageNotLow(false).setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}

/** Reschedules after a reboot or app update (WorkManager usually does this itself; this is a backstop). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Prefs(context).onboarded) SnapshotWorker.schedule(context)
    }
}
