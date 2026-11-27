package io.github.engmohamedhosny.routerpage

import android.util.Log

/**
 * One log tag for the whole app. Nothing here may ever receive a password or the proxy credential.
 * URLs go through redactUrl first. Page titles and the page console are page content: debug only.
 *
 * TODO(M1): trim what release builds log and feed the diagnostics sheet from here.
 */
object RpLog {
    const val TAG = "RouterPage"

    fun i(message: String) {
        Log.i(TAG, message)
    }

    fun debug(message: () -> String) {
        if (BuildConfig.DEBUG) Log.d(TAG, message())
    }
}
