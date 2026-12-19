package com.example.swapbot

import android.content.Context
import android.provider.Settings
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** مفتاح تفعيل بمدة صلاحية، مربوط برقم الجهاز. الكود: XXXX-XXXXXXXX (تاريخ الانتهاء + توقيع). */
object License {
    private const val DAY = 86_400_000L

    /** لو مفيش مفتاح سري في البناء، الترخيص بيتعطل والتطبيق يشتغل من غير قفل. */
    val enforced: Boolean get() = BuildConfig.LIC_SECRET.isNotEmpty()

    fun deviceId(c: Context): String {
        val raw = Settings.Secure.getString(c.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"
        val h = MessageDigest.getInstance("SHA-256").digest((raw + ":swapbot").toByteArray())
        val hex = h.joinToString("") { "%02X".format(it) }.substring(0, 8)
        return hex.substring(0, 4) + "-" + hex.substring(4)
    }

    private fun mac(dev: String, daysHex: String): String {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(BuildConfig.LIC_SECRET.toByteArray(), "HmacSHA256"))
        val out = m.doFinal("$dev:$daysHex".toByteArray())
        return out.joinToString("") { "%02X".format(it) }.substring(0, 8)
    }

    /** يرجّع أيام الانتهاء (من 1970) لو الكود سليم لجهازنا، وإلا null. */
    private fun parse(c: Context, code: String): Long? {
        val clean = code.trim().uppercase().replace("-", "").replace(" ", "")
        if (clean.length != 12 || !clean.all { it in '0'..'9' || it in 'A'..'F' }) return null
        val daysHex = clean.substring(0, 4)
        val sig = clean.substring(4)
        if (mac(deviceId(c), daysHex) != sig) return null
        return daysHex.toLong(16)
    }

    fun activate(c: Context, code: String): String {
        val days = parse(c, code) ?: return "الكود غلط أو مش لجهازك"
        val now = System.currentTimeMillis()
        if (days <= now / DAY) return "الكود ده منتهي"
        Prefs.sp(c).edit().putString("licCode", code.trim().uppercase()).putLong("licSeen", now).apply()
        return "OK"
    }

    /** حالة الترخيص: نص للعرض + هل صالح. */
    fun status(c: Context): Pair<Boolean, String> {
        if (!enforced) return Pair(true, "الترخيص غير مفعّل في هذا البناء")
        val sp = Prefs.sp(c)
        val code = sp.getString("licCode", null) ?: return Pair(false, "محتاج كود تفعيل")
        val days = parse(c, code) ?: return Pair(false, "الكود مش صالح")
        val now = System.currentTimeMillis()
        val seen = sp.getLong("licSeen", 0L)
        if (now < seen - DAY) return Pair(false, "ساعة الجهاز اتغيّرت. صلّحها")
        if (now > seen) sp.edit().putLong("licSeen", now).apply()
        val left = days - now / DAY
        if (left <= 0) return Pair(false, "انتهت صلاحية الكود")
        return Pair(true, "مفعّل — باقي $left يوم")
    }

    fun valid(c: Context): Boolean = status(c).first
}
