package com.example.ui.vpn

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.vpn.PublicIpVerifier
import com.example.vpn.VpnConfigMetadata
import com.example.vpn.VpnConnectionPhase
import com.example.vpn.VpnServerAvailability
import com.example.vpn.VpnServerItem
import com.example.vpn.VpnUiState
import kotlinx.coroutines.delay

@Composable
fun VpnStatusHeroCard(
    state: VpnUiState,
    onPrimaryAction: () -> Unit,
    onRecheckIp: () -> Unit,
    onOpenSystemVpnSettings: () -> Unit
) {
    val phaseColor = when (state.phase) {
        VpnConnectionPhase.CONNECTED -> MaterialTheme.colorScheme.secondary
        VpnConnectionPhase.CONNECTED_UNVERIFIED,
        VpnConnectionPhase.CONNECTING,
        VpnConnectionPhase.VERIFYING_IP,
        VpnConnectionPhase.RECONNECTING,
        VpnConnectionPhase.PREPARING_PERMISSION -> MaterialTheme.colorScheme.tertiary
        VpnConnectionPhase.ERROR -> MaterialTheme.colorScheme.error
        VpnConnectionPhase.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val phaseLabel = when (state.phase) {
        VpnConnectionPhase.DISCONNECTED -> "Desconectado"
        VpnConnectionPhase.PREPARING_PERMISSION -> "Autorizando VPN…"
        VpnConnectionPhase.CONNECTING -> "Conectando…"
        VpnConnectionPhase.VERIFYING_IP -> "Verificando IP…"
        VpnConnectionPhase.CONNECTED -> "Conectado"
        VpnConnectionPhase.CONNECTED_UNVERIFIED -> "Conectado (sin verificar)"
        VpnConnectionPhase.RECONNECTING -> "Reconectando…"
        VpnConnectionPhase.ERROR -> "Error"
    }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.connectedSinceEpochMs, state.phase) {
        while (state.connectedSinceEpochMs != null && state.isActive) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val uptimeText = remember(state.connectedSinceEpochMs, nowMs) {
        val start = state.connectedSinceEpochMs ?: return@remember "00:00"
        val sec = ((nowMs - start) / 1000L).coerceAtLeast(0L)
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    val currentIpText = when {
        state.vpnIpInfo != null -> state.vpnIpInfo.ip
        state.originalIpInfo != null -> state.originalIpInfo.ip
        else -> "—"
    }

    val isBusy = state.phase == VpnConnectionPhase.CONNECTING ||
        state.phase == VpnConnectionPhase.VERIFYING_IP ||
        state.phase == VpnConnectionPhase.PREPARING_PERMISSION ||
        state.phase == VpnConnectionPhase.RECONNECTING

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, phaseColor.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = phaseColor.copy(alpha = 0.16f),
                        shape = CircleShape,
                        modifier = Modifier.size(44.dp)
                    ) {
                        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.dp,
                                    color = phaseColor
                                )
                            } else {
                                Icon(
                                    imageVector = if (state.phase == VpnConnectionPhase.CONNECTED) {
                                        Icons.Rounded.VerifiedUser
                                    } else {
                                        Icons.Rounded.Shield
                                    },
                                    contentDescription = null,
                                    tint = phaseColor,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                    Column {
                        Text(
                            text = phaseLabel,
                            style = MaterialTheme.typography.titleMedium,
                            color = phaseColor,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = state.activeConfigName
                                ?: if (state.savedConfigs.isNotEmpty()) {
                                    "Listo · ${state.savedConfigs.size} config(s) guardadas"
                                } else {
                                    "Importa un archivo .conf para conectar"
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onRecheckIp,
                    modifier = Modifier.testTag("vpn_recheck_ip_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Comprobar IP pública",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Métricas rápidas
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricBox(
                    label = "IP pública",
                    value = currentIpText,
                    modifier = Modifier.weight(1.4f)
                )
                MetricBox(
                    label = "País",
                    value = state.vpnIpInfo?.countryCode?.takeIf { it.isNotBlank() }?.let {
                        "${PublicIpVerifier.countryCodeToFlag(it)} $it"
                    } ?: state.activeCountry?.takeIf { it.isNotBlank() }?.let {
                        "${PublicIpVerifier.countryCodeToFlag(it)} $it"
                    } ?: "—",
                    modifier = Modifier.weight(0.9f)
                )
                MetricBox(
                    label = "Tiempo",
                    value = uptimeText,
                    modifier = Modifier.weight(0.9f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricBox(
                    label = "Latencia",
                    value = (state.vpnIpInfo?.latencyMs ?: state.originalIpInfo?.latencyMs)?.let { "$it ms" } ?: "—",
                    modifier = Modifier.weight(1f)
                )
                MetricBox(
                    label = "Descarga (RX)",
                    value = formatBytes(state.stats.rxBytes),
                    modifier = Modifier.weight(1f)
                )
                MetricBox(
                    label = "Subida (TX)",
                    value = formatBytes(state.stats.txBytes),
                    modifier = Modifier.weight(1f)
                )
            }

            state.errorMessage?.let { err ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            } ?: state.statusDetail?.let { detail ->
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Button(
                onClick = onPrimaryAction,
                enabled = !isBusy && (state.isActive || state.savedConfigs.isNotEmpty()),
                shape = RoundedCornerShape(14.dp),
                colors = if (state.isActive) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("vpn_primary_connect_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PowerSettingsNew,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when {
                        state.isActive -> "Desconectar VPN"
                        state.savedConfigs.isEmpty() -> "Importa una config .conf"
                        else -> "Conectar VPN"
                    }
                )
            }

            OutlinedButton(
                onClick = onOpenSystemVpnSettings,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("open_android_vpn_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Ajustes VPN del sistema (Kill-Switch)")
            }
        }
    }
}

@Composable
private fun MetricBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun VpnConnectionInfoCard(
    state: VpnUiState,
    onAutoReconnectChange: (Boolean) -> Unit,
    onBlockDropChange: (Boolean) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Información de conexión",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            InfoRow("Alcance", "1 VPN activa para todos los perfiles WebView")
            InfoRow("IP original", state.originalIpInfo?.let { "${it.ip} ${it.displayLocation.ifBlank { "" }}".trim() } ?: "No medida")
            InfoRow("IP VPN", state.vpnIpInfo?.let { "${it.ip} ${it.displayLocation.ifBlank { "" }}".trim() } ?: "Desconectada")
            InfoRow(
                "Cambio de IP",
                when (state.ipChanged) {
                    true -> "Verificado (IP distinta)"
                    false -> "Sin cambio detectado"
                    null -> "Pendiente"
                }
            )
            InfoRow(
                "DNS",
                if (state.activeDnsServers.isNotEmpty()) state.activeDnsServers.joinToString(", ") else "Sistema"
            )
            state.dnsCheckResult?.let { dns ->
                InfoRow("Prueba DNS", dns.note)
            }
            InfoRow("Proveedor", state.activeProvider ?: "—")
            InfoRow("Motor", "WireGuard GoBackend ${state.wireGuardVersion}".trim())

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Reconexión controlada",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Reintenta hasta 3 veces si cae el túnel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = state.autoReconnectEnabled,
                    onCheckedChange = onAutoReconnectChange,
                    modifier = Modifier.testTag("vpn_autoreconnect_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Bloquear WebView si cae la VPN",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Pausa la navegación dentro de la app tras una caída. El bloqueo total del SO requiere «VPN siempre activa» en Android.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = state.blockWebTrafficOnDrop,
                    onCheckedChange = onBlockDropChange,
                    modifier = Modifier.testTag("vpn_block_drop_switch")
                )
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = "Limitación de Android: solo se permite un túnel VPN activo por usuario. El enrutamiento usa addAllowedApplication() para cubrir únicamente el paquete de Perfil Browser (todos sus perfiles comparten la misma IP de salida VPN).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun VpnServerCard(
    item: VpnServerItem,
    onConnectConfig: (String) -> Unit,
    onOpenOfficialUrl: (String) -> Unit
) {
    val badgeColor = when (item.availability) {
        VpnServerAvailability.CONNECTED -> MaterialTheme.colorScheme.secondary
        VpnServerAvailability.VERIFIED -> MaterialTheme.colorScheme.primary
        VpnServerAvailability.CONFIG_AVAILABLE -> MaterialTheme.colorScheme.tertiary
        VpnServerAvailability.DISCOVERED -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val badgeLabel = when (item.availability) {
        VpnServerAvailability.CONNECTED -> "Conectado"
        VpnServerAvailability.VERIFIED -> "Comprobado"
        VpnServerAvailability.CONFIG_AVAILABLE -> "Config lista"
        VpnServerAvailability.DISCOVERED -> "Sin .conf"
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable {
                if (item.configId != null) {
                    onConnectConfig(item.configId)
                } else if (!item.officialUrl.isNullOrBlank()) {
                    onOpenOfficialUrl(item.officialUrl)
                }
            }
            .testTag("vpn_server_${item.id}"),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            if (item.availability == VpnServerAvailability.CONNECTED) badgeColor
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = PublicIpVerifier.countryCodeToFlag(item.country),
                style = MaterialTheme.typography.titleLarge
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.serverName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.providerName} · ${item.protocol}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                item.exitIp?.let { ip ->
                    Text(
                        text = "IP salida: $ip" + (item.latencyMs?.let { " · $it ms" } ?: ""),
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                } ?: item.note?.let { note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Surface(
                    color = badgeColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                if (item.configId == null && !item.officialUrl.isNullOrBlank()) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInBrowser,
                        contentDescription = "Abrir sitio oficial",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                } else if (item.availability == VpnServerAvailability.CONNECTED) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Conectado",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun VpnConfigCard(
    config: VpnConfigMetadata,
    isActive: Boolean,
    onConnect: () -> Unit,
    onShowDetails: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vpn_config_${config.id}"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (isActive) MaterialTheme.colorScheme.secondary
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = if (isActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = config.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${config.provider} · ${config.endpoint}",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onShowDetails) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = "Detalles",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onRename) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Renombrar",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Eliminar",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = config.lastVerifiedExitIp?.let { "Última IP verificada: $it" }
                        ?: "Clave cifrada en Keystore",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onConnect,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("connect_config_${config.id}")
                ) {
                    Text(if (isActive) "Reconectar" else "Conectar")
                }
            }
        }
    }
}

@Composable
fun PasteWireGuardDialog(
    initialClipboardText: String,
    onDismiss: () -> Unit,
    onConfirmImport: (name: String, rawText: String) -> Boolean
) {
    var name by remember { mutableStateOf("") }
    var text by remember { mutableStateOf(initialClipboardText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.ContentPaste, contentDescription = null)
                Text("Pegar configuración WireGuard")
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre (opcional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("paste_vpn_name_input")
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Contenido .conf ([Interface] / [Peer])") },
                    minLines = 6,
                    maxLines = 12,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("paste_vpn_config_input")
                )
                Text(
                    text = "La clave privada se cifrará con Android Keystore y nunca se guardará en texto plano.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (onConfirmImport(name, text)) onDismiss()
                },
                enabled = text.isNotBlank(),
                modifier = Modifier.testTag("confirm_paste_vpn_button")
            ) {
                Text("Importar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
fun ConfigDetailsDialog(
    config: VpnConfigMetadata,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(config.name) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                InfoRow("Proveedor", config.provider)
                InfoRow("Endpoint", config.endpoint)
                InfoRow("Direcciones", config.interfaceAddresses.joinToString(", "))
                InfoRow("DNS", config.dnsServers.ifEmpty { listOf("Sistema") }.joinToString(", "))
                InfoRow("MTU", config.mtu?.toString() ?: "Automático (1280)")
                InfoRow("AllowedIPs", config.allowedIps.joinToString(", "))
                InfoRow("Keepalive", config.persistentKeepaliveSec?.let { "${it}s" } ?: "—")
                InfoRow("Clave pública (hash)", "#${config.publicKeyFingerprint}")
                InfoRow("PresharedKey", if (config.hasPresharedKey) "Sí (cifrada)" else "No")
                InfoRow("Clave privada", config.maskedPrivateKeyHint)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        }
    )
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}
