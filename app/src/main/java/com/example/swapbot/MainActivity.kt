package com.example.swapbot

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

/** الشاشة الرئيسية: قائمة تحقق بسيطة + زر تشغيل واحد + إعدادات + تشخيص. */
class MainActivity : Activity() {

    companion object {
        const val GAME_PKG = "com.silkroad.arab"
    }

    private val isXiaomi = Build.MANUFACTURER.lowercase(Locale.ROOT) in listOf("xiaomi", "redmi", "poco")

    private lateinit var svcIcon: TextView
    private lateinit var svcHint: TextView
    private lateinit var batIcon: TextView
    private lateinit var guardIcon: TextView
    private lateinit var diagText: TextView
    private lateinit var licStatus: TextView
    private lateinit var modeAuto: TextView
    private lateinit var modeTimer: TextView
    private lateinit var advBox: LinearLayout

    private fun dp(v: Int) = Ui.dp(this, v)
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        build()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    // ------------------------------------------------------------------ بناء الشاشة

    private fun card(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = Ui.bg(this, Ui.CARD, 16)
        c.setPadding(dp(14), dp(12), dp(14), dp(14))
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(12)
        c.layoutParams = lp
        return c
    }

    /** صف في قائمة التحقق: أيقونة حالة + عنوان وشرح + زر. يرجّع [الأيقونة, الشرح]. */
    private fun row(parent: LinearLayout, title: String, hint: String, btnText: String, onClick: () -> Unit): Array<TextView> {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, dp(8), 0, dp(8))
        val icon = Ui.text(this, "•", 20f, Ui.SUB)
        icon.setPadding(0, 0, dp(10), 0)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(Ui.text(this, title, 14f, Ui.TEXT, true))
        val h = Ui.text(this, hint, 11f, Ui.SUB)
        col.addView(h)
        val b = Ui.btn(this, btnText, Ui.BLUE, 12f) { onClick() }
        r.addView(icon)
        r.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        r.addView(b)
        parent.addView(r)
        return arrayOf(icon, h)
    }

    private fun build() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(16), dp(20), dp(16), dp(28))
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL

        root.addView(Ui.text(this, "Swap Bot", 28f, Ui.TEXT, true))
        root.addView(Ui.text(this, "تبديل تلقائي بين الكليرك والويزرد في Silkroad", 13f, Ui.SUB))

        // ---- التفعيل
        val lic = card()
        lic.addView(Ui.text(this, "التفعيل", 16f, Ui.TEXT, true))
        lic.addView(Ui.text(this, "رقم جهازك (ابعته لصاحب الكود):", 12f, Ui.SUB).also { it.setPadding(0, dp(8), 0, 0) })
        val devRow = LinearLayout(this)
        devRow.orientation = LinearLayout.HORIZONTAL
        devRow.gravity = Gravity.CENTER_VERTICAL
        val devTv = Ui.text(this, License.deviceId(this), 20f, Ui.AMBER, true)
        devRow.addView(devTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        devRow.addView(Ui.btn(this, "نسخ", Ui.GRAY, 12f) {
            val cm2 = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm2.setPrimaryClip(ClipData.newPlainText("device", License.deviceId(this)))
            toast("اتنسخ ✓")
        })
        lic.addView(devRow)
        val codeIn = android.widget.EditText(this)
        codeIn.hint = "XXXX-XXXXXXXX"
        codeIn.setTextColor(Ui.TEXT)
        codeIn.setHintTextColor(Ui.SUB)
        codeIn.textDirection = View.TEXT_DIRECTION_LTR
        codeIn.isSingleLine = true
        val codeLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        codeLp.topMargin = dp(8)
        lic.addView(codeIn, codeLp)
        val act = Ui.btn(this, "تفعيل الكود", Ui.GREEN, 14f) {
            val r = License.activate(this, codeIn.text.toString())
            toast(if (r == "OK") "تم التفعيل ✓" else r)
            refresh()
        }
        val ap = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        ap.topMargin = dp(8)
        lic.addView(act, ap)
        licStatus = Ui.text(this, "", 13f, Ui.SUB)
        licStatus.setPadding(0, dp(8), 0, 0)
        lic.addView(licStatus)
        root.addView(lic)

        // ---- قائمة التحقق
        val checks = card()
        checks.addView(Ui.text(this, "قبل ما تبدأ (مرة واحدة)", 16f, Ui.TEXT, true))
        val svc = row(checks, "١) خدمة الوصول", "", "تفعيل") {
            safeStart(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        svcIcon = svc[0]
        svcHint = svc[1]
        val bat = row(checks, "٢) البطارية بدون قيود", "اختار «السماح» أو «بدون قيود»", "ضبط") { openBattery() }
        batIcon = bat[0]
        if (isXiaomi) {
            row(checks, "٣) توفير البطارية (شاومي)", "اختار «بدون قيود»", "فتح") { openMiuiPowerKeeper() }
            row(checks, "٤) التشغيل التلقائي (شاومي)", "فعّله للتطبيق", "فتح") { openMiuiAutostart() }
        }
        val guard = row(
            checks,
            if (isXiaomi) "٥) حماية من الإغلاق" else "٣) حماية من الإغلاق",
            "إشعار ثابت بيمنع النظام من قتل البوت",
            "تشغيل"
        ) {
            KeepAliveService.start(this)
            window.decorView.postDelayed({ refresh() }, 700)
        }
        guardIcon = guard[0]
        checks.addView(
            Ui.text(
                this,
                "ونصيحة: من قائمة التطبيقات الأخيرة اضغط مطوّلاً على Swap Bot واختار «قفل» 🔒",
                11f, Ui.AMBER
            )
        )
        root.addView(checks)

        // ---- التشغيل
        val run = card()
        run.addView(Ui.text(this, "التشغيل", 16f, Ui.TEXT, true))
        val go = Ui.btn(this, "▶  شغّل الشريط وافتح اللعبة", Ui.GREEN, 16f) { launch(false) }
        val gp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        gp.topMargin = dp(10)
        run.addView(go, gp)
        val snd = Ui.btn(this, "", Ui.GRAY, 13f) {}
        fun paintSnd() { snd.text = if (Prefs.sp(this).getBoolean("sound", true)) "🔊 صوت «يلا بينا» شغّال" else "🔇 الصوت مقفول" }
        paintSnd()
        snd.setOnClickListener {
            val v = !Prefs.sp(this).getBoolean("sound", true)
            Prefs.sp(this).edit().putBoolean("sound", v).apply()
            paintSnd()
        }
        val sndp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        sndp.topMargin = dp(8)
        run.addView(snd, sndp)
        val tr = Ui.btn(this, "🛒  بوت التاجر", Ui.AMBER, 15f) { safeStart(Intent(this, TradeActivity::class.java)) }
        val trp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        trp.topMargin = dp(8)
        run.addView(tr, trp)
        val rc = Ui.btn(this, "🔄  إعادة الاتصال ورجوع اللعبة", Ui.BLUE, 15f) { reconnect() }
        val rcp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        rcp.topMargin = dp(8)
        run.addView(rc, rcp)
        val redo = Ui.btn(this, "إعادة الإعداد (الدواير وشريط الدم)", Ui.GRAY, 13f) { launch(true) }
        val rp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        rp.topMargin = dp(8)
        run.addView(redo, rp)
        run.addView(
            Ui.text(
                this,
                "١) خلّي الصيد التلقائي شغّال في اللعبة.\n" +
                    "٢) أول مرة: اتبع خطوات الإعداد على الشاشة (3 خطوات).\n" +
                    "٣) والدم كامل اضغط ▶ ابدأ من الشريط العايم.",
                12f, Ui.SUB
            ).also { it.setPadding(0, dp(10), 0, 0) }
        )
        root.addView(run)

        // ---- الإعدادات
        val set = card()
        val setHead = Ui.text(this, "إعدادات متقدمة  ▾", 16f, Ui.TEXT, true)
        set.addView(setHead)
        advBox = LinearLayout(this)
        advBox.orientation = LinearLayout.VERTICAL
        advBox.visibility = View.GONE
        setHead.setOnClickListener {
            val open = advBox.visibility != View.VISIBLE
            advBox.visibility = if (open) View.VISIBLE else View.GONE
            setHead.text = if (open) "إعدادات متقدمة  ▴" else "إعدادات متقدمة  ▾"
        }
        val chips = LinearLayout(this)
        chips.orientation = LinearLayout.HORIZONTAL
        chips.setPadding(0, dp(10), 0, dp(4))
        modeAuto = Ui.btn(this, "تلقائي (يراقب الدم)", Ui.BLUE, 12f) { setMode(false) }
        modeTimer = Ui.btn(this, "مؤقت (كل فترة)", Ui.GRAY, 12f) { setMode(true) }
        chips.addView(modeAuto)
        val mp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        mp.rightMargin = dp(8)
        chips.addView(modeTimer, mp)
        advBox.addView(chips)
        for (n in listOf(Prefs.HPLOW, Prefs.HPBACK, Prefs.RECOV, Prefs.SWITCH, Prefs.VERIFY, Prefs.PERIOD, Prefs.HOLD)) advBox.addView(stepper(n))
        set.addView(advBox)
        root.addView(set)

        // ---- أزرار إضافية 4 و5 و6
        val ex = card()
        ex.addView(Ui.text(this, "أزرار إضافية", 16f, Ui.TEXT, true))
        ex.addView(Ui.text(this, "علّم ✓ على اللي عايزه. بعد ما تغيّر، اضغط ⚙ في اللوحة وحط الدواير الجديدة.", 12f, Ui.SUB).also { it.setPadding(0, dp(4), 0, dp(6)) })
        val extras = listOf(
            Triple("en4", "زر 4 (أصفر): الدم قل ← كليرك + 4 + ويزرد", Prefs.T4),
            Triple("en5", "زر 5 (بنفسجي) + شريط MP أزرق", Prefs.T5),
            Triple("en6", "زر 6 (برتقالي): الدم قل ← يضغط 6", Prefs.T6)
        )
        for ((k, label, num) in extras) {
            val b = Ui.btn(this, "", Ui.GRAY, 13f) {}
            fun paint() {
                val on = Prefs.on(this, k)
                b.text = (if (on) "✓  " else "☐  ") + label
                b.background = Ui.bg(this, if (on) Ui.GREEN else Ui.GRAY, 10)
            }
            paint()
            b.setOnClickListener {
                Prefs.setOn(this, k, !Prefs.on(this, k))
                Prefs.setSetupDone(this, false)
                paint()
                toast("اضغط ⚙ في اللوحة وحط الدواير")
            }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(8)
            ex.addView(b, lp)
            ex.addView(stepper(num))
        }
        ex.addView(stepper(Prefs.COOL))
        root.addView(ex)

        // ---- التشخيص
        val diag = card()
        diag.addView(Ui.text(this, "التشخيص", 16f, Ui.TEXT, true))
        diag.addView(
            Ui.text(this, "لو البوت وقف أو قفل، اضغط «نسخ التقرير» وابعته لي.", 11f, Ui.SUB)
        )
        diagText = Ui.text(this, "", 10f, Ui.SUB)
        diagText.typeface = android.graphics.Typeface.MONOSPACE
        diagText.layoutDirection = View.LAYOUT_DIRECTION_LTR
        diagText.setPadding(0, dp(8), 0, dp(8))
        diag.addView(diagText)
        val dr = LinearLayout(this)
        dr.orientation = LinearLayout.HORIZONTAL
        dr.addView(Ui.btn(this, "نسخ التقرير", Ui.BLUE, 12f) { copyReport() })
        val cp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        cp.rightMargin = dp(8)
        dr.addView(Ui.btn(this, "مسح السجل", Ui.GRAY, 12f) {
            Diag.clear()
            refresh()
        }, cp)
        dr.addView(Ui.btn(this, "مسح أزرار 🛜 المتعلّمة", Ui.GRAY, 12f) {
            Prefs.sp(this).edit().remove("rcTpls").remove("rcTpl").apply()
            toast("اتمسحت")
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        diag.addView(dr)
        root.addView(diag)

        val sv = ScrollView(this)
        sv.setBackgroundColor(Ui.BG)
        sv.addView(root)
        setContentView(sv)
    }

    private fun fmt(v: Float): String =
        if (Math.abs(v - Math.round(v)) < 0.001f) Math.round(v).toString() else String.format(Locale.US, "%.1f", v)

    private fun stepper(n: Prefs.Num): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, dp(10), 0, dp(2))
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(Ui.text(this, n.label, 13f, Ui.TEXT, true))
        if (n.hint.isNotEmpty()) col.addView(Ui.text(this, n.hint, 10f, Ui.SUB))
        row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val value = Ui.text(this, "", 14f, Ui.TEXT, true)
        value.gravity = Gravity.CENTER
        value.minWidth = dp(58)
        fun render() {
            value.text = fmt(Prefs.get(this, n)) + (if (n.unit.isNotEmpty()) " " + n.unit else "")
        }
        val minus = Ui.btn(this, "−", Ui.GRAY, 16f) {
            Prefs.set(this, n, Prefs.get(this, n) - n.step)
            render()
        }
        val plus = Ui.btn(this, "+", Ui.GRAY, 16f) {
            Prefs.set(this, n, Prefs.get(this, n) + n.step)
            render()
        }
        render()
        row.addView(plus)
        row.addView(value)
        row.addView(minus)
        return row
    }

    private fun setMode(timer: Boolean) {
        Prefs.setTimer(this, timer)
        refresh()
    }

    // ------------------------------------------------------------------ الحالة

    private fun serviceEnabled(): Boolean {
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val cn = ComponentName(this, SwapService::class.java)
        return s.split(':').any {
            it.equals(cn.flattenToString(), true) || it.equals(cn.flattenToShortString(), true)
        }
    }

    private fun batteryOk(): Boolean =
        (getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)

    private fun setState(t: TextView, st: Int) {
        when (st) {
            1 -> {
                t.text = "✔"
                t.setTextColor(Ui.GREEN)
            }
            2 -> {
                t.text = "!"
                t.setTextColor(Ui.AMBER)
            }
            else -> {
                t.text = "✖"
                t.setTextColor(Ui.RED)
            }
        }
    }

    private fun refresh() {
        val enabled = serviceEnabled()
        val alive = SwapService.instance != null
        setState(svcIcon, if (enabled && alive) 1 else if (enabled) 2 else 0)
        svcHint.text = when {
            enabled && alive -> "شغّالة ✓"
            enabled -> "مفعّلة بس مش شغّالة. اقفلها وافتحها تاني من إعدادات إمكانية الوصول"
            else -> "لازم تتفعّل مرة واحدة: Swap Bot ◂ تشغيل"
        }
        setState(batIcon, if (batteryOk()) 1 else 2)
        setState(guardIcon, if (KeepAliveService.running) 1 else 2)
        val timer = Prefs.isTimer(this)
        modeAuto.background = Ui.bg(this, if (timer) Ui.GRAY else Ui.BLUE, 10)
        modeTimer.background = Ui.bg(this, if (timer) Ui.BLUE else Ui.GRAY, 10)
        val ls = License.status(this)
        licStatus.text = (if (ls.first) "✓ " else "✗ ") + ls.second
        licStatus.setTextColor(if (ls.first) Ui.GREEN else Ui.RED)
        diagText.text = Diag.tail(25).ifEmpty { "(السجل فاضي)" }
    }

    // ------------------------------------------------------------------ أفعال

    private fun safeStart(i: Intent): Boolean {
        return try {
            startActivity(i)
            true
        } catch (t: Throwable) {
            Diag.err("startActivity", t)
            false
        }
    }

    private fun launch(setup: Boolean) {
        val s = SwapService.instance
        if (s == null) {
            toast("فعّل خدمة الوصول الأول (الخطوة 1)")
            safeStart(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        if (!KeepAliveService.running) KeepAliveService.start(this)
        s.showOverlay(setup || !Prefs.isSetupDone(this))
        val gi = packageManager.getLaunchIntentForPackage(GAME_PKG)
        if (gi != null) {
            safeStart(gi)
        } else {
            toast("مش لاقي اللعبة، افتحها بإيدك. الشريط ظاهر فوقها.")
            moveTaskToBack(true)
        }
    }

    /** إعادة الاتصال: يصلّح الحماية واللوحة، ولو خدمة الوصول وقعت يودّيك تقفلها وتفتحها. */
    private fun reconnect() {
        if (!KeepAliveService.running) KeepAliveService.start(this)
        val s = SwapService.instance
        if (s != null) {
            s.reconnect()
            toast("تمت إعادة الاتصال ✓")
            refresh()
        } else {
            toast("خدمة الوصول واقعة: اقفل Swap Bot وشغّله تاني")
            safeStart(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    private fun openBattery() {
        val tries = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        )
        for (i in tries) if (safeStart(i)) return
    }

    private fun openMiuiPowerKeeper() {
        val i = Intent()
        i.component = ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
        i.putExtra("package_name", packageName)
        i.putExtra("package_label", "Swap Bot")
        if (!safeStart(i)) {
            safeStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun openMiuiAutostart() {
        val i = Intent()
        i.component = ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
        if (!safeStart(i)) {
            safeStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun report(): String {
        val ver = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Throwable) {
            "?"
        }
        val sb = StringBuilder()
        sb.append("Swap Bot v").append(ver).append('\n')
        sb.append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            .append(" | Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
        sb.append("الخدمة: مفعّلة=").append(serviceEnabled()).append(" شغّالة=").append(SwapService.instance != null)
            .append(" | الحماية=").append(KeepAliveService.running)
            .append(" | بطارية بدون قيود=").append(batteryOk()).append('\n')
        sb.append("الإعداد تم=").append(Prefs.isSetupDone(this))
            .append(" | الوضع=").append(if (Prefs.isTimer(this)) "مؤقت" else "تلقائي")
            .append(" | حساسية=").append(fmt(Prefs.get(this, Prefs.TOL))).append('\n')
        sb.append("---\n").append(Diag.text())
        return sb.toString()
    }

    private fun copyReport() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Swap Bot report", report()))
        toast("اتنسخ التقرير. الصقه في المحادثة.")
    }
}
