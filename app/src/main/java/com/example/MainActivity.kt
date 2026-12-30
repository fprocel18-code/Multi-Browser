package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.di.AppContainer
import com.example.ui.browser.BrowserScreen
import com.example.ui.browser.BrowserViewModel
import com.example.ui.downloads.DownloadsScreen
import com.example.ui.downloads.DownloadsViewModel
import com.example.ui.profiles.ProfilesScreen
import com.example.ui.profiles.ProfilesViewModel
import com.example.ui.theme.PerfilBrowserTheme
import com.example.ui.vpn.VpnScreen
import com.example.ui.vpn.VpnViewModel

class MainActivity : ComponentActivity() {

    private lateinit var appContainer: AppContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appContainer = AppContainer(applicationContext)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        setContent {
            PerfilBrowserTheme(darkTheme = true) {
                PerfilBrowserNavGraph(appContainer = appContainer)
            }
        }
    }
}

private const val ROUTE_PROFILES = "profiles"
private const val ROUTE_BROWSER = "browser/{profileId}"
private const val ROUTE_DOWNLOADS = "downloads"
private const val ROUTE_VPN = "vpn"

@Composable
private fun PerfilBrowserNavGraph(appContainer: AppContainer) {
    val navController = rememberNavController()
    val vpnState by appContainer.vpnConnectionManager.uiState.collectAsStateWithLifecycle()

    NavHost(
        navController = navController,
        startDestination = ROUTE_PROFILES
    ) {
        composable(route = ROUTE_PROFILES) {
            val profilesViewModel: ProfilesViewModel = viewModel(
                factory = remember {
                    ProfilesViewModel.Factory(
                        repository = appContainer.profileRepository,
                        downloadManager = appContainer.appDownloadManager
                    )
                }
            )
            ProfilesScreen(
                viewModel = profilesViewModel,
                vpnState = vpnState,
                onOpenProfile = { profileId ->
                    navController.navigate("browser/$profileId")
                },
                onOpenDownloads = {
                    navController.navigate(ROUTE_DOWNLOADS)
                },
                onOpenVpn = {
                    navController.navigate(ROUTE_VPN)
                }
            )
        }

        composable(
            route = ROUTE_BROWSER,
            arguments = listOf(
                navArgument("profileId") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val profileId = backStackEntry.arguments?.getString("profileId").orEmpty()
            val browserViewModel: BrowserViewModel = viewModel(
                key = "browser_$profileId",
                factory = remember(profileId) {
                    BrowserViewModel.Factory(
                        profileId = profileId,
                        repository = appContainer.profileRepository,
                        downloadManager = appContainer.appDownloadManager
                    )
                }
            )
            BrowserScreen(
                viewModel = browserViewModel,
                isolationManager = appContainer.isolationManager,
                vpnState = vpnState,
                onOpenVpn = {
                    navController.navigate(ROUTE_VPN)
                },
                onReconnectVpn = {
                    appContainer.vpnConnectionManager.reconnectLast()
                },
                onDismissVpnBlock = {
                    appContainer.vpnConnectionManager.dismissWebTrafficBlock()
                },
                onOpenDownloads = {
                    navController.navigate(ROUTE_DOWNLOADS)
                },
                onNavigateBackToProfiles = {
                    navController.popBackStack()
                }
            )
        }

        composable(route = ROUTE_DOWNLOADS) {
            val downloadsViewModel: DownloadsViewModel = viewModel(
                factory = remember {
                    DownloadsViewModel.Factory(appContainer.appDownloadManager)
                }
            )
            DownloadsScreen(
                viewModel = downloadsViewModel,
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }

        composable(route = ROUTE_VPN) {
            val vpnViewModel: VpnViewModel = viewModel(
                factory = remember {
                    VpnViewModel.Factory(appContainer.vpnConnectionManager)
                }
            )
            VpnScreen(
                viewModel = vpnViewModel,
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }
    }
}
