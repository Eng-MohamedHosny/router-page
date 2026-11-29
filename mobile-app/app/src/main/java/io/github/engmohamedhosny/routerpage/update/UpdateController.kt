package io.github.engmohamedhosny.routerpage.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What the update notifier remembers. */
interface UpdateStore {
    /** The "Check for updates" switch. */
    var checkUpdates: Boolean

    /** When GitHub was last asked, in epoch milliseconds; 0 for never. */
    var lastUpdateCheck: Long

    /** The versionCode answered with "Later"; 0 for none. */
    var skippedUpdate: Int
}

/** When the app asks by itself, and what it then shows. */
object UpdateSchedule {
    const val INTERVAL_MS = 24L * 60 * 60 * 1000

    fun isDue(enabled: Boolean, lastCheck: Long, now: Long): Boolean = enabled &&
        // a last check in the future means the clock was set back: do not wait it out
        (lastCheck == 0L || now < lastCheck || now - lastCheck >= INTERVAL_MS)

    fun shouldOffer(info: UpdateInfo, skippedVersionCode: Int): Boolean = info.versionCode != skippedVersionCode
}

/** The notifier behind the screens: when to check, and the update to tell the user about. Main thread only. */
class UpdateController(
    private val store: UpdateStore,
    private val scope: CoroutineScope,
    private val check: suspend () -> UpdateResult,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** The update to show, or null. */
    var offer by mutableStateOf<UpdateInfo?>(null)
        private set

    private var automatic: Job? = null
    private var asked: Job? = null

    var enabled: Boolean
        get() = store.checkUpdates
        set(value) {
            store.checkUpdates = value
            if (!value) {
                automatic?.cancel()
                offer = null
            }
        }

    /** The app's own check: at most once a day, never with the switch off, quiet about failures. */
    fun checkOnStart() {
        val time = now()
        if (!UpdateSchedule.isDue(store.checkUpdates, store.lastUpdateCheck, time)) return
        // the attempt counts, whatever comes of it
        store.lastUpdateCheck = time
        automatic = scope.launch {
            val info = (check() as? UpdateResult.Available)?.info ?: return@launch
            if (store.checkUpdates && UpdateSchedule.shouldOffer(info, store.skippedUpdate)) offer = info
        }
    }

    /** The user asked: now, a skipped version too. [onResult] says what came of it. */
    fun checkNow(onResult: (UpdateResult) -> Unit) {
        if (asked?.isActive == true) return
        store.lastUpdateCheck = now()
        asked = scope.launch {
            val result = check()
            if (result is UpdateResult.Available) offer = result.info
            onResult(result)
        }
    }

    /** "Later": the app does not bring this version up again by itself. */
    fun later() {
        offer?.let { store.skippedUpdate = it.versionCode }
        offer = null
    }

    /** Closed without an answer. */
    fun dismiss() {
        offer = null
    }
}
