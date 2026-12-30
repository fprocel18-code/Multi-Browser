package com.example.browser

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.ScriptHandler
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewOutcomeReceiver
import androidx.webkit.WebViewStartUpConfig
import androidx.webkit.WebViewStartUpResult
import androidx.webkit.WebViewStartupException
import com.example.data.model.BrowserProfile
import com.example.fingerprint.FingerprintScriptBuilder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Gestiona el aislamiento real de datos entre perfiles usando Jetpack Webkit Multi-Profile
 * (ProfileStore + WebViewCompat.setProfile) y garantiza cero persistencia de historial.
 */
class WebViewIsolationManager {

    private var activeFallbackStorageKey: String? = null
    private val warmUpStarted = AtomicBoolean(false)

    private val _multiProfileSupportedFlow = MutableStateFlow(false)
    val multiProfileSupportedFlow: StateFlow<Boolean> = _multiProfileSupportedFlow.asStateFlow()

    fun warmUpAsync(context: Context) {
        if (warmUpStarted.getAndSet(true)) return
        runCatching {
            val config = WebViewStartUpConfig.Builder(
                Executors.newSingleThreadExecutor()
            ).build()
            WebViewCompat.startUpWebView(
                context.applicationContext,
                config,
                object : WebViewOutcomeReceiver<WebViewStartUpResult, WebViewStartupException> {
                    override fun onResult(result: WebViewStartUpResult) {
                        _multiProfileSupportedFlow.value = isMultiProfileSupported()
                    }

                    override fun onError(error: WebViewStartupException) {
                        _multiProfileSupportedFlow.value = isMultiProfileSupported()
                    }
                }
            )
        }.onFailure {
            _multiProfileSupportedFlow.value = isMultiProfileSupported()
        }
    }

