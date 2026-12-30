package com.example.vpn

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface VpnCipher {
    fun encrypt(plainBytes: ByteArray): ByteArray
    fun decrypt(cipherBytes: ByteArray): ByteArray
}

/**
 * Cifrado real respaldado por Android Keystore (AES-256-GCM).
 * Las claves privadas de WireGuard nunca se guardan en texto plano ni en Room.
 */
class AndroidKeystoreVpnCipher(
    private val keyAlias: String = "perfil_browser_wg_master_key"
) : VpnCipher {

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    override fun encrypt(plainBytes: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainBytes)
        return ByteArray(1 + iv.size + encrypted.size).apply {
            this[0] = iv.size.toByte()
            System.arraycopy(iv, 0, this, 1, iv.size)
            System.arraycopy(encrypted, 0, this, 1 + iv.size, encrypted.size)
        }
    }

    override fun decrypt(cipherBytes: ByteArray): ByteArray {
        require(cipherBytes.size > 13) { "Archivo cifrado inválido" }
        val ivLength = cipherBytes[0].toInt() and 0xFF
        require(ivLength in 12..16 && cipherBytes.size > 1 + ivLength) { "IV inválido" }
        val iv = cipherBytes.copyOfRange(1, 1 + ivLength)
        val payload = cipherBytes.copyOfRange(1 + ivLength, cipherBytes.size)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(payload)
    }
}

/**
 * Almacén seguro local para configuraciones WireGuard:
 * - El contenido completo (incluyendo PrivateKey/PresharedKey) se cifra en disco con AES-GCM.
 * - El índice JSON guarda únicamente metadatos NO sensibles.
 */
