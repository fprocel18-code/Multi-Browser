package com.example.ui.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.DownloadRecord
import com.example.downloads.AppDownloadManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DownloadsViewModel(
    private val downloadManager: AppDownloadManager
) : ViewModel() {

    val downloads: StateFlow<List<DownloadRecord>> = downloadManager.allDownloads
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
        downloadManager.startSyncPollingIfNeeded()
    }

    fun openDownload(record: DownloadRecord) {
        val opened = downloadManager.openDownload(record)
        if (!opened) {
            _statusMessage.value = "No hay una aplicación compatible para abrir este archivo"
        }
    }

    fun removeDownload(record: DownloadRecord) {
        viewModelScope.launch {
            downloadManager.removeDownload(record)
        }
    }

    fun clearAllDownloads() {
        val current = downloads.value
        if (current.isEmpty()) return
        viewModelScope.launch {
            downloadManager.clearAllDownloads(current)
            _statusMessage.value = "Lista de descargas limpiada"
        }
    }

    fun consumeStatusMessage() {
        _statusMessage.value = null
    }

    class Factory(
        private val downloadManager: AppDownloadManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DownloadsViewModel(downloadManager) as T
        }
    }
}
