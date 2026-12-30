package com.example.ui.browser

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.BrowserProfile
import com.example.proxy.FreeProxyManager
import com.example.proxy.ProxyEndpoint
import com.example.ui.theme.JetBrainsMonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileProxySheet(
    profile: BrowserProfile,
    proxyState: ProxyUiState,
    isProxySupported: Boolean,
    onDismiss: () -> Unit,
    onLoadPool: (forceRefresh: Boolean) -> Unit,
    onVerifyList: (protocolFilter: String?) -> Unit,
    onAssignRandom: (protocolFilter: String?) -> Unit,
    onSelectProxy: (ProxyEndpoint) -> Unit,
    onApplyManual: (String) -> Unit,
    onImportJson: (String) -> Unit,
    onDisableProxy: () -> Unit,
    onTestCurrent: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var protocolFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var onlyVerified by rememberSaveable { mutableStateOf(false) }
    var manualInput by remember(profile.id, profile.proxyAddress) {
        mutableStateOf(profile.proxyAddress)
    }

    val jsonPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                }
            }.getOrNull()?.let { content ->
                onImportJson(content)
            }
        }
    }

    LaunchedEffect(Unit) {
        if (proxyState.availableProxies.isEmpty()) {
            onLoadPool(false)
        }
    }

    val filteredPool = remember(proxyState.availableProxies, protocolFilter, onlyVerified) {
        proxyState.availableProxies.filter { endpoint ->
            val matchesProto = protocolFilter == null ||
                endpoint.protocol.equals(protocolFilter, ignoreCase = true)
            val matchesVerified = !onlyVerified || endpoint.verifiedHttps
            matchesProto && matchesVerified
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Encabezado
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.proxy_sheet_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.proxy_sheet_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_proxy_sheet_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cancel)
                    )
                }
            }

            // Aviso transparente de seguridad: proxy != VPN cifrada
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (isProxySupported) {
                            stringResource(R.string.proxy_security_warning)
                        } else {
                            stringResource(R.string.proxy_not_supported_warning)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Estado actual del perfil
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(
                    1.dp,
                    if (profile.proxyEnabled) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline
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
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (profile.proxyEnabled && profile.proxyAddress.isNotBlank()) {
                                    "${FreeProxyManager.countryCodeToFlag(profile.proxyCountry)} ${profile.proxyAddress}"
                                } else {
                                    stringResource(R.string.proxy_direct_connection)
                                },
                                fontFamily = if (profile.proxyEnabled) JetBrainsMonoFontFamily else null,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (profile.proxyEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            proxyState.testStatus?.let { status ->
                                Text(
                                    text = status,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }

                        Switch(
                            checked = profile.proxyEnabled,
                            onCheckedChange = { enabled ->
                                if (!enabled) {
                                    onDisableProxy()
                                } else if (profile.proxyAddress.isNotBlank()) {
                                    onApplyManual(profile.proxyAddress)
                                } else {
                                    onAssignRandom(protocolFilter)
                                }
                            },
                            enabled = isProxySupported,
                            modifier = Modifier.testTag("proxy_enabled_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onAssignRandom(protocolFilter) },
                            enabled = isProxySupported && !proxyState.isFindingRandom && !proxyState.isVerifyingList,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("assign_random_proxy_button")
                        ) {
                            if (proxyState.isFindingRandom) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (proxyState.isFindingRandom) {
                                    stringResource(R.string.proxy_searching)
                                } else {
                                    stringResource(R.string.proxy_random_action)
                                },
                                maxLines = 1
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                onVerifyList(protocolFilter)
                                onlyVerified = true
                            },
                            enabled = isProxySupported && !proxyState.isVerifyingList && !proxyState.isFindingRandom,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("verify_proxies_button")
                        ) {
                            if (proxyState.isVerifyingList) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Verified,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (proxyState.isVerifyingList) {
                                    stringResource(R.string.proxy_verifying_list)
                                } else {
                                    stringResource(R.string.proxy_verify_list_action)
                                },
                                maxLines = 1
                            )
                        }

                        if (profile.proxyEnabled && profile.proxyAddress.isNotBlank()) {
                            OutlinedButton(
                                onClick = onTestCurrent,
                                enabled = !proxyState.isTesting,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("test_proxy_button")
                            ) {
                                if (proxyState.isTesting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.NetworkCheck,
                                        contentDescription = stringResource(R.string.proxy_test_action),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Ingreso manual + Importar JSON
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = manualInput,
                    onValueChange = { manualInput = it },
                    label = { Text(stringResource(R.string.proxy_manual_hint)) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("manual_proxy_input")
                )
                OutlinedButton(
                    onClick = { onApplyManual(manualInput) },
                    enabled = isProxySupported && manualInput.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("apply_manual_proxy_button")
                ) {
                    Text(stringResource(R.string.proxy_apply_action))
                }
            }

            // Filtros + actualizar + importar JSON
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = protocolFilter == null,
                        onClick = { protocolFilter = null },
                        label = { Text("Todos") }
                    )
                    FilterChip(
                        selected = onlyVerified,
                        onClick = { onlyVerified = !onlyVerified },
                        label = { Text(stringResource(R.string.proxy_only_verified_filter)) }
                    )
                    FilterChip(
                        selected = protocolFilter == "http",
                        onClick = { protocolFilter = "http" },
                        label = { Text("HTTP") }
                    )
                    FilterChip(
                        selected = protocolFilter == "socks5",
                        onClick = { protocolFilter = "socks5" },
                        label = { Text("SOCKS5") }
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { jsonPicker.launch(arrayOf("application/json", "text/plain")) },
                        modifier = Modifier.testTag("import_proxy_json_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileOpen,
                            contentDescription = stringResource(R.string.proxy_import_json)
                        )
                    }
                    IconButton(
                        onClick = {
                            onlyVerified = false
                            onLoadPool(true)
                        },
                        enabled = !proxyState.isLoadingList,
                        modifier = Modifier.testTag("refresh_proxy_list_button")
                    ) {
                        if (proxyState.isLoadingList) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.reload)
                            )
                        }
                    }
                }
            }

            Text(
                text = if (proxyState.errorMessage != null) {
                    proxyState.errorMessage
                } else {
                    stringResource(R.string.proxy_pool_count, filteredPool.size)
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (proxyState.errorMessage != null) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = filteredPool.take(150),
                    key = { it.proxyUrl }
                ) { endpoint ->
                    val isSelected = profile.proxyEnabled &&
                        profile.proxyAddress.equals(endpoint.proxyUrl, ignoreCase = true)
                    ProxyListItem(
                        endpoint = endpoint,
                        isSelected = isSelected,
                        enabled = isProxySupported,
                        onClick = { onSelectProxy(endpoint) }
                    )
                }
                item {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun ProxyListItem(
    endpoint: ProxyEndpoint,
    isSelected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag("proxy_item_${endpoint.host}_${endpoint.port}"),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            when {
                isSelected -> MaterialTheme.colorScheme.primary
                endpoint.verifiedHttps -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = endpoint.flagEmoji,
                style = MaterialTheme.typography.titleMedium
            )

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${endpoint.host}:${endpoint.port}",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (endpoint.verifiedHttps) {
                        Text(
                            text = "✓ HTTPS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = endpoint.protocol.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    if (endpoint.displayCountry.isNotBlank()) {
                        Text(
                            text = endpoint.displayCountry,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    endpoint.latencyMs?.let { ms ->
                        Text(
                            text = "${ms} ms",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (endpoint.source.isNotBlank()) {
                        Text(
                            text = endpoint.source,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }
                }
            }

            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Activo",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Public,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
