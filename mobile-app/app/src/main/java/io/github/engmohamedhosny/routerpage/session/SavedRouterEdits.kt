package io.github.engmohamedhosny.routerpage.session

import io.github.engmohamedhosny.routerpage.signin.RouterRepository
import io.github.engmohamedhosny.routerpage.signin.SaveResult

/**
 * Changes to saved routers. Whatever changes what may be sent first ends the opens of that router,
 * through [endSessionsOf], and takes back the HTTP auth of its address (plan §18) with
 * [disarm].
 */
class SavedRouterEdits(
    private val routers: RouterRepository,
    private val disarm: (host: String) -> Unit,
    private val endSessionsOf: (routerId: String) -> Unit,
) {
    sealed interface Outcome {
        /** "Remember sign-in" is newly on, with no password: nothing was done */
        data object PasswordMissing : Outcome

        data class Done(val result: SaveResult) : Outcome
    }

    /**
     * Adds ([id] null) or updates a router. An empty [password] keeps the saved one; [remember] off
     * forgets it. [password] is zeroed before this returns.
     */
    fun save(
        id: String?,
        name: String,
        address: String,
        user: String,
        remember: Boolean,
        password: CharArray,
    ): Outcome {
        try {
            val old = id?.let(routers::get)
            if (remember && old?.hasPassword != true && password.isEmpty()) return Outcome.PasswordMissing
            val kept = password.takeIf { remember }
            // editing an open router may change what is sent: those opens end here
            val changed = old != null && (
                old.address != address.trim() || old.user != user ||
                    password.isNotEmpty() || remember != old.hasPassword
                )
            if (id != null && changed) release(id)
            val result = if (id == null) {
                routers.add(name, address, user, kept)
            } else {
                // validated first, so that a bad edit does not cost the saved sign-in
                val checked = routers.update(id, name, address, user, kept)
                if (checked is SaveResult.Saved && !remember) routers.forgetSignIn(id)
                checked
            }
            return Outcome.Done(result)
        } finally {
            password.fill('\u0000')
        }
    }

    fun forgetSignIn(id: String) {
        release(id)
        routers.forgetSignIn(id)
    }

    fun remove(id: String) {
        release(id)
        routers.remove(id)
    }

    private fun release(id: String) {
        endSessionsOf(id)
        // also with no tab of it open: another one may share the address
        routers.get(id)?.parsedAddress?.host?.let(disarm)
    }
}
