package com.example.ui.profiles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.BrowserProfile
import com.example.data.model.DownloadStatus
import com.example.data.repository.ProfileRepository
import com.example.downloads.AppDownloadManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ProfilesViewModel(
    private val repository: ProfileRepository,
    downloadManager: AppDownloadManager
) : ViewModel() {

    val profiles: StateFlow<List<BrowserProfile>> = repository.allProfiles
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val activeDownloadCount: StateFlow<Int> = downloadManager.allDownloads
        .map { list ->
            list.count {
                it.status == DownloadStatus.EN_PROGRESO || it.status == DownloadStatus.PAUSADA
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0
        )

    val isNativeMultiProfileSupported: StateFlow<Boolean> =
        repository.isolationManager.multiProfileSupportedFlow

    private val _createdProfileEvent = MutableStateFlow<String?>(null)
    val createdProfileEvent: StateFlow<String?> = _createdProfileEvent.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    fun createProfile(name: String, desktopMode: Boolean, openImmediately: Boolean = false) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        viewModelScope.launch {
            val profile = repository.createProfile(cleanName, desktopMode)
            if (openImmediately) {
                _createdProfileEvent.value = profile.id
            }
        }
    }

    fun consumeCreatedProfileEvent() {
        _createdProfileEvent.value = null
    }

    fun clearAllProfilesData() {
        viewModelScope.launch {
            repository.clearAllProfilesData()
            _snackbarMessage.value = "Limpieza completa realizada en todos los perfiles"
        }
    }

    fun consumeSnackbarMessage() {
        _snackbarMessage.value = null
    }

    fun deleteProfile(profile: BrowserProfile) {
        viewModelScope.launch {
            repository.deleteProfile(profile)
        }
    }

    class Factory(
        private val repository: ProfileRepository,
        private val downloadManager: AppDownloadManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ProfilesViewModel(repository, downloadManager) as T
        }
    }
}
