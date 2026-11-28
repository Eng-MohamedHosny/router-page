package io.github.engmohamedhosny.routerpage.web

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import io.github.engmohamedhosny.routerpage.signin.BssidSource
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The access point the phone is on, for the opt-in BSSID binding of plain-http routers (plan §7).
 * The orchestrator asks only for a router that opted in. This never requests a permission: without
 * fine location (which the app does not declare yet) the answer is null, and the user is asked as
 * usual.
 */
class WifiBssidSource(context: Context) : BssidSource {
    private val app = context.applicationContext

    override suspend fun currentBssid(): String? {
        if (app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) fromNetworkCallback() else fromWifiManager()
        } catch (_: SecurityException) {
            null
        }
    }

    /** API 24–30 */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun fromWifiManager(): String? =
        (app.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.connectionInfo?.bssid

    /** API 31+: only a callback registered with the location flag sees the BSSID. */
    @SuppressLint("MissingPermission")
    @RequiresApi(Build.VERSION_CODES.S)
    private suspend fun fromNetworkCallback(): String? {
        val connectivity = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        var callback: ConnectivityManager.NetworkCallback? = null
        return try {
            withTimeoutOrNull(TIMEOUT_MILLIS) {
                suspendCancellableCoroutine { continuation ->
                    val listener = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                            if (continuation.isActive) {
                                continuation.resume((capabilities.transportInfo as? WifiInfo)?.bssid)
                            }
                        }
                    }
                    callback = listener
                    // a router's Wi-Fi without internet access must count too
                    val wifi = NetworkRequest.Builder()
                        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                        .build()
                    connectivity.registerNetworkCallback(wifi, listener, Handler(Looper.getMainLooper()))
                }
            }
        } finally {
            callback?.let { connectivity.unregisterNetworkCallback(it) }
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 2_000L
    }
}
