package io.github.engmohamedhosny.routerpage

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import io.github.engmohamedhosny.routerpage.net.LanDialer
import io.github.engmohamedhosny.routerpage.net.NetworkTracker
import io.github.engmohamedhosny.routerpage.proxy.Dialer
import io.github.engmohamedhosny.routerpage.proxy.DirectDialer
import io.github.engmohamedhosny.routerpage.proxy.EphemeralCa
import io.github.engmohamedhosny.routerpage.proxy.HostResolver
import java.net.InetAddress
import java.net.Socket
import io.github.engmohamedhosny.routerpage.proxy.ProxyCredentials
import io.github.engmohamedhosny.routerpage.proxy.ProxyServer
import io.github.engmohamedhosny.routerpage.proxy.Scope
import io.github.engmohamedhosny.routerpage.proxy.TlsLadder
import io.github.engmohamedhosny.routerpage.proxy.UpstreamTlsInfo
import io.github.engmohamedhosny.routerpage.session.AuthGatePort
import io.github.engmohamedhosny.routerpage.session.HttpAuthGate
import io.github.engmohamedhosny.routerpage.session.ShortBodyInfo
import io.github.engmohamedhosny.routerpage.session.UpstreamTlsRecords
import io.github.engmohamedhosny.routerpage.signin.ModelRegistry
import io.github.engmohamedhosny.routerpage.signin.PinControl
import io.github.engmohamedhosny.routerpage.signin.SignInStorage
import io.github.engmohamedhosny.routerpage.signin.UpstreamCertStore
import io.github.engmohamedhosny.routerpage.web.ProxyAuthGate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred

class App : Application() {
    /** ProxyController is process-wide, so the proxy lives as long as the process (plan §3.1). */
    lateinit var transport: RouterTransport
        private set

    /** The saved routers and their vault. */
    val signInStorage: SignInStorage by lazy { SignInStorage.open(applicationContext) }

    /** The sign-in scripts, generated from the desktop models. */
    val signInModels: ModelRegistry by lazy { assets.open("signin/models.json").use(ModelRegistry::load) }

    override fun onCreate() {
        super.onCreate()
        java.util.Locale.setDefault(AppLocale.locale)
        transport = RouterTransport(this).also { it.start() }
    }
}

/**
 * Picks the dialer and resolver for each call: the Wi-Fi/Ethernet-bound [LanDialer] (plan §3.5), or,
 * only in debug builds and only when asked, the direct one (emulators without virtual Wi-Fi).
 */
private class SwitchableDialer(private val lan: LanDialer) : Dialer, HostResolver {
    @Volatile var direct = false

    override fun connect(address: InetAddress, port: Int, timeoutMillis: Int, onSocket: (Socket) -> Unit): Socket =
        if (direct && BuildConfig.DEBUG) DirectDialer.connect(address, port, timeoutMillis, onSocket)
        else lan.connect(address, port, timeoutMillis, onSocket)

    override fun resolve(host: String): List<InetAddress> =
        if (direct && BuildConfig.DEBUG) HostResolver.SYSTEM.resolve(host) else lan.resolve(host)
}

/** The in-app proxy and the WebView's registration with it. */
class RouterTransport(context: Context) {
    private val credentials = ProxyCredentials.random()

    /** The Wi-Fi/Ethernet networks, shared by the proxy, discovery and downloads. */
    val networks = NetworkTracker(context.applicationContext, RpLog::i)
    private val switchable = SwitchableDialer(LanDialer(networks))

    /** Every upstream socket and name lookup of the app: bound to the LAN (plan §3.5). */
    val dialer: Dialer get() = switchable
    val resolver: HostResolver get() = switchable
    val scope = Scope(switchable)
    val ca = EphemeralCa()

    val authGate = ProxyAuthGate(credentials)

    /** Filled by the proxy, on its threads. */
    private val upstream = UpstreamTlsRecords()

    /** The certificate of each router connection, as the proxy last saw it. */
    val upstreamCerts: UpstreamCertStore get() = upstream.certs

    /** What the proxy last negotiated with `host:port`: version, cipher, certificate, ladder rung. */
    fun upstreamTls(host: String, port: Int): UpstreamTlsInfo? = upstream.lookup(host, port)

    /** The last plain-http body from `host:port` that was shorter than it declared, for Diagnostics. */
    fun shortBody(host: String, port: Int): ShortBodyInfo? = upstream.lookupShortBody(host, port)

    private val proxy: ProxyServer = ProxyServer(
        credentials, scope, ca, RpLog::i,
        onAuthenticated = { authGate.onAuthenticated() },
        dialer = switchable,
        listener = upstream,
    )

    /** The proxy's HTTP auth cache gate (plan §18). */
    val httpAuth = HttpAuthGate(
        object : AuthGatePort {
            override fun noteAuthChallenge(host: String) = proxy.noteAuthChallenge(host)

            override fun armAuth(host: String) = proxy.armAuth(host)

            override fun disarmAuth(host: String) = proxy.disarmAuth(host)

            override fun closeTunnels(host: String) = proxy.closeTunnels(host)
        },
    )

    /** The proxy's TLS ladder; downloads share its warm rungs. */
    val ladder: TlsLadder get() = proxy.ladder

    /** Debug builds only: dial directly instead of through the bound LAN network. */
    var directDial: Boolean
        get() = switchable.direct
        set(value) { switchable.direct = value && BuildConfig.DEBUG }

    /** The typed error code of the proxy's last failure for this target, if any (for error pages). */
    fun errorFor(host: String, port: Int): String? = proxy.lastFailure(host, port)?.error?.code

    /** Armed during an automatic sign-in (plan §3.4). */
    val signInPin: PinControl = object : PinControl {
        override fun arm(ip: String, port: Int, certSha256: ByteArray) = proxy.signInPin.arm(ip, port, certSha256)

        override fun disarm(ip: String, port: Int) = proxy.signInPin.disarm(ip, port)
    }

    private val overrideReady = CompletableDeferred<Boolean>()

    /**
     * Completes with true once the WebView is routed through the proxy, or false when this WebView
     * cannot do that. Nothing may be loaded unless it is true.
     */
    val ready: Deferred<Boolean> get() = overrideReady

    fun start() {
        networks.start()
        val port = proxy.start()
        RpLog.i("proxy listening on 127.0.0.1:$port")
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            RpLog.i("PROXY_OVERRIDE not supported: the WebView is too old")
            overrideReady.complete(false)
            return
        }
        // No addDirect(): if the proxy is unreachable, loads fail instead of going out directly.
        // removeImplicitRules(): even loopback goes through the proxy.
        val config = ProxyConfig.Builder()
            .addProxyRule("127.0.0.1:$port")
            .removeImplicitRules()
            .build()
        val main = Handler(Looper.getMainLooper())
        ProxyController.getInstance().setProxyOverride(config, { main.post(it) }) {
            RpLog.i("proxy override in place")
            overrideReady.complete(true)
        }
    }
}
