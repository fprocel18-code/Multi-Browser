package com.example.vpn

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.Locale

/**
 * Verifica la IP pública real mediante HTTPS antes y después de levantar el túnel WireGuard
 * y ejecuta una comprobación básica de resolución DNS dentro del túnel.
 */
class PublicIpVerifier {

    suspend fun fetchPublicIp(timeoutMs: Int = 6_000): Result<PublicIpInfo> =
        withContext(Dispatchers.IO) {
            var lastError: Throwable? = null

            for (provider in IP_ENDPOINTS) {
                val startNs = System.nanoTime()
                val res = runCatching {
                    val body = getHttpsText(provider.url, timeoutMs)
                    val latency = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
                    provider.parser(body, latency)
                        ?: throw IllegalStateException("Respuesta inválida de ${provider.name}")
                }
                res.onSuccess { return@withContext Result.success(it) }
                    .onFailure { lastError = it }
            }

            Result.failure(
                lastError ?: IllegalStateException("No se pudo comprobar la IP pública.")
            )
        }

    suspend fun checkDnsResolution(configuredDns: List<String>): DnsCheckResult =
        withContext(Dispatchers.IO) {
            val res = runCatching {
                val resolved = InetAddress.getAllByName("one.one.one.one")
                resolved.firstOrNull()?.hostAddress
            }
            val sample = res.getOrNull()
            val ok = !sample.isNullOrBlank()
            val note = when {
                !ok -> "La resolución DNS falló a través del túnel."
                configuredDns.isEmpty() ->
                    "DNS operativo, pero la configuración .conf no define servidores DNS propios (puede usar el DNS del sistema)."
                else ->
                    "Resolución DNS activa. Nota: Android no expone una prueba absoluta de fugas DNS del sistema desde la app; verifica en un sitio de DNS leak si requieres auditoría completa."
            }
            DnsCheckResult(
                configuredDns = configuredDns,
                resolutionSucceeded = ok,
                resolvedSample = sample,
                note = note
            )
        }

    private fun getHttpsText(url: String, timeoutMs: Int): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("User-Agent", "PerfilBrowser/1.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Error HTTP $code")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private data class IpEndpoint(
        val name: String,
        val url: String,
        val parser: (String, Int) -> PublicIpInfo?
    )

    companion object {
        private val IP_ENDPOINTS = listOf(
            IpEndpoint("ipwho.is", "https://ipwho.is/") { body, ms -> parseIpWhoIs(body, ms) },
            IpEndpoint("ipapi.co", "https://ipapi.co/json/") { body, ms -> parseIpApiCo(body, ms) },
            IpEndpoint("ipify", "https://api.ipify.org?format=json") { body, ms -> parseIpify(body, ms) }
        )

        fun parseIpWhoIs(body: String, latencyMs: Int): PublicIpInfo? {
            val obj = runCatching { JSONObject(body) }.getOrNull() ?: return null
            if (obj.has("success") && !obj.optBoolean("success", true)) return null
            val ip = obj.optString("ip").trim()
            if (ip.isBlank()) return null
            return PublicIpInfo(
                ip = ip,
                countryCode = obj.optString("country_code").trim().uppercase(Locale.ROOT),
                countryName = obj.optString("country").trim(),
                city = obj.optString("city").trim(),
                isp = obj.optJSONObject("connection")?.optString("isp").orEmpty().trim(),
                latencyMs = latencyMs
            )
        }

        fun parseIpApiCo(body: String, latencyMs: Int): PublicIpInfo? {
            val obj = runCatching { JSONObject(body) }.getOrNull() ?: return null
            if (obj.optBoolean("error", false)) return null
            val ip = obj.optString("ip").trim()
            if (ip.isBlank()) return null
            return PublicIpInfo(
                ip = ip,
                countryCode = obj.optString("country_code").trim().uppercase(Locale.ROOT),
                countryName = obj.optString("country_name").trim(),
                city = obj.optString("city").trim(),
                isp = obj.optString("org").trim(),
                latencyMs = latencyMs
            )
        }

        fun parseIpify(body: String, latencyMs: Int): PublicIpInfo? {
            val obj = runCatching { JSONObject(body) }.getOrNull() ?: return null
            val ip = obj.optString("ip").trim()
            if (ip.isBlank()) return null
            return PublicIpInfo(ip = ip, latencyMs = latencyMs)
        }

        fun countryCodeToFlag(countryCode: String): String {
            val code = countryCode.trim().uppercase(Locale.ROOT)
            if (code.length != 2 || !code[0].isLetter() || !code[1].isLetter()) return "🌐"
            val first = Character.toChars(0x1F1E6 + (code[0] - 'A'))
            val second = Character.toChars(0x1F1E6 + (code[1] - 'A'))
            return String(first) + String(second)
        }
    }
}
