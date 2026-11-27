package io.github.engmohamedhosny.routerpage.net

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The networks as last reported, keyed by whatever the reporter identifies them with. Thread-safe;
 * no Android types, so the bookkeeping is tested on the JVM.
 */
class LanStore(private val clock: () -> Long = System::nanoTime) : LanNetworks {
    private val lan = LinkedHashMap<Any, LanNetwork>()
    private val vpns = HashSet<Any>()
    private val cellular = HashSet<Any>()
    private val firstReport = CountDownLatch(1)

    @Volatile private var settleDeadline: Long? = null

    /**
     * Starts the window in which [current] waits for a first report: right after registration the
     * callbacks may not have run yet, and that must not read as "no Wi-Fi".
     */
    fun expectReports(withinMillis: Long) {
        settleDeadline = clock() + TimeUnit.MILLISECONDS.toNanos(withinMillis)
    }

    fun put(key: Any, network: LanNetwork) {
        synchronized(this) { lan[key] = network }
        firstReport.countDown()
    }

    fun remove(key: Any) {
        synchronized(this) { lan.remove(key) }
    }

    fun vpnUp(key: Any) {
        synchronized(this) { vpns.add(key) }
    }

    fun vpnDown(key: Any) {
        synchronized(this) { vpns.remove(key) }
    }

    fun cellularUp(key: Any) {
        synchronized(this) { cellular.add(key) }
    }

    fun cellularDown(key: Any) {
        synchronized(this) { cellular.remove(key) }
    }

    override fun current(): List<LanNetwork> {
        awaitFirstReport()
        return synchronized(this) { lan.values.toList() }
    }

    override val vpnActive: Boolean
        get() = synchronized(this) { vpns.isNotEmpty() }

    override val cellularActive: Boolean
        get() = synchronized(this) { cellular.isNotEmpty() }

    private fun awaitFirstReport() {
        val deadline = settleDeadline ?: return
        val left = deadline - clock()
        if (left <= 0) return
        try {
            firstReport.await(left, TimeUnit.NANOSECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
