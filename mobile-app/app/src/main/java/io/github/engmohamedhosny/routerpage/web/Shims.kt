package io.github.engmohamedhosny.routerpage.web

import android.content.Context
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.engmohamedhosny.routerpage.RpLog

/**
 * Loads `assets/compat/ie-shims.js` and injects it into every router WebView (main and child) at
 * document start (plan §6). Falls back to `evaluateJavascript` at `onPageStarted` on WebViews
 * lacking `DOCUMENT_START_SCRIPT`.
 */
object Shims {
    private const val ASSET_PATH = "compat/ie-shims.js"

    @Volatile
    private var cachedScript: String? = null

    fun script(context: Context): String? {
        cachedScript?.let { return it }
        val loaded = try {
            context.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            RpLog.event("shims.missing")
            null
        }
        if (loaded != null) cachedScript = loaded
        return loaded
    }

    /**
     * Installs document-start shims on [webView]. Returns a [ScriptHandler] when document-start
     * injection was registered, or `null` when the caller should fall back to [injectFallback] on
     * `onPageStarted`.
     */
    fun install(context: Context, webView: WebView): ScriptHandler? {
        val js = script(context) ?: return null
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            RpLog.event("shims.fallback_mode")
            return null
        }
        return try {
            WebViewCompat.addDocumentStartJavaScript(webView, js, setOf("*"))
        } catch (_: Exception) {
            RpLog.event("shims.install_failed")
            null
        }
    }

    /** Best-effort fallback for WebViews without `DOCUMENT_START_SCRIPT`. */
    fun injectFallback(context: Context, webView: WebView) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val js = script(context) ?: return
        webView.evaluateJavascript(js, null)
    }
}
