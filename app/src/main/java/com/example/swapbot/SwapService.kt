package com.example.swapbot

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * خدمة الوصول — قلب البوت.
 *
 * الفكرة: لما الدم يقل عن النسبة المحددة، يبدّل للكليرك (الصيد التلقائي في اللعبة يعالج)،
 * يستنى الدم يرجع، وبعدين يرجّع للويزرد.
 *
 * الواجهة: شريط عايم صغير (ابدأ/وقف) + معالج إعداد من 3 خطوات:
 *   دايرة 1 = زر الكليرك، دايرة 2 = زر الويزرد، شريط أحمر = شريط الدم.
 */
class SwapService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: SwapService? = null
        private const val THUMB = 6 // حجم الصورة المصغّرة لكل أيقونة
    }

    /** لقطة من الإعدادات وقت التشغيل. */
    private class Cfg(c: Context) {
        val timer = Prefs.isTimer(c)
        val hpLow = Prefs.get(c, Prefs.HPLOW)
        val hpBack = Prefs.get(c, Prefs.HPBACK)
        val switchMs = (Prefs.get(c, Prefs.SWITCH) * 1000).toLong()
        val verifyMs = (Prefs.get(c, Prefs.VERIFY) * 1000).toLong()
        val periodMs = (Prefs.get(c, Prefs.PERIOD) * 1000).toLong()
        val holdMs = (Prefs.get(c, Prefs.HOLD) * 1000).toLong()
        val recMs = (Prefs.get(c, Prefs.RECOV) * 1000).toLong()
        val t4 = Prefs.get(c, Prefs.T4)
        val t5 = Prefs.get(c, Prefs.T5)
        val t6 = Prefs.get(c, Prefs.T6)
        val coolMs = (Prefs.get(c, Prefs.COOL) * 1000).toLong()
        val en4 = Prefs.on(c, "en4")
        val en5 = Prefs.on(c, "en5")
        val en6 = Prefs.on(c, "en6")
        val scanMs = 600L
    }

    private val main = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null

    // ---- الشريط العايم
    private var panel: LinearLayout? = null
    private var statusTv: TextView? = null
    private var toggleBtn: TextView? = null
    private var setupBtn: TextView? = null
    private var closeBtn: TextView? = null
    private var setupBox: LinearLayout? = null
    private var stepTitle: TextView? = null
    private var stepText: TextView? = null
    private var prevBtn: TextView? = null
    private var nextBtn: TextView? = null

    // ---- علامات الإعداد
    private var m1: Marker? = null
    private var m2: Marker? = null
    private var m3: Marker? = null
    private var m4: Marker? = null
    private var m5: Marker? = null
    private var m6: Marker? = null
    private var mpFrame: FrameView? = null
    private var mpLp: WindowManager.LayoutParams? = null
    private var mpShown = false
    private var frame: FrameView? = null
    private var frameLp: WindowManager.LayoutParams? = null
    private var frameShown = false
    private var setupStep = 0 // 0 = خارج الإعداد، 1..3 خطوات، 4 = نتيجة الاختبار

    // ---- المحرك
    @Volatile
    private var running = false

    @Volatile
    private var runGen = 0

    @Volatile
    private var endMsg: String? = null

    private val shotErrors = HashSet<Int>()

    @Volatile
    private var lastShotError = 0

    private fun dp(v: Int) = Ui.dp(this, v)
    private fun toast(t: String) {
        main.post { Toast.makeText(this, t, Toast.LENGTH_SHORT).show() }
    }

    private fun setStatus(t: String) {
        main.post { statusTv?.text = t }
    }

    // ================================================================ دورة الحياة

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Prefs.migrateLayout(this)
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        Diag.log("خدمة الوصول اشتغلت")
        if (Prefs.sp(this).getBoolean("rcOn", false)) main.postDelayed({ startWatch() }, 3000)
        Trade.schedule(this)
        // نظهر اللوحة فوراً عشان تلاقيها من أول لحظة
        main.postDelayed({
            try {
                if (instance === this) {
                    ensurePanel()
                    if (!Prefs.isSetupDone(this)) enterSetup(1)
                }
            } catch (t: Throwable) {
                Diag.err("autoShow", t)
            }
        }, 500)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {
        Diag.log("onInterrupt")
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        Diag.log("النظام بيطلب تقليل الذاكرة (مستوى $level)")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Diag.log("الخدمة اتفصلت (onUnbind)")
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        Diag.log("الخدمة اتقفلت (onDestroy)")
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        running = false
        try {
            hideOverlayNow()
        } catch (t: Throwable) {
            Diag.err("cleanup", t)
        }
        instance = null
    }

    // ================================================================ نوافذ العرض

    private fun newLp(w: Int, h: Int, px: Int, py: Int): WindowManager.LayoutParams {
        val lp = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        val dm = resources.displayMetrics
        val maxX = if (w > 0) dm.widthPixels - w else dm.widthPixels - dp(120)
        val maxY = if (h > 0) dm.heightPixels - h else dm.heightPixels - dp(120)
        lp.x = px.coerceIn(0, maxX.coerceAtLeast(0))
        lp.y = py.coerceIn(0, maxY.coerceAtLeast(0))
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        return lp
    }

    private fun winAdd(v: View, lp: WindowManager.LayoutParams): Boolean {
        return try {
            wm?.addView(v, lp)
            true
        } catch (t: Throwable) {
            Diag.err("addView", t)
            false
        }
    }

    private fun winRemove(v: View) {
        try {
            wm?.removeView(v)
        } catch (_: Throwable) {
        }
    }

    private fun winUpdate(v: View, lp: WindowManager.LayoutParams) {
        try {
            wm?.updateViewLayout(v, lp)
        } catch (_: Throwable) {
        }
    }

    private fun makeDraggable(handle: View, target: View, lp: WindowManager.LayoutParams, onDone: () -> Unit = {}) {
        var sx = 0
        var sy = 0
        var dx = 0f
        var dy = 0f
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = lp.x
                    sy = lp.y
                    dx = e.rawX
                    dy = e.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = sx + (e.rawX - dx).toInt()
                    lp.y = sy + (e.rawY - dy).toInt()
                    winUpdate(target, lp)
                }
                MotionEvent.ACTION_UP -> onDone()
            }
            true
        }
    }

    /** دايرة قابلة للسحب (1 = الكليرك، 2 = الويزرد). مركزها هو نقطة الضغط. */
    private inner class Marker(label: String, color: Int, val key: String) {
        val size = dp(30)
        val view = TextView(this@SwapService)
        val lp: WindowManager.LayoutParams
        var shown = false

        init {
            view.text = label
            view.gravity = Gravity.CENTER
            view.setTextColor(Color.WHITE)
            view.textSize = 12f
            view.setTypeface(view.typeface, Typeface.BOLD)
            view.background = Ui.oval(this@SwapService, color)
            val saved = Prefs.getPt(this@SwapService, key)
            val dm = resources.displayMetrics
            val cx = saved?.x ?: (dm.widthPixels * (when (key) { "cle" -> 0.35f; "wiz" -> 0.65f; "b4" -> 0.35f; "b6" -> 0.65f; else -> 0.50f })).toInt()
            val cy = saved?.y ?: (dm.heightPixels * (when (key) { "rec" -> 0.37f; "b4", "b5", "b6" -> 0.52f; else -> 0.42f })).toInt()
            lp = newLp(size, size, cx - size / 2, cy - size / 2)
            makeDraggable(view, view, lp)
        }

        fun show() {
            if (!shown) shown = winAdd(view, lp)
        }

        fun hide() {
            if (shown) {
                winRemove(view)
                shown = false
            }
        }

        fun center(): Prefs.Pt {
            if (shown && view.isAttachedToWindow && view.width > 0) {
                val l = IntArray(2)
                view.getLocationOnScreen(l)
                return Prefs.Pt(l[0] + view.width / 2, l[1] + view.height / 2)
            }
            return Prefs.Pt(lp.x + size / 2, lp.y + size / 2)
        }
    }

    /** الشريط الأحمر: بيتحط فوق شريط الدم بالظبط. */
    private inner class FrameView(ctx: Context, col: Int = 0xFFE5484D.toInt()) : View(ctx) {
        private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = col
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
        }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawRect(1f, 1f, w - 1f, h - 1f, border)
            canvas.drawCircle(w - dp(8), h / 2f, minOf(dp(6).toFloat(), h / 2f - 1f), dot)
        }
    }

    /** سحب الإطار من أي مكان، وتكبيره/تصغيره من النقطة البيضاء في الركن السفلي. */
    private fun attachFrameTouch(v: View, lp: WindowManager.LayoutParams) {
        var mode = 0
        var sx = 0
        var sy = 0
        var sw = 0
        var sh = 0
        var dx = 0f
        var dy = 0f
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    val hz = minOf(dp(36), v.width / 3)
                    mode = if (e.x > v.width - hz) 2 else 1
                    sx = lp.x
                    sy = lp.y
                    sw = lp.width
                    sh = lp.height
                    dx = e.rawX
                    dy = e.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    val mx = (e.rawX - dx).toInt()
                    val my = (e.rawY - dy).toInt()
                    if (mode == 1) {
                        lp.x = sx + mx
                        lp.y = sy + my
                    } else {
                        lp.width = maxOf(dp(40), sw + mx)
                        lp.height = maxOf(dp(8), sh + my)
                    }
                    winUpdate(v, lp)
                    v.invalidate()
                }
            }
            true
        }
    }

    private fun ensureMarkers() {
        if (m1 == null) m1 = Marker("1", 0xDDE5484D.toInt(), "cle")
        if (m2 == null) m2 = Marker("2", 0xDD3B82F6.toInt(), "wiz")
        if (m3 == null) m3 = Marker("3", 0xDD22C55E.toInt(), "rec")
        if (m4 == null && Prefs.on(this, "en4")) m4 = Marker("4", 0xEEEAB308.toInt(), "b4")
        if (m5 == null && Prefs.on(this, "en5")) m5 = Marker("5", 0xEEA855F7.toInt(), "b5")
        if (m6 == null && Prefs.on(this, "en6")) m6 = Marker("6", 0xEEF97316.toInt(), "b6")
        if (mpFrame == null && Prefs.on(this, "en5")) {
            val saved = Prefs.getMpBox(this)
            val dm = resources.displayMetrics
            val fw = saved?.w ?: (dm.widthPixels * 0.5f).toInt()
            val fh = saved?.h ?: dp(14)
            val lp = newLp(fw, fh, saved?.x ?: ((dm.widthPixels - fw) / 2), saved?.y ?: (dm.heightPixels * 0.30f).toInt() + dp(40))
            val fv = FrameView(this, 0xFF3B82F6.toInt())
            attachFrameTouch(fv, lp)
            mpFrame = fv
            mpLp = lp
        }
        if (frame == null) {
            val saved = Prefs.getBox(this)
            val dm = resources.displayMetrics
            val fw = saved?.w ?: (dm.widthPixels * 0.5f).toInt()
            val fh = saved?.h ?: dp(24)
            val lp = newLp(fw, fh, saved?.x ?: ((dm.widthPixels - fw) / 2), saved?.y ?: (dm.heightPixels * 0.30f).toInt())
            val fv = FrameView(this)
            attachFrameTouch(fv, lp)
            frame = fv
            frameLp = lp
        }
    }

    private fun showMarkers() {
        m1?.show()
        m2?.show()
        m3?.show()
        m4?.show(); m5?.show(); m6?.show()
        val mf = mpFrame
        val ml = mpLp
        if (mf != null && ml != null && !mpShown) mpShown = winAdd(mf, ml)
        val f = frame
        val lp = frameLp
        if (f != null && lp != null && !frameShown) frameShown = winAdd(f, lp)
    }

    private fun hideMarkers() {
        m1?.hide()
        m2?.hide()
        m3?.hide()
        m4?.hide(); m5?.hide(); m6?.hide()
        mpFrame?.let { if (mpShown) { winRemove(it); mpShown = false } }
        val f = frame
        if (f != null && frameShown) {
            winRemove(f)
            frameShown = false
        }
    }

    private fun frameBox(): Prefs.Box? {
        val f = frame ?: return null
        val lp = frameLp ?: return null
        if (frameShown && f.isAttachedToWindow && f.width > 0) {
            val l = IntArray(2)
            f.getLocationOnScreen(l)
            return Prefs.Box(l[0], l[1], f.width, f.height)
        }
        return Prefs.Box(lp.x, lp.y, lp.width, lp.height)
    }

    private fun savePositions() {
        m1?.let { Prefs.setPt(this, "cle", it.center()) }
        m2?.let { Prefs.setPt(this, "wiz", it.center()) }
        m3?.let { Prefs.setPt(this, "rec", it.center()) }
        m4?.let { Prefs.setPt(this, "b4", it.center()) }
        m5?.let { Prefs.setPt(this, "b5", it.center()) }
        m6?.let { Prefs.setPt(this, "b6", it.center()) }
        frameBox()?.let { Prefs.setBox(this, it) }
        mpFrame?.let { f ->
            val lp = mpLp
            if (mpShown && f.isAttachedToWindow && f.width > 0) {
                val l = IntArray(2); f.getLocationOnScreen(l)
                Prefs.setMpBox(this, Prefs.Box(l[0], l[1], f.width, f.height))
            } else if (lp != null) Prefs.setMpBox(this, Prefs.Box(lp.x, lp.y, lp.width, lp.height))
        }
    }

    // ================================================================ الشريط العايم

    fun showOverlay(openSetup: Boolean) {
        main.post {
            try {
                ensurePanel()
                if (openSetup) enterSetup(1)
            } catch (t: Throwable) {
                Diag.err("showOverlay", t)
            }
        }
    }

    /** يفتح اللعبة أو يرجّعها للواجهة (لو اتفصلت أو خرجت منها). */
    fun openGame() {
        main.post {
            try {
                val gi = packageManager.getLaunchIntentForPackage(MainActivity.GAME_PKG)
                if (gi != null) {
                    gi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(gi)
                    Diag.log("🎮 فتح اللعبة")
                } else {
                    toast("اللعبة مش متثبتة")
                }
            } catch (t: Throwable) {
                Diag.err("openGame", t)
                toast("ما قدرتش أفتح اللعبة")
            }
        }
    }

    /** إعادة الاتصال: يوقف التشغيل ويعيد بناء اللوحة والنوافذ من الصفر من غير ما يمس الإعدادات. */
    fun reconnect() {
        main.post {
            try {
                Diag.log("🔄 إعادة اتصال")
                running = false
                runGen++
                hideOverlayNow()
                wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
                if (!KeepAliveService.running) KeepAliveService.start(this)
                ensurePanel()
                if (!Prefs.isSetupDone(this)) enterSetup(1)
                toast("تمت إعادة الاتصال ✓")
                openGame()
            } catch (t: Throwable) {
                Diag.err("reconnect", t)
                toast("فشلت إعادة الاتصال. اقفل الخدمة وافتحها من إعدادات الوصول")
            }
        }
    }

    fun hideOverlay() {
        main.post {
            running = false
            hideOverlayNow()
        }
    }

    /** لما الوضع يتغيّر من التطبيق (سويتش ↔ تاجر). */
    fun refreshMode() {
        main.post {
            if (running) return@post
            val t = Trade.isOn(this)
            setupBtn?.text = if (t) "⏺" else "⚙"
            setupBtn?.background = Ui.bg(this, if (t) Ui.RED else Ui.BLUE, 10)
            setStatus(if (t) "وضع التاجر: ⏺ تسجيل • ▶ تشغيل" else if (Prefs.isSetupDone(this)) "جاهز — اضغط ابدأ" else "محتاج إعداد (اضغط ⚙)")
        }
    }

    private fun hideOverlayNow() {
        if (recording) stopRecording()
        hideMarkers()
        panel?.let { winRemove(it) }
        panel = null
        statusTv = null
        toggleBtn = null
        setupBtn = null
        closeBtn = null
        setupBox = null
        stepTitle = null
        stepText = null
        prevBtn = null
        nextBtn = null
        setupStep = 0
        m1 = null
        m2 = null
        m3 = null
        m4 = null; m5 = null; m6 = null
        mpFrame = null; mpLp = null; mpShown = false
        frame = null
        frameLp = null
        frameShown = false
    }

    private fun ensurePanel() {
        if (panel != null) return
        if (wm == null) wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.background = Ui.bg(this, Ui.BAR, 14)
        root.setPadding(dp(10), dp(8), dp(10), dp(8))

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL

        val handle = Ui.text(this, "⠿", 22f, Ui.SUB)
        handle.setPadding(dp(4), 0, dp(10), 0)

        val st = Ui.text(this, "جاهز", 13f, Ui.TEXT, true)
        st.minWidth = dp(110)
        st.maxWidth = dp(230)
        st.setPadding(0, 0, dp(8), 0)

        val tg = Ui.btn(this, "▶ ابدأ", Ui.GREEN, 13f) { toggleBot() }
        val sb = Ui.btn(this, if (Trade.isOn(this)) "⏺" else "⚙", if (Trade.isOn(this)) Ui.RED else Ui.BLUE, 13f) { onSetupButton() }
        val gb = Ui.btn(this, "🎮", Ui.AMBER, 13f) { openGame() }
        val rcb = Ui.btn(this, "🛜", if (Prefs.sp(this).getBoolean("rcOn", false)) Ui.GREEN else Ui.GRAY, 13f) { toggleWatch() }
        rcb.setOnLongClickListener { startTeach(); true }
        watchBtn = rcb
        val cb = Ui.btn(this, "✕", Ui.GRAY, 13f) { hideOverlay() }

        var minimized = false
        val mn = Ui.btn(this, "—", Ui.GRAY, 13f) {}
        mn.setOnClickListener {
            minimized = !minimized
            val vis = if (minimized) View.GONE else View.VISIBLE
            st.visibility = vis
            sb.visibility = vis
            gb.visibility = vis
            rcb.visibility = vis
            cb.visibility = vis
            if (minimized) setupBox?.visibility = View.GONE
            else if (setupStep != 0) setupBox?.visibility = View.VISIBLE
            mn.text = if (minimized) "▣" else "—"
        }

        row.addView(handle)
        row.addView(st)
        for (b in listOf(tg, sb, rcb, gb, mn, cb)) {
            val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            p.leftMargin = dp(6)
            row.addView(b, p)
        }
        root.addView(row)

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.visibility = View.GONE
        box.setPadding(0, dp(8), 0, 0)

        val tt = Ui.text(this, "", 14f, Ui.AMBER, true)
        val tx = Ui.text(this, "", 13f, Ui.TEXT)
        tx.maxWidth = dp(300)
        tx.setPadding(0, dp(4), 0, dp(8))
        val nav = LinearLayout(this)
        nav.orientation = LinearLayout.HORIZONTAL
        val pv = Ui.btn(this, "◂ رجوع", Ui.GRAY, 13f) { onPrev() }
        val nx = Ui.btn(this, "التالي ▸", Ui.BLUE, 13f) { onNext() }
        nav.addView(pv)
        val np = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        np.leftMargin = dp(8)
        nav.addView(nx, np)
        box.addView(tt)
        box.addView(tx)
        box.addView(nav)
        root.addView(box)

        val pos = Prefs.getBarPos(this)
        val lp = newLp(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            pos?.x ?: dp(40),
            pos?.y ?: (resources.displayMetrics.heightPixels * 0.50f).toInt()
        )
        makeDraggable(handle, root, lp) { Prefs.setBarPos(this, Prefs.Pt(lp.x, lp.y)) }

        if (winAdd(root, lp)) {
            if (pos == null) {
                // أول مرة: نوسّط اللوحة أفقياً بعد ما نعرف عرضها الحقيقي
                root.post {
                    try {
                        val dm = resources.displayMetrics
                        lp.x = ((dm.widthPixels - root.width) / 2).coerceAtLeast(0)
                        wm?.updateViewLayout(root, lp)
                    } catch (_: Throwable) {}
                }
            }
            panel = root
            statusTv = st
            toggleBtn = tg
            setupBtn = sb
            closeBtn = cb
            setupBox = box
            stepTitle = tt
            stepText = tx
            prevBtn = pv
            nextBtn = nx
            applyRunUi(running)
            st.text = if (Prefs.isSetupDone(this)) "جاهز — اضغط ابدأ" else "محتاج إعداد (اضغط ⚙)"
        }
    }

    private fun applyRunUi(isRunning: Boolean) {
        toggleBtn?.text = if (isRunning) "■ وقف" else "▶ ابدأ"
        toggleBtn?.background = Ui.bg(this, if (isRunning) Ui.RED else Ui.GREEN, 10)
        setupBtn?.visibility = if (isRunning) View.GONE else View.VISIBLE
        closeBtn?.visibility = if (isRunning) View.GONE else View.VISIBLE
    }

    // ================================================================ معالج الإعداد

    private fun onSetupButton() {
        if (running) return
        if (Trade.isOn(this)) {
            if (recording) stopRecording() else startRecording()
            return
        }
        if (setupStep == 0) enterSetup(1) else exitSetup()
    }

    private fun enterSetup(step: Int) {
        if (running) return
        ensurePanel()
        ensureMarkers()
        setupStep = step
        if (step < 4) showMarkers()
        updateSetupUi(0)
    }

    private fun exitSetup() {
        savePositions()
        hideMarkers()
        setupStep = 0
        setupBox?.visibility = View.GONE
        setStatus(if (Prefs.isSetupDone(this)) "جاهز — اضغط ابدأ" else "محتاج إعداد (اضغط ⚙)")
    }

    private fun onNext() {
        when (setupStep) {
            1 -> enterSetup(2)
            2 -> enterSetup(3)
            3 -> testLearn()
            4 -> {
                Prefs.setSetupDone(this, true)
                exitSetup()
                toast("تم الإعداد ✓ اضغط ▶ ابدأ")
            }
        }
    }

    private fun onPrev() {
        when (setupStep) {
            2 -> enterSetup(1)
            3 -> enterSetup(2)
            4 -> enterSetup(3)
        }
    }

    private fun updateSetupUi(count: Int) {
        val box = setupBox ?: return
        box.visibility = View.VISIBLE
        val title = stepTitle
        val text = stepText
        val pv = prevBtn
        val nx = nextBtn
        when (setupStep) {
            1 -> {
                title?.text = "الخطوة 1 من 3 — زر الكليرك"
                text?.text = "اسحب الدايرة الحمراء (1) وحطها بالظبط فوق زر تبديل السلاح للكليرك."
                pv?.visibility = View.GONE
                nx?.text = "التالي ▸"
            }
            2 -> {
                title?.text = "الخطوة 2 من 3 — زر الويزرد"
                text?.text = "اسحب الدايرة الزرقاء (2) وحطها بالظبط فوق زر تبديل السلاح للويزرد."
                pv?.visibility = View.VISIBLE
                nx?.text = "التالي ▸"
            }
            3 -> {
                title?.text = "الخطوة 3 من 3 — Recovery وشريط الدم"
                text?.text = "حط الدايرة الخضرا (3) فوق زر مهارة Recovery، " +
                    "وحط الشريط الأحمر فوق شريط الدم كله من أوله لآخره. " +
                    (if (Prefs.on(this, "en4")) "الدايرة الصفرا (4) فوق زر 4. " else "") +
                    (if (Prefs.on(this, "en5")) "الدايرة البنفسجي (5) فوق زر 5، والشريط الأزرق فوق شريط المانا (MP) كله. " else "") +
                    (if (Prefs.on(this, "en6")) "الدايرة البرتقالي (6) فوق زر 6. " else "") +
                    "اسحبه لتحريكه، ومن النقطة البيضاء في طرفه اسحب لتكبيره أو تصغيره. الدم لازم يكون كامل وقت الاختبار."
                pv?.visibility = View.VISIBLE
                nx?.text = "اختبار ✓"
            }
            4 -> {
                title?.text = "النتيجة"
                text?.text = "قريت الدم: $count% ✓\n" +
                    "والدم كامل المفروض يقرا قريب من 100%. لو أقل، ظبط الشريط عشان يغطي شريط الدم كله ورجّع الاختبار.\n" +
                    "تتحكم إمتى يقلب كليرك من التطبيق ← إعدادات متقدمة."
                pv?.visibility = View.VISIBLE
                nx?.text = "تم ✓"
            }
        }
        m1?.view?.alpha = if (setupStep == 1) 1f else 0.45f
        m2?.view?.alpha = if (setupStep == 2) 1f else 0.45f
        m3?.view?.alpha = if (setupStep == 3) 1f else 0.45f
        for (mk in listOf(m4, m5, m6)) mk?.view?.alpha = if (setupStep == 3) 1f else 0.45f
        mpFrame?.alpha = if (setupStep == 3) 1f else 0.45f
        frame?.alpha = if (setupStep == 3) 1f else 0.45f
    }

    private fun testLearn() {
        savePositions()
        val box = Prefs.getBox(this)
        if (box == null || box.w < dp(30) || box.h < dp(6)) {
            stepText?.text = "الشريط صغير أوي. كبّره من النقطة البيضاء."
            return
        }
        val pts = listOfNotNull(Prefs.getPt(this, "cle"), Prefs.getPt(this, "wiz"), Prefs.getPt(this, "rec"),
            Prefs.getPt(this, "b4"), Prefs.getPt(this, "b5"), Prefs.getPt(this, "b6"))
        if (panelHits(box, pts)) {
            toast("اللوحة فوق شريط الدم أو الدواير، اسحبها لمكان بعيد")
            return
        }
        hideMarkers()
        setStatus("بختبر…")
        Thread {
            try {
                Thread.sleep(450)
                val hr = readHp(box)
                val px = hr?.let { 0 }
                if (hr != null) lastHpText = hr.second
                main.post {
                    if (px == null) {
                        showMarkers()
                        stepText?.text = if (lastShotError == 6)
                            "اللعبة بتمنع لقطات الشاشة. جرّب وضع المؤقت من إعدادات التطبيق."
                        else
                            "ما قدرتش أقرا الشاشة. تأكد إن الإطار جوه الشاشة وحاول تاني."
                        setStatus("فشل الاختبار")
                    } else {
                        val n = hr!!.first
                        Diag.log("اختبار الإعداد: دم ${hr.second} = $n% (${box.w}×${box.h})")
                        setupStep = 4
                        updateSetupUi(n)
                        setStatus("تمام ✓")
                    }
                }
            } catch (t: Throwable) {
                Diag.err("testLearn", t)
                main.post { showMarkers() }
            }
        }.start()
    }

    // ================================================================ تشغيل / إيقاف

    fun toggleBot() {
        main.post {
            if (running) {
                running = false
            } else {
                startBot()
            }
        }
    }

    private fun panelRect(): Rect? {
        val p = panel ?: return null
        if (!p.isAttachedToWindow || p.width <= 0) return null
        val l = IntArray(2)
        p.getLocationOnScreen(l)
        return Rect(l[0], l[1], l[0] + p.width, l[1] + p.height)
    }

    /** الشريط العايم لو كان فوق الإطار أو فوق نقط الضغط، البوت هيقرا الشريط نفسه أو يضغط عليه. */
    private fun panelHits(box: Prefs.Box?, pts: List<Prefs.Pt>): Boolean {
        val r = panelRect() ?: return false
        val g = dp(6)
        if (box != null && Rect.intersects(r, Rect(box.x - g, box.y - g, box.x + box.w + g, box.y + box.h + g))) return true
        val k = dp(26)
        for (p in pts) {
            if (Rect.intersects(r, Rect(p.x - k, p.y - k, p.x + k, p.y + k))) return true
        }
        return false
    }

    private fun startBot() {
        if (running) return
        if (recording) { stopRecording(); return }
        if (Trade.isOn(this)) { startTrade(); return }
        if (setupStep != 0) {
            toast("كمّل خطوات الإعداد الأول")
            return
        }
        if (!License.valid(this)) {
            val st = License.status(this).second
            setStatus(st)
            toast("$st — فعّل الكود من التطبيق")
            return
        }
        val cle = Prefs.getPt(this, "cle")
        val wiz = Prefs.getPt(this, "wiz")
        val box = Prefs.getBox(this)
        if (!Prefs.isSetupDone(this) || cle == null || wiz == null || box == null) {
            enterSetup(1)
            toast("لازم تعمل الإعداد مرة واحدة الأول")
            return
        }
        ensurePanel()
        if (panelHits(if (Prefs.isTimer(this)) null else box, listOfNotNull(cle, wiz, Prefs.getPt(this, "rec")))) {
            setStatus("حرّك اللوحة بعيد عن شريط الدم")
            toast("الشريط العايم فوق الأيقونات أو أزرار السلاح، اسحبه بعيد")
            return
        }
        endMsg = null
        running = true
        runGen++
        val gen = runGen
        applyRunUi(true)
        playYalla()
        Diag.log("▶ ابدأ (${if (Prefs.isTimer(this)) "مؤقت" else "تلقائي"})")
        if (!KeepAliveService.running) KeepAliveService.start(this)
        val t = Thread { runLoop(gen, cle, wiz, box) }
        t.isDaemon = true
        t.name = "swap-loop"
        t.start()
    }

    private fun alive(gen: Int) = running && gen == runGen

    private fun stopWith(msg: String) {
        endMsg = msg
        running = false
    }

    private fun sleepRun(gen: Int, ms: Long) {
        var left = ms
        while (alive(gen) && left > 0) {
            val s = minOf(50L, left)
            Thread.sleep(s)
            left -= s
        }
    }

    private fun finishRun(gen: Int) {
        if (gen != runGen) return
        running = false
        applyRunUi(false)
        val m = endMsg
        setStatus(m ?: "متوقف")
        if (m != null) toast(m)
        Diag.log("■ وقف: ${m ?: "بإيدك"}")
    }

    private fun runLoop(gen: Int, cle: Prefs.Pt, wiz: Prefs.Pt, box: Prefs.Box) {
        try {
            val cfg = Cfg(this)
            if (cfg.timer) timerLoop(gen, cfg, cle, wiz) else autoLoop(gen, cfg, cle, wiz, box)
        } catch (t: Throwable) {
            Diag.err("runLoop", t)
            endMsg = "حصل خطأ: ${t.javaClass.simpleName}. افتح التطبيق وانسخ التقرير"
        } finally {
            main.post { finishRun(gen) }
        }
    }

    private fun timerLoop(gen: Int, cfg: Cfg, cle: Prefs.Pt, wiz: Prefs.Pt) {
        var next = System.currentTimeMillis()
        var n = 0
        while (alive(gen)) {
            val left = next - System.currentTimeMillis()
            if (left <= 0) {
                setStatus("بدّلت للكليرك…")
                tap(cle)
                sleepRun(gen, cfg.holdMs)
                setStatus("رجّعت للويزرد…")
                tap(wiz)
                sleepRun(gen, cfg.switchMs)
                n++
                next = System.currentTimeMillis() + cfg.periodMs
            } else {
                setStatus("الدورة الجاية بعد ${left / 1000 + 1} ث (تمت $n)")
            }
            sleepRun(gen, 250)
        }
    }

    private fun autoLoop(gen: Int, cfg: Cfg, cle: Prefs.Pt, wiz: Prefs.Pt, box: Prefs.Box) {
        setStatus("بيراقب الدم…")
        sleepRun(gen, 500)
        var low = 0
        var nextShield = System.currentTimeMillis() // أول دورة فوراً: الكليرك يضرب كل البفات
        val rec = Prefs.getPt(this, "rec")
        var nextRec = System.currentTimeMillis() // أول دورة فيها Recovery
        val p4 = if (cfg.en4) Prefs.getPt(this, "b4") else null
        val p5 = if (cfg.en5) Prefs.getPt(this, "b5") else null
        val p6 = if (cfg.en6) Prefs.getPt(this, "b6") else null
        val mpBox = if (cfg.en5) Prefs.getMpBox(this) else null
        var cd4 = 0L; var cd5 = 0L; var cd6 = 0L
        if ((cfg.en4 && p4 == null) || (cfg.en5 && (p5 == null || mpBox == null)) || (cfg.en6 && p6 == null))
            main.post { toast("فيه زر إضافي متعلّم ✓ بس مكانه مش متحدد: اضغط ⚙") }
        if (rec == null) {
            Diag.log("دايرة 3 (Recovery) مش متحددة — اعمل إعادة الإعداد")
            main.post { toast("دايرة 3 (Recovery) مش متحددة: اضغط ⚙ وحطها فوق زر Recovery") }
        }
        var cycles = 0
        var readFails = 0
        while (alive(gen)) {
            if (!License.valid(this)) {
                stopWith("انتهت صلاحية الكود")
                return
            }
            val hr = readHp(box)
            if (hr == null) {
                readFails++
                if (readFails >= 8) {
                    stopWith(
                        if (lastShotError == 6) "اللعبة بتمنع لقطات الشاشة. غيّر الوضع للمؤقت من الإعدادات"
                        else "الشاشة مش بتتقرا (كود $lastShotError)"
                    )
                    return
                }
                sleepRun(gen, 700)
                continue
            }
            readFails = 0
            val hp = hr.first
            val now = System.currentTimeMillis()
            val leftS = (nextShield - now) / 1000
            setStatus("الدم $hp% — الشيلد بعد ${maxOf(0L, leftS)} ث (تمت $cycles)")
            // ---- زر 6: الدم قل → يضغط 6
            if (p6 != null && hp < cfg.t6 && now >= cd6) {
                tap(p6); cd6 = now + cfg.coolMs
                Diag.log("زر 6 ✓ (الدم $hp%)")
            }
            // ---- زر 5: المانا قلت → يضغط 5
            if (p5 != null && mpBox != null && now >= cd5) {
                val mpx = grabRegion(mpBox)
                if (mpx != null) {
                    val mp = mpPercent(mpx, mpBox.w, mpBox.h)
                    if (mp < cfg.t5) {
                        tap(p5); cd5 = System.currentTimeMillis() + cfg.coolMs
                        Diag.log("زر 5 ✓ (MP $mp%)")
                    }
                }
            }
            // ---- زر 4: الدم قل → كليرك (1) + 4 + ويزرد (2)
            if (p4 != null && hp < cfg.t4 && now >= cd4) {
                Diag.log("زر 4: الدم $hp% → كليرك + 4 + ويزرد")
                setStatus("الدم $hp% — زر 4…")
                tap(cle); sleepRun(gen, cfg.switchMs)
                tap(p4); sleepRun(gen, 1500L)
                tap(wiz); sleepRun(gen, cfg.switchMs)
                cd4 = System.currentTimeMillis() + cfg.coolMs
            }
            low = if (hp < cfg.hpLow) low + 1 else 0
            val shieldDue = now >= nextShield
            val recDue = rec != null && now >= nextRec
            if (low >= 2 || shieldDue || recDue) {
                val byHp = low >= 2 && !shieldDue && !recDue
                low = 0
                nextShield = System.currentTimeMillis() + cfg.periodMs
                if (recDue) nextRec = System.currentTimeMillis() + cfg.recMs
                val ok = healCycle(gen, cfg, cle, wiz, box, byHp, if (recDue) rec else null)
                cycles++
                if (!ok) Diag.log("الدم ما رجعش في المهلة — البوت مكمّل")
                sleepRun(gen, 1000)
            }
            sleepRun(gen, cfg.scanMs)
        }
    }

    private fun healCycle(gen: Int, cfg: Cfg, cle: Prefs.Pt, wiz: Prefs.Pt, box: Prefs.Box, byHp: Boolean, rec: Prefs.Pt? = null): Boolean {
        Diag.log(if (byHp) "الدم قل → كليرك" else "وقت الشيلد/البفات → كليرك")
        setStatus(if (byHp) "الدم قل — كليرك…" else "وقت البفات — كليرك…")
        tap(cle)
        sleepRun(gen, cfg.switchMs)
        // الكليرك يضرب كل السكيلات والبفات
        var left = cfg.holdMs
        while (alive(gen) && left > 0) {
            setStatus("الكليرك بيضرب… ${left / 1000 + 1} ث")
            val sl = minOf(1000L, left)
            sleepRun(gen, sl)
            left -= sl
        }
        // لو السبب الدم، نستنى الدم يرجع (بحد أقصى مهلة التحقق)
        var ok = true
        if (byHp) ok = waitHp(gen, cfg, box)
        // Recovery (زر 3) قبل ما نرجع للويزرد
        if (rec != null && alive(gen)) {
            setStatus("Recovery…")
            val r = tap(rec)
            Diag.log(if (r) "Recovery ✓ (زر 3)" else "Recovery: الضغطة ما اتبعتتش")
            sleepRun(gen, 1500L)
        }
        setStatus("رجّعت للويزرد…")
        tap(wiz)
        sleepRun(gen, cfg.switchMs)
        Diag.log(if (ok) "رجعت للويزرد" else "الدم ما رجعش في المهلة → ويزرد")
        return ok
    }

    private fun waitHp(gen: Int, cfg: Cfg, box: Prefs.Box): Boolean {
        val t0 = System.currentTimeMillis()
        var good = 0
        sleepRun(gen, 1200)
        while (alive(gen) && System.currentTimeMillis() - t0 < cfg.verifyMs) {
            val hr = readHp(box)
            if (hr != null) {
                val hp = hr.first
                setStatus("بيعالج… الدم ${hr.second}")
                if (hp >= cfg.hpBack) {
                    good++
                    if (good >= 2) return true
                } else {
                    good = 0
                }
            }
            sleepRun(gen, cfg.scanMs)
        }
        return false
    }

    private var lastHpText = ""
    private var hpOcr: com.google.mlkit.vision.text.TextRecognizer? = null
    private var ocrMiss = 0

    /**
     * قراءة الدم: الأول نقرا الرقم (زي 6599/6599) من جوه الشريط الأحمر،
     * ولو ما اتقراش نرجع لطريقة لون الشريط. بيرجّع (النسبة، النص المعروض).
     */
    private fun readHp(box: Prefs.Box): Pair<Int, String>? {
        val full = grabFull() ?: return null
        try {
            if (box.x < 0 || box.y < 0 || box.w <= 0 || box.h <= 0 || box.x + box.w > full.width || box.y + box.h > full.height) {
                if (shotErrors.add(-1)) Diag.log("الشريط خارج حدود الشاشة")
                return null
            }
            val crop = Bitmap.createBitmap(full, box.x, box.y, box.w, box.h)
            try {
                val px = IntArray(box.w * box.h)
                crop.getPixels(px, 0, box.w, 0, 0, box.w, box.h)
                val p = hpPercent(px, box.w, box.h)
                return Pair(p, "$p%")
            } finally {
                crop.recycle()
            }
        } finally {
            full.recycle()
        }
    }

    /** OCR لقطعة صغيرة: نكبّرها ونحط حواليها هامش عشان القراية تبقى أدق. */
    private fun ocrNumbers(src: Bitmap): String? {
        val k = maxOf(1f, 72f / src.height)
        val w = (src.width * k).toInt().coerceAtMost(2000)
        val h = (src.height * k).toInt()
        val big = Bitmap.createScaledBitmap(src, w, h, true)
        val pad = 24
        val canvasBmp = Bitmap.createBitmap(w + pad * 2, h + pad * 2, Bitmap.Config.ARGB_8888)
        val cv = android.graphics.Canvas(canvasBmp)
        cv.drawColor(Color.BLACK)
        cv.drawBitmap(big, pad.toFloat(), pad.toFloat(), null)
        big.recycle()
        try {
            val rec = hpOcr ?: com.google.mlkit.vision.text.TextRecognition.getClient(
                com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS
            ).also { hpOcr = it }
            val latch = CountDownLatch(1)
            val res = AtomicReference<String?>(null)
            rec.process(com.google.mlkit.vision.common.InputImage.fromBitmap(canvasBmp, 0))
                .addOnSuccessListener { res.set(it.text) }
                .addOnCompleteListener { latch.countDown() }
            latch.await(3, TimeUnit.SECONDS)
            return res.get()
                ?.replace('O', '0')?.replace('o', '0')?.replace('l', '1')?.replace('I', '1')
                ?.replace('\\', '/')?.replace('|', '/')
        } catch (t: Throwable) {
            Diag.err("hp ocr", t)
            return null
        } finally {
            canvasBmp.recycle()
        }
    }

    /** نسبة الدم 0..100: كام عمود في الشريط لونه أحمر (دم موجود). */
    /** نسبة المانا 0..100: كام عمود في الشريط لونه أزرق. */
    private fun mpPercent(px: IntArray, w: Int, h: Int): Int {
        if (w <= 0 || h <= 0) return 0
        var filled = 0
        for (x in 0 until w) {
            var blue = 0
            for (y in 0 until h) {
                val p = px[y * w + x]
                val r = Color.red(p); val g = Color.green(p); val b = Color.blue(p)
                if (b > 110 && b > r * 1.5f && b > g * 1.1f) blue++
            }
            if (blue * 2 >= h) filled++
        }
        return filled * 100 / w
    }

    private fun hpPercent(px: IntArray, w: Int, h: Int): Int {
        if (w <= 0 || h <= 0) return 0
        var filled = 0
        for (x in 0 until w) {
            var red = 0
            for (y in 0 until h) {
                val p = px[y * w + x]
                val r = Color.red(p)
                val g = Color.green(p)
                val b = Color.blue(p)
                if (r > 110 && r > g * 1.5f && r > b * 1.5f) red++
            }
            if (red * 2 >= h) filled++
        }
        return filled * 100 / w
    }

    // ================================================================ مقارنة الأيقونات

    /** يقسم صورة الإطار لخانات مربعة (ضلعها = ارتفاع الإطار) ويرجع صورة مصغّرة لكل خانة. */
    private fun thumbs(px: IntArray, w: Int, h: Int): List<FloatArray> {
        val cell = h
        val n = maxOf(1, Math.round(w.toFloat() / cell))
        val out = ArrayList<FloatArray>()
        for (k in 0 until n) {
            val t = FloatArray(THUMB * THUMB * 3)
            val cnt = IntArray(THUMB * THUMB)
            val x0 = k * cell
            for (yy in 0 until h) {
                val ty = yy * THUMB / h
                for (xx in 0 until cell) {
                    val gx = x0 + xx
                    if (gx >= w) break
                    val tx = xx * THUMB / cell
                    val p = px[yy * w + gx]
                    val idx = ty * THUMB + tx
                    t[idx * 3] = t[idx * 3] + Color.red(p)
                    t[idx * 3 + 1] = t[idx * 3 + 1] + Color.green(p)
                    t[idx * 3 + 2] = t[idx * 3 + 2] + Color.blue(p)
                    cnt[idx]++
                }
            }
            for (i in 0 until THUMB * THUMB) {
                if (cnt[i] > 0) {
                    val c = cnt[i].toFloat()
                    t[i * 3] = t[i * 3] / c
                    t[i * 3 + 1] = t[i * 3 + 1] / c
                    t[i * 3 + 2] = t[i * 3 + 2] / c
                }
            }
            out.add(t)
        }
        return out
    }

    private fun tdist(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += abs(a[i] - b[i])
        return s / a.size
    }

    /** كام أيقونة من المتعلَّمة ملقتهاش في الصورة الحالية (بغض النظر عن ترتيبها). */
    private fun countMissing(refs: List<FloatArray>, cur: List<FloatArray>, tol: Float): Int {
        val used = BooleanArray(cur.size)
        var missing = 0
        for (r in refs) {
            var best = -1
            var bd = Float.MAX_VALUE
            for (i in cur.indices) {
                if (used[i]) continue
                val d = tdist(r, cur[i])
                if (d < bd) {
                    bd = d
                    best = i
                }
            }
            if (best >= 0 && bd <= tol) used[best] = true else missing++
        }
        return missing
    }

    /** صوت «يلا بينا» أول ما البوت يبدأ. */
    /** لازم نمسك المشغّل في متغيّر، وإلا النظام بيمسحه ويقطع الصوت في النص. */
    private var yalla: android.media.MediaPlayer? = null

    private fun playYalla() {
        if (!Prefs.sp(this).getBoolean("sound", true)) return
        try {
            yalla?.let { try { it.release() } catch (_: Throwable) {} }
            val mp = android.media.MediaPlayer.create(this, R.raw.yalla) ?: return
            yalla = mp
            mp.setOnCompletionListener {
                it.release()
                if (yalla === it) yalla = null
            }
            mp.start()
        } catch (t: Throwable) {
            Diag.err("sound", t)
        }
    }

    // ================================================================ إعادة الاتصال التلقائي

    private var watchBtn: TextView? = null

    @Volatile
    private var watchGen = 0

    @Volatile
    private var watching = false
    private var lastDisconnectAt = 0L
    private var reconnects = 0
    private var ocr: com.google.mlkit.vision.text.TextRecognizer? = null
    private var tess: com.googlecode.tesseract.android.TessBaseAPI? = null
    private var tessFailed = false
    private var scanCount = 0

    /** كلمات زرار إعادة الاتصال (بتتضغط على طول). */
    private val btnWords = listOf(
        "reconnect", "re-connect", "retry", "try again", "reconnection", "relogin", "re-login", "reload",
        "إعادة الاتصال", "اعادة الاتصال", "إعادة الربط", "اعادة الربط", "إعادة المحاولة", "اعادة المحاولة",
        "أعد الاتصال", "حاول مرة أخرى", "حاول مجددا", "إعادة تحميل"
    )

    /** كلمات بتقول إن فيه فصل (تخلّي "OK/تأكيد" يتضغط). */
    private val ctxWords = listOf(
        "disconnect", "connection", "network", "lost", "timeout", "time out", "server", "offline", "failed to connect",
        "انقطع", "الاتصال", "الشبكة", "فشل", "السيرفر", "الخادم", "مقطوع"
    )
    private val okWords = listOf("ok", "okay", "confirm", "yes", "connect", "موافق", "تأكيد", "نعم", "حسنا", "اتصال")

    /** بعد الفصل: شاشة الدخول. */
    private val loginWords = listOf("start", "enter game", "enter", "login", "log in", "tap to start", "play", "دخول", "ابدأ", "ادخل", "تسجيل الدخول")

    private fun norm(t: String) = t.lowercase().replace("ـ", "").replace("أ", "ا").replace("إ", "ا").replace("آ", "ا").trim()

    private fun toggleWatch() {
        if (watching) stopWatch() else startWatch()
    }

    private fun setWatchUi() {
        main.post {
            watchBtn?.background = Ui.bg(this, if (watching) Ui.GREEN else Ui.GRAY, 10)
        }
    }

    private fun startWatch() {
        if (watching) return
        if (!License.valid(this)) { toast(License.status(this).second); return }
        watching = true
        watchGen++
        val gen = watchGen
        Prefs.sp(this).edit().putBoolean("rcOn", true).apply()
        setWatchUi()
        toast("🛜 مراقبة إعادة الاتصال شغّالة")
        Diag.log("🛜 مراقبة إعادة الاتصال: تشغيل")
        if (!KeepAliveService.running) KeepAliveService.start(this)
        val t = Thread {
            while (watching && gen == watchGen) {
                try {
                    val hit = scanOnce()
                    sleepW(gen, if (hit) 8000L else 3500L)
                } catch (t: Throwable) {
                    Diag.err("watch", t)
                    sleepW(gen, 5000L)
                }
            }
        }
        t.isDaemon = true
        t.name = "reconnect-watch"
        t.start()
    }

    private fun stopWatch() {
        watching = false
        watchGen++
        Prefs.sp(this).edit().putBoolean("rcOn", false).apply()
        setWatchUi()
        toast("🛜 مراقبة إعادة الاتصال وقفت")
        Diag.log("🛜 مراقبة إعادة الاتصال: إيقاف")
    }

    private fun sleepW(gen: Int, ms: Long) {
        var left = ms
        while (left > 0 && watching && gen == watchGen) {
            val s = minOf(250L, left)
            try { Thread.sleep(s) } catch (_: InterruptedException) { return }
            left -= s
        }
    }

    private fun hitDone(how: String, label: String) {
        reconnects++
        lastDisconnectAt = System.currentTimeMillis()
        Diag.log("🛜 ضغطت «$label» ($how) — مرة رقم $reconnects")
        main.post { toast("🛜 إعادة اتصال تلقائي ✓ ($reconnects)") }
    }

    /** دورة واحدة: نصوص الواجهة ← قراءة الشاشة (OCR) ← الزرار المتعلَّم. */
    private fun scanOnce(): Boolean {
        if (recording || teaching) return false
        if (scanNodes()) return true
        val bmp = grabFull() ?: return false
        try {
            if (scanOcr(bmp)) return true
            if (scanTemplate(bmp)) return true
            scanCount++
            if (scanCount % 2 == 0 && scanArabic(bmp)) return true
        } finally {
            bmp.recycle()
        }
        return false
    }

    // ---- 1) نصوص الواجهة (لو الرسالة نافذة أندرويد عادية)
    private fun scanNodes(): Boolean {
        val roots = ArrayList<android.view.accessibility.AccessibilityNodeInfo>()
        try {
            for (w in windows) w.root?.let { roots.add(it) }
        } catch (_: Throwable) {}
        if (roots.isEmpty()) rootInActiveWindow?.let { roots.add(it) }
        val texts = ArrayList<Pair<String, android.view.accessibility.AccessibilityNodeInfo>>()
        for (r in roots) collect(r, texts, 0)
        if (texts.isEmpty()) return false
        val all = texts.joinToString(" ") { norm(it.first) }
        val ctx = ctxWords.any { all.contains(norm(it)) }
        val recent = System.currentTimeMillis() - lastDisconnectAt < 180_000
        for ((t, n) in texts) {
            val nt = norm(t)
            if (nt.length > 40) continue
            val isBtn = btnWords.any { nt.contains(norm(it)) } ||
                (ctx && okWords.any { nt == norm(it) }) ||
                (recent && loginWords.any { nt == norm(it) })
            if (!isBtn) continue
            var c: android.view.accessibility.AccessibilityNodeInfo? = n
            var d = 0
            while (c != null && !c.isClickable && d < 5) { c = c.parent; d++ }
            if (c != null && c.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) {
                hitDone("نص", t); return true
            }
            val b = Rect(); n.getBoundsInScreen(b)
            if (b.width() > 0 && tap(Prefs.Pt(b.centerX(), b.centerY()))) { hitDone("نص", t); return true }
        }
        return false
    }

    private fun collect(n: android.view.accessibility.AccessibilityNodeInfo, out: MutableList<Pair<String, android.view.accessibility.AccessibilityNodeInfo>>, depth: Int) {
        if (depth > 25 || out.size > 300) return
        if (n.packageName?.toString() == packageName) return
        val t = (n.text ?: n.contentDescription)?.toString()
        if (!t.isNullOrBlank()) out.add(t to n)
        for (i in 0 until n.childCount) n.getChild(i)?.let { collect(it, out, depth + 1) }
    }

    // ---- 2) قراءة الشاشة (OCR) للنص الإنجليزي جوه اللعبة
    private fun scanOcr(full: Bitmap): Boolean {
        val scale = if (full.width > 1400) 1400f / full.width else 1f
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(full, (full.width * scale).toInt(), (full.height * scale).toInt(), true) else full
        try {
            val rec = ocr ?: com.google.mlkit.vision.text.TextRecognition.getClient(
                com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS
            ).also { ocr = it }
            val latch = CountDownLatch(1)
            val res = AtomicReference<com.google.mlkit.vision.text.Text?>(null)
            rec.process(com.google.mlkit.vision.common.InputImage.fromBitmap(bmp, 0))
                .addOnSuccessListener { res.set(it) }
                .addOnCompleteListener { latch.countDown() }
            latch.await(5, TimeUnit.SECONDS)
            val text = res.get() ?: return false
            val lines = text.textBlocks.flatMap { it.lines }
            val all = norm(text.text)
            val ctx = ctxWords.any { all.contains(norm(it)) }
            val recent = System.currentTimeMillis() - lastDisconnectAt < 180_000
            for (l in lines) {
                val nt = norm(l.text)
                if (nt.length > 30) continue
                val isBtn = btnWords.any { nt.contains(norm(it)) } ||
                    (ctx && okWords.any { nt == norm(it) }) ||
                    (recent && loginWords.any { nt == norm(it) })
                if (!isBtn) continue
                val b = l.boundingBox ?: continue
                val x = (b.centerX() / scale).toInt()
                val y = (b.centerY() / scale).toInt()
                if (tap(Prefs.Pt(x, y))) { hitDone("قراءة الشاشة", l.text); return true }
            }
            return false
        } finally {
            if (bmp !== full) bmp.recycle()
        }
    }

    // ---- 3) الزرار المتعلَّم (أي لغة): بصمة صغيرة للزرار وندوّر عليها في الشاشة
    @Volatile
    private var teaching = false
    private var teachView: View? = null
    private val TS = 16 // بصمة 16×16
    private val DS = 4  // تصغير الشاشة 4 مرات

    private fun startTeach() {
        if (teaching || recording) return
        teaching = true
        val v = View(this)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        v.setBackgroundColor(0x223B82F6)
        v.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                val x = e.rawX.toInt(); val y = e.rawY.toInt()
                winRemove(v); teachView = null
                Thread {
                    try {
                        Thread.sleep(250)
                        val bmp = grabFull()
                        if (bmp != null) {
                            val ok = saveTemplate(bmp, x, y)
                            bmp.recycle()
                            main.post { toast(if (ok) "📸 اتعلّمت زرار إعادة الاتصال ✓" else "ما قدرتش أتعلّم، جرّب تاني") }
                            if (ok) tap(Prefs.Pt(x, y))
                        }
                    } finally {
                        teaching = false
                    }
                }.start()
            }
            true
        }
        try { wm?.addView(v, lp); teachView = v } catch (t: Throwable) { teaching = false; Diag.err("teach", t); return }
        toast("📸 اضغط على زرار «إعادة الاتصال» اللي ظاهر في اللعبة دلوقتي")
        main.postDelayed({ if (teachView === v) { winRemove(v); teachView = null; teaching = false } }, 20000)
    }

    /** بصمة رمادي 16×16 لمنطقة 64×64 (بعد التصغير) حوالين الضغطة. */
    private fun saveTemplate(bmp: Bitmap, x: Int, y: Int): Boolean {
        val half = TS * DS / 2
        val x0 = x - half; val y0 = y - half
        if (x0 < 0 || y0 < 0 || x0 + TS * DS > bmp.width || y0 + TS * DS > bmp.height) return false
        val small = Bitmap.createScaledBitmap(Bitmap.createBitmap(bmp, x0, y0, TS * DS, TS * DS), TS, TS, true)
        val px = IntArray(TS * TS); small.getPixels(px, 0, TS, 0, 0, TS, TS); small.recycle()
        val g = px.joinToString(",") { gray(it).toString() }
        // لازم البصمة يكون فيها تفاصيل (مش لون واحد)
        val vals = px.map { gray(it) }
        if (vals.max() - vals.min() < 25) return false
        val old = (Prefs.sp(this).getString("rcTpls", "") ?: "").split("|").filter { it.isNotBlank() }
        Prefs.sp(this).edit().putString("rcTpls", (old + g).takeLast(4).joinToString("|")).apply()
        Diag.log("📸 اتعلّمت بصمة زرار إعادة الاتصال عند ($x,$y)")
        return true
    }

    private fun gray(p: Int) = (Color.red(p) * 30 + Color.green(p) * 59 + Color.blue(p) * 11) / 100

    private fun scanTemplate(full: Bitmap): Boolean {
        val tpls = (Prefs.sp(this).getString("rcTpls", "") ?: "").split("|").filter { it.isNotBlank() }
            .map { r -> r.split(",").mapNotNull { it.toIntOrNull() }.toIntArray() }.filter { it.size == TS * TS }
        if (tpls.isEmpty()) return false
        val w = full.width / DS; val h = full.height / DS
        val small = Bitmap.createScaledBitmap(full, w, h, true)
        val px = IntArray(w * h); small.getPixels(px, 0, w, 0, 0, w, h); small.recycle()
        val g = IntArray(w * h) { gray(px[it]) }
        for (tpl in tpls) {
        var best = Int.MAX_VALUE; var bx = 0; var by = 0
        val limit = TS * TS * 18 // متوسط فرق 18 درجة
        var y = 0
        while (y <= h - TS) {
            var x = 0
            while (x <= w - TS) {
                var sum = 0
                var j = 0
                while (j < TS && sum < best && sum < limit) {
                    val row = (y + j) * w + x
                    val tr = j * TS
                    for (i in 0 until TS) sum += abs(g[row + i] - tpl[tr + i])
                    j++
                }
                if (sum < best) { best = sum; bx = x; by = y }
                x += 1
            }
            y += 1
        }
        if (best >= limit) continue
        val cx = (bx + TS / 2) * DS; val cy = (by + TS / 2) * DS
        if (tap(Prefs.Pt(cx, cy))) { hitDone("الزرار المتعلَّم", "إعادة الاتصال"); return true }
        }
        return false
    }

    // ---- 4) قراءة العربي: «إعادة الاتصال» / «إعادة الربط»
    private fun tessApi(): com.googlecode.tesseract.android.TessBaseAPI? {
        tess?.let { return it }
        if (tessFailed) return null
        return try {
            val dir = java.io.File(filesDir, "tess")
            val f = java.io.File(dir, "tessdata/ara.traineddata")
            if (!f.exists() || f.length() < 100_000) {
                f.parentFile?.mkdirs()
                assets.open("tessdata/ara.traineddata").use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            }
            val api = com.googlecode.tesseract.android.TessBaseAPI()
            if (!api.init(dir.absolutePath, "ara")) { tessFailed = true; Diag.log("قراءة العربي: فشل التحميل"); return null }
            api.pageSegMode = com.googlecode.tesseract.android.TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT
            tess = api
            Diag.log("قراءة العربي جاهزة")
            api
        } catch (t: Throwable) {
            tessFailed = true
            Diag.err("tess init", t)
            null
        }
    }

    private val arWords = listOf("اعادة الاتصال", "اعادة الربط", "الاتصال", "الربط", "اتصال", "ربط")

    private fun scanArabic(full: Bitmap): Boolean {
        val api = tessApi() ?: return false
        // نص الشاشة (الرسالة بتظهر في النص)، رمادي، ولو الخلفية غامقة نعكس الألوان
        val x0 = (full.width * 0.10f).toInt(); val y0 = (full.height * 0.12f).toInt()
        val cw = (full.width * 0.80f).toInt(); val ch = (full.height * 0.80f).toInt()
        val sc = minOf(1f, 1100f / cw)
        val ow = (cw * sc).toInt(); val oh = (ch * sc).toInt()
        val crop = Bitmap.createBitmap(full, x0, y0, cw, ch)
        val out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
        try {
            val small = Bitmap.createScaledBitmap(crop, ow, oh, true)
            val px = IntArray(ow * oh); small.getPixels(px, 0, ow, 0, 0, ow, oh); small.recycle()
            var sum = 0L
            for (i in px.indices) { val g = gray(px[i]); px[i] = g; sum += g }
            val dark = sum / px.size < 110
            for (i in px.indices) { val g = if (dark) 255 - px[i] else px[i]; px[i] = Color.rgb(g, g, g) }
            out.setPixels(px, 0, ow, 0, 0, ow, oh)
            api.setImage(out)
            api.utF8Text
            val it = api.resultIterator ?: return false
            val level = com.googlecode.tesseract.android.TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE
            try {
                it.begin()
                do {
                    val t = it.getUTF8Text(level) ?: continue
                    val nt = norm(t).replace(" ", "")
                    if (nt.length > 25) continue
                    if (arWords.none { nt.contains(norm(it).replace(" ", "")) }) continue
                    val r = it.getBoundingRect(level)
                    val x = x0 + (r.centerX() / sc).toInt()
                    val y = y0 + (r.centerY() / sc).toInt()
                    if (tap(Prefs.Pt(x, y))) { hitDone("قراءة العربي", t.trim()); return true }
                } while (it.next(level))
            } finally {
                it.delete()
            }
            return false
        } catch (t: Throwable) {
            Diag.err("tess", t)
            return false
        } finally {
            try { api.clear() } catch (_: Throwable) {}
            crop.recycle(); out.recycle()
        }
    }

    // ================================================================ بوت التاجر

    @Volatile
    private var recording = false
    private var recView: View? = null
    private var recLp: WindowManager.LayoutParams? = null
    private var recStop: TextView? = null
    private val recSteps = ArrayList<Trade.Step>()
    private var recLast = 0L

    /** تسجيل: طبقة شفافة على الشاشة كلها بتسجّل كل ضغطة/سحبة وتبعتها للعبة. */
    private fun startRecording() {
        if (recording || running) return
        if (!License.valid(this)) { toast(License.status(this).second); return }
        ensurePanel()
        recSteps.clear()
        recLast = System.currentTimeMillis()
        val v = View(this)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        v.setBackgroundColor(0x14E5484D)
        var dx = 0f; var dy = 0f; var t0 = 0L; var down = 0L
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dx = e.rawX; dy = e.rawY; t0 = System.currentTimeMillis(); down = t0 }
                MotionEvent.ACTION_UP -> {
                    val now = System.currentTimeMillis()
                    val dur = (now - down).coerceIn(40L, 3000L)
                    val moved = Math.hypot((e.rawX - dx).toDouble(), (e.rawY - dy).toDouble()) > dp(18)
                    val st = if (moved)
                        Trade.Step(t0 - recLast, dx.toInt(), dy.toInt(), e.rawX.toInt(), e.rawY.toInt(), dur.coerceAtLeast(150L))
                    else
                        Trade.Step(t0 - recLast, dx.toInt(), dy.toInt(), dx.toInt(), dy.toInt(), if (dur > 450) dur else 60L)
                    recSteps.add(st)
                    recLast = now
                    recStop?.text = "⏹ حفظ التسجيل (${recSteps.size})"
                    passThrough(st)
                }
            }
            true
        }
        try {
            wm?.addView(v, lp)
        } catch (t: Throwable) {
            Diag.err("rec overlay", t); return
        }
        recView = v; recLp = lp
        // زر الإيقاف فوق الطبقة
        val b = Ui.btn(this, "⏹ حفظ التسجيل (0)", Ui.RED, 14f) { stopRecording() }
        val blp = newLp(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, dp(12), dp(40))
        if (winAdd(b, blp)) recStop = b
        makeDraggable(b, b, blp)
        panel?.visibility = View.GONE
        recording = true
        Diag.log("⏺ بدأ تسجيل التاجر")
        toast("بيسجّل… العب عادي (سجّل وتسوّق وامشي وبيع)، وفي الآخر اضغط حفظ")
    }

    /** نبعت اللمسة للعبة: نخلّي الطبقة مش بتستقبل لمس لحظياً. */
    private fun passThrough(st: Trade.Step) {
        val v = recView ?: return
        val lp = recLp ?: return
        lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        winUpdate(v, lp)
        main.postDelayed({
            gestureAsync(st) {
                main.postDelayed({
                    if (recView === v) {
                        lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                        winUpdate(v, lp)
                    }
                }, 60)
            }
        }, 30)
    }

    private fun stopRecording() {
        if (!recording) return
        recording = false
        recView?.let { winRemove(it) }
        recStop?.let { winRemove(it) }
        recView = null; recLp = null; recStop = null
        panel?.visibility = View.VISIBLE
        if (recSteps.isNotEmpty()) {
            Trade.saveSteps(this, ArrayList(recSteps))
            setStatus("اتسجّلت ${recSteps.size} خطوة ✓")
            toast("اتحفظ ${recSteps.size} خطوة. اضغط ▶ للتشغيل")
        } else {
            setStatus("ما اتسجّلش حاجة")
        }
        Diag.log("⏹ التسجيل: ${recSteps.size} خطوة")
    }

    private fun startTrade() {
        if (!License.valid(this)) {
            val st = License.status(this).second
            setStatus(st); toast("$st — فعّل الكود من التطبيق"); return
        }
        val steps = Trade.steps(this)
        if (steps.isEmpty()) {
            toast("مفيش خطوات. اضغط ⏺ وسجّل رحلة مرة واحدة")
            setStatus("اضغط ⏺ للتسجيل")
            return
        }
        ensurePanel()
        if (panelHits(null, steps.map { Prefs.Pt(it.x1, it.y1) })) {
            setStatus("حرّك اللوحة بعيد عن أماكن الضغط")
            toast("اللوحة فوق مكان بتضغط عليه في التسجيل، صغّرها أو اسحبها بعيد")
            return
        }
        endMsg = null
        running = true
        runGen++
        val gen = runGen
        applyRunUi(true)
        playYalla()
        Diag.log("▶ بوت التاجر (${steps.size} خطوة)")
        if (!KeepAliveService.running) KeepAliveService.start(this)
        val rep = Trade.repeat(this)
        val t = Thread {
            try {
                var round = 0
                do {
                    round++
                    for ((i, st) in steps.withIndex()) {
                        if (!alive(gen)) break
                        var left = st.delay
                        while (alive(gen) && left > 0) {
                            setStatus("رحلة $round • خطوة ${i + 1}/${steps.size} بعد ${left / 1000 + 1} ث")
                            val s = minOf(500L, left)
                            sleepRun(gen, s)
                            left -= s
                        }
                        if (!alive(gen)) break
                        if (!License.valid(this)) { stopWith("انتهت صلاحية الكود"); break }
                        setStatus("رحلة $round • خطوة ${i + 1}/${steps.size}")
                        gestureWait(st)
                    }
                    if (alive(gen) && rep) sleepRun(gen, 2000)
                } while (alive(gen) && rep)
                if (alive(gen)) endMsg = "خلصت الرحلة ✓"
            } catch (t: Throwable) {
                Diag.err("trade", t)
                endMsg = "حصل خطأ في بوت التاجر"
            } finally {
                main.post { finishRun(gen) }
            }
        }
        t.isDaemon = true
        t.name = "trade-loop"
        t.start()
    }

    private fun buildGesture(st: Trade.Step): GestureDescription {
        val path = Path()
        path.moveTo(st.x1.coerceAtLeast(1).toFloat(), st.y1.coerceAtLeast(1).toFloat())
        if (st.isSwipe) path.lineTo(st.x2.coerceAtLeast(1).toFloat(), st.y2.coerceAtLeast(1).toFloat())
        return GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, st.dur.coerceIn(40L, 3000L)))
            .build()
    }

    private fun gestureAsync(st: Trade.Step, done: () -> Unit) {
        try {
            val sent = dispatchGesture(buildGesture(st), object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) = done()
                override fun onCancelled(g: GestureDescription?) = done()
            }, null)
            if (!sent) done()
        } catch (t: Throwable) {
            Diag.err("gesture", t); done()
        }
    }

    private fun gestureWait(st: Trade.Step) {
        val latch = CountDownLatch(1)
        main.post { gestureAsync(st) { latch.countDown() } }
        latch.await(st.dur + 2000, TimeUnit.MILLISECONDS)
    }

    // ================================================================ الضغط ولقطة الشاشة

    private fun tap(p: Prefs.Pt): Boolean {
        val x = p.x.coerceAtLeast(1).toFloat()
        val y = p.y.coerceAtLeast(1).toFloat()
        val latch = CountDownLatch(1)
        val ok = AtomicBoolean(false)
        main.post {
            try {
                val path = Path()
                path.moveTo(x, y)
                val g = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 0, 50))
                    .build()
                val sent = dispatchGesture(g, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        ok.set(true)
                        latch.countDown()
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        latch.countDown()
                    }
                }, null)
                if (!sent) latch.countDown()
            } catch (t: Throwable) {
                Diag.err("tap", t)
                latch.countDown()
            }
        }
        latch.await(2, TimeUnit.SECONDS)
        if (!ok.get()) Diag.log("الضغطة على (${p.x}, ${p.y}) ما اتنفذتش")
        return ok.get()
    }

    private val shotLock = Object()
    private var lastShotAt = 0L

    /** لقطة شاشة كاملة (Bitmap عادي). متسلسلة ومحدودة السرعة عشان البوت والمراقب ما يتخانقوش. */
    private fun grabFull(): Bitmap? {
        synchronized(shotLock) {
            val wait = 400L - (System.currentTimeMillis() - lastShotAt)
            if (wait > 0) try { Thread.sleep(wait) } catch (_: InterruptedException) {}
            val latch = CountDownLatch(1)
            val out = AtomicReference<Bitmap?>(null)
            main.post {
                try {
                    takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            try {
                                val hb = screenshot.hardwareBuffer
                                val hw = Bitmap.wrapHardwareBuffer(hb, screenshot.colorSpace)
                                if (hw != null) {
                                    out.set(hw.copy(Bitmap.Config.ARGB_8888, false))
                                    hw.recycle()
                                }
                                hb.close()
                            } catch (t: Throwable) {
                                Diag.err("shot", t)
                            }
                            latch.countDown()
                        }

                        override fun onFailure(errorCode: Int) {
                            lastShotError = errorCode
                            if (shotErrors.add(errorCode)) Diag.log("لقطة الشاشة فشلت (كود $errorCode)")
                            latch.countDown()
                        }
                    })
                } catch (t: Throwable) {
                    Diag.err("takeScreenshot", t)
                    latch.countDown()
                }
            }
            latch.await(3, TimeUnit.SECONDS)
            lastShotAt = System.currentTimeMillis()
            return out.get()
        }
    }

    /** بكسلات منطقة من الشاشة (w*h) أو null لو فشلت اللقطة أو المنطقة خارج الشاشة. */
    private fun grabRegion(r: Prefs.Box): IntArray? {
        val sw = grabFull() ?: return null
        try {
            if (r.x >= 0 && r.y >= 0 && r.w > 0 && r.h > 0 && r.x + r.w <= sw.width && r.y + r.h <= sw.height) {
                val arr = IntArray(r.w * r.h)
                sw.getPixels(arr, 0, r.w, r.x, r.y, r.w, r.h)
                return arr
            }
            if (shotErrors.add(-1)) Diag.log("الإطار خارج حدود الشاشة (${r.x},${r.y} ${r.w}×${r.h} / ${sw.width}×${sw.height})")
            return null
        } finally {
            sw.recycle()
        }
    }
}
