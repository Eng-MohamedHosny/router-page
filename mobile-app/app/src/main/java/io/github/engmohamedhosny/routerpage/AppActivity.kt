package io.github.engmohamedhosny.routerpage

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import io.github.engmohamedhosny.routerpage.ui.app.AppController
import io.github.engmohamedhosny.routerpage.ui.app.AppHost
import io.github.engmohamedhosny.routerpage.ui.app.AppRoot
import io.github.engmohamedhosny.routerpage.web.RouterWebView

/**
 * The app: splash, onboarding, the tabs and every screen around them. Debug builds accept a few
 * test extras (see [applyDebugExtras]); release builds ignore the intent, so no other app can steer
 * it. [MainActivity] stays as the non-launcher debug screen of the instrumented tests.
 */
class AppActivity : ComponentActivity(), AppHost {

    private lateinit var controller: AppController
    private var onPicked: ((Int, Intent?) -> Unit)? = null
    private var darkBars: Boolean? = null

    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = onPicked
        onPicked = null
        callback?.invoke(result.resultCode, result.data)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // the splash theme was only for the launch window
        setTheme(R.style.Theme_RouterPage_App)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)

        // exclude the Activity window from Autofill / Content Capture before creating any WebView
        RouterWebView.disableAutofillAndContentCapture(window.decorView)

        controller = AppController(this, application as App, lifecycleScope, this)
        applyDebugSwitches(intent)
        controller.start()
        setContent { AppRoot(controller, onDarkChanged = ::styleSystemBars) }
        // a recreated activity (locale, density) does not replay the splash
        if (savedInstanceState != null) controller.splashFinished() else applyDebugExtras(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        applyDebugSwitches(intent)
        applyDebugExtras(intent)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::controller.isInitialized) controller.trimMemory(level)
    }

    override fun onDestroy() {
        controller.destroy()
        super.onDestroy()
    }

    override fun pick(intent: Intent, onResult: (resultCode: Int, data: Intent?) -> Unit): Boolean {
        // one picker at a time: the earlier question counts as cancelled
        onPicked?.invoke(RESULT_CANCELED, null)
        onPicked = onResult
        return try {
            picker.launch(intent)
            true
        } catch (_: ActivityNotFoundException) {
            onPicked = null
            false
        }
    }

    override fun startExternal(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    override fun leave() {
        moveTaskToBack(true)
    }

    /** The system bar icons follow the app's theme, not the phone's. */
    private fun styleSystemBars(dark: Boolean) {
        if (darkBars == dark) return
        darkBars = dark
        val style = if (dark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    private fun applyDebugSwitches(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        if (intent.hasExtra("rp.allowLoopback")) {
            (application as App).transport.scope.allowLoopback = intent.getBooleanExtra("rp.allowLoopback", false)
        }
        if (intent.hasExtra("rp.directDial")) controller.directDial = intent.getBooleanExtra("rp.directDial", false)
    }

    /**
     * Debug builds only: `url` opens an address at once (no saved router, so no sign-in);
     * `rp.directDial` and `rp.allowLoopback` as on [MainActivity].
     */
    private fun applyDebugExtras(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        val address = intent.getStringExtra("url") ?: return
        controller.splashFinished()
        controller.openTyped(address)
    }
}