    fun isMultiProfileSupported(): Boolean {
        return runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        }.getOrDefault(false)
    }

    fun isProxyOverrideSupported(): Boolean {
        return runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
        }.getOrDefault(false)
    }

    /**
     * Aplica el proxy configurado en el perfil activo mediante Chromium ProxyController.
     * No agrega addDirect() para evitar filtrar la IP real si el proxy deja de responder.
     */
    fun applyProfileProxy(
        profile: BrowserProfile,
        onApplied: (Boolean) -> Unit = {}
    ) {
        if (!profile.proxyEnabled || profile.proxyAddress.isBlank()) {
            clearProfileProxy { onApplied(true) }
            return
        }
        if (!isProxyOverrideSupported()) {
            onApplied(false)
            return
        }
        runCatching {
            val proxyConfig = ProxyConfig.Builder()
                .addProxyRule(profile.proxyAddress)
                .build()
            ProxyController.getInstance().setProxyOverride(
                proxyConfig,
                { command -> command.run() },
                { onApplied(true) }
            )
        }.onFailure {
            onApplied(false)
        }
    }

    fun clearProfileProxy(onCleared: () -> Unit = {}) {
        if (!isProxyOverrideSupported()) {
            onCleared()
            return
        }
        runCatching {
            ProxyController.getInstance().clearProxyOverride(
                { command -> command.run() },
                { onCleared() }
            )
        }.onFailure {
            onCleared()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun configureWebViewForProfile(
        webView: WebView,
        profile: BrowserProfile,
        existingScriptHandler: ScriptHandler? = null
    ): ScriptHandler? {
        existingScriptHandler?.remove()

        val nativeProfile = bindProfilePartition(webView, profile)
        configureCookiePolicy(webView, profile, nativeProfile)
        configureWebSettings(webView, profile)

        return attachFingerprintScript(webView, profile)
    }

    fun getCookiesForUrl(profile: BrowserProfile, url: String): String? {
        return runCatching {
            if (isMultiProfileSupported()) {
                ProfileStore.getInstance().getProfile(profile.storageKey)?.cookieManager?.getCookie(url)
            } else {
                CookieManager.getInstance().getCookie(url)
            }
        }.getOrNull()
    }

    private fun bindProfilePartition(webView: WebView, profile: BrowserProfile): Profile? {
        if (isMultiProfileSupported()) {
            return runCatching {
                val store = ProfileStore.getInstance()
                val nativeProfile = store.getOrCreateProfile(profile.storageKey)
                WebViewCompat.setProfile(webView, nativeProfile.name)
                nativeProfile
            }.getOrNull()
        }

        if (activeFallbackStorageKey != null && activeFallbackStorageKey != profile.storageKey) {
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
                webView.clearCache(true)
                webView.clearHistory()
                webView.clearFormData()
            }
        }
        activeFallbackStorageKey = profile.storageKey
        return null
    }

    private fun configureCookiePolicy(
        webView: WebView,
        profile: BrowserProfile,
        nativeProfile: Profile?
    ) {
        val cookieManager = nativeProfile?.cookieManager ?: CookieManager.getInstance()
        cookieManager.setAcceptCookie(profile.cookiesEnabled)
        cookieManager.setAcceptThirdPartyCookies(webView, profile.cookiesEnabled)
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    fun configureWebSettings(webView: WebView, profile: BrowserProfile) {
        val settings = webView.settings
        settings.javaScriptEnabled = profile.javaScriptEnabled
        settings.loadsImagesAutomatically = profile.imagesEnabled
        settings.blockNetworkImage = !profile.imagesEnabled
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.userAgentString = profile.customUserAgent
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.useWideViewPort = profile.desktopMode
        settings.loadWithOverviewMode = profile.desktopMode
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mediaPlaybackRequiresUserGesture = true
        settings.setGeolocationEnabled(false)
        settings.saveFormData = false

        if (profile.desktopMode) {
            settings.layoutAlgorithm = WebSettings.LayoutAlgorithm.NORMAL
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, true)
        }
    }

    fun attachFingerprintScript(
        webView: WebView,
        profile: BrowserProfile
    ): ScriptHandler? {
        if (!profile.javaScriptEnabled) return null
        val script = FingerprintScriptBuilder.buildInjectionScript(profile)

        return if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    script,
                    setOf("*")
                )
            }.getOrNull()
        } else {
            null
        }
    }

    /**
     * Limpia únicamente el historial de sesión y formularios al cerrar una pestaña o salir del navegador.
     */
    fun wipeTransientSessionTraces(context: Context, webView: WebView) {
        runCatching {
            webView.clearHistory()
            webView.clearFormData()
            WebViewDatabase.getInstance(context).clearFormData()
        }
    }

    /**
     * Limpieza completa de un perfil: cookies, localStorage, sessionStorage, IndexedDB,
     * caché HTTP, formularios, credenciales HTTP e historial WebView.
     */
    fun clearProfileBrowsingData(
        context: Context,
        profile: BrowserProfile,
        activeWebViews: List<WebView>
    ) {
        if (isMultiProfileSupported()) {
            runCatching {
                val nativeProfile = ProfileStore.getInstance().getProfile(profile.storageKey)
                nativeProfile?.cookieManager?.apply {
                    removeAllCookies(null)
                    flush()
                }
                nativeProfile?.webStorage?.deleteAllData()
            }
        } else {
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
            }
        }

        activeWebViews.forEach { webView ->
            runCatching {
                webView.clearCache(true)
                webView.clearFormData()
                webView.clearHistory()
                webView.clearSslPreferences()
            }
        }

        runCatching {
            WebViewDatabase.getInstance(context).apply {
                clearFormData()
                clearHttpAuthUsernamePassword()
            }
        }
    }

    /**
     * Limpieza absoluta de todos los perfiles desde la pantalla principal (sin WebViews activos):
     * borra y reinicia las particiones físicas en disco, cookies, almacenamiento y cachés de la app.
     */
    fun clearAllProfilesData(context: Context, profiles: List<BrowserProfile>) {
        if (isMultiProfileSupported()) {
            val store = ProfileStore.getInstance()
            profiles.forEach { profile ->
                runCatching {
                    store.getProfile(profile.storageKey)?.apply {
                        cookieManager.removeAllCookies(null)
                        cookieManager.flush()
                        webStorage.deleteAllData()
                    }
                    store.deleteProfile(profile.storageKey)
                }
            }
        }

        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            WebViewDatabase.getInstance(context).apply {
                clearFormData()
                clearHttpAuthUsernamePassword()
            }
            context.cacheDir?.deleteRecursively()
            context.codeCacheDir?.deleteRecursively()
        }
    }

    fun deleteProfilePartition(context: Context, storageKey: String) {
        if (isMultiProfileSupported()) {
            runCatching {
                ProfileStore.getInstance().deleteProfile(storageKey)
            }
        } else {
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
                context.cacheDir?.deleteRecursively()
            }
        }
    }
}
