package com.example.swapbot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder

/**
 * خدمة "حماية": إشعار ثابت بيخلّي النظام يعتبر التطبيق شغّال في المقدمة،
 * فبيقلّ احتمال إن شاومي وغيرها تقتله لما تفتح اللعبة التقيلة.
 */
class KeepAliveService : Service() {

    companion object {
        @Volatile
        var running = false
        private const val CHANNEL = "swapbot_guard"
        private const val NOTIF_ID = 77
        private const val TYPE_SPECIAL_USE = 0x40000000 // FOREGROUND_SERVICE_TYPE_SPECIAL_USE (API 34)

        fun start(c: Context): Boolean {
            return try {
                c.startForegroundService(Intent(c, KeepAliveService::class.java))
                true
            } catch (t: Throwable) {
                Diag.err("startGuard", t)
                false
            }
        }

        fun stop(c: Context) {
            try {
                c.stopService(Intent(c, KeepAliveService::class.java))
            } catch (_: Throwable) {
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "حماية Swap Bot", NotificationManager.IMPORTANCE_LOW)
            )
            val n = buildNotification()
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, TYPE_SPECIAL_USE)
            else startForeground(NOTIF_ID, n)
            running = true
            Diag.log("الحماية شغّالة")
        } catch (t: Throwable) {
            Diag.err("guard", t)
            stopSelf()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        Diag.log("الحماية اتقفلت")
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val toggle = PendingIntent.getBroadcast(
            this, 1,
            Intent(this, ControlReceiver::class.java).setAction(ControlReceiver.ACTION_TOGGLE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val recon = PendingIntent.getBroadcast(
            this, 3,
            Intent(this, ControlReceiver::class.java).setAction(ControlReceiver.ACTION_RECONNECT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getBroadcast(
            this, 2,
            Intent(this, ControlReceiver::class.java).setAction(ControlReceiver.ACTION_STOP_GUARD),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val icon = Icon.createWithResource(this, R.drawable.ic_notif)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Swap Bot شغّال")
            .setContentText("الحماية من الإغلاق مفعّلة")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(icon, "ابدأ / وقف", toggle).build())
            .addAction(Notification.Action.Builder(icon, "إعادة الاتصال", recon).build())
            .addAction(Notification.Action.Builder(icon, "إغلاق الحماية", stop).build())
            .build()
    }
}
