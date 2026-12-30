package com.example.fingerprint

import com.example.data.model.BrowserProfile
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.abs
import kotlin.random.Random

/**
 * Generador de huellas digitales (fingerprints) realistas y distintas para cada perfil.
 * Combina perfiles coherentes de dispositivo, navegador, GPU WebGL, viewport, idioma y zona horaria
 * junto con una semilla determinista para alterar el Canvas sin romper la consistencia del perfil.
 */
object FingerprintGenerator {

    private data class DeviceTemplate(
        val userAgent: String,
        val platform: String,
        val width: Int,
        val height: Int,
        val dpr: Float,
        val concurrency: Int,
        val memoryGb: Int,
        val touchPoints: Int,
        val webglVendor: String,
        val webglRenderer: String
    )

    private data class LocaleTimezoneTemplate(
        val locale: String,
        val languagesCsv: String,
        val timezoneId: String,
        val offsetMinutes: Int
    )

    private val mobileTemplates = listOf(
        DeviceTemplate(
            userAgent = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36",
            platform = "Linux armv8l",
            width = 412,
            height = 915,
            dpr = 2.625f,
            concurrency = 8,
            memoryGb = 8,
            touchPoints = 5,
            webglVendor = "Google Inc. (ARM)",
            webglRenderer = "ANGLE (ARM, Mali-G715 Immortalis MC7, OpenGL ES 3.2)"
        ),
        DeviceTemplate(
            userAgent = "Mozilla/5.0 (Linux; Android 15; SM-S921B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/132.0.6834.80 Mobile Safari/537.36",
            platform = "Linux aarch64",
            width = 360,
            height = 780,
            dpr = 3.0f,
            concurrency = 8,
            memoryGb = 8,
            touchPoints = 5,
            webglVendor = "Qualcomm",
            webglRenderer = "Adreno (TM) 750"
        ),
        DeviceTemplate(
            userAgent = "Mozilla/5.0 (Linux; Android 14; 2311DRK48G) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.6723.102 Mobile Safari/537.36",
            platform = "Linux armv8l",
            width = 393,
            height = 873,
            dpr = 2.75f,
            concurrency = 8,
            memoryGb = 6,
            touchPoints = 5,
            webglVendor = "ARM",
            webglRenderer = "Mali-G615 MC6"
        ),
        DeviceTemplate(
            userAgent = "Mozilla/5.0 (Linux; Android 13; CPH2449) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0.6668.100 Mobile Safari/537.36",
            platform = "Linux aarch64",
            width = 412,
            height = 919,
            dpr = 3.5f,
            concurrency = 8,
            memoryGb = 12,
            touchPoints = 5,
            webglVendor = "Qualcomm",
            webglRenderer = "Adreno (TM) 740"
        ),
        DeviceTemplate(
            userAgent = "Mozilla/5.0 (Linux; Android 14; moto g84 5G) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.81 Mobile Safari/537.36",
            platform = "Linux armv8l",
            width = 384,
            height = 854,
            dpr = 2.5f,
            concurrency = 8,
            memoryGb = 8,
            touchPoints = 5,
            webglVendor = "Qualcomm",
            webglRenderer = "Adreno (TM) 619"
        )
    )

    private val desktopTemplates = listOf(
        DeviceTemplate(
            userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/132.0.0.0 Safari/537.36",
            platform = "Win32",
            width = 1920,
            height = 1080,
            dpr = 1.0f,
            concurrency = 12,
            memoryGb = 16,
            touchPoints = 0,
            webglVendor = "Google Inc. (NVIDIA)",
            webglRenderer = "ANGLE (NVIDIA, NVIDIA GeForce RTX 3060 (0x00002504) Direct3D11 vs_5_0 ps_5_0, D3D11)"
        ),
        DeviceTemplate(
            userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            platform = "MacIntel",
            width = 1512,
            height = 982,
            dpr = 2.0f,
            concurrency = 10,
            memoryGb = 16,
            touchPoints = 0,
            webglVendor = "Google Inc. (Apple)",
            webglRenderer = "ANGLE (Apple, ANGLE Metal Renderer: Apple M2 Pro, Unspecified Version)"
        ),
        DeviceTemplate(
            userAgent = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            platform = "Linux x86_64",
            width = 1440,
            height = 900,
            dpr = 1.0f,
            concurrency = 8,
            memoryGb = 8,
            touchPoints = 0,
            webglVendor = "Google Inc. (Intel)",
            webglRenderer = "ANGLE (Intel, Mesa Intel(R) Iris(R) Xe Graphics (ADL GT2), OpenGL 4.6)"
        ),
        DeviceTemplate(
            userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36 Edg/130.0.0.0",
            platform = "Win32",
            width = 1536,
            height = 864,
            dpr = 1.25f,
            concurrency = 16,
            memoryGb = 16,
            touchPoints = 0,
            webglVendor = "Google Inc. (AMD)",
            webglRenderer = "ANGLE (AMD, AMD Radeon RX 6700 XT Direct3D11 vs_5_0 ps_5_0, D3D11)"
        )
    )

