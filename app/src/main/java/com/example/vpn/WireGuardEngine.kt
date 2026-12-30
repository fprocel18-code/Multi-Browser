package com.example.vpn

import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.wireguard.android.backend.Backend
import com.wireguard.android.backend.BackendException
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Envoltorio seguro sobre el motor oficial WireGuard Android (GoBackend / wireguard-go JNI).
 * Gestiona un único túnel activo para todo el paquete de Perfil Browser.
 */
class WireGuardEngine(
    private val context: Context,
    private val onUnexpectedStateDown: () -> Unit
) {
    private val appContext = context.applicationContext

    private val backend: Backend by lazy { GoBackend(appContext) }

    @Volatile
    private var expectedDown: Boolean = true

    private val tunnel: Tunnel = object : Tunnel {
        override fun getName(): String = TUNNEL_NAME

        override fun onStateChange(newState: Tunnel.State) {
            if (newState == Tunnel.State.DOWN && !expectedDown) {
                onUnexpectedStateDown()
            }
        }
    }

    fun preparePermissionIntent(): Intent? = VpnService.prepare(appContext)

    fun getVersion(): String = runCatching {
        (backend as? GoBackend)?.version.orEmpty()
    }.getOrDefault("WireGuard")

    suspend fun bringUp(config: Config): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            expectedDown = false
            backend.setState(tunnel, Tunnel.State.UP, config)
            Result.success(Unit)
        } catch (e: BackendException) {
            expectedDown = true
            Result.failure(IllegalStateException(translateBackendError(e)))
        } catch (e: SecurityException) {
            expectedDown = true
            Result.failure(IllegalStateException("Permiso VPN denegado o revocado por Android."))
        } catch (e: Exception) {
            expectedDown = true
            Result.failure(
                IllegalStateException(e.message ?: "Error al iniciar el túnel WireGuard.")
            )
        }
    }

    suspend fun bringDown(): Result<Unit> = withContext(Dispatchers.IO) {
        expectedDown = true
        runCatching {
            backend.setState(tunnel, Tunnel.State.DOWN, null)
            Unit
        }
    }

    fun isTunnelUp(): Boolean = runCatching {
        backend.getState(tunnel) == Tunnel.State.UP
    }.getOrDefault(false)

    suspend fun readStats(): VpnTunnelStats = withContext(Dispatchers.IO) {
        runCatching {
            val stats = backend.getStatistics(tunnel)
            val rx = stats.totalRx()
            val tx = stats.totalTx()
            val latestHandshake = stats.peers()
                .mapNotNull { key -> stats.peer(key)?.latestHandshakeEpochMillis }
                .maxOrNull()
                ?: 0L
            VpnTunnelStats(
                rxBytes = rx,
                txBytes = tx,
                latestHandshakeEpochMs = latestHandshake
            )
        }.getOrDefault(VpnTunnelStats())
    }

    private fun translateBackendError(e: BackendException): String {
        return when (e.reason) {
            BackendException.Reason.VPN_NOT_AUTHORIZED ->
                "Debes autorizar la conexión VPN en el diálogo del sistema."
            BackendException.Reason.DNS_RESOLUTION_FAILURE ->
                "No se pudo resolver el dominio del servidor VPN."
            BackendException.Reason.UNABLE_TO_START_VPN ->
                "Android no pudo iniciar el servicio VPN. Cierra otra VPN activa e intenta de nuevo."
            BackendException.Reason.GO_ACTIVATION_ERROR_CODE ->
                "No se pudo activar wireguard-go. Revisa las claves y el endpoint."
            else -> "Error del motor WireGuard (${e.reason.name})."
        }
    }

    companion object {
        const val TUNNEL_NAME = "perfilbrowser_wg"
    }
}
