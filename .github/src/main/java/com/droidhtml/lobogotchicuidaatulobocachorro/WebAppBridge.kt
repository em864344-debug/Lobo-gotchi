package com.droidhtml.lobogotchicuidaatulobocachorro

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import java.io.File

/**
 * Puente JavaScript expuesto como window.DroidBridge dentro de tus HTML locales.
 */
class WebAppBridge(
    private val context: Context,
    private val webView: WebView
) {
    @JavascriptInterface
    fun notifyOffline(title: String, body: String, delaySeconds: Int = 0) {
        if (delaySeconds <= 0) {
            OfflineNotificationReceiver.showNow(
                context = context,
                id = (System.currentTimeMillis() % 100000).toInt(),
                title = title,
                body = body,
                vibrate = true
            )
        } else {
            OfflineNotificationReceiver.schedule(
                context = context,
                id = (title.hashCode() + delaySeconds),
                title = title,
                body = body,
                triggerAtMillis = System.currentTimeMillis() + delaySeconds * 1000L,
                exact = true,
                vibrate = true
            )
        }
    }

    @JavascriptInterface
    fun showToast(message: String) {
        webView.post {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    @JavascriptInterface
    fun isOfflineMode(): Boolean = true

    @JavascriptInterface
    fun canDrawOverlays(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else true
    }

    @JavascriptInterface
    fun openOverlaySettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}

/**
 * Puente específico para que la app llame a su propio sprite Shimeji fuera de la app.
 * Expuesto como window.DroidShimeji.
 */
class ShimejiJsBridge(private val context: Context) {

    @JavascriptInterface
    fun showOverlay() {
        ShimejiOverlayService.start(context)
    }

    @JavascriptInterface
    fun hideOverlay() {
        ShimejiOverlayService.stop(context)
    }

    @JavascriptInterface
    fun setSprite(state: String) {
        ShimejiOverlayService.sendAction(context, ShimejiOverlayService.ACTION_SET_STATE, state)
    }

    @JavascriptInterface
    fun registerRuntimeSprite(relativePath: String) {
        val clean = relativePath.removePrefix("./").removePrefix("/")
        context.getSharedPreferences("shimeji_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("runtime_sprite_path", clean)
            .apply()
    }

    @JavascriptInterface
    fun saveCanvasSnapshot(dataUrl: String) {
        saveCanvasDataUrl(context, dataUrl)
    }
}

/**
 * Puente de compatibilidad para apps HTML/Canvas que esperan window.AndroidBridge
 * o window.AndroidNotifications (por ejemplo, mascotas dibujadas en <canvas>).
 */
class AndroidCompatBridge(
    private val context: Context,
    private val webView: WebView
) {
    @JavascriptInterface
    fun startShimeji(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
            return false
        }
        listOf(60L, 180L, 420L).forEach { delay ->
            webView.postDelayed({
                webView.evaluateJavascript("window.__droidCaptureShimejiCanvas && window.__droidCaptureShimejiCanvas()", null)
            }, delay)
        }
        ShimejiOverlayService.start(context)
        return true
    }

    @JavascriptInterface
    fun stopShimeji() {
        ShimejiOverlayService.stop(context)
    }

    @JavascriptInterface
    fun canDrawOverlays(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else true
    }

    @JavascriptInterface
    fun openOverlaySettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    @JavascriptInterface
    fun showFloatingBanner(message: String) {
        webView.post {
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    @JavascriptInterface
    fun showNotification(title: String, body: String) {
        OfflineNotificationReceiver.showNow(
            context = context,
            id = (System.currentTimeMillis() % 100000).toInt(),
            title = title,
            body = body,
            vibrate = true
        )
    }

    @JavascriptInterface
    fun scheduleNotification(title: String, body: String, minutes: Double) {
        val delayMs = (minutes.coerceAtLeast(0.0) * 60_000.0).toLong()
        OfflineNotificationReceiver.schedule(
            context = context,
            id = (title.hashCode() + delayMs.toInt()),
            title = title,
            body = body,
            triggerAtMillis = System.currentTimeMillis() + delayMs,
            exact = true,
            vibrate = true
        )
    }

    @JavascriptInterface
    fun cancelScheduledNotifications() {
        OfflineNotificationReceiver.cancelAll(context)
    }

    @JavascriptInterface
    fun saveCanvasSnapshot(dataUrl: String) {
        saveCanvasDataUrl(context, dataUrl)
    }
}

internal fun saveCanvasDataUrl(context: Context, dataUrl: String) {
    runCatching {
        val base64Part = dataUrl.substringAfter("base64,", "")
        if (base64Part.isBlank()) return
        val bytes = Base64.decode(base64Part, Base64.DEFAULT)
        File(context.filesDir, "shimeji_snapshot.png").writeBytes(bytes)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)) {
            ShimejiOverlayService.sendAction(context, ShimejiOverlayService.ACTION_RELOAD_SNAPSHOT, "idle")
        }
    }
}
