package com.example.vpn

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coordinador central (singleton en AppContainer) para la única conexión WireGuard
 * compartida por todos los perfiles WebView de Perfil Browser.
 */
class VpnConnectionManager(
    context: Context,
    val secureStore: VpnSecureStore,
    val providerManager: VpnProviderManager = VpnProviderManager(),
    val ipVerifier: PublicIpVerifier = PublicIpVerifier()
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectionMutex = Mutex()

    @Volatile
    private var lastAttemptedConfigId: String? = null

    @Volatile
    private var manualDisconnectRequested: Boolean = true

    val engine: WireGuardEngine = WireGuardEngine(
        context = appContext,
        onUnexpectedStateDown = { handleUnexpectedDrop() }
    )

    private val serverRepository = VpnServerRepository(secureStore, providerManager)

    private val _uiState = MutableStateFlow(
        VpnUiState(
            providers = providerManager.getSupportedProviders(),
            savedConfigs = secureStore.listMetadata(),
            autoReconnectEnabled = secureStore.readAutoReconnect(),
            blockWebTrafficOnDrop = secureStore.readBlockWebTrafficOnDrop(),
            wireGuardVersion = engine.getVersion()
        )
    )
    val uiState: StateFlow<VpnUiState> = _uiState.asStateFlow()

    private val healthChecker = VpnHealthChecker(
        context = appContext,
        engine = engine,
        scope = scope,
        onNetworkChanged = { hasNet ->
            _uiState.update { state ->
                val wasOffline = !state.hasInternet
                state.copy(hasInternet = hasNet)
            }
            if (hasNet && !manualDisconnectRequested &&
                (_uiState.value.phase == VpnConnectionPhase.ERROR ||
                    _uiState.value.phase == VpnConnectionPhase.RECONNECTING)
            ) {
                attemptReconnectIfAllowed()
            }
        },
        onStatsUpdated = { stats, isStillUp ->
            val current = _uiState.value
            if (!isStillUp && !manualDisconnectRequested &&
                (current.phase == VpnConnectionPhase.CONNECTED ||
                    current.phase == VpnConnectionPhase.CONNECTED_UNVERIFIED)
            ) {
                handleUnexpectedDrop()
            } else {
                _uiState.update { it.copy(stats = stats) }
            }
        }
    )

    init {
        activeInstance = this
        healthChecker.startNetworkMonitoring()
        refreshLists()
        // Seleccionar por defecto la última configuración usada (sin auto-conectar sin orden del usuario)
        val lastId = secureStore.readLastSelectedConfigId()
        if (lastId != null && secureStore.listMetadata().any { it.id == lastId }) {
            lastAttemptedConfigId = lastId
        }
    }

    fun prepareVpnPermission(): Intent? = engine.preparePermissionIntent()

    fun refreshLists() {
        val configs = secureStore.listMetadata()
        val state = _uiState.value
        val servers = serverRepository.buildServerList(
            activeConfigId = state.activeConfigId,
            connectionPhase = state.phase,
            activeExitIp = state.vpnIpInfo?.ip
        )
        _uiState.update {
            it.copy(
                savedConfigs = configs,
                providers = providerManager.getSupportedProviders(),
                serverItems = servers
            )
        }
    }

    fun importConfig(
        rawText: String,
        suggestedName: String? = null,
        explicitProvider: String? = null
    ): VpnConfigImportResult {
        val result = VpnConfigImporter.parseAndValidate(
            rawText = rawText,
            suggestedName = suggestedName,
            explicitProvider = explicitProvider
        )
        if (result is VpnConfigImportResult.Success) {
            secureStore.saveConfig(result.metadata, result.rawConfig)
            secureStore.saveLastSelectedConfigId(result.configId)
            refreshLists()
        }
        return result
    }

    fun renameConfig(id: String, newName: String): Boolean {
        val ok = secureStore.renameConfig(id, newName)
        if (ok) {
            if (_uiState.value.activeConfigId == id) {
                _uiState.update { it.copy(activeConfigName = newName.trim().take(60)) }
            }
            refreshLists()
        }
        return ok
    }

    fun deleteConfig(id: String) {
        scope.launch {
            if (_uiState.value.activeConfigId == id && _uiState.value.isActive) {
                disconnect()
            }
            secureStore.deleteConfig(id)
            if (lastAttemptedConfigId == id) {
                lastAttemptedConfigId = secureStore.readLastSelectedConfigId()
            }
            refreshLists()
        }
    }

    fun setAutoReconnect(enabled: Boolean) {
        secureStore.savePreferences(
            autoReconnect = enabled,
            blockWebTrafficOnDrop = _uiState.value.blockWebTrafficOnDrop
        )
        _uiState.update { it.copy(autoReconnectEnabled = enabled) }
    }

    fun setBlockWebTrafficOnDrop(enabled: Boolean) {
        secureStore.savePreferences(
            autoReconnect = _uiState.value.autoReconnectEnabled,
            blockWebTrafficOnDrop = enabled
        )
        _uiState.update {
            it.copy(
                blockWebTrafficOnDrop = enabled,
                webTrafficBlockedNow = if (!enabled) false else it.webTrafficBlockedNow
            )
        }
    }

    fun dismissWebTrafficBlock() {
        _uiState.update { it.copy(webTrafficBlockedNow = false) }
    }

    fun refreshOriginalIp() {
        if (_uiState.value.phase != VpnConnectionPhase.DISCONNECTED) return
        scope.launch {
            ipVerifier.fetchPublicIp().onSuccess { info ->
                _uiState.update { it.copy(originalIpInfo = info) }
            }
        }
    }

    fun recheckActiveConnection() {
        val state = _uiState.value
        if (state.phase != VpnConnectionPhase.CONNECTED &&
            state.phase != VpnConnectionPhase.CONNECTED_UNVERIFIED
        ) {
            refreshOriginalIp()
            return
        }
        scope.launch {
            val activeId = state.activeConfigId ?: return@launch
            verifyTunnelAndDns(activeId, state.originalIpInfo, state.activeDnsServers)
        }
    }

    fun connect(configId: String) {
        scope.launch {
            connectionMutex.withLock {
                if (!healthChecker.hasActiveInternet()) {
                    _uiState.update {
                        it.copy(
                            phase = VpnConnectionPhase.ERROR,
                            errorMessage = "Sin conexión a Internet. Verifica tu red antes de conectar la VPN.",
                            statusDetail = null
                        )
                    }
                    return@withLock
                }

                // Evitar conexiones duplicadas si ya está conectado a esa misma config
                val cur = _uiState.value
                if (cur.activeConfigId == configId && cur.phase == VpnConnectionPhase.CONNECTED && engine.isTunnelUp()) {
                    return@withLock
                }

                val meta = secureStore.listMetadata().firstOrNull { it.id == configId }
                val rawConfig = secureStore.readDecryptedConfig(configId)
                if (meta == null || rawConfig == null) {
                    _uiState.update {
                        it.copy(
                            phase = VpnConnectionPhase.ERROR,
                            errorMessage = "No se encontró la configuración cifrada. Vuelve a importarla.",
                            statusDetail = null
                        )
                    }
                    return@withLock
                }

                manualDisconnectRequested = false
                lastAttemptedConfigId = configId
                secureStore.saveLastSelectedConfigId(configId)

                // Si había un túnel previo conectado, bajarlo limpiamente antes de cambiar de servidor
                val previousOriginalIp = if (cur.phase == VpnConnectionPhase.DISCONNECTED) {
                    cur.originalIpInfo
                } else {
                    engine.bringDown()
                    cur.originalIpInfo
                }

                _uiState.update {
                    it.copy(
                        phase = VpnConnectionPhase.CONNECTING,
                        activeConfigId = meta.id,
                        activeConfigName = meta.name,
                        activeProvider = meta.provider,
                        activeCountry = meta.country,
                        activeEndpoint = meta.endpoint,
                        activeDnsServers = meta.dnsServers,
                        vpnIpInfo = null,
                        ipChanged = null,
                        dnsCheckResult = null,
                        errorMessage = null,
                        statusDetail = "Obteniendo IP pública original…",
                        webTrafficBlockedNow = false,
                        reconnectAttempts = 0
                    )
                }
                refreshLists()

                val baselineIp = previousOriginalIp ?: ipVerifier.fetchPublicIp(timeoutMs = 5_000).getOrNull()
                _uiState.update {
                    it.copy(
                        originalIpInfo = baselineIp,
                        statusDetail = "Estableciendo túnel WireGuard…"
                    )
                }

                val scopedConfig = runCatching {
                    VpnConfigImporter.buildScopedConfig(rawConfig, appContext.packageName)
                }.getOrElse { err ->
                    _uiState.update {
                        it.copy(
                            phase = VpnConnectionPhase.ERROR,
                            errorMessage = "Error al preparar la configuración: ${err.message}",
                            statusDetail = null
                        )
                    }
                    refreshLists()
                    return@withLock
                }

                val upResult = engine.bringUp(scopedConfig)
                if (upResult.isFailure) {
                    _uiState.update {
                        it.copy(
                            phase = VpnConnectionPhase.ERROR,
                            errorMessage = upResult.exceptionOrNull()?.message
                                ?: "No se pudo levantar el túnel WireGuard.",
                            statusDetail = null,
                            webTrafficBlockedNow = it.blockWebTrafficOnDrop
                        )
                    }
                    PerfilVpnService.stop(appContext)
                    refreshLists()
                    return@withLock
                }

                // Levantar notificación persistente en primer plano
                PerfilVpnService.startOrUpdate(
                    context = appContext,
                    serverName = meta.name,
                    detail = "Verificando IP pública…"
                )
                healthChecker.startTunnelPolling()

                _uiState.update {
                    it.copy(
                        phase = VpnConnectionPhase.VERIFYING_IP,
                        connectedSinceEpochMs = System.currentTimeMillis(),
                        statusDetail = "Comprobando IP de salida a través del túnel…"
                    )
                }
                refreshLists()

                // Breve espera para que wireguard-go complete el handshake inicial
                delay(1_200L)
                verifyTunnelAndDns(meta.id, baselineIp, meta.dnsServers)
            }
        }
    }

    private suspend fun verifyTunnelAndDns(
        configId: String,
        baselineIp: PublicIpInfo?,
        dnsServers: List<String>
    ) {
        val vpnIpRes = ipVerifier.fetchPublicIp(timeoutMs = 8_000)
        val dnsCheck = ipVerifier.checkDnsResolution(dnsServers)
        val stats = engine.readStats()
        val serverName = _uiState.value.activeConfigName.orEmpty().ifBlank { "WireGuard" }

        val vpnIp = vpnIpRes.getOrNull()
        if (vpnIp != null) {
            val changed = if (baselineIp != null) {
                !vpnIp.ip.equals(baselineIp.ip, ignoreCase = true)
            } else {
                stats.hasCompletedHandshake
            }
            secureStore.updateVerificationInfo(
                id = configId,
                exitIp = vpnIp.ip,
                country = vpnIp.countryCode,
                latencyMs = vpnIp.latencyMs
            )
            val phase = if (changed) {
                VpnConnectionPhase.CONNECTED
            } else {
                VpnConnectionPhase.CONNECTED_UNVERIFIED
            }
            val detail = when {
                changed -> "IP de salida verificada (${vpnIp.ip})"
                baselineIp != null -> "Advertencia: la IP de salida sigue coincidiendo con la original"
                else -> "Túnel activo (IP original desconocida)"
            }
            _uiState.update {
                it.copy(
                    phase = phase,
                    vpnIpInfo = vpnIp,
                    ipChanged = if (baselineIp != null) changed else null,
                    dnsCheckResult = dnsCheck,
                    stats = stats,
                    activeCountry = vpnIp.countryCode.ifBlank { it.activeCountry },
                    statusDetail = detail,
                    errorMessage = if (!changed && baselineIp != null) detail else null,
                    webTrafficBlockedNow = false
                )
            }
            PerfilVpnService.startOrUpdate(
                context = appContext,
                serverName = serverName,
                detail = if (changed) "Conectado · IP ${vpnIp.ip}" else "Conectado sin cambio de IP"
            )
        } else {
            // No se declara CONNECTED si la comprobación HTTPS por el túnel falló
            _uiState.update {
                it.copy(
                    phase = VpnConnectionPhase.CONNECTED_UNVERIFIED,
                    dnsCheckResult = dnsCheck,
                    stats = stats,
                    statusDetail = "Túnel iniciado, pero no hubo respuesta HTTPS a través del servidor.",
                    errorMessage = "Sin tráfico confirmado por el túnel. Verifica endpoint, claves o red."
                )
            }
            PerfilVpnService.startOrUpdate(
                context = appContext,
                serverName = serverName,
                detail = "Túnel sin respuesta HTTPS"
            )
        }
        refreshLists()
    }

    fun disconnect() {
        manualDisconnectRequested = true
        scope.launch {
            connectionMutex.withLock {
                healthChecker.stopTunnelPolling()
                engine.bringDown()
                PerfilVpnService.stop(appContext)
                _uiState.update {
                    it.copy(
                        phase = VpnConnectionPhase.DISCONNECTED,
                        vpnIpInfo = null,
                        ipChanged = null,
                        dnsCheckResult = null,
                        connectedSinceEpochMs = null,
                        stats = VpnTunnelStats(),
                        errorMessage = null,
                        statusDetail = "Desconectado",
                        webTrafficBlockedNow = false,
                        reconnectAttempts = 0
                    )
                }
                refreshLists()
            }
        }
    }

    fun reconnectLast() {
        val targetId = lastAttemptedConfigId ?: _uiState.value.savedConfigs.firstOrNull()?.id ?: return
        connect(targetId)
    }

    private fun handleUnexpectedDrop() {
        if (manualDisconnectRequested) return
        healthChecker.stopTunnelPolling()
        val state = _uiState.value
        val shouldBlock = state.blockWebTrafficOnDrop
        _uiState.update {
            it.copy(
                phase = VpnConnectionPhase.ERROR,
                connectedSinceEpochMs = null,
                errorMessage = "La conexión VPN se interrumpió inesperadamente.",
                statusDetail = "Túnel desconectado",
                webTrafficBlockedNow = shouldBlock
            )
        }
        PerfilVpnService.stop(appContext)
        refreshLists()

        if (state.autoReconnectEnabled && healthChecker.hasActiveInternet()) {
            attemptReconnectIfAllowed()
        }
    }

    private fun attemptReconnectIfAllowed() {
        val targetId = lastAttemptedConfigId ?: return
        val attempts = _uiState.value.reconnectAttempts
        if (attempts >= MAX_AUTO_RECONNECT_ATTEMPTS) return
        scope.launch {
            val backoffMs = (2_000L * (attempts + 1)).coerceAtMost(8_000L)
            _uiState.update {
                it.copy(
                    phase = VpnConnectionPhase.RECONNECTING,
                    reconnectAttempts = attempts + 1,
                    statusDetail = "Reconectando (intento ${attempts + 1}/$MAX_AUTO_RECONNECT_ATTEMPTS)…"
                )
            }
            delay(backoffMs)
            if (!manualDisconnectRequested && healthChecker.hasActiveInternet()) {
                connect(targetId)
            }
        }
    }

    companion object {
        private const val MAX_AUTO_RECONNECT_ATTEMPTS = 3

        @Volatile
        var activeInstance: VpnConnectionManager? = null
            private set
    }
}
