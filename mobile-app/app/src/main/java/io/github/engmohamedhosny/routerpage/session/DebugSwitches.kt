package io.github.engmohamedhosny.routerpage.session

import android.content.Intent
import io.github.engmohamedhosny.routerpage.BuildConfig
import io.github.engmohamedhosny.routerpage.RouterTransport

/** The transport's test switches from intent extras. Debug builds only. */
object DebugSwitches {
    /**
     * `rp.allowLoopback` puts loopback in scope; `rp.directDial` dials without the bound network
     * (emulators).
     *
     * @param onlyNamed leave a switch as it is when the intent does not name it
     */
    fun apply(transport: RouterTransport, intent: Intent, onlyNamed: Boolean) {
        if (!BuildConfig.DEBUG) return
        if (!onlyNamed || intent.hasExtra("rp.allowLoopback")) {
            transport.scope.allowLoopback = intent.getBooleanExtra("rp.allowLoopback", false)
        }
        if (!onlyNamed || intent.hasExtra("rp.directDial")) {
            transport.directDial = intent.getBooleanExtra("rp.directDial", false)
        }
    }
}
