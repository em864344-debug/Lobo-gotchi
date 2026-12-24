package com.droidhtml.lobogotchicuidaatulobocachorro

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import org.json.JSONArray

/**
 * Reprograma notificaciones sin Internet y reactiva el Shimeji después de reiniciar.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return

        val raw = runCatching {
            context.resources.openRawResource(R.raw.offline_notifications).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return

        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            if (item.optBoolean("enabled", true) && item.optString("triggerType") == "on_boot") {
                val delayMs = item.optLong("delaySeconds", 10) * 1000L
                OfflineNotificationReceiver.schedule(
                    context = context,
                    id = item.optString("id", "boot_$i").hashCode(),
                    title = item.optString("title", "LoboGotchi — Cuida a tu Lobo"),
                    body = item.optString("body", "Recordatorio activo tras reiniciar"),
                    triggerAtMillis = System.currentTimeMillis() + delayMs,
                    exact = true,
                    vibrate = item.optBoolean("vibrate", true)
                )
            }
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)) {
            ShimejiOverlayService.start(context)
        }
    }
}
