package com.theviking.member

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.theviking.shared.CloudDoc
import com.theviking.shared.balances
import com.theviking.shared.daysLeft
import com.theviking.shared.hoursText
import java.util.concurrent.TimeUnit

private const val CHANNEL = "member_alerts"
private const val WORK = "check_balance"

fun schedule(ctx: Context) {
    val request = PeriodicWorkRequestBuilder<CheckWorker>(15, TimeUnit.MINUTES)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
    WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
}

fun unschedule(ctx: Context) {
    WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
}

private fun notify(ctx: Context, id: String, text: String) {
    val nm = ctx.getSystemService(NotificationManager::class.java)
    nm.createNotificationChannel(NotificationChannel(CHANNEL, "VIKING", NotificationManager.IMPORTANCE_HIGH))
    val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    nm.notify(
        id.hashCode(),
        Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("THE VIKING")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build(),
    )
}

/** رسائل النادي الجديدة، ثم تذكير تلقائي عند بقاء أقل من ساعتين أو يومين. */
fun alerts(ctx: Context, repo: Repo, doc: CloudDoc) {
    val now = System.currentTimeMillis()
    // لا تُعتبر الرسالة مقروءة إن كانت الإشعارات ممنوعة
    if (!ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) return
    doc.msgs.filter { now - it.ts < 7 * 86_400_000L }.forEach { if (repo.firstTime("msg:${it.id}")) notify(ctx, it.id, it.text) }
    balances(doc, now).forEach { b ->
        val days = daysLeft(b.end, now)
        if (b.ms < 2 * 3_600_000L && repo.firstTime("hours:${b.mode}:${b.end}")) {
            notify(ctx, "hours${b.mode}", "بقي من رصيدك ${hoursText(b.ms)}")
        }
        if (days <= 2 && repo.firstTime("days:${b.mode}:${b.end}")) {
            notify(ctx, "days${b.mode}", "ينتهي اشتراكك خلال $days يوم، والرصيد ${hoursText(b.ms)}")
        }
    }
}

class CheckWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val repo = Repo(applicationContext)
        return try {
            repo.refresh()?.let { alerts(applicationContext, repo, it) }
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
