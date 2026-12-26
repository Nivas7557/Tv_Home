// ============================================================================
// File: NetworkMonitor.kt
// Why it exists: Provides real-time Wi-Fi, Ethernet, internet validation, and
//                VPN state for the top bar status pills on TV Home.
// What it does: Registers a ConnectivityManager.NetworkCallback inside a
//               callbackFlow and emits deduplicated NetworkStatus snapshots
//               whenever connectivity changes or a VPN connects/disconnects.
// ============================================================================
package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.model.ConnectionType
import com.example.model.NetworkStatus
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

class NetworkMonitor(context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    // Observes network availability and capability changes as a cold reactive Flow
    fun observeNetworkStatus(): Flow<NetworkStatus> = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(readCurrentStatus())
            }

            override fun onLost(network: Network) {
                trySend(readCurrentStatus())
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                trySend(readCurrentStatus())
            }
        }

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        // Emit immediate state before waiting for future callback events
        trySend(readCurrentStatus())
        runCatching {
            connectivityManager.registerNetworkCallback(request, callback)
        }
        // Always unregister the system callback when the collector coroutine cancels
        awaitClose {
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        }
    }.distinctUntilChanged()

    // Queries the active network transport, internet validation flag, and any active VPN tunnel
    private fun readCurrentStatus(): NetworkStatus {
        val activeNetwork = connectivityManager.activeNetwork
        val activeCaps = activeNetwork?.let { connectivityManager.getNetworkCapabilities(it) }

        // Check all networks so VPN status stays accurate even alongside Wi-Fi or Ethernet
        @Suppress("DEPRECATION")
        val allVpnActive = connectivityManager.allNetworks.any { net ->
            connectivityManager.getNetworkCapabilities(net)
                ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }

        val connectionType = when {
            activeCaps == null -> ConnectionType.OFFLINE
            activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> ConnectionType.ETHERNET
            activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> ConnectionType.WIFI
            activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> ConnectionType.CELLULAR
            activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> ConnectionType.WIFI
            else -> ConnectionType.OFFLINE
        }

        // NET_CAPABILITY_VALIDATED confirms real internet access (not a captive login screen)
        val isValidated = activeCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        return NetworkStatus(
            connectionType = connectionType,
            isValidated = isValidated,
            isVpnActive = allVpnActive,
        )
    }
}