    private val localeTimezones = listOf(
        LocaleTimezoneTemplate("es-ES", "es-ES,es,en-US", "Europe/Madrid", -60),
        LocaleTimezoneTemplate("es-MX", "es-MX,es,en-US", "America/Mexico_City", 360),
        LocaleTimezoneTemplate("es-AR", "es-AR,es,en-US", "America/Argentina/Buenos_Aires", 180),
        LocaleTimezoneTemplate("en-US", "en-US,en", "America/New_York", 300),
        LocaleTimezoneTemplate("en-GB", "en-GB,en", "Europe/London", 0),
        LocaleTimezoneTemplate("es-CO", "es-CO,es,en-US", "America/Bogota", 300),
        LocaleTimezoneTemplate("fr-FR", "fr-FR,fr,en-US", "Europe/Paris", -60),
        LocaleTimezoneTemplate("de-DE", "de-DE,de,en-US", "Europe/Berlin", -60)
    )

    fun createProfile(
        name: String,
        desktopMode: Boolean,
        accentColorIndex: Int = abs(name.hashCode() + Random.nextInt(100)) % 8
    ): BrowserProfile {
        val id = UUID.randomUUID().toString()
        val storageKey = "perfil_${id.replace("-", "").take(16)}"
        val seed = Random.nextLong(100_000L, 999_999_999L)
        val fp = generateFingerprintData(desktopMode = desktopMode, seed = seed)
        val now = System.currentTimeMillis()

        return BrowserProfile(
            id = id,
            name = name.trim(),
            storageKey = storageKey,
            accentColorIndex = accentColorIndex,
            createdAt = now,
            lastOpenedAt = now,
            desktopMode = desktopMode,
            customUserAgent = fp.userAgent,
            javaScriptEnabled = true,
            imagesEnabled = true,
            cookiesEnabled = true,
            fingerprintSeed = seed,
            fingerprintHash = fp.hash,
            platform = fp.platform,
            screenWidth = fp.screenWidth,
            screenHeight = fp.screenHeight,
            devicePixelRatio = fp.devicePixelRatio,
            colorDepth = fp.colorDepth,
            locale = fp.locale,
            languagesCsv = fp.languagesCsv,
            timezoneId = fp.timezoneId,
            timezoneOffsetMinutes = fp.timezoneOffsetMinutes,
            hardwareConcurrency = fp.hardwareConcurrency,
            deviceMemoryGb = fp.deviceMemoryGb,
            maxTouchPoints = fp.maxTouchPoints,
            webglVendor = fp.webglVendor,
            webglRenderer = fp.webglRenderer,
            canvasNoiseSeed = fp.canvasNoiseSeed
        )
    }

