package com.example.vpn

enum class VpnConnectionPhase {
    DISCONNECTED,
    PREPARING_PERMISSION,
    CONNECTING,
    VERIFYING_IP,
    CONNECTED,
    CONNECTED_UNVERIFIED,
    RECONNECTING,
    ERROR
}

/**
 * Diferencia explícitamente el estado real de un servidor:
 * no se muestra un servidor como disponible/conectado sin una configuración válida.
 */
enum class VpnServerAvailability {
    DISCOVERED,
    CONFIG_AVAILABLE,
    VERIFIED,
    CONNECTED
}

enum class VpnProviderSupportType {
    LOCAL_IMPORT,
    MANUAL_CONFIG_REQUIRED
}

data class VpnProviderInfo(
    val id: String,
    val name: String,
    val supportType: VpnProviderSupportType,
    val freeTierSummary: String,
    val wireGuardNotes: String,
    val officialUrl: String,
    val securityNote: String? = null
)

/**
 * Metadatos NO sensibles de una configuración WireGuard importada.
 * Nunca almacena PrivateKey ni PresharedKey.
 */
data class VpnConfigMetadata(
    val id: String,
    val name: String,
    val provider: String,
    val country: String = "",
    val city: String = "",
    val endpoint: String,
    val interfaceAddresses: List<String>,
    val dnsServers: List<String>,
    val mtu: Int?,
    val allowedIps: List<String>,
    val hasPresharedKey: Boolean,
    val persistentKeepaliveSec: Int?,
    val publicKeyFingerprint: String,
    val createdAtMs: Long,
    val lastVerifiedAtMs: Long? = null,
    val lastVerifiedExitIp: String? = null,
    val lastVerifiedCountry: String? = null,
    val lastLatencyMs: Int? = null
) {
    val protocol: String = "WireGuard"

    val maskedPrivateKeyHint: String = "•••••••••••• (cifrada en Keystore)"
}

data class VpnServerItem(
    val id: String,
    val configId: String?,
    val providerName: String,
    val serverName: String,
    val country: String,
    val city: String,
    val protocol: String = "WireGuard",
    val endpoint: String?,
    val availability: VpnServerAvailability,
    val latencyMs: Int?,
    val exitIp: String?,
    val officialUrl: String? = null,
    val note: String? = null
)

data class PublicIpInfo(
    val ip: String,
    val countryCode: String = "",
    val countryName: String = "",
    val city: String = "",
    val isp: String = "",
    val latencyMs: Int? = null,
    val checkedAtMs: Long = System.currentTimeMillis()
) {
    val displayLocation: String
        get() = listOf(city, countryName.ifBlank { countryCode })
            .filter { it.isNotBlank() }
            .joinToString(", ")
}

data class DnsCheckResult(
    val configuredDns: List<String>,
    val resolutionSucceeded: Boolean,
    val resolvedSample: String? = null,
    val note: String
)

data class VpnTunnelStats(
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L,
    val latestHandshakeEpochMs: Long = 0L
) {
    val hasCompletedHandshake: Boolean
        get() = latestHandshakeEpochMs > 0L
}

data class VpnUiState(
    val phase: VpnConnectionPhase = VpnConnectionPhase.DISCONNECTED,
    val activeConfigId: String? = null,
    val activeConfigName: String? = null,
    val activeProvider: String? = null,
    val activeCountry: String? = null,
    val activeEndpoint: String? = null,
    val activeDnsServers: List<String> = emptyList(),
    val originalIpInfo: PublicIpInfo? = null,
    val vpnIpInfo: PublicIpInfo? = null,
    val ipChanged: Boolean? = null,
    val dnsCheckResult: DnsCheckResult? = null,
    val connectedSinceEpochMs: Long? = null,
    val stats: VpnTunnelStats = VpnTunnelStats(),
    val errorMessage: String? = null,
    val statusDetail: String? = null,
    val hasInternet: Boolean = true,
    val autoReconnectEnabled: Boolean = true,
    val blockWebTrafficOnDrop: Boolean = false,
    val webTrafficBlockedNow: Boolean = false,
    val reconnectAttempts: Int = 0,
    val savedConfigs: List<VpnConfigMetadata> = emptyList(),
    val providers: List<VpnProviderInfo> = emptyList(),
    val serverItems: List<VpnServerItem> = emptyList(),
    val wireGuardVersion: String = ""
) {
    val isActive: Boolean
        get() = phase == VpnConnectionPhase.CONNECTED ||
            phase == VpnConnectionPhase.CONNECTED_UNVERIFIED ||
            phase == VpnConnectionPhase.CONNECTING ||
            phase == VpnConnectionPhase.VERIFYING_IP ||
            phase == VpnConnectionPhase.RECONNECTING
}
