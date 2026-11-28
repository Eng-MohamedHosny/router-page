package io.github.engmohamedhosny.routerpage.web

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Removes every trace of the previous router session (plan §5). Runs at startup (awaited before
 * the first load, which also covers a process killed without any exit hook) and on router close or
 * switch.
 */
object SessionWipe {
    suspend fun run(context: Context, webView: WebView) = withContext(Dispatchers.Main) {
        val cookies = CookieManager.getInstance()
        suspendCancellableCoroutine { continuation ->
            cookies.removeAllCookies { continuation.resume(Unit) }
        }
        cookies.flush()
        WebStorage.getInstance().deleteAllData()
        WebViewDatabase.getInstance(context).apply {
            clearHttpAuthUsernamePassword()
            @Suppress("DEPRECATION")
            clearFormData()
        }
        webView.clearCache(true)
        webView.clearHistory()
        webView.clearSslPreferences()
    }
}
