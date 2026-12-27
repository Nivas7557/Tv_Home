/*
 * ============================================================================
 * File: NetworkMonitor.kt
 * Why it exists: Tracks live Wi-Fi, Ethernet, Offline, and VPN status for the
 *                top bar pills and refreshes remote pairing IP availability.
 * What it does: Uses Android's native ConnectivityManager.NetworkCallback with
 *               a main-thread listener callback — zero Coroutines Flow overhead.
 * ============================================================================
 */
package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import com.example.model.NetworkStatus

class NetworkMonitor(context: Context) {

    // System ConnectivityManager & WifiManager used for live link, VPN, and SSID inspection.
    private val appContext = context.applicationContext
    private val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager

    // Main-thread handler so UI updates always occur safely on the UI thread.
    private val mainHandler = Handler(Looper.getMainLooper())

    // Active registered callback kept for clean unregistration on destroy.
    private var callback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var lastEmittedStatus: NetworkStatus? = null

    // Starts listening to network changes and immediately pushes the current snapshot.
    fun start(onStatusChanged: (NetworkStatus) -> Unit) {
        val manager = cm ?: run {
            val fallback = NetworkStatus()
            lastEmittedStatus = fallback
            onStatusChanged(fallback)
            return
        }
        stop()
        val initial = readCurrentStatus(manager)
        lastEmittedStatus = initial
        onStatusChanged(initial)

        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = notify(manager, onStatusChanged)
            override fun onLost(network: Network) = notify(manager, onStatusChanged)
            override fun onCapabilitiesChanged(
                network: Network,
                caps: NetworkCapabilities
            ) = notify(manager, onStatusChanged)
        }
        callback = cb
        try {
            manager.registerDefaultNetworkCallback(cb)
        } catch (_: Throwable) {
            // Fallback gracefully if restricted by OS policy.
        }
    }

    // Forces an immediate network snapshot read (used by Wi-Fi inline drawer Refresh button).
    fun refreshNow(onStatusChanged: (NetworkStatus) -> Unit) {
        val manager = cm ?: return
        val snapshot = readCurrentStatus(manager)
        lastEmittedStatus = snapshot
        mainHandler.post { onStatusChanged(snapshot) }
    }

    // Dispatches an updated NetworkStatus snapshot on the main thread only when state changed.
    private fun notify(manager: ConnectivityManager, listener: (NetworkStatus) -> Unit) {
        val snapshot = readCurrentStatus(manager)
        if (snapshot == lastEmittedStatus) return
        lastEmittedStatus = snapshot
        mainHandler.post {
            if (callback != null) {
                listener(snapshot)
            }
        }
    }

    // Inspects active network transports for Wi-Fi, Ethernet, VPN tunnels, and readable SSID.
    private fun readCurrentStatus(manager: ConnectivityManager): NetworkStatus {
        return try {
            val active = manager.activeNetwork ?: return NetworkStatus()
            val caps = manager.getNetworkCapabilities(active) ?: return NetworkStatus()
            val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            val isEth = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            val isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            val hasNet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val ssid = if (isWifi) readWifiSsidSafely(caps) else null
            NetworkStatus(
                isConnected = hasNet || isWifi || isEth,
                isWifi = isWifi,
                isEthernet = isEth,
                isVpnActive = isVpn,
                ssid = ssid
            )
        } catch (_: Throwable) {
            NetworkStatus()
        }
    }

    // Attempts to extract the connected Wi-Fi SSID safely; returns null if masked by Android privacy rules.
    @Suppress("DEPRECATION")
    private fun readWifiSsidSafely(caps: NetworkCapabilities): String? {
        return try {
            val raw = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val info = caps.transportInfo as? android.net.wifi.WifiInfo
                info?.ssid ?: wifiManager?.connectionInfo?.ssid
            } else {
                wifiManager?.connectionInfo?.ssid
            }
            val cleaned = raw?.trim()?.removePrefix("\"")?.removeSuffix("\"")?.trim()
            if (cleaned.isNullOrEmpty() ||
                cleaned.equals("<unknown ssid>", ignoreCase = true) ||
                cleaned == "0x"
            ) {
                null
            } else {
                cleaned
            }
        } catch (_: Throwable) {
            null
        }
    }

    // Unregisters the network callback and clears pending posts to prevent Activity leaks.
    fun stop() {
        val cb = callback
        callback = null
        lastEmittedStatus = null
        mainHandler.removeCallbacksAndMessages(null)
        if (cb != null) {
            try {
                cm?.unregisterNetworkCallback(cb)
            } catch (_: Throwable) {
            }
        }
    }
}
