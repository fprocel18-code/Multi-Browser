package com.example.vpn

import com.wireguard.config.BadConfigException
import com.wireguard.config.Config
import com.wireguard.config.Interface
import com.wireguard.config.Peer
import java.io.BufferedReader
import java.io.StringReader
import java.security.MessageDigest
import java.util.UUID

sealed class VpnConfigImportResult {
    data class Success(
        val configId: String,
        val rawConfig: String,
        val metadata: VpnConfigMetadata
    ) : VpnConfigImportResult()

    data class Failure(val reason: String) : VpnConfigImportResult()
}

/**
 * Valida y analiza archivos WireGuard (.conf) o texto pegado desde portapapeles
 * utilizando exclusivamente el parser oficial de com.wireguard.android:tunnel.
 * Nunca expone ni registra la clave privada en texto plano.
 */
object VpnConfigImporter {

    private const val MAX_CONFIG_BYTES = 64 * 1024

    fun parseAndValidate(
        rawText: String,
        suggestedName: String? = null,
        explicitProvider: String? = null
    ): VpnConfigImportResult {
        val normalized = rawText.replace("\r\n", "\n").trim()
        if (normalized.isEmpty()) {
            return VpnConfigImportResult.Failure("La configuración está vacía.")
        }
        if (normalized.toByteArray(Charsets.UTF_8).size > MAX_CONFIG_BYTES) {
            return VpnConfigImportResult.Failure("El archivo supera el tamaño máximo permitido (64 KB).")
        }
        if (!normalized.contains("[Interface]", ignoreCase = true)) {
            return VpnConfigImportResult.Failure("Falta la sección obligatoria [Interface].")
        }
        if (!normalized.contains("[Peer]", ignoreCase = true)) {
            return VpnConfigImportResult.Failure("Falta la sección obligatoria [Peer].")
        }

        val config = try {
            Config.parse(BufferedReader(StringReader(normalized)))
        } catch (e: BadConfigException) {
            val detail = "${e.section.name}: ${e.location.name} (${e.reason.name})"
            return VpnConfigImportResult.Failure("Configuración WireGuard inválida — $detail")
        } catch (e: Exception) {
            return VpnConfigImportResult.Failure("No se pudo analizar la configuración WireGuard.")
        }

        val iface = config.`interface`
        if (iface.addresses.isEmpty()) {
            return VpnConfigImportResult.Failure("Falta el campo obligatorio Address en [Interface].")
        }

        val peers = config.peers
        if (peers.isEmpty()) {
            return VpnConfigImportResult.Failure("Debe existir al menos un bloque [Peer].")
        }

        val primaryPeer = peers.first()
        if (!primaryPeer.endpoint.isPresent) {
            return VpnConfigImportResult.Failure("Falta el campo Endpoint en [Peer].")
        }
        if (primaryPeer.allowedIps.isEmpty()) {
            return VpnConfigImportResult.Failure("Falta el campo AllowedIPs en [Peer].")
        }

        val endpointStr = primaryPeer.endpoint.get().toString()
        val detectedCommentName = extractCommentName(normalized)
        val cleanName = (suggestedName?.trim()?.removeSuffix(".conf")?.takeIf { it.isNotBlank() }
            ?: detectedCommentName
            ?: "WireGuard ${endpointStr.substringBefore(':').take(24)}")
            .take(60)

        val provider = explicitProvider?.takeIf { it.isNotBlank() }
            ?: detectProviderFromText(normalized, endpointStr, cleanName)
        val country = detectCountryHint(cleanName, endpointStr)
        val pubKeyFingerprint = sha256Short(iface.keyPair.publicKey.toBase64())

        val metadata = VpnConfigMetadata(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            provider = provider,
            country = country,
            city = "",
            endpoint = endpointStr,
            interfaceAddresses = iface.addresses.map { it.toString() },
            dnsServers = iface.dnsServers.map { it.hostAddress.orEmpty() }.filter { it.isNotBlank() },
            mtu = iface.mtu.orElse(null),
            allowedIps = primaryPeer.allowedIps.map { it.toString() },
            hasPresharedKey = peers.any { it.preSharedKey.isPresent },
            persistentKeepaliveSec = primaryPeer.persistentKeepalive.orElse(null),
            publicKeyFingerprint = pubKeyFingerprint,
            createdAtMs = System.currentTimeMillis()
        )

        return VpnConfigImportResult.Success(
            configId = metadata.id,
            rawConfig = normalized,
            metadata = metadata
        )
    }

