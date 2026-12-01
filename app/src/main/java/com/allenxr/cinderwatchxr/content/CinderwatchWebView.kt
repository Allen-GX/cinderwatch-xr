package com.allenxr.cinderwatchxr.content

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject

internal const val LOG_TAG = "CinderwatchXR"
private const val LOCAL_HOST = "cinderwatch.local"
private const val ENTRY_URL = "https://$LOCAL_HOST/index.html"

internal data class CinderwatchState(
    val wave: Int = 1,
    val lives: Int = 20,
    val gold: Int = 300,
    val slain: Int = 0,
    val phase: String = "play",
    val manual: Boolean = false,
    val paused: Boolean = false,
    val speed: Int = 1,
    val muted: Boolean = false,
    val audioReady: Boolean = false,
    val camManual: Boolean = false,
    val callable: Boolean = false,
    val biomeIndex: Int = 0,
    val biomeName: String = "Ashen Pass",
    val fps: String = "",
    val menuOpen: Boolean = false,
    val towers: Int = 0,
)

/**
 * Hardware-accelerated WebView tailored for PICO OS 6 Eye+Hand interaction.
 *
 * - Serves `assets/cinderwatch/` over a synthetic `https://cinderwatch.local/` origin so WebGL2,
 *   Web Audio API, and localStorage operate in a clean secure context with zero network traffic.
 * - Forwards PICO eye-gaze / hand-ray hover events (`ACTION_HOVER_ENTER/MOVE/EXIT`) and
 *   controller thumbstick scroll (`ACTION_SCROLL`) directly to `window.__cwXR` so hovering over
 *   tower pads, towers, and HUD plates always shows live range previews and the pixel reticle.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
internal class CinderwatchWebView(
    context: Context,
    private val onStateChanged: (CinderwatchState) -> Unit,
) : WebView(context) {

    private var lastHoverDispatchMs = 0L
    private var lastTelemetryLogMs = 0L

    init {
        setBackgroundColor(Color.parseColor("#020308"))
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
        isFocusable = true
        isFocusableInTouchMode = true
        isHovered = false
        overScrollMode = OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false

        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = false
            displayZoomControls = false
            setSupportZoom(false)
            cacheMode = WebSettings.LOAD_NO_CACHE
            allowFileAccess = false
            allowContentAccess = false
        }

        addJavascriptInterface(AndroidBridge(), "CinderwatchAndroid")

        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                val lvl = consoleMessage.messageLevel()
                val msg = "[JS:${consoleMessage.lineNumber()}] ${consoleMessage.message()}"
                if (lvl == ConsoleMessage.MessageLevel.ERROR) {
                    Log.e(LOG_TAG, msg)
                } else {
                    Log.i(LOG_TAG, msg)
                }
                return true
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                val uri = request.url ?: return null
                if (uri.host != LOCAL_HOST) return null
                val path = (uri.path ?: "/index.html").trimStart('/').ifEmpty { "index.html" }
                if (path == "favicon.ico") {
                    return WebResourceResponse("image/x-icon", null, 204, "No Content", emptyMap(), null)
                }
                return try {
                    val mime = when {
                        path.endsWith(".html") -> "text/html"
                        path.endsWith(".js") -> "application/javascript"
                        path.endsWith(".css") -> "text/css"
                        else -> "application/octet-stream"
                    }
                    val stream = context.assets.open("cinderwatch/$path")
                    WebResourceResponse(mime, "utf-8", stream)
                } catch (e: Exception) {
                    Log.e(LOG_TAG, "Asset intercept failed for $path", e)
                    null
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                Log.i(LOG_TAG, "Cinderwatch XR page loaded: $url")
            }
        }

        loadUrl(ENTRY_URL)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Ensure PICO Volume / Compose ancestors do not steal pinch-drag pan or two-hand zoom
                parent?.requestDisallowInterceptTouchEvent(true)
                requestFocus()
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE -> {
                val now = SystemClock.uptimeMillis()
                if (width > 0 && height > 0 && now - lastHoverDispatchMs >= 16L) {
                    lastHoverDispatchMs = now
                    val nx = (event.x / width.toFloat()).coerceIn(0f, 1f)
                    val ny = (event.y / height.toFloat()).coerceIn(0f, 1f)
                    evaluateJavascript("window.__cwXR&&window.__cwXR.hover($nx,$ny);", null)
                }
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                evaluateJavascript("window.__cwXR&&window.__cwXR.leave();", null)
            }
            MotionEvent.ACTION_SCROLL -> {
                if (event.source and InputDevice.SOURCE_CLASS_POINTER != 0 ||
                    event.source and InputDevice.SOURCE_CLASS_JOYSTICK != 0
                ) {
                    val vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                    if (vScroll != 0f) {
                        evaluateJavascript("window.__cwXR&&window.__cwXR.zoomScroll($vScroll);", null)
                        return true
                    }
                }
            }
        }
        return super.onGenericMotionEvent(event)
    }

    fun runCommand(jsCall: String) {
        post {
            evaluateJavascript("window.__cwXR&&window.__cwXR.$jsCall;", null)
        }
    }

    private inner class AndroidBridge {
        @JavascriptInterface
        fun onState(json: String) {
            try {
                val o = JSONObject(json)
                val parsed = CinderwatchState(
                    wave = o.optInt("wave", 1),
                    lives = o.optInt("lives", 20),
                    gold = o.optInt("gold", 300),
                    slain = o.optInt("slain", 0),
                    phase = o.optString("phase", "play"),
                    manual = o.optBoolean("manual", false),
                    paused = o.optBoolean("paused", false),
                    speed = o.optInt("speed", 1),
                    muted = o.optBoolean("muted", false),
                    audioReady = o.optBoolean("audioReady", false),
                    camManual = o.optBoolean("camManual", false),
                    callable = o.optBoolean("callable", false),
                    biomeIndex = o.optInt("biomeIndex", 0),
                    biomeName = o.optString("biomeName", "Ashen Pass"),
                    fps = o.optString("fps", ""),
                    menuOpen = o.optBoolean("menuOpen", false),
                    towers = o.optInt("towers", 0),
                )
                val now = SystemClock.uptimeMillis()
                if (now - lastTelemetryLogMs >= 5000L) {
                    lastTelemetryLogMs = now
                    Log.i(
                        LOG_TAG,
                        "[State] biome=${parsed.biomeName} wave=${parsed.wave} lives=${parsed.lives} gold=${parsed.gold} slain=${parsed.slain} towers=${parsed.towers} manual=${parsed.manual} audioReady=${parsed.audioReady} fps='${parsed.fps}'"
                    )
                }
                post { onStateChanged(parsed) }
            } catch (e: Exception) {
                Log.w(LOG_TAG, "Failed to parse state JSON", e)
            }
        }
    }
}
