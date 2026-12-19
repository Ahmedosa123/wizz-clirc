package com.example.swapbotadmin

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** برنامج التفعيل على الموبايل: يولّد كود لأي جهاز بنفس طريقة برنامج الكمبيوتر. */
class AdminActivity : Activity() {

    private val BG = 0xFF0F1115.toInt()
    private val CARD = 0xFF181B22.toInt()
    private val FIELD = 0xFF232733.toInt()
    private val FG = 0xFFE8EAED.toInt()
    private val SUB = 0xFF9AA0A6.toInt()
    private val GREEN = 0xFF2EA043.toInt()
    private val BLUE = 0xFF3B82F6.toInt()
    private val GRAY = 0xFF2A2F3A.toInt()
    private val AMBER = 0xFFF59E0B.toInt()

    private lateinit var devIn: EditText
    private lateinit var nameIn: EditText
    private lateinit var daysIn: EditText
    private lateinit var codeTv: TextView
    private lateinit var infoTv: TextView
    private lateinit var histBox: LinearLayout
    private val chips = ArrayList<Pair<Int, TextView>>()
    private var cur: Array<String>? = null // code, dev, until, name

    private fun sp() = getSharedPreferences("admin", Context.MODE_PRIVATE)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    private fun bg(color: Int, r: Int = 12) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r).toFloat()
    }

    private fun text(s: String, size: Float, color: Int = FG, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun btn(s: String, color: Int, onClick: () -> Unit) = TextView(this).apply {
        text = s; textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = bg(color)
        setOnClickListener { onClick() }
    }

    private fun field(hint: String, ltr: Boolean = false) = EditText(this).apply {
        this.hint = hint; setTextColor(FG); setHintTextColor(SUB); textSize = 18f
        background = bg(FIELD, 10); setPadding(dp(12), dp(10), dp(12), dp(10)); isSingleLine = true
        if (ltr) { textDirection = View.TEXT_DIRECTION_LTR; typeface = Typeface.MONOSPACE }
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = bg(CARD, 16)
        setPadding(dp(14), dp(12), dp(14), dp(14))
        layoutParams = LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(12) }
    }

    private fun full(v: View, top: Int = 8): View {
        v.layoutParams = LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(top) }
        return v
    }

    private fun clip(): String = try {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim() ?: ""
    } catch (_: Throwable) { "" }

    private fun copy(t: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("code", t))
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = BG
        val scroll = ScrollView(this).apply { setBackgroundColor(BG) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(30))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        scroll.addView(root)
        setContentView(scroll)

        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val tcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tcol.addView(text("Swap Bot", 26f, FG, true))
        tcol.addView(text("برنامج التفعيل", 13f, SUB))
        head.addView(tcol, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(btn("⚙ المفتاح", GRAY) { askKey() })
        root.addView(head)

        // ---- الإدخال
        val c1 = card()
        c1.addView(text("رقم الجهاز (من تطبيق العميل)", 12f, SUB))
        val devRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        devIn = field("XXXX-XXXX", true)
        devIn.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        devIn.addTextChangedListener(object : TextWatcher {
            var busy = false
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (busy || s == null) return
                val raw = s.toString().uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(8)
                val v = if (raw.length > 4) raw.substring(0, 4) + "-" + raw.substring(4) else raw
                if (v != s.toString()) { busy = true; s.replace(0, s.length, v); busy = false }
            }
        })
        devRow.addView(devIn, LinearLayout.LayoutParams(0, -2, 1f))
        devRow.addView(btn("📋 لصق", GRAY) { devIn.setText(clip()) }, LinearLayout.LayoutParams(-2, -2).also { it.marginStart = dp(8) })
        full(devRow, 6); c1.addView(devRow)

        c1.addView(full(text("اسم العميل (اختياري)", 12f, SUB), 12))
        nameIn = field("مثلاً: أحمد")
        c1.addView(full(nameIn, 6))

        c1.addView(full(text("المدة", 12f, SUB), 12))
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((d, l) in listOf(1 to "يوم", 7 to "أسبوع", 30 to "شهر", 90 to "3 شهور", 365 to "سنة")) {
            val t = text(l, 13f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; setPadding(dp(4), dp(9), dp(4), dp(9))
                setOnClickListener { setDays(d) }
            }
            chips.add(d to t)
            chipRow.addView(t, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginEnd = dp(5) })
        }
        full(chipRow, 6); c1.addView(chipRow)
        val dRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        dRow.addView(text("أو عدد أيام:", 13f, SUB))
        daysIn = field("30", true).apply { inputType = InputType.TYPE_CLASS_NUMBER }
        daysIn.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { paintChips() }
        })
        dRow.addView(daysIn, LinearLayout.LayoutParams(dp(110), -2).also { it.marginStart = dp(8) })
        full(dRow, 8); c1.addView(dRow)
        c1.addView(full(btn("توليد الكود", GREEN) { generate() }, 14))
        root.addView(c1)

        // ---- النتيجة
        val c2 = card()
        c2.addView(text("الكود", 12f, SUB))
        codeTv = text("—", 30f, AMBER, true).apply { typeface = Typeface.MONOSPACE; textDirection = View.TEXT_DIRECTION_LTR; setTextIsSelectable(true) }
        c2.addView(full(codeTv, 4))
        infoTv = text("", 12f, SUB)
        c2.addView(infoTv)
        val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r2.addView(btn("نسخ الكود", BLUE) { copyCode() }, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginEnd = dp(6) })
        r2.addView(btn("إرسال للعميل", GREEN) { share() }, LinearLayout.LayoutParams(0, -2, 1f))
        full(r2, 12); c2.addView(r2)
        root.addView(c2)

        // ---- السجل
        root.addView(full(text("السجل", 16f, FG, true), 18))
        histBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(histBox)

        setDays(30)
        loadHistory()
        if (key().isEmpty()) devIn.post { askKey() }
    }

    private fun setDays(d: Int) { daysIn.setText(d.toString()); paintChips() }

    private fun paintChips() {
        val d = daysIn.text.toString().toIntOrNull()
        for ((v, t) in chips) t.background = bg(if (v == d) BLUE else GRAY, 10)
    }

    private fun key() = sp().getString("key", "") ?: ""

    private fun askKey() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0) }
        val e = field("الصق المفتاح السري", true)
        e.setText(key())
        box.addView(e)
        box.addView(full(btn("📋 لصق من الحافظة", BLUE) { e.setText(clip()) }, 8))
        AlertDialog.Builder(this)
            .setTitle("المفتاح السري")
            .setMessage("نفس قيمة SWAPBOT_LICENSE_SECRET في GitHub. بيتحفظ على الموبايل ده بس.")
            .setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                val k = e.text.toString().trim()
                if (k.length < 16) toast("المفتاح قصير أوي") else { sp().edit().putString("key", k).apply(); toast("اتحفظ ✓") }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun makeCode(secret: String, dev: String, days: Int): Pair<String, Long> {
        val exp = System.currentTimeMillis() / 86_400_000L + days
        val dh = "%04X".format(exp)
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(secret.toByteArray(), "HmacSHA256"))
        val sig = m.doFinal("$dev:$dh".toByteArray()).joinToString("") { "%02X".format(it) }.substring(0, 8)
        return Pair("$dh-$sig", exp)
    }

    private fun fmt(ms: Long, p: String): String =
        SimpleDateFormat(p, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    private fun generate() {
        val k = key()
        if (k.isEmpty()) { askKey(); return }
        val dev = devIn.text.toString().trim().uppercase()
        if (!Regex("[0-9A-F]{4}-[0-9A-F]{4}").matches(dev)) { toast("رقم الجهاز لازم يكون XXXX-XXXX"); return }
        val d = daysIn.text.toString().toIntOrNull()
        if (d == null || d < 1 || d > 3650) { toast("المدة من 1 لـ 3650 يوم"); return }
        val (code, exp) = makeCode(k, dev, d)
        val until = fmt(exp * 86_400_000L, "yyyy-MM-dd")
        val name = nameIn.text.toString().trim()
        cur = arrayOf(code, dev, until, name)
        showCur("للجهاز $dev — ينتهي $until ($d يوم)")
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val line = listOf(now, name, dev, code, until).joinToString("|")
        val h = (sp().getString("hist", "") ?: "").split("\n").filter { it.isNotBlank() }.takeLast(199) + line
        sp().edit().putString("hist", h.joinToString("\n")).apply()
        loadHistory()
        copyCode()
    }

    private fun showCur(info: String) {
        val c = cur ?: return
        codeTv.text = c[0]
        infoTv.text = info
    }

    private fun copyCode() {
        val c = cur ?: return
        copy(c[0]); toast("اتنسخ ✓")
    }

    private fun share() {
        val c = cur ?: return
        val msg = "كود تفعيل Swap Bot:\n${c[0]}\n(للجهاز ${c[1]} — ينتهي ${c[2]})\n" +
            "افتح التطبيق ◂ التفعيل ◂ الصق الكود ◂ تفعيل الكود."
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, msg), "إرسال الكود"))
        } catch (_: Throwable) { copy(msg); toast("اتنسخت الرسالة") }
    }

    private fun loadHistory() {
        histBox.removeAllViews()
        val rows = (sp().getString("hist", "") ?: "").split("\n").filter { it.isNotBlank() }.reversed()
        if (rows.isEmpty()) { histBox.addView(text("لسه مفيش أكواد", 13f, SUB)); return }
        for (r in rows.take(100)) {
            val p = r.split("|")
            if (p.size != 5) continue
            val item = card()
            val who = if (p[1].isNotEmpty()) p[1] + " • " else ""
            item.addView(text(who + p[2], 14f, FG, true))
            item.addView(text(p[3], 16f, AMBER, true).apply { typeface = Typeface.MONOSPACE; textDirection = View.TEXT_DIRECTION_LTR })
            item.addView(text("اتعمل ${p[0]} • ينتهي ${p[4]}", 12f, SUB))
            item.setOnClickListener {
                cur = arrayOf(p[3], p[2], p[4], p[1])
                showCur("للجهاز ${p[2]} — ينتهي ${p[4]}")
                copyCode()
            }
            histBox.addView(item)
        }
    }
}