    /**
     * Construye el objeto WireGuard Config listo para GoBackend, acotando el enrutamiento
     * exclusivamente al paquete de Multi-Browser (todos sus WebViews y perfiles).
     */
    fun buildScopedConfig(
        rawConfig: String,
        packageName: String
    ): Config {
        val parsed = Config.parse(BufferedReader(StringReader(rawConfig)))
        val orig = parsed.`interface`

        val ifaceBuilder = Interface.Builder()
            .setKeyPair(orig.keyPair)
            .addAddresses(orig.addresses)
            .addDnsServers(orig.dnsServers)
            .addDnsSearchDomains(orig.dnsSearchDomains)

        orig.listenPort.ifPresent { ifaceBuilder.setListenPort(it) }
        orig.mtu.ifPresent { ifaceBuilder.setMtu(it) }

        // En Android VpnService.Builder no pueden coexistir allowed y excluded apps;
        // forzamos solo este paquete para cubrir todos los perfiles WebView de la app.
        if (packageName.isNotBlank()) {
            ifaceBuilder.includeApplication(packageName)
        }

        val configBuilder = Config.Builder().setInterface(ifaceBuilder.build())
        parsed.peers.forEach { peer ->
            val peerBuilder = Peer.Builder()
                .setPublicKey(peer.publicKey)
                .addAllowedIps(peer.allowedIps)
            peer.endpoint.ifPresent { peerBuilder.setEndpoint(it) }
            peer.preSharedKey.ifPresent { peerBuilder.setPreSharedKey(it) }
            peer.persistentKeepalive.ifPresent { peerBuilder.setPersistentKeepalive(it) }
            configBuilder.addPeer(peerBuilder.build())
        }
        return configBuilder.build()
    }

    private fun extractCommentName(raw: String): String? {
        return raw.lineSequence()
            .take(10)
            .map { it.trim() }
            .firstOrNull { it.startsWith("#") && it.length in 3..64 }
            ?.removePrefix("#")
            ?.trim()
            ?.takeIf { !it.contains("privatekey", ignoreCase = true) && !it.startsWith("[") }
    }

    private fun detectProviderFromText(raw: String, endpoint: String, name: String): String {
        val combined = "$raw $endpoint $name".lowercase()
        return when {
            "proton" in combined -> "Proton VPN"
            "windscribe" in combined -> "Windscribe"
            "hide.me" in combined || "hideme" in combined -> "hide.me"
            "vpnbook" in combined -> "VPNBook"
            "mullvad" in combined -> "Mullvad"
            "cloudflare" in combined || "engage.cloudflareclient.com" in combined -> "Cloudflare WARP"
            else -> "Manual (.conf)"
        }
    }

    private fun detectCountryHint(name: String, endpoint: String): String {
        val text = "$name $endpoint".lowercase()
        return when {
            Regex("""\b(us|usa|united states|miami|new york|nyc|los angeles|dallas|chicago)\b""").containsMatchIn(text) -> "US"
            Regex("""\b(nl|netherlands|amsterdam)\b""").containsMatchIn(text) -> "NL"
            Regex("""\b(de|germany|frankfurt|berlin)\b""").containsMatchIn(text) -> "DE"
            Regex("""\b(ch|switzerland|zurich)\b""").containsMatchIn(text) -> "CH"
            Regex("""\b(jp|japan|tokyo)\b""").containsMatchIn(text) -> "JP"
            Regex("""\b(ca|canada|toronto|montreal)\b""").containsMatchIn(text) -> "CA"
            Regex("""\b(gb|uk|london)\b""").containsMatchIn(text) -> "GB"
            Regex("""\b(fr|france|paris)\b""").containsMatchIn(text) -> "FR"
            Regex("""\b(pl|poland|warsaw)\b""").containsMatchIn(text) -> "PL"
            Regex("""\b(ro|romania|bucharest)\b""").containsMatchIn(text) -> "RO"
            Regex("""\b(es|spain|madrid)\b""").containsMatchIn(text) -> "ES"
            Regex("""\b(mx|mexico)\b""").containsMatchIn(text) -> "MX"
            else -> ""
        }
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(4).joinToString("") { "%02x".format(it) }.uppercase()
    }
}
