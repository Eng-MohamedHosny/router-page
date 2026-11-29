package io.github.engmohamedhosny.routerpage.ui.components

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import io.github.engmohamedhosny.routerpage.BuildConfig
import io.github.engmohamedhosny.routerpage.RpLog
import io.github.engmohamedhosny.routerpage.web.HardenedWebView
import io.github.engmohamedhosny.routerpage.web.RouterWebView

/** Whether this phone shows the 3D router, or a still picture of a router in its place. */
object Router3DSupport {
    /** Set for the rest of the process when the page finds no WebGL, or keeps failing. */
    var unavailable by mutableStateOf(false)
        internal set

    /** The 3D router costs about 130 MB: phones with less than this keep that for the router pages. */
    internal const val MIN_TOTAL_MEMORY = 3L shl 30

    /**
     * Debug builds only, to see the still path on any phone:
     * `adb shell setprop log.tag.RpStill3D VERBOSE`, then restart the app.
     */
    private const val FORCE_STILL_TAG = "RpStill3D"

    /** @param totalMemory the phone's memory in bytes (`MemoryInfo.totalMem`), 0 when not known */
    internal fun useStill(lowRamDevice: Boolean, totalMemory: Long, noWebGl: Boolean, forced: Boolean): Boolean =
        forced || lowRamDevice || noWebGl || totalMemory in 1 until MIN_TOTAL_MEMORY

    internal fun totalMemory(context: Context): Long {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0
        return ActivityManager.MemoryInfo().also(manager::getMemoryInfo).totalMem
    }

    internal fun stillForced(): Boolean = BuildConfig.DEBUG && Log.isLoggable(FORCE_STILL_TAG, Log.VERBOSE)
}

/** What the page is loaded with; another value loads it again. */
internal data class Router3DLook(val dark: Boolean, val still: Boolean, val model: Router3DModel = Router3DModel.Rezus)

/** The place of one [Router3DView] on screen, which the one WebView moves into. */
internal class Router3DSlot(activity: Activity) : FrameLayout(activity) {
    /** The router is drawn here, so the still under it can go. */
    var live by mutableStateOf(false)
    var onScreen = true
    /** The router is being flown in: 60 fps, held at its first pose. */
    var flying = false
    /** The WebView has drawn since it moved here. */
    var drawn = false
    var look = Router3DLook(dark = false, still = false)

    init {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    /** A drag that starts on the router turns it; the page around it must not scroll instead. */
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (live && event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        return false
    }
}

/**
 * The one 3D router of an activity: a locked-down WebView that draws it from the app's assets. The
 * newest [Router3DSlot] holds it, so the splash hands the very same view, already loaded, to the
 * start page. A moved view needs a frame or two to draw again: until it has, the slot keeps the
 * still of the router's first pose, which is where the splash held it. It stops drawing when nothing
 * shows it, and is destroyed shortly after the last slot has gone. Main thread only.
 */
internal class Router3DEngine private constructor(private val activity: Activity) {

    private val handler = Handler(Looper.getMainLooper())
    private val page = Router3DPage(activity.applicationContext.assets)
    private val slots = ArrayList<Router3DSlot>()
    private val destroyLater = Runnable { destroyWebView() }
    private val lifecycle = (activity as? LifecycleOwner)?.lifecycle

    private var web: WebView? = null
    private var look: Router3DLook? = null
    private var ready = false
    private var running = true
    private var boosted = false
    private var held = true
    private var started = lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) != false
    private var losses = 0

