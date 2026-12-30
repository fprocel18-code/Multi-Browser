package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Representa un perfil de navegación aislado con su propia configuración de red,
 * directorio/partición WebView y huella digital (fingerprint) única.
 * No almacena historial de navegación ni URLs visitadas.
 */
@Entity(tableName = "browser_profiles")
data class BrowserProfile(
    @PrimaryKey
    val id: String,
    val name: String,
    /** Nombre único usado por androidx.webkit.ProfileStore para aislar cookies, caché y almacenamiento. */
    val storageKey: String,
    val accentColorIndex: Int,
    val createdAt: Long,
    val lastOpenedAt: Long,

    // Configuración de red y motor
    val desktopMode: Boolean,
    val customUserAgent: String,
    val javaScriptEnabled: Boolean = true,
    val imagesEnabled: Boolean = true,
    val cookiesEnabled: Boolean = true,

    // Proxy por perfil (WebView ProxyController; no es VPN cifrada)
    val proxyEnabled: Boolean = false,
    val proxyAddress: String = "",
    val proxyCountry: String = "",
    val proxyProtocol: String = "http",

    // Parámetros de huella digital (Fingerprint)
    val fingerprintSeed: Long,
    val fingerprintHash: String,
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
    val canvasNoiseSeed: Int
)
