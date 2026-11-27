package io.github.engmohamedhosny.routerpage.web

import android.content.Context
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.ViewStructure
import android.webkit.WebView
import androidx.annotation.RequiresApi

/**
 * WebView subclass that excludes itself and its virtual DOM tree from Android Autofill (API 26+)
 * and Content Capture (API 30+) from the very start of construction, before `AwContents` attaches.
 */
class HardenedWebView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.webViewStyle,
) : WebView(context, attrs, defStyleAttr) {

    @RequiresApi(Build.VERSION_CODES.O)
    override fun getImportantForAutofill(): Int = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS

    @RequiresApi(Build.VERSION_CODES.R)
    override fun getImportantForContentCapture(): Int = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS

    override fun onProvideAutofillVirtualStructure(structure: ViewStructure?, flags: Int) {
        // Deliberately do not expose router login DOM fields to any Autofill service.
    }
}
