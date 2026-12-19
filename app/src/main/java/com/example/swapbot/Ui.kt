package com.example.swapbot

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView

/** أدوات بسيطة لبناء واجهة داكنة موحّدة بدون مكتبات خارجية. */
object Ui {
    val BG = 0xFF0F1419.toInt()
    val CARD = 0xFF1B222C.toInt()
    val TEXT = 0xFFECEFF4.toInt()
    val SUB = 0xFF9AA7B5.toInt()
    val GREEN = 0xFF2EA043.toInt()
    val RED = 0xFFE5484D.toInt()
    val BLUE = 0xFF3B82F6.toInt()
    val AMBER = 0xFFF59E0B.toInt()
    val GRAY = 0xFF3A4452.toInt()
    val BAR = 0xEE1B222C.toInt()

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density + 0.5f).toInt()

    fun bg(c: Context, color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(c, radiusDp).toFloat()
        }

    fun oval(c: Context, color: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(dp(c, 2), Color.WHITE)
        }

    fun text(c: Context, s: String, sizeSp: Float = 14f, color: Int = TEXT, bold: Boolean = false): TextView {
        val t = TextView(c)
        t.text = s
        t.textSize = sizeSp
        t.setTextColor(color)
        if (bold) t.setTypeface(t.typeface, Typeface.BOLD)
        return t
    }

    fun btn(c: Context, s: String, color: Int, sizeSp: Float = 14f, onClick: () -> Unit): TextView {
        val t = TextView(c)
        t.text = s
        t.textSize = sizeSp
        t.setTextColor(Color.WHITE)
        t.setTypeface(t.typeface, Typeface.BOLD)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10))
        t.background = bg(c, color, 10)
        t.isClickable = true
        t.isFocusable = true
        t.setOnClickListener { onClick() }
        return t
    }
}
