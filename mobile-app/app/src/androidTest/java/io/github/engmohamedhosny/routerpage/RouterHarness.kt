package io.github.engmohamedhosny.routerpage

import android.content.Intent
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/**
 * Drives the debug app on an emulator. The routers are the JVM mocks on the dev PC
 * (`SignInMockMain`), reached at 10.0.2.2.
 *
 * Instrumentation arguments: `directDial` (default true: dial without the bound Wi-Fi network).
 */
class RouterHarness {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val arguments = InstrumentationRegistry.getArguments()
    val device: UiDevice = UiDevice.getInstance(instrumentation)
    val app = instrumentation.targetContext.applicationContext as App

    lateinit var scenario: ActivityScenario<MainActivity>
        private set

    fun launch(url: String? = null) {
        prepareDevice()
        val intent = Intent(app, MainActivity::class.java)
            .putExtra("rp.directDial", arguments.getString("directDial", "true").toBoolean())
        if (url != null) intent.putExtra("url", url)
        scenario = ActivityScenario.launch(intent)
        dismissForeignSystemDialog()
    }

    private fun prepareDevice() {
        if (!device.isScreenOn) device.wakeUp()
        shell("wm dismiss-keyguard")
        dismissForeignSystemDialog()
    }

    /**
     * On slow/headless emulators, unrelated system processes (System UI, Pixel Launcher, GMS) can
     * pop an "isn't responding" modal in package `android`, which hides our app's windows from
     * UiAutomator. Dismiss those, but never hide an ANR/crash of Router Page itself.
     */
    private fun dismissForeignSystemDialog(): Boolean {
        val waitBtn = device.findObject(By.pkg("android").res("android:id/aerr_wait"))
        val closeBtn = device.findObject(By.pkg("android").res("android:id/aerr_close"))
        if (waitBtn == null && closeBtn == null) return false
        val title = device.findObject(By.pkg("android").res("android:id/alertTitle"))?.text.orEmpty()
        if (title.contains("Router Page", ignoreCase = true)) {
            screenshot("app-anr")
            throw AssertionError("App dialog on screen: $title")
        }
        (waitBtn ?: closeBtn)?.click()
        device.waitForIdle(2_000)
        return true
    }

    fun onActivity(block: (MainActivity) -> Unit) {
        scenario.onActivity(block)
    }

    fun <T> read(block: (MainActivity) -> T): T {
        var value: T? = null
        scenario.onActivity { value = block(it) }
        @Suppress("UNCHECKED_CAST")
        return value as T
    }

    /** Everything the sign-in engine said since the last [clearTrace]. */
    fun trace(): List<String> = read { it.signInTrace.toList() }

    fun clearTrace() = onActivity { it.signInTrace.clear() }

    /** Waits until the trace has an entry starting with [prefix] and returns it. */
    fun awaitTrace(prefix: String, timeoutMillis: Long = 60_000): String {
        await("trace '$prefix' (saw ${trace()})", timeoutMillis) { trace().any { it.startsWith(prefix) } }
        return trace().first { it.startsWith(prefix) }
    }

    fun await(what: String, timeoutMillis: Long = 30_000, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        while (!condition()) {
            if (SystemClock.elapsedRealtime() > deadline) {
                screenshot("timeout")
                throw AssertionError("timed out waiting for $what; ${runCatching { trace() }.getOrDefault(emptyList())}")
            }
            Thread.sleep(200)
        }
    }

    fun view(tag: String, timeoutMillis: Long = 20_000): UiObject2 {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        while (true) {
            val remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1L)
            device.wait(Until.findObject(By.res(tag)), minOf(remaining, 2_000L))?.let { return it }
            if (!device.isScreenOn) {
                device.wakeUp()
                shell("wm dismiss-keyguard")
            }
            dismissForeignSystemDialog()
            if (SystemClock.elapsedRealtime() >= deadline) {
                screenshot("missing")
                throw AssertionError("no view tagged $tag (pkg=${device.currentPackageName})")
            }
        }
    }

    fun shows(tag: String): Boolean {
        dismissForeignSystemDialog()
        return device.hasObject(By.res(tag))
    }

    fun click(tag: String) {
        view(tag).click()
        device.waitForIdle()
    }

    /**
     * Types into a password field without `UiObject2.setText`, which writes the text to logcat
     * and would spoil the check that the app never does.
     */
    fun typeSecret(tag: String, text: String) {
        view(tag)
        fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.viewIdResourceName == tag) return node
            return (0 until node.childCount).firstNotNullOfOrNull { find(node.getChild(it)) }
        }
        val node = find(instrumentation.uiAutomation.rootInActiveWindow) ?: throw AssertionError("no node tagged $tag")
        val arguments = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        check(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) { "could not type into $tag" }
        device.waitForIdle()
    }

    /** Kept on the device for the runner script to pull. */
    fun screenshot(name: String) {
        shell("screencap -p /data/local/tmp/rp-$name.png")
    }

    fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .use { it.readBytes().toString(Charsets.UTF_8) }

    /** Finds the live router WebView inside [activity] without touching activity internals. */
    fun findWebView(activity: MainActivity): WebView? {
        fun search(view: View): WebView? {
            if (view is WebView) return view
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    search(view.getChildAt(i))?.let { return it }
                }
            }
            return null
        }
        return search(activity.window.decorView)
    }

    fun webViewTitle(): String? = read { findWebView(it)?.title }

    fun webViewUrl(): String? = read { findWebView(it)?.url }

    companion object {
        const val MOCK_HOST = "10.0.2.2"
        const val HG531 = "$MOCK_HOST:18600"
        const val ZYXEL = "$MOCK_HOST:18601"
        const val PLAIN = "$MOCK_HOST:18602"
        const val BASIC = "$MOCK_HOST:18603"
        const val BASIC_BAD = "$MOCK_HOST:18604"
        const val BASIC_PLAIN = "$MOCK_HOST:18605"
        const val DIGEST = "$MOCK_HOST:18606"
        const val DIGEST_PLAIN = "$MOCK_HOST:18607"
        const val BASIC_KEEP_ALIVE = "$MOCK_HOST:18608"
        const val BASIC_ALT_PORT = "$MOCK_HOST:18610"
        private const val CONTROL = "http://$MOCK_HOST:18609"

        /** The mock's control port, reached directly: not through the app's proxy. */
        fun control(path: String): String {
            val connection = URL(CONTROL + path).openConnection(Proxy.NO_PROXY) as HttpURLConnection
            connection.connectTimeout = 5_000
            connection.readTimeout = 10_000
            return try {
                connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            } finally {
                connection.disconnect()
            }
        }

        /** Credentials the mock [name] has received: all of them, and those without encryption. */
        fun attempts(name: String): Pair<Int, Int> {
            val line = control("/stats").lines().first { it.startsWith("$name=") }
            val (all, plain) = line.substringAfter('=').split('/')
            return all.toInt() to plain.toInt()
        }
    }
}
