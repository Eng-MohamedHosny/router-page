package io.github.engmohamedhosny.routerpage.ui.app

import android.content.Context
import io.github.engmohamedhosny.routerpage.BuildConfig
import io.github.engmohamedhosny.routerpage.RpLog
import io.github.engmohamedhosny.routerpage.net.LanDialer
import io.github.engmohamedhosny.routerpage.net.NetworkTracker
import io.github.engmohamedhosny.routerpage.proxy.Dialer
import io.github.engmohamedhosny.routerpage.proxy.DirectDialer
import io.github.engmohamedhosny.routerpage.proxy.HostResolver
import java.net.InetAddress
import java.net.Socket

/**
 * The bound LAN networks and dialer for what the app opens itself: discovery, check connection,
 * the TLS details and downloads.
 *
 * DUPLICATE of the tracker and switchable dialer private to `RouterTransport` (App.kt); one per
 * process. To consolidate: expose them from `RouterTransport`.
 */
class AppNetwork private constructor(context: Context) : Dialer, HostResolver {
    val networks = NetworkTracker(context, RpLog::i).also { it.start() }
    private val lan = LanDialer(networks)

    /** Debug builds only: dial directly (emulators). */
    @Volatile
    var direct = false
        set(value) {
            field = value && BuildConfig.DEBUG
        }

    override fun connect(address: InetAddress, port: Int, timeoutMillis: Int, onSocket: (Socket) -> Unit): Socket =
        if (direct) DirectDialer.connect(address, port, timeoutMillis, onSocket)
        else lan.connect(address, port, timeoutMillis, onSocket)

    override fun resolve(host: String): List<InetAddress> =
        if (direct) HostResolver.SYSTEM.resolve(host) else lan.resolve(host)

    companion object {
        @Volatile
        private var instance: AppNetwork? = null

        fun of(context: Context): AppNetwork = instance ?: synchronized(this) {
            instance ?: AppNetwork(context.applicationContext).also { instance = it }
        }
    }
}