    fun regenerateFingerprint(existing: BrowserProfile, desktopMode: Boolean = existing.desktopMode): BrowserProfile {
        val newSeed = Random.nextLong(100_000L, 999_999_999L)
        val fp = generateFingerprintData(desktopMode = desktopMode, seed = newSeed)
        return existing.copy(
            desktopMode = desktopMode,
            customUserAgent = fp.userAgent,
            fingerprintSeed = newSeed,
            fingerprintHash = fp.hash,
            platform = fp.platform,
            screenWidth = fp.screenWidth,
            screenHeight = fp.screenHeight,
            devicePixelRatio = fp.devicePixelRatio,
            colorDepth = fp.colorDepth,
            locale = fp.locale,
            languagesCsv = fp.languagesCsv,
            timezoneId = fp.timezoneId,
            timezoneOffsetMinutes = fp.timezoneOffsetMinutes,
            hardwareConcurrency = fp.hardwareConcurrency,
            deviceMemoryGb = fp.deviceMemoryGb,
            maxTouchPoints = fp.maxTouchPoints,
            webglVendor = fp.webglVendor,
            webglRenderer = fp.webglRenderer,
            canvasNoiseSeed = fp.canvasNoiseSeed
        )
    }

    /**
     * Genera un User-Agent acorde al modo móvil/escritorio conservando los demás parámetros
     * o ajustando viewport/touchPoints al alternar el modo.
     */
    fun switchDeviceMode(existing: BrowserProfile, desktopMode: Boolean): BrowserProfile {
        val rng = Random(System.currentTimeMillis())
        val template = if (desktopMode) {
            desktopTemplates[rng.nextInt(desktopTemplates.size)]
        } else {
            mobileTemplates[rng.nextInt(mobileTemplates.size)]
        }
        val hash = computeShortHash(
            "${template.userAgent}|${template.width}x${template.height}|${existing.locale}|${existing.timezoneId}|${existing.canvasNoiseSeed}"
        )
        return existing.copy(
            desktopMode = desktopMode,
            customUserAgent = template.userAgent,
            platform = template.platform,
            screenWidth = template.width,
            screenHeight = template.height,
            devicePixelRatio = template.dpr,
            hardwareConcurrency = template.concurrency,
            deviceMemoryGb = template.memoryGb,
            maxTouchPoints = template.touchPoints,
            webglVendor = template.webglVendor,
            webglRenderer = template.webglRenderer,
            fingerprintHash = hash
        )
    }

    data class GeneratedFingerprint(
        val userAgent: String,
        val platform: String,
        val screenWidth: Int,
        val screenHeight: Int,
        val devicePixelRatio: Float,
        val colorDepth: Int,
        val locale: String,
        val languagesCsv: String,
        val timezoneId: String,
        val timezoneOffsetMinutes: Int,
        val hardwareConcurrency: Int,
        val deviceMemoryGb: Int,
        val maxTouchPoints: Int,
        val webglVendor: String,
        val webglRenderer: String,
        val canvasNoiseSeed: Int,
        val hash: String
    )

    private fun generateFingerprintData(desktopMode: Boolean, seed: Long): GeneratedFingerprint {
        val rng = Random(seed)
        val devicePool = if (desktopMode) desktopTemplates else mobileTemplates
        val device = devicePool[rng.nextInt(devicePool.size)]
        val locTz = localeTimezones[rng.nextInt(localeTimezones.size)]
        val colorDepth = if (rng.nextBoolean()) 24 else 32
        val canvasNoiseSeed = rng.nextInt(1, 999_999)

        val rawSignature = listOf(
            device.userAgent,
            device.platform,
            "${device.width}x${device.height}@${device.dpr}",
            locTz.locale,
            locTz.timezoneId,
            device.webglRenderer,
            canvasNoiseSeed.toString()
        ).joinToString("|")

        return GeneratedFingerprint(
            userAgent = device.userAgent,
            platform = device.platform,
            screenWidth = device.width,
            screenHeight = device.height,
            devicePixelRatio = device.dpr,
            colorDepth = colorDepth,
            locale = locTz.locale,
            languagesCsv = locTz.languagesCsv,
            timezoneId = locTz.timezoneId,
            timezoneOffsetMinutes = locTz.offsetMinutes,
            hardwareConcurrency = device.concurrency,
            deviceMemoryGb = device.memoryGb,
            maxTouchPoints = device.touchPoints,
            webglVendor = device.webglVendor,
            webglRenderer = device.webglRenderer,
            canvasNoiseSeed = canvasNoiseSeed,
            hash = computeShortHash(rawSignature)
        )
    }

    fun computeShortHash(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.take(4).joinToString("") { "%02X".format(it) }
    }
}
