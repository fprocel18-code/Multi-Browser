package com.example.data.repository

import android.content.Context
import android.webkit.WebView
import com.example.browser.WebViewIsolationManager
import com.example.data.local.ProfileDao
import com.example.data.model.BrowserProfile
import com.example.fingerprint.FingerprintGenerator
import kotlinx.coroutines.flow.Flow

/**
 * Repositorio central que coordina la persistencia de perfiles (sin historial) con el aislamiento físico de WebView.
 */
class ProfileRepository(
    private val context: Context,
    private val profileDao: ProfileDao,
    val isolationManager: WebViewIsolationManager
) {
    val allProfiles: Flow<List<BrowserProfile>> = profileDao.observeAllProfiles()

    fun observeProfile(profileId: String): Flow<BrowserProfile?> =
        profileDao.observeProfileById(profileId)

    suspend fun getProfile(profileId: String): BrowserProfile? =
        profileDao.getProfileById(profileId)

    suspend fun createProfile(name: String, desktopMode: Boolean): BrowserProfile {
        val profile = FingerprintGenerator.createProfile(
            name = name,
            desktopMode = desktopMode
        )
        profileDao.insertProfile(profile)
        return profile
    }

    suspend fun updateProfile(profile: BrowserProfile) {
        profileDao.updateProfile(profile)
    }

    suspend fun clearProfileData(profile: BrowserProfile, activeWebViews: List<WebView>) {
        isolationManager.clearProfileBrowsingData(context, profile, activeWebViews)
    }

    suspend fun clearAllProfilesData() {
        val profiles = profileDao.getAllProfiles()
        isolationManager.clearAllProfilesData(context, profiles)
    }

    suspend fun deleteProfile(profile: BrowserProfile) {
        isolationManager.deleteProfilePartition(context, profile.storageKey)
        profileDao.deleteProfileById(profile.id)
    }
}
