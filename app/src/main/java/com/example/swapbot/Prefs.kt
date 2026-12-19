package com.example.swapbot

import android.content.Context
import android.content.SharedPreferences

/** كل الإعدادات والمواقع المحفوظة في مكان واحد. */
object Prefs {

    /** إعداد رقمي بخطوات (يظهر في الشاشة كأزرار − و +). */
    class Num(
        val key: String,
        val def: Float,
        val min: Float,
        val max: Float,
        val step: Float,
        val label: String,
        val unit: String,
        val hint: String
    )

    val TOL = Num(
        "tol", 25f, 8f, 60f, 4f, "حساسية التعرّف على الأيقونات", "",
        "رقم أكبر = أقل حساسية. زوّده لو البوت بيحسب الأيقونة اختفت وهي موجودة."
    )
    val SWITCH = Num(
        "switch", 0.8f, 0.4f, 3f, 0.2f, "انتظار بعد كل تبديل سلاح", "ث",
        "زوّده لو اللعبة بطيئة في التبديل."
    )
    val VERIFY = Num(
        "verify", 10f, 3f, 30f, 1f, "أقصى انتظار لرجوع الأيقونات", "ث",
        "بعد التبديل للكليرك، البوت يستنى الصيد التلقائي يرجّع الأيقونات."
    )
    val HPLOW = Num(
        "hplow", 50f, 10f, 90f, 5f, "حوّل للكليرك لما الدم يقل عن", "%",
        "لما نسبة الدم تنزل تحت الرقم ده البوت يقلب على الكليرك."
    )
    val HPBACK = Num(
        "hpback", 90f, 50f, 100f, 5f, "ارجع للويزرد لما الدم يوصل", "%",
        "بعد ما الكليرك يعالج، لما الدم يوصل للرقم ده يرجع للويزرد."
    )
    val PERIOD = Num("period", 180f, 10f, 600f, 10f, "مدة بفة الشيلد (كل كام ثانية يرجع للكليرك)", "ث", "كل المدة دي البوت يقلب للكليرك يضرب البفات.")
    val HOLD = Num("hold", 10f, 1f, 30f, 1f, "وقت الكليرك لحد ما يضرب كل السكيلات", "ث", "")

    data class Pt(val x: Int, val y: Int)
    data class Box(val x: Int, val y: Int, val w: Int, val h: Int)

    fun sp(c: Context): SharedPreferences = c.getSharedPreferences("swapbot2", Context.MODE_PRIVATE)

    fun get(c: Context, n: Num): Float = sp(c).getFloat(n.key, n.def)

    fun set(c: Context, n: Num, v: Float) {
        val snapped = Math.round(v / n.step) * n.step
        sp(c).edit().putFloat(n.key, snapped.coerceIn(n.min, n.max)).apply()
    }

    fun isTimer(c: Context): Boolean = sp(c).getString("mode", "auto") == "timer"

    fun setTimer(c: Context, timer: Boolean) {
        sp(c).edit().putString("mode", if (timer) "timer" else "auto").apply()
    }

    fun getPt(c: Context, name: String): Pt? {
        val s = sp(c)
        if (!s.contains(name + "X")) return null
        return Pt(s.getInt(name + "X", 0), s.getInt(name + "Y", 0))
    }

    fun setPt(c: Context, name: String, p: Pt) {
        sp(c).edit().putInt(name + "X", p.x).putInt(name + "Y", p.y).apply()
    }

    fun getBox(c: Context): Box? {
        val s = sp(c)
        if (!s.contains("boxW")) return null
        return Box(s.getInt("boxX", 0), s.getInt("boxY", 0), s.getInt("boxW", 0), s.getInt("boxH", 0))
    }

    fun setBox(c: Context, b: Box) {
        sp(c).edit().putInt("boxX", b.x).putInt("boxY", b.y).putInt("boxW", b.w).putInt("boxH", b.h).apply()
    }

    fun isSetupDone(c: Context): Boolean = sp(c).getBoolean("setupDone", false)

    fun setSetupDone(c: Context, v: Boolean) {
        sp(c).edit().putBoolean("setupDone", v).apply()
    }

    fun getBarPos(c: Context): Pt? = getPt(c, "bar")

    fun setBarPos(c: Context, p: Pt) = setPt(c, "bar", p)

    /** مرة واحدة بعد التحديث: نمسح أماكن العناصر القديمة عشان تظهر في نص الشاشة. */
    fun migrateLayout(c: Context) {
        val s = sp(c)
        if (s.getBoolean("layoutV5", false)) return
        s.edit().remove("barX").remove("barY").remove("cleX").remove("cleY")
            .remove("wizX").remove("wizY").remove("boxX").remove("boxY")
            .remove("boxW").remove("boxH").putBoolean("setupDone", false)
            .remove("period").remove("hold").putBoolean("layoutV5", true).apply()
    }
}
