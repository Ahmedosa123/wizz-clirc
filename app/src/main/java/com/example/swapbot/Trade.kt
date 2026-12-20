package com.example.swapbot

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.Calendar

/** بيانات بوت التاجر: الخطوات المسجّلة + مواعيد التنبيه. */
object Trade {

    /** خطوة: ضغطة أو سحبة. delay = الانتظار قبلها، dur = مدة الضغط/السحب. */
    data class Step(val delay: Long, val x1: Int, val y1: Int, val x2: Int, val y2: Int, val dur: Long) {
        val isSwipe get() = x1 != x2 || y1 != y2
        fun enc() = "$delay,$x1,$y1,$x2,$y2,$dur"
    }

    fun isOn(c: Context) = Prefs.sp(c).getBoolean("tradeOn", false)
    fun setOn(c: Context, v: Boolean) = Prefs.sp(c).edit().putBoolean("tradeOn", v).apply()

    fun repeat(c: Context) = Prefs.sp(c).getBoolean("tradeRepeat", true)
    fun setRepeat(c: Context, v: Boolean) = Prefs.sp(c).edit().putBoolean("tradeRepeat", v).apply()

    fun steps(c: Context): MutableList<Step> {
        val raw = Prefs.sp(c).getString("tradeSteps", "") ?: ""
        val out = ArrayList<Step>()
        for (s in raw.split(";")) {
            val p = s.split(",").mapNotNull { it.trim().toLongOrNull() }
            if (p.size == 6) out.add(Step(p[0], p[1].toInt(), p[2].toInt(), p[3].toInt(), p[4].toInt(), p[5]))
        }
        return out
    }

    fun saveSteps(c: Context, l: List<Step>) =
        Prefs.sp(c).edit().putString("tradeSteps", l.joinToString(";") { it.enc() }).apply()

    // ---------------------------------------------------------------- المواعيد

    /** مواعيد بالدقايق من نص الليل (بتوقيت الموبايل). */
    fun times(c: Context): MutableList<Int> =
        (Prefs.sp(c).getString("tradeTimes", "") ?: "").split(",").mapNotNull { it.toIntOrNull() }.sorted().toMutableList()

    fun saveTimes(c: Context, l: List<Int>) {
        Prefs.sp(c).edit().putString("tradeTimes", l.distinct().sorted().joinToString(",")).apply()
        schedule(c)
    }

    fun lead(c: Context) = Prefs.sp(c).getInt("tradeLead", 5)
    fun setLead(c: Context, v: Int) {
        Prefs.sp(c).edit().putInt("tradeLead", v.coerceIn(0, 60)).apply()
        schedule(c)
    }

    fun fmt(m: Int) = "%02d:%02d".format(m / 60, m % 60)

    private const val CH = "trade_alerts"

    /** يجهّز التنبيه الجاي (أقرب ميعاد − دقايق التنبيه المسبق). */
    fun schedule(c: Context) {
        try {
            val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = PendingIntent.getBroadcast(
                c, 77, Intent(c, TradeAlarm::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            am.cancel(pi)
            val l = times(c)
            if (l.isEmpty()) return
            val now = System.currentTimeMillis()
            var best = Long.MAX_VALUE
            var bestMin = 0
            for (m in l) {
                val cal = Calendar.getInstance()
                cal.set(Calendar.HOUR_OF_DAY, m / 60)
                cal.set(Calendar.MINUTE, m % 60)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                cal.add(Calendar.MINUTE, -lead(c))
                if (cal.timeInMillis <= now + 5000) cal.add(Calendar.DAY_OF_YEAR, 1)
                if (cal.timeInMillis < best) { best = cal.timeInMillis; bestMin = m }
            }
            Prefs.sp(c).edit().putInt("tradeNext", bestMin).apply()
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, best, pi)
            Diag.log("تنبيه التجارة الجاي: ${fmt(bestMin)}")
        } catch (t: Throwable) {
            Diag.err("trade schedule", t)
        }
    }

    fun notify(c: Context, title: String, body: String) {
        try {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(CH, "مواعيد التجارة", NotificationManager.IMPORTANCE_HIGH))
            val open = PendingIntent.getActivity(
                c, 78, Intent(c, TradeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE
            )
            val n = Notification.Builder(c, CH)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(title)
                .setContentText(body)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            nm.notify(1077, n)
        } catch (t: Throwable) {
            Diag.err("trade notify", t)
        }
    }
}

class TradeAlarm : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val m = Prefs.sp(c).getInt("tradeNext", -1)
        val lead = Trade.lead(c)
        Trade.notify(
            c, "🛒 رحلة التجارة",
            if (lead > 0) "الرحلة الساعة ${Trade.fmt(m)} — باقي $lead دقيقة" else "الرحلة بدأت دلوقتي (${Trade.fmt(m)})"
        )
        Trade.schedule(c)
    }
}
