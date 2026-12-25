package com.theviking.lounge

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner

/** هل التطبيق ظاهر فعلاً على الشاشة (على مستوى العملية، لا حالة متغيّرة قد تتأخر). */
object Visible {
    fun isOn(): Boolean = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
}

object Alarms {
    /** قناة إشعار المنبّه: بلا صوت للإشعار، لأن الصوت يُشغَّل مباشرة بتدفق ALARM. */
    const val CH = "viking_alarm2"
    /** قناة احتياطية تحمل صوت المنبّه نفسه، تُستخدم فقط إذا تعذّر تشغيل الخدمة. */
    const val CH_FALLBACK = "viking_alarm_fallback"
    const val SVC_ID = 4711

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CH) == null) {
            val ch = NotificationChannel(CH, "Alarms", NotificationManager.IMPORTANCE_HIGH)
            ch.setSound(null, null)
            ch.enableVibration(true)
            nm.createNotificationChannel(ch)
        }
        if (nm.getNotificationChannel(CH_FALLBACK) == null) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val ch = NotificationChannel(CH_FALLBACK, "Alarms (fallback)", NotificationManager.IMPORTANCE_HIGH)
            ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), attrs)
            ch.enableVibration(true)
            nm.createNotificationChannel(ch)
        }
    }

    private fun openApp(ctx: Context): PendingIntent =
        PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun firePi(ctx: Context, id: String, name: String): PendingIntent {
        val i = Intent(ctx, AlarmReceiver::class.java).putExtra("id", id).putExtra("name", name)
        return PendingIntent.getBroadcast(ctx, id.hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /**
     * يجدول المنبّه عبر setAlarmClock: أدقّ نوع في AlarmManager لمنبّهات المستخدم،
     * يعمل حتى في وضع Doze، ويحتاج إذن المنبّه الدقيق (انظر AndroidManifest)، ويسمح للخدمة الأمامية بالبدء من الخلفية.
     */
    fun schedule(ctx: Context, id: String, name: String, at: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, openApp(ctx)), firePi(ctx, id, name))
        } catch (e: SecurityException) {
            // سُحب الإذن: منبّه أقل دقة أفضل من انهيار التطبيق
            Log.e("VikingAlarm", "exact alarm not allowed", e)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, firePi(ctx, id, name))
        }
    }

    fun cancel(ctx: Context, id: String) {
        ctx.getSystemService(AlarmManager::class.java).cancel(firePi(ctx, id, ""))
    }

    /** إشعار يعمل بصوت المنبّه نفسه إن تعذّر تشغيل الخدمة. */
    fun showNotification(ctx: Context, id: String, name: String, lang: String, channel: String) {
        val n = Notification.Builder(ctx, channel)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("⏰ $name")
            .setContentText(alarmText(lang))
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(id.hashCode(), n)
    }

    fun alarmText(lang: String): String = tr(lang, "timeUp") + if (lang == "en") "" else " / Time is up"
}

/**
 * يُستدعى من AlarmManager في وقت المنبّه، حتى لو كان التطبيق مغلقاً.
 * إن كان التطبيق ظاهراً يتولّى المنبّه الداخلي الأمر (نافذة الإيقاف)، وإلا يُشغَّل الصوت في خدمة أمامية.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (Visible.isOn()) return
        Alarms.ensureChannels(ctx)
        val id = intent.getStringExtra("id") ?: return
        val name = intent.getStringExtra("name") ?: ""
        val lang = runCatching { Store(ctx).load().lang }.getOrDefault("ar")
        val started = AlarmPlayer.start(ctx)
        Alarms.showNotification(ctx, id, name, lang, if (started) Alarms.CH else Alarms.CH_FALLBACK)
    }
}

/** تشغيل صوت المنبّه بتدفق ALARM: يعمل حتى والهاتف صامت أو على الاهتزاز، ولا يتبع صوت الوسائط. */
object AlarmPlayer {
    private const val TAG = "VikingAlarm"
    private var mp: MediaPlayer? = null

    /** يشغّل الخدمة الأمامية التي تحمل الصوت. يعيد false إن تعذّر بدؤها. */
    fun start(ctx: Context): Boolean {
        if (mp != null) return true
        return try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, AlarmService::class.java))
            true
        } catch (e: Exception) {
            Log.e(TAG, "cannot start alarm service", e)
            false
        }
    }

    /** يُستدعى من الخدمة. */
    fun play(ctx: Context, chosen: String) {
        if (mp != null) return
        val candidates = listOfNotNull(
            chosen.takeIf { it.isNotBlank() }?.let { Uri.parse(it) },
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
        )
        for (u in candidates) {
            val p = MediaPlayer()
            try {
                p.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                p.isLooping = true
                p.setDataSource(ctx, u)
                p.prepare()
                p.start()
                mp = p
                return
            } catch (e: Exception) {
                Log.e(TAG, "cannot play $u, trying next", e)
                p.release()
            }
        }
        Log.e(TAG, "no playable alarm sound")
    }

    fun stop(ctx: Context) {
        release()
        ctx.stopService(Intent(ctx, AlarmService::class.java))
    }

    fun release() {
        mp?.let { runCatching { it.stop() }; it.release() }
        mp = null
    }
}

class AlarmService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Alarms.ensureChannels(this)
        val st = runCatching { Store(this).load() }.getOrNull()
        val lang = st?.lang ?: "ar"
        val n = Notification.Builder(this, Alarms.CH)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("⏰ THE VIKING")
            .setContentText(Alarms.alarmText(lang))
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            )
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(Alarms.SVC_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(Alarms.SVC_ID, n)
        }
        AlarmPlayer.play(this, st?.cfg?.alarmSound ?: "")
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        AlarmPlayer.release()
        super.onDestroy()
    }
}
