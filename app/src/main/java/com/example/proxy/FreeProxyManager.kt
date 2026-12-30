package com.example.proxy

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.Locale

data class ProxyEndpoint(
    val host: String,
    val port: Int,
    val protocol: String,
    val country: String = "",
    val latencyMs: Int? = null,
    val anonymity: String = ""
) {
    val proxyUrl: String
        get() = "$protocol://$host:$port"

    val displayCountry: String
        get() = country.uppercase(Locale.ROOT).takeIf { it.length == 2 } ?: ""

    val flagEmoji: String
        get() = FreeProxyManager.countryCodeToFlag(displayCountry)
}

/**
 * Obtiene listas públicas en vivo de proxies gratuitos (HTTP/HTTPS/SOCKS5) desde APIs abiertas
 * (ProxyScrape y Geonode), valida su conectividad TCP real y permite asignar uno aleatorio por perfil.
 */
class FreeProxyManager {

    @Volatile
    private var cachedPool: List<ProxyEndpoint> = emptyList()

    @Volatile
    private var lastFetchAtMs: Long = 0L

    suspend fun getProxyPool(forceRefresh: Boolean = false): Result<List<ProxyEndpoint>> =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (!forceRefresh && cachedPool.isNotEmpty() && (now - lastFetchAtMs) < CACHE_TTL_MS) {
                return@withContext Result.success(cachedPool)
            }

            val merged = LinkedHashMap<String, ProxyEndpoint>()
            var lastError: Throwable? = null

            runCatching {
                val body = fetchUrlText(PROXYSCRAPE_V4_URL)
                parseProxyScrapeJson(body).forEach { merged.putIfAbsent(it.proxyUrl, it) }
            }.onFailure { lastError = it }

            runCatching {
                val body = fetchUrlText(GEONODE_API_URL)
                parseGeonodeJson(body).forEach { merged.putIfAbsent(it.proxyUrl, it) }
            }.onFailure { lastError = it }

            if (merged.isEmpty()) {
                return@withContext if (cachedPool.isNotEmpty()) {
                    Result.success(cachedPool)
                } else {
                    Result.failure(
                        lastError ?: IllegalStateException("No se encontraron proxies disponibles")
                    )
                }
            }

