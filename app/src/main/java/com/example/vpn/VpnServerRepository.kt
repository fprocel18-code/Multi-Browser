package com.example.vpn

/**
 * Combina configuraciones reales importadas (con estado de verificación/conexión)
 * y entradas descubiertas de proveedores oficiales que requieren importar .conf.
 */
class VpnServerRepository(
    private val secureStore: VpnSecureStore,
    private val providerManager: VpnProviderManager
) {
    fun buildServerList(
        activeConfigId: String?,
        connectionPhase: VpnConnectionPhase,
        activeExitIp: String?
    ): List<VpnServerItem> {
        val configs = secureStore.listMetadata()
        val importedItems = configs.map { meta ->
            val isConnectedHere = meta.id == activeConfigId &&
                (connectionPhase == VpnConnectionPhase.CONNECTED ||
                    connectionPhase == VpnConnectionPhase.CONNECTED_UNVERIFIED)
            val availability = when {
                isConnectedHere -> VpnServerAvailability.CONNECTED
                meta.lastVerifiedAtMs != null && !meta.lastVerifiedExitIp.isNullOrBlank() ->
                    VpnServerAvailability.VERIFIED
                else -> VpnServerAvailability.CONFIG_AVAILABLE
            }
            VpnServerItem(
                id = "cfg_${meta.id}",
                configId = meta.id,
                providerName = meta.provider,
                serverName = meta.name,
                country = meta.lastVerifiedCountry?.ifBlank { meta.country } ?: meta.country,
                city = meta.city,
                protocol = "WireGuard",
                endpoint = meta.endpoint,
                availability = availability,
                latencyMs = meta.lastLatencyMs,
                exitIp = if (isConnectedHere && !activeExitIp.isNullOrBlank()) {
                    activeExitIp
                } else {
                    meta.lastVerifiedExitIp
                },
                note = if (isConnectedHere && connectionPhase == VpnConnectionPhase.CONNECTED_UNVERIFIED) {
                    "Túnel iniciado sin verificación completa de IP"
                } else null
            )
        }

        // Proveedores descubiertos (sin .conf aún — NO se marcan como conectables)
        val discoveredItems = providerManager.getSupportedProviders()
            .filter { it.supportType == VpnProviderSupportType.MANUAL_CONFIG_REQUIRED }
            .map { provider ->
                VpnServerItem(
                    id = "provider_${provider.id}",
                    configId = null,
                    providerName = provider.name,
                    serverName = "Importar archivo .conf oficial",
                    country = "",
                    city = "",
                    protocol = "WireGuard",
                    endpoint = null,
                    availability = VpnServerAvailability.DISCOVERED,
                    latencyMs = null,
                    exitIp = null,
                    officialUrl = provider.officialUrl,
                    note = provider.freeTierSummary
                )
            }

        return importedItems + discoveredItems
    }
}
