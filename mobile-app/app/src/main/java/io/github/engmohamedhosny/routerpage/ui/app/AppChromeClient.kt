package io.github.engmohamedhosny.routerpage.ui.app

import android.net.Uri
import android.os.Message
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import io.github.engmohamedhosny.routerpage.web.RouterWebView

/**
 * [RouterWebView.Chrome] plus what it has no hooks for: load progress and the file chooser. Every
 * policy decision is still the hardened client's.
 */
class AppChromeClient(
    onCreateChildWindow: () -> WebView?,
    onCloseChildWindow: (WebView) -> Unit,
    private val onProgress: (WebView, Int) -> Unit,
    private val onFileChooser: (ValueCallback<Array<Uri>>, FileChooserParams) -> Boolean,
) : WebChromeClient() {

    private val policy = RouterWebView.Chrome(onCreateChildWindow, onCloseChildWindow)

    override fun onPermissionRequest(request: PermissionRequest) = policy.onPermissionRequest(request)

    override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback) =
        policy.onGeolocationPermissionsShowPrompt(origin, callback)

    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean =
        policy.onCreateWindow(view, isDialog, isUserGesture, resultMsg)

    override fun onCloseWindow(window: WebView) = policy.onCloseWindow(window)

    override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean = policy.onConsoleMessage(consoleMessage)

    override fun onProgressChanged(view: WebView, newProgress: Int) = onProgress(view, newProgress)

    override fun onShowFileChooser(
        webView: WebView,
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: FileChooserParams,
    ): Boolean = onFileChooser(filePathCallback, fileChooserParams)
}
