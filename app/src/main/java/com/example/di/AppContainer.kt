package com.example.di

import android.content.Context
import com.example.browser.WebViewIsolationManager
import com.example.data.local.PerfilDatabase
import com.example.data.repository.ProfileRepository
import com.example.downloads.AppDownloadManager
import com.example.proxy.FreeProxyManager

/**
 * Contenedor manual de dependencias para mantener la arquitectura MVVM limpia y sin sobrecarga.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val database: PerfilDatabase by lazy { PerfilDatabase.getInstance(appContext) }
    val isolationManager: WebViewIsolationManager by lazy { WebViewIsolationManager() }
    val freeProxyManager: FreeProxyManager by lazy { FreeProxyManager() }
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
