package com.example.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.BrowserProfile
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.vpn.PublicIpVerifier
import com.example.vpn.VpnConnectionPhase
import com.example.vpn.VpnUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSettingsSheet(
    profile: BrowserProfile,
    vpnState: VpnUiState,
    isNativeMultiProfile: Boolean,
    onDismiss: () -> Unit,
    onSaveNetworkSettings: (
        desktopMode: Boolean,
        customUserAgent: String,
        javaScriptEnabled: Boolean,
        imagesEnabled: Boolean,
        cookiesEnabled: Boolean
    ) -> Unit,
    onRegenerateFingerprint: () -> Unit,
    onOpenVpn: () -> Unit,
    onClearProfileData: () -> Unit,
    onOpenDownloads: () -> Unit,
    onExitProfile: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var desktopMode by remember(profile.id, profile.desktopMode) { mutableStateOf(profile.desktopMode) }
    var userAgent by remember(profile.id, profile.customUserAgent) { mutableStateOf(profile.customUserAgent) }
    var jsEnabled by remember(profile.id, profile.javaScriptEnabled) { mutableStateOf(profile.javaScriptEnabled) }
    var imagesEnabled by remember(profile.id, profile.imagesEnabled) { mutableStateOf(profile.imagesEnabled) }
    var cookiesEnabled by remember(profile.id, profile.cookiesEnabled) { mutableStateOf(profile.cookiesEnabled) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            if (isNativeMultiProfile) R.string.isolation_real_badge
                            else R.string.isolation_fallback_badge
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "#${profile.fingerprintHash}",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            // Network & Engine settings (no proxy)
            Text(
                text = stringResource(R.string.network_section),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    SettingSwitchRow(
                        title = stringResource(R.string.desktop_mode),
                        checked = desktopMode,
                        onCheckedChange = { desktopMode = it },
                        testTag = "sheet_desktop_switch"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    SettingSwitchRow(
                        title = stringResource(R.string.javascript_enabled),
                        checked = jsEnabled,
                        onCheckedChange = { jsEnabled = it },
                        testTag = "sheet_js_switch"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    SettingSwitchRow(
                        title = stringResource(R.string.images_enabled),
                        checked = imagesEnabled,
                        onCheckedChange = { imagesEnabled = it },
                        testTag = "sheet_images_switch"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    SettingSwitchRow(
                        title = stringResource(R.string.cookies_enabled),
                        checked = cookiesEnabled,
                        onCheckedChange = { cookiesEnabled = it },
                        testTag = "sheet_cookies_switch"
                    )
                }
            }

            OutlinedTextField(
                value = userAgent,
                onValueChange = { userAgent = it },
                label = { Text(stringResource(R.string.user_agent_label)) },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                minLines = 2,
                maxLines = 4,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("user_agent_input")
            )

            Button(
                onClick = {
                    onSaveNetworkSettings(
                        desktopMode,
                        userAgent,
                        jsEnabled,
                        imagesEnabled,
                        cookiesEnabled
                    )
                    onDismiss()
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_network_settings_button")
            ) {
                Text(stringResource(R.string.save_changes))
            }

            // VPN global de la aplicación (WireGuard)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.VpnLock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "VPN integrada (WireGuard)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            val vpnConnected = vpnState.phase == VpnConnectionPhase.CONNECTED
            val vpnUnverified = vpnState.phase == VpnConnectionPhase.CONNECTED_UNVERIFIED
            val vpnBusy = vpnState.phase == VpnConnectionPhase.CONNECTING ||
                vpnState.phase == VpnConnectionPhase.VERIFYING_IP ||
                vpnState.phase == VpnConnectionPhase.RECONNECTING
            val vpnBorderColor = when {
                vpnConnected -> MaterialTheme.colorScheme.secondary
                vpnUnverified || vpnBusy -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.outline
            }
            val vpnStatusText = when {
                vpnConnected -> {
                    val flag = PublicIpVerifier.countryCodeToFlag(vpnState.activeCountry.orEmpty())
                    val ip = vpnState.vpnIpInfo?.ip ?: "verificada"
                    "$flag Conectado · ${vpnState.activeConfigName.orEmpty()} ($ip)"
                }
                vpnUnverified -> "Túnel iniciado sin cambio de IP confirmado"
                vpnBusy -> vpnState.statusDetail ?: "Conectando túnel WireGuard…"
                vpnState.phase == VpnConnectionPhase.ERROR -> vpnState.errorMessage ?: "Error en VPN"
                else -> "Desconectada · tráfico directo"
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, vpnBorderColor)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = vpnStatusText,
                        fontFamily = if (vpnConnected) JetBrainsMonoFontFamily else null,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (vpnConnected) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                    Text(
                        text = "Una única conexión VPN protege el tráfico de todos los perfiles WebView de la app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onOpenVpn()
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_vpn_from_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VpnLock,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (vpnState.isActive) "Administrar VPN" else "Abrir VPN WireGuard",
                            maxLines = 1
                        )
                    }
                }
            }

            // Fingerprint inspector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Fingerprint,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.fingerprint_section),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                OutlinedButton(
                    onClick = onRegenerateFingerprint,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("regenerate_fingerprint_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.regenerate_fingerprint))
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FingerprintRow("Platform", profile.platform)
                    FingerprintRow(
                        "Viewport / DPR",
                        "${profile.screenWidth}×${profile.screenHeight} @ ${profile.devicePixelRatio}x"
                    )
                    FingerprintRow("Idioma / Zona", "${profile.locale} · ${profile.timezoneId}")
                    FingerprintRow(
                        "Hardware",
                        "${profile.hardwareConcurrency} cores · ${profile.deviceMemoryGb} GB · touch=${profile.maxTouchPoints}"
                    )
                    FingerprintRow("WebGL", "${profile.webglVendor} / ${profile.webglRenderer}")
                    FingerprintRow("Canvas Seed", "#${profile.canvasNoiseSeed}")
                }
            }

            // Quick Actions: Gestor de descargas, Limpieza completa, Volver a perfiles
            OutlinedButton(
                onClick = {
                    onDismiss()
                    onOpenDownloads()
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sheet_downloads_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.downloads_title))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onClearProfileData()
                        onDismiss()
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sheet_clear_data_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CleaningServices,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.full_cleanup_action),
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onExitProfile()
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("exit_profile_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ExitToApp,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Perfiles",
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun FingerprintRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
