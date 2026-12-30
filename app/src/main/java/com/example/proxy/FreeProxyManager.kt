package com.example.proxy

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.Locale
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class ProxyEndpoint(
    val host: String,
    val port: Int,
    /** Protocolo real para WebView ProxyController: "http", "https" o "socks5". */
    val protocol: String,
    val country: String = "",
    val latencyMs: Int? = null,
    val anonymity: String = "",
    val verifiedHttps: Boolean = false,
    val source: String = ""
) {
    val proxyUrl: String
        get() = "$protocol://$host:$port"

    val displayCountry: String
        get() = country.uppercase(Locale.ROOT).takeIf { it.length == 2 } ?: ""

    val flagEmoji: String
        get() = FreeProxyManager.countryCodeToFlag(displayCountry)
}

/**
 * Obtiene listas públicas actualizadas continuamente (monosans, proxifly, ProxyScrape ssl=yes, Geonode),
 * verifica en tiempo real que cada proxy permita túnel HTTPS (HTTP CONNECT o SOCKS5 + TLS handshake)
 * y soporta importar archivos JSON externos.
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

            // Conservar verificados previos si no es recarga forzada
            val previousVerified = if (forceRefresh) emptyList() else cachedPool.filter { it.verifiedHttps }
            val merged = LinkedHashMap<String, ProxyEndpoint>()
            previousVerified.forEach { merged[it.proxyUrl] = it }

            var lastError: Throwable? = null
            coroutineScope {
                val jobs = listOf(
                    async(Dispatchers.IO) {
                        runCatching {
                            parseMonosansJson(fetchUrlText(MONOSANS_JSON_URL))
                        }
                    },
                    async(Dispatchers.IO) {
                        runCatching {
                            parseProxiflyJson(fetchUrlText(PROXIFLY_HTTPS_JSON_URL), defaultSource = "proxifly")
                        }
                    },
                    async(Dispatchers.IO) {
                        runCatching {
                            parseProxiflyJson(fetchUrlText(PROXIFLY_HTTP_JSON_URL), defaultSource = "proxifly")
                        }
                    },
                    async(Dispatchers.IO) {
                        runCatching {
                            parseProxyScrapeJson(fetchUrlText(PROXYSCRAPE_HTTP_SSL_URL))
                        }
                    },
                    async(Dispatchers.IO) {
                        runCatching {
                            parseProxyScrapeJson(fetchUrlText(PROXYSCRAPE_SOCKS5_URL))
                        }
                    },
                    async(Dispatchers.IO) {
                        runCatching {
                            parseGeonodeJson(fetchUrlText(GEONODE_API_URL))
                        }
                    }
                )
                jobs.awaitAll().forEach { res ->
                    res.onSuccess { items ->
                        items.forEach { merged.putIfAbsent(it.proxyUrl, it) }
                    }.onFailure { err ->
                        lastError = err
                    }
                }
            }

            if (merged.isEmpty()) {
                return@withContext if (cachedPool.isNotEmpty()) {
                    Result.success(cachedPool)
                } else {
                    Result.failure(
                        lastError ?: IllegalStateException("No se pudieron descargar listas de proxies")
                    )
                }
            }

            // Priorizar verificados primero y luego los que reportan menor latencia
            val sorted = merged.values.sortedWith(
                compareByDescending<ProxyEndpoint> { it.verifiedHttps }
                    .thenBy { it.latencyMs ?: Int.MAX_VALUE }
            )
            cachedPool = sorted
            lastFetchAtMs = now
            Result.success(sorted)
        }

    /**
     * Prueba en paralelo proxies de la lista verificando que REALMENTE abran túnel HTTPS (CONNECT/SOCKS5 + TLS)
     * y devuelve una lista con los que funcionan en tiempo real, ordenados por velocidad.
     */
    suspend fun findWorkingProxies(
        protocolFilter: String? = null,
        maxToFind: Int = 8,
        maxCandidatesToProbe: Int = 80
    ): Result<List<ProxyEndpoint>> = withContext(Dispatchers.IO) {
        val pool = getProxyPool(forceRefresh = false).getOrElse {
            return@withContext Result.failure(it)
        }

        val candidates = pool
            .asSequence()
            .filter { endpoint ->
                protocolFilter.isNullOrBlank() || endpoint.protocol.equals(protocolFilter, ignoreCase = true)
            }
            .take(maxCandidatesToProbe)
            .toList()

        if (candidates.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("No hay proxies disponibles para ese filtro")
            )
        }

        val verified = mutableListOf<ProxyEndpoint>()
        val batchSize = 14
        for (batch in candidates.chunked(batchSize)) {
            val batchWorking = coroutineScope {
                batch.map { endpoint ->
                    async(Dispatchers.IO) { verifyEndpointForHttps(endpoint, VERIFY_TIMEOUT_MS) }
                }.awaitAll().filterNotNull()
            }
            verified.addAll(batchWorking)
            if (verified.size >= maxToFind) break
        }

        if (verified.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("Ningún proxy superó la prueba HTTPS real. Actualiza la lista e intenta de nuevo.")
            )
        }

        val sortedWorking = verified
            .distinctBy { it.proxyUrl }
            .sortedBy { it.latencyMs ?: Int.MAX_VALUE }

        // Actualizar caché colocando los recién verificados arriba
        val merged = LinkedHashMap<String, ProxyEndpoint>()
        sortedWorking.forEach { merged[it.proxyUrl] = it }
        cachedPool.forEach { merged.putIfAbsent(it.proxyUrl, it) }
        cachedPool = merged.values.toList()

        Result.success(sortedWorking)
    }

    suspend fun pickWorkingRandomProxy(
        excludeUrl: String? = null,
        protocolFilter: String? = null,
        maxCandidatesToProbe: Int = 70
    ): Result<ProxyEndpoint> = withContext(Dispatchers.IO) {
        val pool = getProxyPool(forceRefresh = false).getOrElse {
            return@withContext Result.failure(it)
        }

        val candidates = pool
            .asSequence()
            .filter { endpoint ->
                (excludeUrl.isNullOrBlank() || !endpoint.proxyUrl.equals(excludeUrl, ignoreCase = true)) &&
                    (protocolFilter.isNullOrBlank() || endpoint.protocol.equals(protocolFilter, ignoreCase = true))
            }
            .toList()
            .let { list ->
                // Mezclar dentro de los primeros mejores + muestra aleatoria del resto
                val head = list.take(60).shuffled()
                val tail = list.drop(60).shuffled().take(40)
                (head + tail).take(maxCandidatesToProbe)
            }

        if (candidates.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("No hay candidatos disponibles para ese filtro")
            )
        }

        val batchSize = 14
        for (batch in candidates.chunked(batchSize)) {
            val working = coroutineScope {
                batch.map { endpoint ->
                    async(Dispatchers.IO) { verifyEndpointForHttps(endpoint, VERIFY_TIMEOUT_MS) }
                }.awaitAll().filterNotNull()
            }
            if (working.isNotEmpty()) {
                val best = working.minByOrNull { it.latencyMs ?: Int.MAX_VALUE } ?: working.first()
                // Promover al inicio de la caché
                val merged = LinkedHashMap<String, ProxyEndpoint>()
                merged[best.proxyUrl] = best
                cachedPool.forEach { merged.putIfAbsent(it.proxyUrl, it) }
                cachedPool = merged.values.toList()
                return@withContext Result.success(best)
            }
        }

        Result.failure(
            IllegalStateException("Ningún proxy del lote superó la prueba HTTPS real. Intenta de nuevo.")
        )
    }

    /**
     * Verifica de extremo a extremo que el proxy abra un túnel real HTTPS y complete el handshake TLS.
     * Devuelve el ProxyEndpoint normalizado (p. ej. http:// en lugar de https:// si acepta CONNECT plano)
     * con latencyMs real, o null si no funciona para HTTPS.
     */
    suspend fun verifyProxyAddressForHttps(proxyAddress: String, timeoutMs: Int = 4500): ProxyEndpoint? {
        val parsed = normalizeManualProxy(proxyAddress) ?: return null
        return verifyEndpointForHttps(parsed, timeoutMs)
    }

    suspend fun verifyEndpointForHttps(
        endpoint: ProxyEndpoint,
        timeoutMs: Int = VERIFY_TIMEOUT_MS
    ): ProxyEndpoint? = withContext(Dispatchers.IO) {
        if (endpoint.port !in 1..65535 || endpoint.host.isBlank()) return@withContext null

        when (endpoint.protocol.lowercase(Locale.ROOT)) {
            "socks5" -> {
                val rtt = probeSocks5Https(endpoint.host, endpoint.port, timeoutMs) ?: return@withContext null
                endpoint.copy(latencyMs = rtt, verifiedHttps = true)
            }

            "https" -> {
                // Muchas listas etiquetan proxies HTTP CONNECT como "https": probar CONNECT plano primero
                val plainRtt = probeHttpConnectHttps(endpoint.host, endpoint.port, useTlsToProxy = false, timeoutMs)
                if (plainRtt != null) {
                    return@withContext endpoint.copy(protocol = "http", latencyMs = plainRtt, verifiedHttps = true)
                }
                val tlsRtt = probeHttpConnectHttps(endpoint.host, endpoint.port, useTlsToProxy = true, timeoutMs)
                    ?: return@withContext null
                endpoint.copy(protocol = "https", latencyMs = tlsRtt, verifiedHttps = true)
            }

            else -> {
                val rtt = probeHttpConnectHttps(endpoint.host, endpoint.port, useTlsToProxy = false, timeoutMs)
                    ?: return@withContext null
                endpoint.copy(protocol = "http", latencyMs = rtt, verifiedHttps = true)
            }
        }
    }

    private fun probeHttpConnectHttps(
        host: String,
        port: Int,
        useTlsToProxy: Boolean,
        timeoutMs: Int
    ): Int? {
        val startNs = System.nanoTime()
        return runCatching {
            val rawSocket = Socket()
            try {
                rawSocket.soTimeout = timeoutMs
                rawSocket.connect(InetSocketAddress(host, port), timeoutMs)
                val proxySocket: Socket = if (useTlsToProxy) {
                    val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                    (factory.createSocket(rawSocket, host, port, true) as SSLSocket).apply {
                        soTimeout = timeoutMs
                        startHandshake()
                    }
                } else {
                    rawSocket
                }

                val out = proxySocket.getOutputStream()
                val connectReq = "CONNECT $TEST_HOST:$TEST_PORT HTTP/1.1\r\n" +
                    "Host: $TEST_HOST:$TEST_PORT\r\n" +
                    "Proxy-Connection: keep-alive\r\n\r\n"
                out.write(connectReq.toByteArray(Charsets.US_ASCII))
                out.flush()

                val statusLine = readHttpStatusLine(proxySocket.getInputStream()) ?: return@runCatching null
                if (!isHttp200(statusLine)) return@runCatching null

                // Confirmar TLS handshake real a través del túnel hacia TEST_HOST
                val tlsFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
                (tlsFactory.createSocket(proxySocket, TEST_HOST, TEST_PORT, true) as SSLSocket).use { tls ->
                    tls.soTimeout = timeoutMs
                    tls.startHandshake()
                }
                ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
            } finally {
                runCatching { rawSocket.close() }
            }
        }.getOrNull()
    }

    private fun probeSocks5Https(
        host: String,
        port: Int,
        timeoutMs: Int
    ): Int? {
        val startNs = System.nanoTime()
        return runCatching {
            Socket().use { socket ->
                socket.soTimeout = timeoutMs
                socket.connect(InetSocketAddress(host, port), timeoutMs)

                val out = socket.getOutputStream()
                val input = socket.getInputStream()

                // Greeting SOCKS5 sin autenticación
                out.write(byteArrayOf(0x05, 0x01, 0x00))
                out.flush()
                val greetReply = readExact(input, 2) ?: return@runCatching null
                if (greetReply[0] != 0x05.toByte() || greetReply[1] != 0x00.toByte()) {
                    return@runCatching null
                }

                // Solicitud CONNECT por nombre de dominio (resolución remota)
                val hostBytes = TEST_HOST.toByteArray(Charsets.US_ASCII)
                val req = ByteArray(7 + hostBytes.size)
                req[0] = 0x05 // VER
                req[1] = 0x01 // CMD CONNECT
                req[2] = 0x00 // RSV
                req[3] = 0x03 // ATYP DOMAINNAME
                req[4] = hostBytes.size.toByte()
                System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
                req[5 + hostBytes.size] = ((TEST_PORT shr 8) and 0xFF).toByte()
                req[6 + hostBytes.size] = (TEST_PORT and 0xFF).toByte()
                out.write(req)
                out.flush()

                val header = readExact(input, 4) ?: return@runCatching null
                if (header[0] != 0x05.toByte() || header[1] != 0x00.toByte()) {
                    return@runCatching null
                }
                // Consumir BND.ADDR + BND.PORT
                when (header[3].toInt() and 0xFF) {
                    0x01 -> readExact(input, 4 + 2) ?: return@runCatching null
                    0x04 -> readExact(input, 16 + 2) ?: return@runCatching null
                    0x03 -> {
                        val lenBuf = readExact(input, 1) ?: return@runCatching null
                        readExact(input, (lenBuf[0].toInt() and 0xFF) + 2) ?: return@runCatching null
                    }
                    else -> return@runCatching null
                }

                // Confirmar TLS handshake real hacia TEST_HOST
                val tlsFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
                (tlsFactory.createSocket(socket, TEST_HOST, TEST_PORT, false) as SSLSocket).use { tls ->
                    tls.soTimeout = timeoutMs
                    tls.startHandshake()
                }
                ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
            }
        }.getOrNull()
    }

    private fun readHttpStatusLine(input: InputStream): String? {
        val sb = StringBuilder()
        var firstLine: String? = null
        var prev = -1
        var total = 0
        while (total < 4096) {
            val b = input.read()
            if (b == -1) break
            total++
            val c = b.toChar()
            if (firstLine == null) {
                if (c == '\n') {
                    firstLine = sb.toString().trim()
                    sb.setLength(0)
                } else if (c != '\r') {
                    sb.append(c)
                }
            } else {
                sb.append(c)
                if (sb.endsWith("\r\n\r\n") || (prev == '\n'.code && c == '\n')) break
            }
            if (firstLine != null && sb.length == 2 && sb.toString() == "\r\n") break
            prev = b
        }
        return firstLine
    }

    private fun readExact(input: InputStream, count: Int): ByteArray? {
        val buf = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(buf, offset, count - offset)
            if (read <= 0) return null
            offset += read
        }
        return buf
    }

    private fun isHttp200(statusLine: String): Boolean {
        val parts = statusLine.split(' ')
        return parts.size >= 2 && parts[0].startsWith("HTTP/", ignoreCase = true) && parts[1] == "200"
    }

    fun importFromJsonText(jsonText: String): List<ProxyEndpoint> {
        val imported = parseAnyJson(jsonText)
        if (imported.isNotEmpty()) {
            val merged = LinkedHashMap<String, ProxyEndpoint>()
            imported.forEach { merged.putIfAbsent(it.proxyUrl, it) }
            cachedPool.forEach { merged.putIfAbsent(it.proxyUrl, it) }
            cachedPool = merged.values.toList()
            lastFetchAtMs = System.currentTimeMillis()
        }
        return imported
    }

    private fun fetchUrlText(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 10_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json,text/plain")
            setRequestProperty("User-Agent", "Mozilla/5.0 (Android) PerfilBrowser")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Error HTTP $code al consultar $url")
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val CACHE_TTL_MS = 2 * 60 * 1000L
        private const val VERIFY_TIMEOUT_MS = 3_000
        private const val TEST_HOST = "example.com"
        private const val TEST_PORT = 443

        // Fuentes actualizadas continuamente (verificadas cada pocos minutos)
        private const val MONOSANS_JSON_URL =
            "https://raw.githubusercontent.com/monosans/proxy-list/main/proxies.json"
        private const val PROXIFLY_HTTPS_JSON_URL =
            "https://cdn.jsdelivr.net/gh/proxifly/free-proxy-list@main/proxies/protocols/https/data.json"
        private const val PROXIFLY_HTTP_JSON_URL =
            "https://cdn.jsdelivr.net/gh/proxifly/free-proxy-list@main/proxies/protocols/http/data.json"
        private const val PROXYSCRAPE_HTTP_SSL_URL =
            "https://api.proxyscrape.com/v4/free-proxy-list/get?request=displayproxies&protocol=http&ssl=yes&format=json&timeout=5000&country=all"
        private const val PROXYSCRAPE_SOCKS5_URL =
            "https://api.proxyscrape.com/v4/free-proxy-list/get?request=displayproxies&protocol=socks5&format=json&timeout=5000&country=all"
        private const val GEONODE_API_URL =
            "https://proxylist.geonode.com/api/proxy-list?limit=100&page=1&sort_by=lastChecked&sort_type=desc&protocols=http,https,socks5"

        private val ALLOWED_PROTOCOLS = setOf("http", "https", "socks5")
        private val HOST_REGEX = Regex("""^(\[[0-9a-fA-F:]+]|[a-zA-Z0-9._-]+)$""")

        /** Detecta automáticamente el formato JSON (monosans, proxifly, ProxyScrape, Geonode o simple). */
        fun parseAnyJson(jsonText: String): List<ProxyEndpoint> {
            val trimmed = jsonText.trim()
            if (trimmed.isEmpty()) return emptyList()
            if (trimmed.startsWith("[")) {
                val monosans = parseMonosansJson(trimmed)
                if (monosans.isNotEmpty()) return monosans
                return parseProxiflyJson(trimmed, defaultSource = "json")
            }
            val root = runCatching { JSONObject(trimmed) }.getOrNull() ?: return emptyList()
            if (root.has("proxies")) return parseProxyScrapeJson(trimmed)
            if (root.has("data")) return parseGeonodeJson(trimmed)
            return emptyList()
        }

        fun parseMonosansJson(jsonText: String): List<ProxyEndpoint> {
            val array = runCatching { JSONArray(jsonText) }.getOrNull() ?: return emptyList()
            val result = ArrayList<ProxyEndpoint>(array.length())
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                if (!item.isNull("username") && item.optString("username").isNotBlank()) continue
                val host = item.optString("host").trim()
                val port = item.optInt("port", -1)
                val protocol = item.optString("protocol").trim().lowercase(Locale.ROOT)
                if (!isValidHost(host) || port !in 1..65535 || protocol !in ALLOWED_PROTOCOLS) continue

                val country = item.optJSONObject("geolocation")
                    ?.optJSONObject("country")
                    ?.optString("iso_code")
                    .orEmpty()
                    .trim()
                    .uppercase(Locale.ROOT)
                val timeoutSec = item.optDouble("timeout", -1.0)
                val latencyMs = if (timeoutSec.isFinite() && timeoutSec > 0) (timeoutSec * 1000).toInt() else null

                result.add(
                    ProxyEndpoint(
                        host = host,
                        port = port,
                        protocol = protocol,
                        country = country,
                        latencyMs = latencyMs,
                        source = "monosans"
                    )
                )
            }
            return result
        }

        fun parseProxiflyJson(jsonText: String, defaultSource: String = "proxifly"): List<ProxyEndpoint> {
            val array = runCatching { JSONArray(jsonText) }.getOrNull() ?: return emptyList()
            val result = ArrayList<ProxyEndpoint>(array.length())
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val proxyField = item.optString("proxy").trim()
                val parsedFromUrl = if (proxyField.isNotBlank()) normalizeManualProxy(proxyField) else null

                val ip = item.optString("ip").trim().ifBlank { parsedFromUrl?.host.orEmpty() }
                val port = item.optInt("port", -1).takeIf { it in 1..65535 } ?: parsedFromUrl?.port ?: -1
                val protocol = item.optString("protocol").trim().lowercase(Locale.ROOT)
                    .ifBlank { parsedFromUrl?.protocol.orEmpty() }
                    .ifBlank { "http" }
                if (!isValidHost(ip) || port !in 1..65535 || protocol !in ALLOWED_PROTOCOLS) continue

                val country = item.optJSONObject("geolocation")
                    ?.optString("country")
                    .orEmpty()
                    .ifBlank { item.optString("country") }
                    .trim()
                    .uppercase(Locale.ROOT)
                val anonymity = item.optString("anonymity").trim()

                result.add(
                    ProxyEndpoint(
                        host = ip,
                        port = port,
                        protocol = protocol,
                        country = country,
                        anonymity = anonymity,
                        source = defaultSource
                    )
                )
            }
            return result
        }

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
                    .ifBlank { item.optString("country") }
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
                        anonymity = anonymity,
                        source = "proxyscrape"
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
                        anonymity = anonymity,
                        source = "geonode"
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
