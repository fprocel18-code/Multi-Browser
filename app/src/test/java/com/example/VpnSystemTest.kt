package com.example

import com.example.vpn.PublicIpVerifier
import com.example.vpn.VpnCipher
import com.example.vpn.VpnConfigImportResult
import com.example.vpn.VpnConfigImporter
import com.example.vpn.VpnProviderManager
import com.example.vpn.VpnSecureStore
import com.wireguard.crypto.KeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class VpnSystemTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildValidWireGuardConfig(
        comment: String = "ProtonVPN NL Free",
        dns: String = "10.2.0.1",
        endpoint: String = "185.159.157.10:51820",
        excludedApps: String? = null
    ): Pair<String, String> {
        val clientKeys = KeyPair()
        val serverKeys = KeyPair()
        val privateKey = clientKeys.privateKey.toBase64()
        val serverPublicKey = serverKeys.publicKey.toBase64()
        val excludedLine = excludedApps?.let { "ExcludedApplications = $it\n" } ?: ""
        val conf = """
            # $comment
            [Interface]
            PrivateKey = $privateKey
            Address = 10.2.0.2/32
            DNS = $dns
            ${excludedLine}MTU = 1420

            [Peer]
            PublicKey = $serverPublicKey
            AllowedIPs = 0.0.0.0/0, ::/0
            Endpoint = $endpoint
            PersistentKeepalive = 25
        """.trimIndent()
        return conf to privateKey
    }

    private class TestXorCipher(private val key: Byte = 0x5A) : VpnCipher {
        override fun encrypt(plainBytes: ByteArray): ByteArray =
            ByteArray(plainBytes.size) { i -> (plainBytes[i].toInt() xor key.toInt()).toByte() }

        override fun decrypt(cipherBytes: ByteArray): ByteArray =
            ByteArray(cipherBytes.size) { i -> (cipherBytes[i].toInt() xor key.toInt()).toByte() }
    }

    @Test
    fun parseValidConfig_extractsMetadataAndHidesPrivateKey() {
        val (conf, privateKey) = buildValidWireGuardConfig(
            comment = "Proton Free NL",
            dns = "10.2.0.1",
            endpoint = "185.159.157.10:51820"
        )

        val result = VpnConfigImporter.parseAndValidate(conf, suggestedName = "mi-nl.conf")
        assertTrue(result is VpnConfigImportResult.Success)
        val success = result as VpnConfigImportResult.Success

        assertEquals("mi-nl", success.metadata.name)
        assertEquals("Proton VPN", success.metadata.provider)
        assertEquals("NL", success.metadata.country)
        assertEquals("185.159.157.10:51820", success.metadata.endpoint)
        assertEquals(listOf("10.2.0.2/32"), success.metadata.interfaceAddresses)
        assertEquals(listOf("10.2.0.1"), success.metadata.dnsServers)
        assertEquals(1420, success.metadata.mtu)
        assertEquals(25, success.metadata.persistentKeepaliveSec)
        assertEquals(8, success.metadata.publicKeyFingerprint.length)
        assertFalse(success.metadata.maskedPrivateKeyHint.contains(privateKey))
        assertFalse(success.metadata.toString().contains(privateKey))
    }

    @Test
    fun parseInvalidConfigs_returnsDescriptiveFailure() {
        assertTrue(VpnConfigImporter.parseAndValidate("") is VpnConfigImportResult.Failure)

        val missingPeer = """
            [Interface]
            PrivateKey = ${KeyPair().privateKey.toBase64()}
            Address = 10.0.0.2/32
        """.trimIndent()
        assertTrue(VpnConfigImporter.parseAndValidate(missingPeer) is VpnConfigImportResult.Failure)

        val missingInterface = """
            [Peer]
            PublicKey = ${KeyPair().publicKey.toBase64()}
            AllowedIPs = 0.0.0.0/0
            Endpoint = 1.2.3.4:51820
        """.trimIndent()
        assertTrue(VpnConfigImporter.parseAndValidate(missingInterface) is VpnConfigImportResult.Failure)

        val badKey = """
            [Interface]
            PrivateKey = not_a_valid_key
            Address = 10.0.0.2/32

            [Peer]
            PublicKey = ${KeyPair().publicKey.toBase64()}
            AllowedIPs = 0.0.0.0/0
            Endpoint = 1.2.3.4:51820
        """.trimIndent()
        assertTrue(VpnConfigImporter.parseAndValidate(badKey) is VpnConfigImportResult.Failure)

        val missingEndpoint = """
            [Interface]
            PrivateKey = ${KeyPair().privateKey.toBase64()}
            Address = 10.0.0.2/32

            [Peer]
            PublicKey = ${KeyPair().publicKey.toBase64()}
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()
        assertTrue(VpnConfigImporter.parseAndValidate(missingEndpoint) is VpnConfigImportResult.Failure)

        val missingAddress = """
            [Interface]
            PrivateKey = ${KeyPair().privateKey.toBase64()}

            [Peer]
            PublicKey = ${KeyPair().publicKey.toBase64()}
            AllowedIPs = 0.0.0.0/0
            Endpoint = 1.2.3.4:51820
        """.trimIndent()
        assertTrue(VpnConfigImporter.parseAndValidate(missingAddress) is VpnConfigImportResult.Failure)
    }

    @Test
    fun buildScopedConfig_includesAppPackageAndDropsExcludedApps() {
        val (conf, _) = buildValidWireGuardConfig(
            excludedApps = "com.android.chrome, org.example.other"
        )
        val scoped = VpnConfigImporter.buildScopedConfig(conf, "com.aistudio.perfilbrowser.vqkrtm")
        assertTrue(scoped.`interface`.includedApplications.contains("com.aistudio.perfilbrowser.vqkrtm"))
        assertEquals(1, scoped.`interface`.includedApplications.size)
        assertTrue(scoped.`interface`.excludedApplications.isEmpty())
    }

    @Test
    fun secureStore_encryptsPayloadAndKeepsIndexFreeOfPrivateKey() {
        val dir = tempFolder.newFolder("vpn_store")
        val store = VpnSecureStore(dir, TestXorCipher())
        val (conf, privateKey) = buildValidWireGuardConfig()
        val parsed = VpnConfigImporter.parseAndValidate(conf, suggestedName = "Servidor DE") as VpnConfigImportResult.Success

        store.saveConfig(parsed.metadata, parsed.rawConfig)

        val indexText = File(dir, "index.json").readText(Charsets.UTF_8)
        assertFalse(indexText.contains(privateKey))
        val encBytes = File(dir, "${parsed.configId}.enc").readBytes()
        assertFalse(String(encBytes, Charsets.UTF_8).contains(privateKey))

        assertEquals(parsed.rawConfig, store.readDecryptedConfig(parsed.configId))

        assertTrue(store.renameConfig(parsed.configId, "Mi Túnel Seguro"))
        assertEquals("Mi Túnel Seguro", store.listMetadata().first().name)

        store.updateVerificationInfo(parsed.configId, "198.51.100.42", "DE", 64)
        val updated = store.listMetadata().first()
        assertEquals("198.51.100.42", updated.lastVerifiedExitIp)
        assertEquals("DE", updated.lastVerifiedCountry)
        assertEquals(64, updated.lastLatencyMs)

        assertTrue(store.deleteConfig(parsed.configId))
        assertTrue(store.listMetadata().isEmpty())
        assertNull(store.readDecryptedConfig(parsed.configId))
    }

    @Test
    fun ipParsers_andCountryFlags_workAccurately() {
        val ipWho = PublicIpVerifier.parseIpWhoIs(
            """{"success":true,"ip":"203.0.113.7","country_code":"nl","country":"Netherlands","city":"Amsterdam","connection":{"isp":"ExampleISP"}}""",
            48
        )
        assertNotNull(ipWho)
        assertEquals("203.0.113.7", ipWho!!.ip)
        assertEquals("NL", ipWho.countryCode)
        assertEquals("Amsterdam, Netherlands", ipWho.displayLocation)
        assertEquals(48, ipWho.latencyMs)

        assertNull(PublicIpVerifier.parseIpWhoIs("""{"success":false,"message":"rate limit"}""", 20))

        val ipApi = PublicIpVerifier.parseIpApiCo(
            """{"ip":"198.51.100.22","country_code":"US","country_name":"United States","city":"Miami","org":"CloudNet"}""",
            91
        )
        assertNotNull(ipApi)
        assertEquals("US", ipApi!!.countryCode)
        assertEquals("CloudNet", ipApi.isp)

        val ipify = PublicIpVerifier.parseIpify("""{"ip":"192.0.2.99"}""", 35)
        assertNotNull(ipify)
        assertEquals("192.0.2.99", ipify!!.ip)

        assertEquals("🇳🇱", PublicIpVerifier.countryCodeToFlag("nl"))
        assertEquals("🌐", PublicIpVerifier.countryCodeToFlag(""))
    }

    @Test
    fun providerManager_listsRealDocumentedProviders() {
        val providers = VpnProviderManager().getSupportedProviders()
        assertTrue(providers.any { it.name.contains("Proton", ignoreCase = true) })
        assertTrue(providers.any { it.name.contains("Windscribe", ignoreCase = true) })
        assertTrue(providers.any { it.name.contains("hide.me", ignoreCase = true) })
        assertTrue(providers.any { it.name.contains("VPNBook", ignoreCase = true) })
        assertTrue(
            providers
                .filter { it.officialUrl.isNotEmpty() }
                .all { it.officialUrl.startsWith("https://") }
        )
    }
}
