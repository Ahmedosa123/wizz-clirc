package com.example.swapbot

import android.app.Activity
import android.app.TimePickerDialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** شاشة بوت التاجر: تشغيل الوضع، الخطوات المسجّلة، ومواعيد التنبيه. */
class TradeActivity : Activity() {

    private lateinit var root: LinearLayout
    private fun dp(v: Int) = Ui.dp(this, v)
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = Ui.BG
        val sv = ScrollView(this)
        sv.setBackgroundColor(Ui.BG)
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(16), dp(20), dp(16), dp(30))
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL
        sv.addView(root)
        setContentView(sv)
        build()
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = Ui.bg(this, Ui.CARD, 16)
        c.setPadding(dp(14), dp(12), dp(14), dp(14))
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.topMargin = dp(12)
        c.layoutParams = lp
        return c
    }

    private fun full(v: View, top: Int = 8): View {
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.topMargin = dp(top)
        v.layoutParams = lp
        return v
    }

    private fun row(vararg vs: View): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        for ((i, v) in vs.withIndex()) {
            val lp = LinearLayout.LayoutParams(if (i == 0) 0 else -2, -2, if (i == 0) 1f else 0f)
            if (i > 0) lp.marginStart = dp(6)
            r.addView(v, lp)
        }
        return r
    }

    private fun build() {
        root.removeAllViews()
        root.addView(Ui.text(this, "🛒 بوت التاجر", 26f, Ui.TEXT, true))
        root.addView(Ui.text(this, "بيسجّل رحلتك مرة واحدة ويعيدها لوحده", 13f, Ui.SUB))

        // ---- الوضع
        val on = Trade.isOn(this)
        val c0 = card()
        c0.addView(Ui.text(this, "الوضع الحالي للوحة العايمة", 14f, Ui.SUB))
        c0.addView(full(Ui.text(this, if (on) "✓ بوت التاجر" else "بوت الويزرد/الكليرك", 20f, if (on) Ui.GREEN else Ui.TEXT, true), 4))
        c0.addView(full(Ui.btn(this, if (on) "رجّع لبوت الويزرد/الكليرك" else "▶ فعّل بوت التاجر", if (on) Ui.GRAY else Ui.GREEN, 15f) {
            Trade.setOn(this, !on)
            SwapService.instance?.refreshMode()
            build()
        }, 10))
        root.addView(c0)

        // ---- الطريقة
        val c1 = card()
        c1.addView(Ui.text(this, "الطريقة", 16f, Ui.TEXT, true))
        c1.addView(full(Ui.text(this,
            "١) فعّل بوت التاجر من فوق، وافتح اللعبة.\n" +
                "٢) في اللوحة العايمة اضغط ⏺ (تسجيل).\n" +
                "٣) العب رحلة كاملة بإيدك: كلّم التاجر ◂ سجّل الرحلة ◂ اشتري البضاعة ◂ اضغط المشي لهوتان ◂ استنى توصل ◂ بيع.\n" +
                "٤) اضغط «⏹ حفظ التسجيل». البوت بيحفظ كل ضغطة والوقت بينها.\n" +
                "٥) بعد كده اضغط ▶ والبوت يعيد الرحلة لوحده.",
            13f, Ui.SUB), 6))
        c1.addView(full(Ui.text(this,
            "مهم: ابدأ التسجيل والتشغيل من نفس المكان (جنب تاجر جانجان) وبنفس شكل الشاشة. " +
                "لو حاجة اتأخرت في اللعبة زوّد وقت الخطوة اللي قبلها من تحت.",
            12f, Ui.AMBER), 8))
        root.addView(c1)

        // ---- الخطوات
        val steps = Trade.steps(this)
        val c2 = card()
        val total = steps.sumOf { it.delay } / 1000
        c2.addView(Ui.text(this, "الخطوات المسجّلة (${steps.size}) — مدة الرحلة ≈ ${total / 60} د ${total % 60} ث", 15f, Ui.TEXT, true))
        val rep = Trade.repeat(this)
        c2.addView(full(Ui.btn(this, if (rep) "🔁 يكرر الرحلة لحد ما توقفه" else "1️⃣ رحلة واحدة وبعدين يقف", Ui.BLUE, 13f) {
            Trade.setRepeat(this, !rep); build()
        }, 8))
        if (steps.isEmpty()) {
            c2.addView(full(Ui.text(this, "لسه مفيش تسجيل.", 13f, Ui.SUB), 8))
        }
        for ((i, st) in steps.withIndex()) {
            val kind = if (st.isSwipe) "سحب" else if (st.dur > 450) "ضغط مطوّل" else "ضغطة"
            val info = Ui.text(this, "${i + 1}. $kind عند (${st.x1}, ${st.y1})\nبعد ${"%.1f".format(st.delay / 1000f)} ث", 13f, Ui.TEXT)
            val minus = Ui.btn(this, "−", Ui.GRAY, 14f) { edit(i, -1000) }
            val plus = Ui.btn(this, "+", Ui.GRAY, 14f) { edit(i, 1000) }
            val del = Ui.btn(this, "🗑", Ui.RED, 13f) {
                val l = Trade.steps(this); l.removeAt(i); Trade.saveSteps(this, l); build()
            }
            c2.addView(full(row(info, minus, plus, del), 8))
        }
        if (steps.isNotEmpty()) {
            c2.addView(full(Ui.btn(this, "مسح كل الخطوات", Ui.GRAY, 13f) {
                Trade.saveSteps(this, emptyList()); build()
            }, 12))
        }
        root.addView(c2)

        // ---- المواعيد
        val c3 = card()
        c3.addView(Ui.text(this, "⏰ تنبيه بمواعيد الرحلات", 16f, Ui.TEXT, true))
        c3.addView(full(Ui.text(this,
            "حط مواعيد رحلات التجارة في سيرفرك (بتوقيت موبايلك) والتطبيق ينبّهك قبلها. " +
                "مواعيد الأمانات الرسمية بتوقيت مصر: 9:30 الصبح، 1:00 الضهر، 5:00 العصر.",
            12f, Ui.SUB), 6))
        val times = Trade.times(this)
        if (times.isEmpty()) c3.addView(full(Ui.text(this, "مفيش مواعيد.", 13f, Ui.SUB), 8))
        for (m in times) {
            val del = Ui.btn(this, "🗑", Ui.RED, 13f) {
                val l = Trade.times(this); l.remove(m); Trade.saveTimes(this, l); build()
            }
            c3.addView(full(row(Ui.text(this, Trade.fmt(m), 20f, Ui.AMBER, true), del), 8))
        }
        c3.addView(full(Ui.btn(this, "+ إضافة ميعاد", Ui.GREEN, 14f) {
            TimePickerDialog(this, { _, h, mi ->
                val l = Trade.times(this); l.add(h * 60 + mi); Trade.saveTimes(this, l); build()
                toast("اتضاف ${Trade.fmt(h * 60 + mi)}")
            }, 12, 0, false).show()
        }, 10))
        val lead = Trade.lead(this)
        val lm = Ui.btn(this, "−", Ui.GRAY, 14f) { Trade.setLead(this, lead - 1); build() }
        val lp = Ui.btn(this, "+", Ui.GRAY, 14f) { Trade.setLead(this, lead + 1); build() }
        c3.addView(full(row(Ui.text(this, "نبّهني قبلها بـ $lead دقيقة", 14f, Ui.TEXT), lm, lp), 10))
        c3.addView(full(Ui.btn(this, "تجربة التنبيه", Ui.GRAY, 13f) {
            Trade.notify(this, "🛒 رحلة التجارة", "ده تنبيه تجريبي ✓")
        }, 10))
        root.addView(c3)
    }

    private fun edit(i: Int, d: Long) {
        val l = Trade.steps(this)
        if (i !in l.indices) return
        l[i] = l[i].copy(delay = (l[i].delay + d).coerceAtLeast(0L))
        Trade.saveSteps(this, l)
        build()
    }
}
