package com.droidhtml.lobogotchicuidaatulobocachorro

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import java.io.ByteArrayInputStream

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var assetLoader: WebViewAssetLoader

    private val requestNotifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scheduleConfiguredOfflineNotifications()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (false) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        window.statusBarColor = Color.parseColor("#1E1F22")

        createNotificationChannels()
        ensureSpecialPermissions()

        // WebViewAssetLoader sirve los archivos HTML locales desde assets/www/
        // con origen seguro HTTPS virtual y 100% sin Internet.
        assetLoader = WebViewAssetLoader.Builder()
            .setDomain("appassets.androidplatform.net")
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#1E1F22"))
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                allowFileAccess = true
                allowContentAccess = true
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                mediaPlaybackRequiresUserGesture = false
                cacheMode = WebSettings.LOAD_CACHE_ONLY
                blockNetworkLoads = true
            }

            addJavascriptInterface(WebAppBridge(this@MainActivity, this), "DroidBridge")
            addJavascriptInterface(ShimejiJsBridge(this@MainActivity), "DroidShimeji")
            val compatBridge = AndroidCompatBridge(this@MainActivity, this)
            addJavascriptInterface(compatBridge, "AndroidBridge")
            addJavascriptInterface(compatBridge, "AndroidNotifications")

            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? {
                    val localResponse = assetLoader.shouldInterceptRequest(request.url)
                    if (localResponse != null) return localResponse

                    // En modo 100% offline bloquea peticiones externas para máxima velocidad
                    if (true && request.url.host != "appassets.androidplatform.net") {
                        return WebResourceResponse("text/plain", "UTF-8", 204, "Offline Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    // Detecta automáticamente sprites Shimeji declarados en el DOM/CSS de la app
                    injectShimejiAutoDetector(view)
                }
            }
        }

        setContentView(webView)
        webView.loadUrl("https://appassets.androidplatform.net/assets/www/index (1).html")

        scheduleConfiguredOfflineNotifications()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(
                    "offline_reminders",
                    "Recordatorios sin Internet",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Notificaciones locales programadas fuera de la app"
                    enableVibration(true)
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    "shimeji_service",
                    "Mascota Shimeji flotante",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Mantiene el sprite Shimeji activo encima de otras apps"
                }
            )
        }
    }

    private fun ensureSpecialPermissions() {
        // 1. Notificaciones (Android 13+)
        if (true && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        // 2. Aparecer encima de otras apps (SYSTEM_ALERT_WINDOW)
        if (true && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        // 3. Ignorar optimización de batería (evita cierre del Shimeji / alarmas offline)
        if (true && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                val intent = Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
                runCatching { startActivity(intent) }
            }
        }
    }

    private fun injectShimejiAutoDetector(view: WebView?) {
        val script = """
            (function(){
              try {
                // 1. Detecta sprites en etiquetas <img>
                const imgs = Array.from(document.querySelectorAll('img[src], [data-shimeji]'));
                const found = imgs.filter(el => {
                  const s = (el.getAttribute('src') || el.className || el.id || '').toLowerCase();
                  return /shime|mascot|pet|sprite|chibi|neko|kitsune/.test(s);
                }).map(el => el.getAttribute('src')).filter(Boolean);
                if (found.length > 0 && window.DroidShimeji && window.DroidShimeji.registerRuntimeSprite) {
                  window.DroidShimeji.registerRuntimeSprite(found[0]);
                }

                // 2. Helper para capturar el Shimeji dibujado en <canvas> evitando capas vacías y recortando bordes transparentes
                window.__droidCaptureShimejiCanvas = function() {
                  const canvases = Array.from(document.querySelectorAll('canvas'));
                  if (!canvases.length) return false;
                  const scored = canvases.map(c => {
                    try {
                      const w = c.width | 0, h = c.height | 0;
                      if (w <= 0 || h <= 0) return null;
                      const selfCls = String(c.className || '').toLowerCase();
                      if (c.getAttribute('aria-hidden') === 'true' && selfCls.includes('fixed') && selfCls.includes('inset-0')) return null;
                      const sw = Math.min(w, 64), sh = Math.min(h, 64);
                      const p = document.createElement('canvas');
                      p.width = sw; p.height = sh;
                      const px = p.getContext('2d');
                      px.drawImage(c, 0, 0, sw, sh);
                      const d = px.getImageData(0, 0, sw, sh).data;
                      let nonEmpty = 0, strong = 0;
                      for (let i = 3; i < d.length; i += 4) { if (d[i] > 12) nonEmpty++; if (d[i] > 90) strong++; }
                      if (nonEmpty === 0 || strong < 8) return null;
                      const corners = [3, (sw-1)*4+3, (sh-1)*sw*4+3, ((sh-1)*sw+(sw-1))*4+3].filter(ci => d[ci] < 24).length;
                      let hint = ((c.className || '') + ' ' + (c.parentElement?.getAttribute?.('aria-label') || '')).toLowerCase();
                      const isTransparent = corners >= 3 && (nonEmpty / (sw * sh)) >= 0.012;
                      let sc = (isTransparent ? 2000 : 0) + (/shimeji|mascot|pet|sprite|wolf|lobo/.test(hint) ? 1500 : 0) + (w <= 420 && h <= 420 ? 400 : 0);
                      return { c, sc, transparent: isTransparent };
                    } catch(e) { return null; }
                  }).filter(Boolean).sort((a, b) => b.sc - a.sc);
                  if (!scored.length) return false;
                  try {
                    const best = scored[0];
                    let dataUrl = '';
                    if (best.transparent && best.c.width <= 600 && best.c.height <= 600) {
                      const cw0 = best.c.width, ch0 = best.c.height;
                      const fullCtx = best.c.getContext('2d');
                      const px = fullCtx.getImageData(0, 0, cw0, ch0).data;
                      let minX = cw0, minY = ch0, maxX = -1, maxY = -1;
                      for (let y = 0; y < ch0; y++) {
                        for (let x = 0; x < cw0; x++) {
                          if (px[(y * cw0 + x) * 4 + 3] > 10) {
                            if (x < minX) minX = x; if (y < minY) minY = y;
                            if (x > maxX) maxX = x; if (y > maxY) maxY = y;
                          }
                        }
                      }
                      if (maxX >= minX && maxY >= minY) {
                        minX = Math.max(0, minX - 2); minY = Math.max(0, minY - 2);
                        maxX = Math.min(cw0 - 1, maxX + 2); maxY = Math.min(ch0 - 1, maxY + 2);
                        const cw = maxX - minX + 1, ch = maxY - minY + 1;
                        const out = document.createElement('canvas');
                        out.width = cw; out.height = ch;
                        out.getContext('2d').drawImage(best.c, minX, minY, cw, ch, 0, 0, cw, ch);
                        dataUrl = out.toDataURL('image/png');
                      }
                    }
                    if (!dataUrl) dataUrl = best.c.toDataURL('image/png');
                    if (dataUrl && dataUrl.length > 64 && window.DroidShimeji && window.DroidShimeji.saveCanvasSnapshot) {
                      window.DroidShimeji.saveCanvasSnapshot(dataUrl);
                      return true;
                    }
                  } catch (err) {}
                  return false;
                };
              } catch(e) {}
            })();
        """.trimIndent()
        view?.evaluateJavascript(script, null)
    }

    fun scheduleConfiguredOfflineNotifications() {
        val raw = runCatching {
            resources.openRawResource(R.raw.offline_notifications).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return

        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            if (!item.optBoolean("enabled", true)) continue
            val triggerType = item.optString("triggerType", "delay")
            if (triggerType == "delay" || triggerType == "interval") {
                val delayMs = item.optLong("delaySeconds", 15) * 1000L
                OfflineNotificationReceiver.schedule(
                    context = this,
                    id = item.optString("id", "notif_$i").hashCode(),
                    title = item.optString("title", "LoboGotchi — Cuida a tu Lobo"),
                    body = item.optString("body", "Recordatorio offline"),
                    triggerAtMillis = System.currentTimeMillis() + delayMs,
                    exact = true,
                    vibrate = item.optBoolean("vibrate", true)
                )
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (this::webView.isInitialized) {
            webView.evaluateJavascript("window.__droidCaptureShimejiCanvas && window.__droidCaptureShimejiCanvas()", null)
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
            ShimejiOverlayService.start(this)
        }
        // Dispara notificaciones marcadas como "on_exit" fuera de la app
        triggerOnExitNotifications()
    }

    private fun triggerOnExitNotifications() {
        val raw = runCatching {
            resources.openRawResource(R.raw.offline_notifications).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            if (item.optBoolean("enabled", true) && item.optString("triggerType") == "on_exit") {
                val delayMs = item.optLong("delaySeconds", 5) * 1000L
                OfflineNotificationReceiver.schedule(
                    context = this,
                    id = item.optString("id", "exit_$i").hashCode(),
                    title = item.optString("title", "LoboGotchi — Cuida a tu Lobo"),
                    body = item.optString("body", "App minimizada"),
                    triggerAtMillis = System.currentTimeMillis() + delayMs,
                    exact = true,
                    vibrate = item.optBoolean("vibrate", true)
                )
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (this::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }
}
