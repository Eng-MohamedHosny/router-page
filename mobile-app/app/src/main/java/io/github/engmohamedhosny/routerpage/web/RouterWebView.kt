package io.github.engmohamedhosny.routerpage.web

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Message
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.RpLog
import java.io.ByteArrayInputStream

/**
 * Hardened WebView settings for router pages (plan §5, §16.4).
 *
 * There is deliberately no `addJavascriptInterface` anywhere in the app.
 */
object RouterWebView {

    /**
     * Creates a [HardenedWebView] inflated with `importantForAutofill="noExcludeDescendants"` and
     * `importantForContentCapture="noExcludeDescendants"` already present in its attributes before
     * `AwContents` initialises, then applies all hardened settings.
     */
    fun create(context: Context): WebView {
        val webView = LayoutInflater.from(context).inflate(R.layout.router_web_view, null) as WebView
        configure(webView)
        return webView
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(webView: WebView) {
        // Without explicit MATCH_PARENT, a WebView inside Compose's AndroidView counts as
        // wrap-content: Chromium then lays out a zero-height viewport and framesets and
        // height:100% pages (common in router UIs) render blank.
        webView.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            setGeolocationEnabled(false)
            @Suppress("DEPRECATION")
            saveFormData = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // Router pages are laid out for a desktop-width screen.
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            // Support router popups (plan §5, §16.4); onCreateWindow caps open children at 2.
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
        }
        configureWebSettingsCompat(webView.settings)
        disableAutofillAndContentCapture(webView)
        blockServiceWorkers()
    }

    /**
     * Disables Android Autofill (API 26+) and Content Capture (API 30+) on [view] and all of its
     * descendants. Call on the Activity's decorView before instantiating WebView as well as on
     * every WebView instance so form-field classification / content-capture does not trigger.
     */
    fun disableAutofillAndContentCapture(view: View) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view.importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        }
    }

    /** Immediate empty 403 response for pre-filtered and service-worker requests. */
    fun forbiddenResponse(errorCode: String = "out-of-scope"): WebResourceResponse =
        WebResourceResponse(
            "text/plain",
            "utf-8",
            403,
            "Forbidden",
            mapOf(RouterError.HEADER_NAME to errorCode),
            ByteArrayInputStream(ByteArray(0)),
        )

    /** Detaches [webView] from its parent and destroys it cleanly. */
    fun destroySafely(webView: WebView) {
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.onPause()
        webView.removeAllViews()
        webView.destroy()
    }

    @androidx.annotation.OptIn(markerClass = [WebSettingsCompat.ExperimentalSpeculativeLoading::class])
    private fun configureWebSettingsCompat(settings: WebSettings) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
            WebSettingsCompat.setSafeBrowsingEnabled(settings, false)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ATTRIBUTION_REGISTRATION_BEHAVIOR)) {
            WebSettingsCompat.setAttributionRegistrationBehavior(
                settings,
                WebSettingsCompat.ATTRIBUTION_BEHAVIOR_DISABLED,
            )
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SPECULATIVE_LOADING)) {
            WebSettingsCompat.setSpeculativeLoadingStatus(
                settings,
                WebSettingsCompat.SPECULATIVE_LOADING_DISABLED,
            )
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.PAYMENT_REQUEST)) {
            WebSettingsCompat.setPaymentRequestEnabled(settings, false)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) {
            WebSettingsCompat.setWebAuthenticationSupport(
                settings,
                WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_NONE,
            )
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ENTERPRISE_AUTHENTICATION_APP_LINK_POLICY)) {
            WebSettingsCompat.setEnterpriseAuthenticationAppLinkPolicyEnabled(settings, false)
        }
    }

    private fun blockServiceWorkers() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)) return
        val controller = ServiceWorkerControllerCompat.getInstance()
        controller.setServiceWorkerClient(object : ServiceWorkerClientCompat() {
            override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse {
                RpLog.event("sw.blocked") { "service worker blocked ${redactUrl(request.url.toString())}" }
                return forbiddenResponse()
            }
        })
        val settings = controller.serviceWorkerWebSettings
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BLOCK_NETWORK_LOADS)) {
            settings.blockNetworkLoads = true
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_FILE_ACCESS)) {
            settings.allowFileAccess = false
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_CONTENT_ACCESS)) {
            settings.allowContentAccess = false
        }
    }

    /**
     * Denies all permissions, handles `window.open` / `window.close` child windows, reports load
     * progress, hands file inputs to [onFileChooser], and mirrors the page console to logcat in
     * debug builds only.
     */
    class Chrome(
        private val onCreateChildWindow: () -> WebView? = { null },
        private val onCloseChildWindow: (WebView) -> Unit = {},
        private val onProgress: (WebView, Int) -> Unit = { _, _ -> },
        /** True when the callback will be answered; false leaves it to WebView (nothing happens). */
        private val onFileChooser: (ValueCallback<Array<Uri>>, FileChooserParams) -> Boolean = { _, _ -> false },
    ) : WebChromeClient() {

        override fun onProgressChanged(view: WebView, newProgress: Int) = onProgress(view, newProgress)

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ): Boolean = onFileChooser(filePathCallback, fileChooserParams)

        override fun onPermissionRequest(request: PermissionRequest) = request.deny()

        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback) =
            callback.invoke(origin, false, false)

        override fun onCreateWindow(
            view: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?,
        ): Boolean {
            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
            val child = onCreateChildWindow() ?: return false
            transport.webView = child
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) {
            onCloseChildWindow(window)
        }

        override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
            RpLog.debug { "console: ${consoleMessage.message().take(600)}" }
            return true
        }
    }
}