class VpnSecureStore(
    private val baseDir: File,
    private val cipher: VpnCipher = AndroidKeystoreVpnCipher()
) {
    constructor(context: Context) : this(
        baseDir = File(context.applicationContext.filesDir, "vpn_configs"),
        cipher = AndroidKeystoreVpnCipher()
    )

    private val indexFile: File get() = File(baseDir, "index.json")
    private val prefsFile: File get() = File(baseDir, "prefs.json")

    private fun ensureDir() {
        if (!baseDir.exists()) baseDir.mkdirs()
    }

    private fun configFile(id: String): File {
        val safeId = id.replace(Regex("[^a-zA-Z0-9_-]"), "")
        require(safeId.isNotEmpty()) { "ID de configuración inválido" }
        return File(baseDir, "$safeId.enc")
    }

    @Synchronized
    fun saveConfig(metadata: VpnConfigMetadata, rawConfig: String) {
        ensureDir()
        val encrypted = cipher.encrypt(rawConfig.toByteArray(Charsets.UTF_8))
        configFile(metadata.id).writeBytes(encrypted)

        val all = listMetadata().filterNot { it.id == metadata.id } + metadata
        writeMetadataList(all)
    }

    @Synchronized
    fun readDecryptedConfig(id: String): String? {
        val file = runCatching { configFile(id) }.getOrNull() ?: return null
        if (!file.exists()) return null
        return runCatching {
            val decrypted = cipher.decrypt(file.readBytes())
            String(decrypted, Charsets.UTF_8)
        }.getOrNull()
    }

    @Synchronized
    fun listMetadata(): List<VpnConfigMetadata> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexFile.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { add(fromJson(it)) }
                }
            }.sortedByDescending { it.createdAtMs }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun renameConfig(id: String, newName: String): Boolean {
        val trimmed = newName.trim().take(60)
        if (trimmed.isEmpty()) return false
        val current = listMetadata()
        if (current.none { it.id == id }) return false
        writeMetadataList(current.map { if (it.id == id) it.copy(name = trimmed) else it })
        return true
    }

    @Synchronized
    fun updateVerificationInfo(
        id: String,
        exitIp: String?,
        country: String?,
        latencyMs: Int?
    ) {
        val current = listMetadata()
        val updated = current.map { meta ->
            if (meta.id == id) {
                meta.copy(
                    lastVerifiedAtMs = System.currentTimeMillis(),
                    lastVerifiedExitIp = exitIp ?: meta.lastVerifiedExitIp,
                    lastVerifiedCountry = country?.takeIf { it.isNotBlank() } ?: meta.lastVerifiedCountry,
                    lastLatencyMs = latencyMs ?: meta.lastLatencyMs
                )
            } else {
                meta
            }
        }
        writeMetadataList(updated)
    }

    @Synchronized
    fun deleteConfig(id: String): Boolean {
        val deletedFile = runCatching {
            val f = configFile(id)
            if (f.exists()) f.delete() else true
        }.getOrDefault(false)
        val remaining = listMetadata().filterNot { it.id == id }
        writeMetadataList(remaining)
        if (readLastSelectedConfigId() == id) {
            saveLastSelectedConfigId(remaining.firstOrNull()?.id)
        }
        return deletedFile
    }

    @Synchronized
    fun savePreferences(
        autoReconnect: Boolean,
        blockWebTrafficOnDrop: Boolean,
        lastSelectedId: String? = readLastSelectedConfigId()
    ) {
        ensureDir()
        val obj = JSONObject()
            .put("autoReconnect", autoReconnect)
            .put("blockWebTrafficOnDrop", blockWebTrafficOnDrop)
            .put("lastSelectedId", lastSelectedId ?: "")
        prefsFile.writeText(obj.toString(), Charsets.UTF_8)
    }

    @Synchronized
    fun readAutoReconnect(): Boolean = readPrefsObject().optBoolean("autoReconnect", true)

    @Synchronized
    fun readBlockWebTrafficOnDrop(): Boolean =
        readPrefsObject().optBoolean("blockWebTrafficOnDrop", false)

    @Synchronized
    fun readLastSelectedConfigId(): String? =
        readPrefsObject().optString("lastSelectedId").takeIf { it.isNotBlank() }

    @Synchronized
    fun saveLastSelectedConfigId(id: String?) {
        savePreferences(
            autoReconnect = readAutoReconnect(),
            blockWebTrafficOnDrop = readBlockWebTrafficOnDrop(),
            lastSelectedId = id
        )
    }

    private fun readPrefsObject(): JSONObject {
        if (!prefsFile.exists()) return JSONObject()
        return runCatching { JSONObject(prefsFile.readText(Charsets.UTF_8)) }.getOrDefault(JSONObject())
    }

    private fun writeMetadataList(list: List<VpnConfigMetadata>) {
        ensureDir()
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        indexFile.writeText(arr.toString(), Charsets.UTF_8)
    }

    private fun toJson(m: VpnConfigMetadata): JSONObject = JSONObject().apply {
        put("id", m.id)
        put("name", m.name)
        put("provider", m.provider)
        put("country", m.country)
        put("city", m.city)
        put("endpoint", m.endpoint)
        put("interfaceAddresses", JSONArray(m.interfaceAddresses))
        put("dnsServers", JSONArray(m.dnsServers))
        if (m.mtu != null) put("mtu", m.mtu) else put("mtu", JSONObject.NULL)
        put("allowedIps", JSONArray(m.allowedIps))
        put("hasPresharedKey", m.hasPresharedKey)
        if (m.persistentKeepaliveSec != null) put("persistentKeepaliveSec", m.persistentKeepaliveSec)
        put("publicKeyFingerprint", m.publicKeyFingerprint)
        put("createdAtMs", m.createdAtMs)
        if (m.lastVerifiedAtMs != null) put("lastVerifiedAtMs", m.lastVerifiedAtMs)
        if (!m.lastVerifiedExitIp.isNullOrBlank()) put("lastVerifiedExitIp", m.lastVerifiedExitIp)
        if (!m.lastVerifiedCountry.isNullOrBlank()) put("lastVerifiedCountry", m.lastVerifiedCountry)
        if (m.lastLatencyMs != null) put("lastLatencyMs", m.lastLatencyMs)
    }

    private fun fromJson(o: JSONObject): VpnConfigMetadata = VpnConfigMetadata(
        id = o.optString("id"),
        name = o.optString("name", "WireGuard"),
        provider = o.optString("provider", "Manual (.conf)"),
        country = o.optString("country"),
        city = o.optString("city"),
        endpoint = o.optString("endpoint"),
        interfaceAddresses = jsonArrayToList(o.optJSONArray("interfaceAddresses")),
        dnsServers = jsonArrayToList(o.optJSONArray("dnsServers")),
        mtu = if (o.isNull("mtu")) null else o.optInt("mtu"),
        allowedIps = jsonArrayToList(o.optJSONArray("allowedIps")),
        hasPresharedKey = o.optBoolean("hasPresharedKey", false),
        persistentKeepaliveSec = if (o.has("persistentKeepaliveSec") && !o.isNull("persistentKeepaliveSec")) {
            o.optInt("persistentKeepaliveSec")
        } else null,
        publicKeyFingerprint = o.optString("publicKeyFingerprint"),
        createdAtMs = o.optLong("createdAtMs", 0L),
        lastVerifiedAtMs = if (o.has("lastVerifiedAtMs") && !o.isNull("lastVerifiedAtMs")) {
            o.optLong("lastVerifiedAtMs")
        } else null,
        lastVerifiedExitIp = o.optString("lastVerifiedExitIp").takeIf { it.isNotBlank() },
        lastVerifiedCountry = o.optString("lastVerifiedCountry").takeIf { it.isNotBlank() },
        lastLatencyMs = if (o.has("lastLatencyMs") && !o.isNull("lastLatencyMs")) {
            o.optInt("lastLatencyMs")
        } else null
    )

    private fun jsonArrayToList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val v = arr.optString(i)
                if (v.isNotBlank()) add(v)
            }
        }
    }
}
