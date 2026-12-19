package com.example.swapbot

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Date
import java.util.Locale

/**
 * سجل تشخيص بسيط محفوظ في ملف، يظهر في التطبيق ويتنسخ بضغطة.
 * بيسجّل: بداية العملية، سبب آخر إغلاق، دورة حياة الخدمة، الأخطاء والانهيارات.
 */
object Diag {
    private const val MAX = 150
    private var ctx: Context? = null
    private val lines = ArrayList<String>()
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    @Synchronized
    fun init(c: Context) {
        ctx = c.applicationContext
        try {
            val f = file()
            if (f != null && f.exists()) lines.addAll(f.readLines().takeLast(MAX))
        } catch (_: Throwable) {
        }
    }

    private fun file(): File? = ctx?.let { File(it.filesDir, "diag.log") }

    @Synchronized
    fun log(msg: String) {
        val line = fmt.format(Date()) + "  " + msg
        lines.add(line)
        var rewrite = false
        while (lines.size > MAX) {
            lines.removeAt(0)
            rewrite = true
        }
        try {
            val f = file() ?: return
            if (rewrite) f.writeText(lines.joinToString("\n") + "\n") else f.appendText(line + "\n")
        } catch (_: Throwable) {
        }
    }

    private fun frames(t: Throwable): String =
        t.stackTrace.take(4).joinToString(" | ") { "${it.fileName}:${it.lineNumber}" }

    fun err(where: String, t: Throwable) {
        log("خطأ في $where: ${t.javaClass.simpleName}: ${t.message} @ ${frames(t)}")
    }

    fun crash(thread: String, t: Throwable) {
        log("💥 انهيار (thread $thread): ${t.javaClass.simpleName}: ${t.message} @ ${frames(t)}")
    }

    @Synchronized
    fun text(): String = lines.joinToString("\n")

    @Synchronized
    fun tail(n: Int): String = lines.takeLast(n).joinToString("\n")

    @Synchronized
    fun clear() {
        lines.clear()
        try {
            file()?.delete()
        } catch (_: Throwable) {
        }
    }
}