            val list = merged.values.toList().shuffled()
            cachedPool = list
            lastFetchAtMs = now
            Result.success(list)
        }

    suspend fun pickWorkingRandomProxy(
        excludeUrl: String? = null,
        protocolFilter: String? = null,
        maxCandidatesToProbe: Int = 48
    ): Result<ProxyEndpoint> = withContext(Dispatchers.IO) {
        val poolResult = getProxyPool(forceRefresh = false)
        val rawPool = poolResult.getOrElse { return@withContext Result.failure(it) }

        val candidates = rawPool
            .asSequence()
            .filter { endpoint ->
                (excludeUrl.isNullOrBlank() || !endpoint.proxyUrl.equals(excludeUrl, ignoreCase = true)) &&
                    (protocolFilter.isNullOrBlank() || endpoint.protocol.equals(protocolFilter, ignoreCase = true))
            }
            .shuffled()
            .take(maxCandidatesToProbe)
            .toList()

        if (candidates.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("No hay candidatos disponibles para ese filtro")
            )
        }

        // Probar en lotes concurrentes para encontrar un proxy activo en pocos segundos
        val batchSize = 12
        for (batch in candidates.chunked(batchSize)) {
            val working = coroutineScope {
                batch.map { endpoint ->
                    async(Dispatchers.IO) {
                        val rtt = testTcpLatency(endpoint.host, endpoint.port, PROBE_TIMEOUT_MS)
                        if (rtt != null) endpoint.copy(latencyMs = rtt) else null
                    }
                }.awaitAll().filterNotNull()
            }
            if (working.isNotEmpty()) {
                val best = working.minByOrNull { it.latencyMs ?: Int.MAX_VALUE } ?: working.first()
                return@withContext Result.success(best)
            }
        }

        Result.failure(
            IllegalStateException("Ningún proxy del lote respondió a tiempo. Intenta de nuevo.")
        )
    }

    suspend fun testProxyAddress(proxyAddress: String, timeoutMs: Int = 3500): Int? {
        val parsed = normalizeManualProxy(proxyAddress) ?: return null
        return testTcpLatency(parsed.host, parsed.port, timeoutMs)
    }

    suspend fun testTcpLatency(host: String, port: Int, timeoutMs: Int = PROBE_TIMEOUT_MS): Int? =
        withContext(Dispatchers.IO) {
            if (port !in 1..65535 || host.isBlank()) return@withContext null
            val startNs = System.nanoTime()
            runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), timeoutMs)
                }
                ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
            }.getOrNull()
        }

    private fun fetchUrlText(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 10_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Mozilla/5.0 (Android) PerfilBrowser")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Error HTTP $code al consultar lista de proxies")
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val CACHE_TTL_MS = 5 * 60 * 1000L
        private const val PROBE_TIMEOUT_MS = 2_200

        private const val PROXYSCRAPE_V4_URL =
            "https://api.proxyscrape.com/v4/free-proxy-list/get?request=displayproxies&protocol=http,socks5&format=json&timeout=10000&country=all"
        private const val GEONODE_API_URL =
            "https://proxylist.geonode.com/api/proxy-list?limit=150&page=1&sort_by=lastChecked&sort_type=desc&protocols=http,https,socks5"

        private val ALLOWED_PROTOCOLS = setOf("http", "https", "socks5")
        private val HOST_REGEX = Regex("""^(\[[0-9a-fA-F:]+]|[a-zA-Z0-9._-]+)$""")

        fun parseProxyScrapeJson(jsonText: String): List<ProxyEndpoint> {
            val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return emptyList()
            val array = root.optJSONArray("proxies") ?: return emptyList()
            val result = ArrayList<ProxyEndpoint>(array.length())
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val alive = if (item.has("alive")) item.optBoolean("alive", true) else true
                if (!alive) continue
                val ip = item.optString("ip").trim()
                val port = item.optInt("port", -1)
                val protocol = item.optString("protocol").trim().lowercase(Locale.ROOT)
                    .ifBlank { "http" }
                if (!isValidHost(ip) || port !in 1..65535 || protocol !in ALLOWED_PROTOCOLS) continue

                val country = item.optJSONObject("ip_data")
                    ?.optString("countryCode")
                    .orEmpty()
                    .trim()
                    .uppercase(Locale.ROOT)
                val timeoutMs = item.optDouble("timeout", -1.0)
                    .takeIf { it.isFinite() && it > 0 }?.toInt()
                val anonymity = item.optString("anonymity").trim()

                result.add(
                    ProxyEndpoint(
                        host = ip,
                        port = port,
                        protocol = protocol,
                        country = country,
                        latencyMs = timeoutMs,
                        anonymity = anonymity
                    )
                )
            }
            return result
        }

        fun parseGeonodeJson(jsonText: String): List<ProxyEndpoint> {
            val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return emptyList()
            val array = root.optJSONArray("data") ?: return emptyList()
            val result = ArrayList<ProxyEndpoint>(array.length())
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val ip = item.optString("ip").trim()
                val portRaw = item.optString("port").trim()
                val port = portRaw.toIntOrNull() ?: item.optInt("port", -1)
                val protocolsArray = item.optJSONArray("protocols")
                val protocol = buildList {
                    if (protocolsArray != null) {
                        for (j in 0 until protocolsArray.length()) {
                            add(protocolsArray.optString(j).trim().lowercase(Locale.ROOT))
                        }
                    }
                }.firstOrNull { it in ALLOWED_PROTOCOLS } ?: continue

                if (!isValidHost(ip) || port !in 1..65535) continue

                val country = item.optString("country").trim().uppercase(Locale.ROOT)
                val latency = item.optDouble("latency", -1.0)
                    .takeIf { it.isFinite() && it > 0 }?.toInt()
                val anonymity = item.optString("anonymityLevel").trim()

                result.add(
                    ProxyEndpoint(
                        host = ip,
                        port = port,
                        protocol = protocol,
                        country = country,
                        latencyMs = latency,
                        anonymity = anonymity
                    )
                )
            }
            return result
        }

        fun normalizeManualProxy(rawInput: String): ProxyEndpoint? {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) return null

            val lower = trimmed.lowercase(Locale.ROOT)
            val (protocol, hostAndPort) = when {
                lower.startsWith("http://") -> "http" to trimmed.substring(7)
                lower.startsWith("https://") -> "https" to trimmed.substring(8)
                lower.startsWith("socks5://") -> "socks5" to trimmed.substring(9)
                lower.startsWith("socks://") -> "socks5" to trimmed.substring(8)
                "://" in trimmed -> return null
                else -> "http" to trimmed
            }

            val cleaned = hostAndPort.substringBefore('/').trim()
            val (host, portStr) = if (cleaned.startsWith("[")) {
                val closeIdx = cleaned.indexOf(']')
                if (closeIdx <= 1 || closeIdx + 1 >= cleaned.length || cleaned[closeIdx + 1] != ':') {
                    return null
                }
                cleaned.substring(0, closeIdx + 1) to cleaned.substring(closeIdx + 2)
            } else {
                val colonIdx = cleaned.lastIndexOf(':')
                if (colonIdx <= 0 || colonIdx == cleaned.lastIndex) return null
                cleaned.substring(0, colonIdx).trim() to cleaned.substring(colonIdx + 1).trim()
            }

            val port = portStr.toIntOrNull() ?: return null
            if (!isValidHost(host) || port !in 1..65535) return null

            return ProxyEndpoint(
                host = host,
                port = port,
                protocol = protocol
            )
        }

        private fun isValidHost(host: String): Boolean =
            host.isNotBlank() && host.length <= 253 && HOST_REGEX.matches(host)

        fun countryCodeToFlag(countryCode: String): String {
            val code = countryCode.trim().uppercase(Locale.ROOT)
            if (code.length != 2 || !code[0].isLetter() || !code[1].isLetter()) return "🌐"
            val first = Character.toChars(0x1F1E6 + (code[0] - 'A'))
            val second = Character.toChars(0x1F1E6 + (code[1] - 'A'))
            return String(first) + String(second)
        }
    }
}
