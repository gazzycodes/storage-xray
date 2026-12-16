package io.github.gazzycodes.storagexray.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.gazzycodes.storagexray.MainActivity
import io.github.gazzycodes.storagexray.R

object Notifier {
    const val ALERTS = "alerts"
    const val DIGEST = "digest"
    const val RULES = "rules"

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(ALERTS, "Storage alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "When the phone is about to fill up or an app goes over its budget"
        })
        nm.createNotificationChannel(NotificationChannel(DIGEST, "Weekly summary", NotificationManager.IMPORTANCE_LOW).apply {
            description = "What grew this week, every Sunday evening"
        })
        nm.createNotificationChannel(NotificationChannel(RULES, "Cleanup rules", NotificationManager.IMPORTANCE_LOW).apply {
            description = "What your cleanup rules moved to the safe bin"
        })
    }

    fun show(ctx: Context, id: Int, channel: String, title: String, text: String, route: String = "") {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        channels(ctx)
        val open = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_ROUTE, route)
        val pi = PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(id, n) }
    }
}
