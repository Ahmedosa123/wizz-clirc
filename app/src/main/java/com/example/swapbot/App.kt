package com.example.swapbot

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class App : Application() {

    override fun onCreate() {
        super.onCreate()
        Diag.init(this)

        // أي انهيار في أي thread بيتسجّل قبل ما العملية تموت، عشان نعرف السبب.
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                Diag.crash(t.name, e)
            } catch (_: Throwable) {
            }
            prev?.uncaughtException(t, e)
        }

        Diag.log("بدأت العملية (pid ${android.os.Process.myPid()})")
        logExitReasons()
    }

    /** أندرويد بيحتفظ بسبب آخر إغلاق للتطبيق: بنسجّله عشان نعرف مين قفله (النظام ولا انهيار ولا إنت). */
    private fun logExitReasons() {
        try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val sp = Prefs.sp(this)
            val last = sp.getLong("lastExitTs", 0L)
            var newest = last
            val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
            for (i in am.getHistoricalProcessExitReasons(packageName, 0, 5).reversed()) {
                if (i.timestamp <= last) continue
                val d = i.description ?: ""
                Diag.log("سبب إغلاق سابق: ${reasonName(i.reason)} — $d (${fmt.format(Date(i.timestamp))})")
                if (i.timestamp > newest) newest = i.timestamp
            }
            if (newest > last) sp.edit().putLong("lastExitTs", newest).apply()
        } catch (t: Throwable) {
            Diag.err("exitReasons", t)
        }
    }

    private fun reasonName(r: Int): String = when (r) {
        1 -> "EXIT_SELF (التطبيق قفل نفسه)"
        2 -> "SIGNALED (النظام قتله بإشارة)"
        3 -> "LOW_MEMORY (قلة ذاكرة)"
        4 -> "CRASH (انهيار في الكود)"
        5 -> "CRASH_NATIVE (انهيار native)"
        6 -> "ANR (التطبيق وقف عن الاستجابة)"
        7 -> "INITIALIZATION_FAILURE"
        8 -> "PERMISSION_CHANGE"
        9 -> "EXCESSIVE_RESOURCE_USAGE (استهلاك زايد)"
        10 -> "USER_REQUESTED (اتقفل بإيدك أو مسحته من الأخيرة)"
        11 -> "USER_STOPPED (إيقاف إجباري)"
        12 -> "DEPENDENCY_DIED"
        13 -> "OTHER"
        14 -> "FREEZER (النظام جمّده)"
        15 -> "PACKAGE_STATE_CHANGE"
        16 -> "PACKAGE_UPDATED (اتحدّث)"
        else -> "UNKNOWN ($r)"
    }
}
