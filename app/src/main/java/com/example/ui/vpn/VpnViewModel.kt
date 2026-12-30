package com.example.ui.vpn

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.vpn.VpnConfigImportResult
import com.example.vpn.VpnConnectionManager
import com.example.vpn.VpnUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class VpnViewModel(
    private val vpnManager: VpnConnectionManager
) : ViewModel() {

    val vpnState: StateFlow<VpnUiState> = vpnManager.uiState

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    init {
        vpnManager.refreshLists()
        vpnManager.refreshOriginalIp()
    }

    fun prepareVpnPermission(): Intent? = vpnManager.prepareVpnPermission()

    fun connect(configId: String) {
        vpnManager.connect(configId)
    }

    fun disconnect() {
        vpnManager.disconnect()
    }

    fun reconnectLast() {
        vpnManager.reconnectLast()
    }

    fun recheckIpAndDns() {
        vpnManager.recheckActiveConnection()
    }

    fun importConfig(
        rawText: String,
        suggestedName: String? = null,
        explicitProvider: String? = null
    ): Boolean {
        return when (val result = vpnManager.importConfig(rawText, suggestedName, explicitProvider)) {
            is VpnConfigImportResult.Success -> {
                _feedbackMessage.value = "Configuración importada y cifrada: ${result.metadata.name}"
                true
            }
            is VpnConfigImportResult.Failure -> {
                _feedbackMessage.value = result.reason
                false
            }
        }
    }

    fun renameConfig(id: String, newName: String) {
        if (vpnManager.renameConfig(id, newName)) {
            _feedbackMessage.value = "Nombre actualizado"
        } else {
            _feedbackMessage.value = "El nombre no puede estar vacío"
        }
    }

    fun deleteConfig(id: String) {
        vpnManager.deleteConfig(id)
        _feedbackMessage.value = "Configuración eliminada de forma segura"
    }

    fun setAutoReconnect(enabled: Boolean) {
        vpnManager.setAutoReconnect(enabled)
    }

    fun setBlockWebTrafficOnDrop(enabled: Boolean) {
        vpnManager.setBlockWebTrafficOnDrop(enabled)
    }

    fun notifyMessage(message: String) {
        _feedbackMessage.value = message
    }

    fun consumeFeedback() {
        _feedbackMessage.value = null
    }

    class Factory(
        private val vpnManager: VpnConnectionManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return VpnViewModel(vpnManager) as T
        }
    }
}
