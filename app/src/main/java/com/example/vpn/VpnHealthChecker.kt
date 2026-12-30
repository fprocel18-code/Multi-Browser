package com.example.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Supervisa conectividad de red del dispositivo y estadísticas en vivo del túnel WireGuard
 * (bytes RX/TX, último handshake y detección de pérdida inesperada).
 */
class VpnHealthChecker(
    context: Context,
    private val engine: WireGuardEngine,
    private val scope: CoroutineScope,
    private val onNetworkChanged: (hasInternet: Boolean) -> Unit,
    private val onStatsUpdated: (stats: VpnTunnelStats, isStillUp: Boolean) -> Unit
) {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private var statsJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    fun hasActiveInternet(): Boolean {
        val network = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun startNetworkMonitoring() {
        if (networkCallback != null) return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                onNetworkChanged(true)
            }

            override fun onLost(network: Network) {
                onNetworkChanged(hasActiveInternet())
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                onNetworkChanged(hasInternet)
            }
        }
        networkCallback = callback
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, callback)
        }
        onNetworkChanged(hasActiveInternet())
    }

    fun stopNetworkMonitoring() {
        networkCallback?.let { cb ->
            runCatching { connectivityManager.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
    }

    fun startTunnelPolling() {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (isActive) {
                val up = engine.isTunnelUp()
                val stats = if (up) engine.readStats() else VpnTunnelStats()
                onStatsUpdated(stats, up)
                delay(STATS_POLL_INTERVAL_MS)
            }
        }
    }

    fun stopTunnelPolling() {
        statsJob?.cancel()
        statsJob = null
    }

    companion object {
        private const val STATS_POLL_INTERVAL_MS = 2_000L
    }
}
