package com.droidhtml.lobogotchicuidaatulobocachorro

import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.abs

/**
 * Servicio flotante Shimeji compatible con 3 modos:
 * - sprites: carga archivos PNG/GIF/SVG desde assets/www/...
 * - canvas-webview: mini ventana transparente ejecutando el <canvas> en vivo de la app
 * - canvas-snapshot: muestra la última captura PNG del <canvas> (filesDir/shimeji_snapshot.png)
 */
class ShimejiOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var container: FrameLayout? = null
    private var imageView: ImageView? = null
    private var svgWebView: WebView? = null
    private val handler = Handler(Looper.getMainLooper())

    private var screenW = 1080
    private var screenH = 2200
    private var currentState = "idle"
    private var dir = 1
    private var isDragging = false

    private val overlayMode = "canvas-snapshot"
    private lateinit var overlayAssetLoader: WebViewAssetLoader

    // Mapa real de sprites detectados en tu HTML app
    private val appSpriteMap = mapOf(
        "idle" to "www/shimeji/idle.svg"
    )

    private val spriteSizePx: Int
        get() = (78 * resources.displayMetrics.density).toInt()

    private val physicsLoop = object : Runnable {
        override fun run() {
            val view = container ?: return
            if (!isDragging) {
                val maxX = (screenW - spriteSizePx).coerceAtLeast(0)
                val maxY = (screenH - spriteSizePx - 120).coerceAtLeast(0)

                // Gravedad hacia el borde inferior de la pantalla
                if (true && params.y < maxY) {
                    params.y = (params.y + 18).coerceAtMost(maxY)
                    applySpriteState("fall")
                } else {
                    // Caminata autónoma sobre el escritorio / otras apps
                    params.x += dir * 8
                    if (params.x <= 0) {
                        params.x = 0
                        dir = 1
                    } else if (params.x >= maxX) {
                        params.x = maxX
                        dir = -1
                    }
                    view.scaleX = if (dir >= 0) 1f else -1f
                    applySpriteState("walk")
                }
                runCatching { windowManager.updateViewLayout(view, params) }
            }
            handler.postDelayed(this, 45L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        startForeground(1042, buildServiceNotification())
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        screenW = metrics.widthPixels
        screenH = metrics.heightPixels

        mountOverlayView()
        handler.post(physicsLoop)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SET_STATE -> {
                val requested = intent.getStringExtra(EXTRA_STATE) ?: "idle"
                applySpriteState(requested)
            }
            ACTION_RELOAD_SNAPSHOT -> {
                applySpriteState(currentState, forceReload = true)
            }
        }
        return START_STICKY
    }

    @SuppressLint("ClickableViewAccessibility", "SetJavaScriptEnabled")
    private fun mountOverlayView() {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        params = WindowManager.LayoutParams(
            spriteSizePx,
            spriteSizePx,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenW - spriteSizePx) / 2
            y = (screenH - spriteSizePx - 140).coerceAtLeast(100)
        }

        container = FrameLayout(this).apply {
            alpha = 1.00f
            setBackgroundColor(Color.TRANSPARENT)
        }

        imageView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
        }

        overlayAssetLoader = WebViewAssetLoader.Builder()
            .setDomain("appassets.androidplatform.net")
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        svgWebView = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            settings.javaScriptEnabled = overlayMode == "canvas-webview"
            settings.domStorageEnabled = overlayMode == "canvas-webview"
            settings.allowFileAccess = true
            settings.cacheMode = WebSettings.LOAD_CACHE_ONLY
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? {
                    val localResponse = overlayAssetLoader.shouldInterceptRequest(request.url)
                    if (localResponse != null) return localResponse
                    if (true && request.url.host != "appassets.androidplatform.net") {
                        return WebResourceResponse("text/plain", "UTF-8", 204, "Offline Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (overlayMode == "canvas-webview") {
                        // Aísla visualmente el <canvas> principal sobre fondo transparente
                        view?.evaluateJavascript(
                            """
                            (function(){
                              window.__DROID_OVERLAY_MODE__ = true;
                              document.documentElement.style.background = 'transparent';
                              document.body.style.background = 'transparent';
                              document.body.style.margin = '0';
                              document.body.style.overflow = 'hidden';
                              const canvases = Array.from(document.querySelectorAll('canvas'));
                              if (canvases.length) {
                                const main = canvases.sort((a,b)=>(b.width*b.height)-(a.width*a.height))[0];
                                Array.from(document.body.children).forEach(el => {
                                  if (!el.contains(main) && el !== main) el.style.display = 'none';
                                });
                                main.style.cssText = 'position:fixed;inset:0;width:100vw;height:100vh;object-fit:contain;background:transparent;pointer-events:none;';
                              }
                            })();
                            """.trimIndent(),
                            null
                        )
                    }
                }
            }
        }

        container?.addView(imageView)
        container?.addView(svgWebView)
        if (overlayMode == "canvas-webview") {
            imageView?.visibility = View.GONE
            svgWebView?.visibility = View.VISIBLE
            svgWebView?.loadUrl("https://appassets.androidplatform.net/assets/www/index (1).html?droid_overlay=1")
        } else {
            applySpriteState("idle")
        }

        if (true) {
            var initialX = 0
            var initialY = 0
            var touchX = 0f
            var touchY = 0f
            container?.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        touchX = event.rawX
                        touchY = event.rawY
                        isDragging = true
                        applySpriteState("drag")
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = initialX + (event.rawX - touchX).toInt()
                        params.y = initialY + (event.rawY - touchY).toInt()
                        runCatching { windowManager.updateViewLayout(container, params) }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        isDragging = false
                        if (abs(event.rawX - touchX) < 12 && abs(event.rawY - touchY) < 12) {
                            // Toque corto abre la app
                            packageManager.getLaunchIntentForPackage(packageName)?.let {
                                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                startActivity(it)
                            }
                        }
                        applySpriteState("fall")
                        true
                    }
                    else -> false
                }
            }
        }

        windowManager.addView(container, params)
    }

    /**
     * Busca el sprite del estado solicitado dentro de los propios assets de la app HTML.
     */
    private fun resolveSpriteAssetPath(state: String): String {
        val runtimeOverride = getSharedPreferences("shimeji_prefs", Context.MODE_PRIVATE)
            .getString("runtime_sprite_path", null)

        val direct = appSpriteMap[state]
        if (direct != null) return direct
        if (!runtimeOverride.isNullOrBlank() && true) {
            return "www/$runtimeOverride"
        }
        return appSpriteMap["idle"] ?: appSpriteMap.values.firstOrNull() ?: "www/shimeji/idle.svg"
    }

    private fun applySpriteState(state: String, forceReload: Boolean = false) {
        if (overlayMode == "canvas-webview") {
            currentState = state
            return
        }
        if (!forceReload && currentState == state && imageView?.drawable != null) return
        currentState = state

        // Modo captura PNG desde <canvas> (canvas.toDataURL)
        val snapshotFile = File(filesDir, "shimeji_snapshot.png")
        if (overlayMode == "canvas-snapshot") {
            svgWebView?.visibility = View.GONE
            imageView?.visibility = View.VISIBLE
            if (snapshotFile.exists()) {
                runCatching {
                    val bmp = BitmapFactory.decodeFile(snapshotFile.absolutePath)
                    if (bmp != null) imageView?.setImageBitmap(bmp)
                }
            }
            return
        }

        val assetPath = resolveSpriteAssetPath(state)

        if (assetPath.endsWith(".svg", true) || assetPath.endsWith(".gif", true)) {
            imageView?.visibility = View.GONE
            svgWebView?.visibility = View.VISIBLE
            val html = """
                <html><body style="margin:0;padding:0;background:transparent;overflow:hidden;display:flex;align-items:center;justify-content:center;width:100vw;height:100vh;">
                <img src="file:///android_asset/$assetPath" style="width:100%;height:100%;object-fit:contain;" />
                </body></html>
            """.trimIndent()
            svgWebView?.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
        } else {
            svgWebView?.visibility = View.GONE
            imageView?.visibility = View.VISIBLE
            runCatching {
                assets.open(assetPath).use { stream ->
                    imageView?.setImageBitmap(BitmapFactory.decodeStream(stream))
                }
            }
        }
    }

    private fun buildServiceNotification(): Notification {
        return NotificationCompat.Builder(this, "shimeji_service")
            .setContentTitle("LoboGotchi — Cuida a tu Lobo · Shimeji activo")
            .setContentText("Sprite flotante ejecutándose sin Internet.")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacks(physicsLoop)
        container?.let { runCatching { windowManager.removeView(it) } }
        super.onDestroy()
    }

    companion object {
        const val ACTION_SET_STATE = "com.droidhtml.lobogotchicuidaatulobocachorro.SHIMEJI_SET_STATE"
        const val ACTION_RELOAD_SNAPSHOT = "com.droidhtml.lobogotchicuidaatulobocachorro.SHIMEJI_RELOAD_SNAPSHOT"
        const val EXTRA_STATE = "state"

        fun start(context: Context) {
            val intent = Intent(context, ShimejiOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ShimejiOverlayService::class.java))
        }

        fun sendAction(context: Context, action: String, state: String) {
            val intent = Intent(context, ShimejiOverlayService::class.java).apply {
                this.action = action
                putExtra(EXTRA_STATE, state)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