    private val observer = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_START -> {
                started = true
                refresh()
            }
            Lifecycle.Event.ON_STOP -> {
                started = false
                refresh()
            }
            Lifecycle.Event.ON_DESTROY -> close()
            else -> Unit
        }
    }

    init {
        lifecycle?.addObserver(observer)
    }

    fun claim(slot: Router3DSlot) {
        handler.removeCallbacks(destroyLater)
        slots.remove(slot)
        slots.add(slot)
        show()
    }

    fun release(slot: Router3DSlot) {
        slots.remove(slot)
        slot.live = false
        if (slots.isEmpty()) {
            // a moment's grace: the next screen's slot is claimed right after this one goes
            handler.postDelayed(destroyLater, HAND_OFF_MILLIS)
            refresh()
        } else {
            show()
        }
    }

    /** A slot moved on or off screen, or wants another frame rate. */
    fun changed() = refresh()

    private fun show() {
        val slot = slots.lastOrNull() ?: return
        if (Router3DSupport.unavailable) return
        val view = web ?: create() ?: return
        val moved = view.parent !== slot
        if (moved) {
            (view.parent as? ViewGroup)?.removeView(view)
            slot.drawn = false
            slot.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        if (look != slot.look) load(view, slot.look)
        refresh()
        if (moved) awaitDraw(view, slot)
    }

    /** Marks [slot] once the WebView's picture is on screen there. */
    private fun awaitDraw(view: WebView, slot: Router3DSlot) {
        view.postVisualStateCallback(
            0L,
            object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    // the callback comes before that draw: let one frame pass
                    view.postOnAnimation {
                        if (view !== web || view.parent !== slot) return@postOnAnimation
                        slot.drawn = true
                        refresh()
                    }
                }
            },
        )
    }

    private fun load(view: WebView, next: Router3DLook) {
        look = next
        ready = false
        boosted = false
        held = true
        view.loadUrl(Router3DPage.url(next.dark, next.still, next.model))
    }

    private fun refresh() {
        val top = slots.lastOrNull()
        slots.forEach { it.live = ready && it === top && it.drawn }
        val view = web ?: return
        val run = started && top != null && top.onScreen
        if (run != running) {
            running = run
            if (run) {
                view.onResume()
                view.script("R3D.resume()")
            } else {
                view.script("R3D.pause()")
                view.onPause()
            }
        }
        if (!ready || !run) return
        val boost = top?.flying == true
        if (boost != boosted) {
            boosted = boost
            view.script("R3D.boost($boost)")
        }
        // it turns only once it is seen to be live where it stays
        val hold = top == null || !top.live || top.flying
        if (hold != held) {
            held = hold
            view.script("R3D.hold($hold)")
        }
    }

    private fun WebView.script(call: String) = evaluateJavascript("window.R3D&&window.$call", null)

    private fun titleChanged(view: WebView, title: String) {
        if (view !== web) return
        when (title) {
            "r3d:ready" -> {
                ready = true
                refresh()
                slots.lastOrNull()?.let { if (!it.drawn) awaitDraw(view, it) }
            }
            "r3d:nowebgl", "r3d:error" -> giveUp(title)
            "r3d:lost" -> lost()
        }
    }

    private fun giveUp(why: String) {
        RpLog.i("3D router off: $why")
        Router3DSupport.unavailable = true
        handler.post { destroyWebView() }
    }

    /** The GPU context or the renderer went: start over, a few times at most. */
    private fun lost() {
        losses += 1
        if (losses > MAX_LOSSES) {
            giveUp("lost $losses times")
            return
        }
        // not from inside the WebView's own callback
        handler.post {
            destroyWebView()
            show()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(): WebView? = try {
        HardenedWebView(activity).apply {
            setBackgroundColor(Color.TRANSPARENT)
            with(settings) {
                // the page is the app's own; it needs no storage, no files and no network
                javaScriptEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                allowUniversalAccessFromFileURLs = false
                blockNetworkLoads = true
                domStorageEnabled = false
                cacheMode = WebSettings.LOAD_NO_CACHE
                setGeolocationEnabled(false)
                @Suppress("DEPRECATION")
                saveFormData = false
                setSupportZoom(false)
                builtInZoomControls = false
                setSupportMultipleWindows(false)
                javaScriptCanOpenWindowsAutomatically = false
                mediaPlaybackRequiresUserGesture = true
                // keeps the picture rastered while the view moves between screens
                offscreenPreRaster = true
            }
            RouterWebView.disableAutofillAndContentCapture(this)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFocusable = false
            isFocusableInTouchMode = false
            setOnLongClickListener { true }
            isLongClickable = false
            isHapticFeedbackEnabled = false
            webViewClient = Client()
            webChromeClient = Chrome()
        }.also {
            web = it
            look = null
            running = true
        }
    } catch (e: RuntimeException) {
        // no usable WebView on this phone
        giveUp("no WebView: ${e.javaClass.simpleName}")
        null
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
            page.respond(request.method, request.url)

        // the page goes nowhere
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

        // true: without it a dead renderer takes the whole app down
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view === web) lost()
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onReceivedTitle(view: WebView, title: String) = titleChanged(view, title)

        override fun onPermissionRequest(request: PermissionRequest) = request.deny()

        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
            RpLog.debug { "r3d console: ${message.message().take(300)}" }
            return true
        }
    }

    private fun destroyWebView() {
        handler.removeCallbacks(destroyLater)
        val view = web ?: return
        web = null
        look = null
        ready = false
        slots.forEach { it.live = false }
        (view.parent as? ViewGroup)?.removeView(view)
        view.stopLoading()
        view.destroy()
    }

    private fun close() {
        destroyWebView()
        handler.removeCallbacksAndMessages(null)
        lifecycle?.removeObserver(observer)
        slots.clear()
        if (current === this) current = null
    }

    companion object {
        private const val HAND_OFF_MILLIS = 400L
        private const val MAX_LOSSES = 3
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

        @SuppressLint("StaticFieldLeak") // dropped with its activity
        private var current: Router3DEngine? = null

        fun of(activity: Activity): Router3DEngine {
            current?.let { if (it.activity === activity) return it else it.close() }
            return Router3DEngine(activity).also { current = it }
        }
    }
}
