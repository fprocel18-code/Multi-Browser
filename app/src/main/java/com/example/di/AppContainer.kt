package com.example.di

import android.content.Context
import com.example.browser.WebViewIsolationManager
import com.example.data.local.PerfilDatabase
import com.example.data.repository.ProfileRepository
import com.example.downloads.AppDownloadManager
import com.example.vpn.VpnConnectionManager
import com.example.vpn.VpnSecureStore

/**
 * Contenedor manual de dependencias para mantener la arquitectura MVVM limpia y sin sobrecarga.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val database: PerfilDatabase by lazy { PerfilDatabase.getInstance(appContext) }
    val isolationManager: WebViewIsolationManager by lazy { WebViewIsolationManager() }
    val vpnSecureStore: VpnSecureStore by lazy { VpnSecureStore(appContext) }
    val vpnConnectionManager: VpnConnectionManager by lazy {
        VpnConnectionManager(
            context = appContext,
            secureStore = vpnSecureStore
        )
    }
    val profileRepository: ProfileRepository by lazy {
        ProfileRepository(
            context = appContext,
            profileDao = database.profileDao(),
            isolationManager = isolationManager
        )
    }
    val appDownloadManager: AppDownloadManager by lazy {
        AppDownloadManager(
            context = appContext,
            downloadDao = database.downloadDao(),
            isolationManager = isolationManager
        )
    }
}
