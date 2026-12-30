package com.example.ui.browser

import android.webkit.WebView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.BrowserProfile
import com.example.data.repository.ProfileRepository
import com.example.downloads.AppDownloadManager
import com.example.fingerprint.FingerprintGenerator
import com.example.proxy.FreeProxyManager
import com.example.proxy.ProxyEndpoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class BrowserTabUi(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "Nueva pestaña",
    val url: String = DEFAULT_START_URL,
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val errorMessage: String? = null
)

data class BrowserUiState(
    val tabs: List<BrowserTabUi> = emptyList(),
    val activeTabId: String = "",
    val addressInput: String = "",
    val isEditingUrl: Boolean = false,
    val statusMessage: String? = null,
    val lastStartedDownloadName: String? = null
) {
    val activeTab: BrowserTabUi?
        get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()
}

data class ProxyUiState(
    val isLoadingList: Boolean = false,
    val isFindingRandom: Boolean = false,
    val isTesting: Boolean = false,
    val availableProxies: List<ProxyEndpoint> = emptyList(),
    val testStatus: String? = null,
    val errorMessage: String? = null
)

private const val DEFAULT_START_URL = "https://duckduckgo.com"

class BrowserViewModel(
    private val profileId: String,
    private val repository: ProfileRepository,
    private val downloadManager: AppDownloadManager,
    private val proxyManager: FreeProxyManager
) : ViewModel() {

    val profile: StateFlow<BrowserProfile?> = repository.observeProfile(profileId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val isNativeMultiProfileSupported: StateFlow<Boolean> =
        repository.isolationManager.multiProfileSupportedFlow

    private val _uiState = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    private val _proxyState = MutableStateFlow(ProxyUiState())
    val proxyState: StateFlow<ProxyUiState> = _proxyState.asStateFlow()

    val isProxyOverrideSupported: Boolean
        get() = repository.isolationManager.isProxyOverrideSupported()

    init {
        val initialTab = BrowserTabUi(url = DEFAULT_START_URL)
        _uiState.value = BrowserUiState(
            tabs = listOf(initialTab),
            activeTabId = initialTab.id,
            addressInput = DEFAULT_START_URL
        )
        viewModelScope.launch {
            repository.getProfile(profileId)?.let { loaded ->
                repository.updateProfile(loaded.copy(lastOpenedAt = System.currentTimeMillis()))
            }
        }
    }

    fun onAddressInputChange(value: String) {
        _uiState.update { it.copy(addressInput = value, isEditingUrl = true) }
    }

    fun setEditingUrl(editing: Boolean) {
        _uiState.update { state ->
            val resetUrl = if (!editing) state.activeTab?.url ?: state.addressInput else state.addressInput
            state.copy(isEditingUrl = editing, addressInput = resetUrl)
        }
    }

    fun normalizeUrlOrSearch(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return DEFAULT_START_URL
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        val looksLikeHost = !trimmed.contains(" ") &&
            (trimmed.contains(".") || trimmed.startsWith("localhost", ignoreCase = true))
        return if (looksLikeHost) {
            "https://$trimmed"
        } else {
            val encoded = java.net.URLEncoder.encode(trimmed, "UTF-8")
            "https://duckduckgo.com/?q=$encoded"
        }
    }

    fun updateTabNavigationState(
        tabId: String,
        url: String? = null,
        title: String? = null,
        progress: Int? = null,
        isLoading: Boolean? = null,
        canGoBack: Boolean? = null,
        canGoForward: Boolean? = null,
        errorMessage: String? = null,
        clearError: Boolean = false
    ) {
        _uiState.update { state ->
            val updatedTabs = state.tabs.map { tab ->
                if (tab.id != tabId) {
                    tab
                } else {
                    tab.copy(
                        url = url ?: tab.url,
                        title = title?.takeIf { it.isNotBlank() } ?: tab.title,
                        progress = progress ?: tab.progress,
                        isLoading = isLoading ?: tab.isLoading,
                        canGoBack = canGoBack ?: tab.canGoBack,
                        canGoForward = canGoForward ?: tab.canGoForward,
                        errorMessage = if (clearError) null else (errorMessage ?: tab.errorMessage)
                    )
                }
            }
            val activeTab = updatedTabs.firstOrNull { it.id == state.activeTabId }
            val nextAddress = if (!state.isEditingUrl && activeTab != null) {
                activeTab.url
            } else {
                state.addressInput
            }
            state.copy(tabs = updatedTabs, addressInput = nextAddress)
        }
    }

    fun startDownload(
        url: String,
        contentDisposition: String?,
        mimeType: String?
    ) {
        val current = profile.value ?: return
        val fileName = downloadManager.enqueueDownload(
            profile = current,
            url = url,
            contentDisposition = contentDisposition,
            mimeType = mimeType
        )
        _uiState.update {
            it.copy(
                lastStartedDownloadName = fileName,
                statusMessage = "Descargando: $fileName"
            )
        }
    }

    fun addNewTab(initialUrl: String = DEFAULT_START_URL): BrowserTabUi {
        val newTab = BrowserTabUi(url = initialUrl)
        _uiState.update { state ->
            state.copy(
                tabs = state.tabs + newTab,
                activeTabId = newTab.id,
                addressInput = newTab.url,
                isEditingUrl = false
            )
        }
        return newTab
    }

    fun selectTab(tabId: String) {
        _uiState.update { state ->
            val target = state.tabs.firstOrNull { it.id == tabId } ?: return@update state
            state.copy(
                activeTabId = target.id,
                addressInput = target.url,
                isEditingUrl = false
            )
        }
    }

    fun closeTab(tabId: String, onTabDisposed: (String) -> Unit) {
        val currentTabs = _uiState.value.tabs
        if (currentTabs.size <= 1) {
            val replacement = BrowserTabUi(url = DEFAULT_START_URL)
            onTabDisposed(tabId)
            _uiState.update {
                it.copy(
                    tabs = listOf(replacement),
                    activeTabId = replacement.id,
                    addressInput = replacement.url,
                    isEditingUrl = false
                )
            }
            return
        }
        val idx = currentTabs.indexOfFirst { it.id == tabId }
        val remaining = currentTabs.filterNot { it.id == tabId }
        onTabDisposed(tabId)
        _uiState.update { state ->
            val nextActive = if (state.activeTabId == tabId) {
                remaining[(idx - 1).coerceAtLeast(0)]
            } else {
                remaining.firstOrNull { it.id == state.activeTabId } ?: remaining.first()
            }
            state.copy(
                tabs = remaining,
                activeTabId = nextActive.id,
                addressInput = nextActive.url,
                isEditingUrl = false
            )
        }
    }

    fun toggleDesktopMode() {
        val current = profile.value ?: return
        viewModelScope.launch {
            val updated = FingerprintGenerator.switchDeviceMode(current, !current.desktopMode)
            repository.updateProfile(updated)
        }
    }

    fun updateNetworkSettings(
        desktopMode: Boolean,
        customUserAgent: String,
        javaScriptEnabled: Boolean,
        imagesEnabled: Boolean,
        cookiesEnabled: Boolean
    ) {
        val current = profile.value ?: return
        viewModelScope.launch {
            val base = if (desktopMode != current.desktopMode && customUserAgent == current.customUserAgent) {
                FingerprintGenerator.switchDeviceMode(current, desktopMode)
            } else {
                current.copy(
                    desktopMode = desktopMode,
                    customUserAgent = customUserAgent.ifBlank { current.customUserAgent }
                )
            }
            val updated = base.copy(
                javaScriptEnabled = javaScriptEnabled,
                imagesEnabled = imagesEnabled,
                cookiesEnabled = cookiesEnabled
            )
            repository.updateProfile(updated)
            _uiState.update { it.copy(statusMessage = "Configuración del perfil guardada") }
        }
    }

    fun regenerateFingerprint() {
        val current = profile.value ?: return
        viewModelScope.launch {
            val updated = FingerprintGenerator.regenerateFingerprint(current, current.desktopMode)
            repository.updateProfile(updated)
            _uiState.update {
                it.copy(statusMessage = "Nueva huella aplicada (#${updated.fingerprintHash})")
            }
        }
    }

    fun clearCurrentProfileData(activeWebViews: List<WebView>) {
        val current = profile.value ?: return
        viewModelScope.launch {
            repository.clearProfileData(current, activeWebViews)
            _uiState.update {
                it.copy(
                    tabs = it.tabs.map { tab -> tab.copy(canGoBack = false, canGoForward = false) },
                    statusMessage = "Limpieza completa realizada: cookies, caché y datos eliminados"
                )
            }
        }
    }

    fun loadProxyPool(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            _proxyState.update { it.copy(isLoadingList = true, errorMessage = null) }
            proxyManager.getProxyPool(forceRefresh)
                .onSuccess { pool ->
                    _proxyState.update {
                        it.copy(
                            isLoadingList = false,
                            availableProxies = pool,
                            errorMessage = null
                        )
                    }
                }
                .onFailure { err ->
                    _proxyState.update {
                        it.copy(
                            isLoadingList = false,
                            errorMessage = err.message ?: "Error al cargar la lista de proxies"
                        )
                    }
                }
        }
    }

    fun assignRandomWorkingProxy(protocolFilter: String? = null) {
        val current = profile.value ?: return
        viewModelScope.launch {
            _proxyState.update {
                it.copy(
                    isFindingRandom = true,
                    errorMessage = null,
                    testStatus = "Probando proxies activos…"
                )
            }
            proxyManager.pickWorkingRandomProxy(
                excludeUrl = current.proxyAddress.takeIf { current.proxyEnabled },
                protocolFilter = protocolFilter
            ).onSuccess { endpoint ->
                val updated = current.copy(
                    proxyEnabled = true,
                    proxyAddress = endpoint.proxyUrl,
                    proxyCountry = endpoint.displayCountry,
                    proxyProtocol = endpoint.protocol
                )
                repository.updateProfile(updated)
                val latencyText = endpoint.latencyMs?.let { "${it} ms" } ?: "OK"
                _proxyState.update {
                    it.copy(
                        isFindingRandom = false,
                        testStatus = "Conectado ($latencyText)"
                    )
                }
                _uiState.update {
                    it.copy(
                        statusMessage = "Proxy asignado: ${endpoint.flagEmoji} ${endpoint.proxyUrl} ($latencyText)"
                    )
                }
            }.onFailure { err ->
                _proxyState.update {
                    it.copy(
                        isFindingRandom = false,
                        testStatus = null,
                        errorMessage = err.message ?: "No se encontró un proxy activo"
                    )
                }
                _uiState.update {
                    it.copy(statusMessage = err.message ?: "No se encontró un proxy activo")
                }
            }
        }
    }

    fun applyProxy(endpoint: ProxyEndpoint) {
        val current = profile.value ?: return
        viewModelScope.launch {
            val updated = current.copy(
                proxyEnabled = true,
                proxyAddress = endpoint.proxyUrl,
                proxyCountry = endpoint.displayCountry,
                proxyProtocol = endpoint.protocol
            )
            repository.updateProfile(updated)
            _proxyState.update {
                it.copy(
                    testStatus = endpoint.latencyMs?.let { ms -> "Latencia lista: $ms ms" } ?: "Proxy aplicado",
                    errorMessage = null
                )
            }
            _uiState.update {
                it.copy(statusMessage = "Proxy actualizado: ${endpoint.flagEmoji} ${endpoint.proxyUrl}")
            }
        }
    }

    fun applyManualProxy(rawInput: String) {
        val parsed = FreeProxyManager.normalizeManualProxy(rawInput)
        if (parsed == null) {
            _proxyState.update {
                it.copy(errorMessage = "Formato inválido. Usa http://ip:puerto o socks5://ip:puerto")
            }
            return
        }
        applyProxy(parsed)
    }

    fun disableProxy() {
        val current = profile.value ?: return
        viewModelScope.launch {
            repository.updateProfile(current.copy(proxyEnabled = false))
            _proxyState.update { it.copy(testStatus = "Conexión directa", errorMessage = null) }
            _uiState.update { it.copy(statusMessage = "Proxy desactivado (conexión directa)") }
        }
    }

    fun testCurrentProxy() {
        val current = profile.value ?: return
        if (!current.proxyEnabled || current.proxyAddress.isBlank()) return
        viewModelScope.launch {
            _proxyState.update { it.copy(isTesting = true, testStatus = "Probando conexión…") }
            val rtt = proxyManager.testProxyAddress(current.proxyAddress)
            _proxyState.update {
                it.copy(
                    isTesting = false,
                    testStatus = if (rtt != null) {
                        "Responde en $rtt ms"
                    } else {
                        "Sin respuesta — prueba otro proxy"
                    }
                )
            }
        }
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null, lastStartedDownloadName = null) }
    }

    class Factory(
        private val profileId: String,
        private val repository: ProfileRepository,
        private val downloadManager: AppDownloadManager,
        private val proxyManager: FreeProxyManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BrowserViewModel(profileId, repository, downloadManager, proxyManager) as T
        }
    }
}
