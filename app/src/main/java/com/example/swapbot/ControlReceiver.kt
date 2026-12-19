package com.example.swapbot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** أزرار الإشعار الثابت: ابدأ/وقف البوت، وإغلاق وضع الحماية. */
class ControlReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_TOGGLE = "com.example.swapbot.TOGGLE"
        const val ACTION_RECONNECT = "com.example.swapbot.RECONNECT"
        const val ACTION_STOP_GUARD = "com.example.swapbot.STOP_GUARD"
    }

    override fun onReceive(context: Context, intent: Intent) {
        try {
            when (intent.action) {
                ACTION_TOGGLE -> {
                    val s = SwapService.instance
                    if (s != null) s.toggleBot() else Diag.log("زر الإشعار: خدمة الوصول مش شغّالة")
                }
                ACTION_RECONNECT -> {
                    val s = SwapService.instance
                    if (s != null) s.reconnect() else {
                        Diag.log("إعادة الاتصال: الخدمة مش شغّالة، بفتح التطبيق")
                        context.startActivity(
                            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
                ACTION_STOP_GUARD -> KeepAliveService.stop(context)
            }
        } catch (t: Throwable) {
            Diag.err("ControlReceiver", t)
        }
    }
}
