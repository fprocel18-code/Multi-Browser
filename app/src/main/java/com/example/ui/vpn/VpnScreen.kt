package com.example.ui.vpn

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.vpn.VpnConfigMetadata

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VpnScreen(
    viewModel: VpnViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.vpnState.collectAsStateWithLifecycle()
    val feedback by viewModel.feedbackMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var pendingConfigIdToConnect by remember { mutableStateOf<String?>(null) }
    var showPasteDialog by remember { mutableStateOf(false) }
    var clipboardSeed by remember { mutableStateOf("") }
    var configDetailsTarget by remember { mutableStateOf<VpnConfigMetadata?>(null) }
    var configRenameTarget by remember { mutableStateOf<VpnConfigMetadata?>(null) }
    var configDeleteTarget by remember { mutableStateOf<VpnConfigMetadata?>(null) }

    LaunchedEffect(feedback) {
        feedback?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeFeedback()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // No bloqueamos la conexión VPN si el usuario rechaza la notificación opcional
        pendingConfigIdToConnect?.let { id ->
            pendingConfigIdToConnect = null
            viewModel.connect(id)
        }
    }

    val proceedWithConnect: (String) -> Unit = { configId ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingConfigIdToConnect = configId
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.connect(configId)
        }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val targetId = pendingConfigIdToConnect
        if (result.resultCode == Activity.RESULT_OK && targetId != null) {
            proceedWithConnect(targetId)
        } else {
            pendingConfigIdToConnect = null
            viewModel.notifyMessage("Autorización VPN cancelada por el usuario")
        }
    }

    val requestConnectWithPermission: (String) -> Unit = { configId ->
        val prepareIntent = viewModel.prepareVpnPermission()
        if (prepareIntent != null) {
            pendingConfigIdToConnect = configId
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            proceedWithConnect(configId)
        }
    }

    val confFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val fileName = runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (cursor.moveToFirst() && nameIdx >= 0) cursor.getString(nameIdx) else null
                }
            }.getOrNull()
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                }
            }.getOrNull()
            if (text != null) {
                viewModel.importConfig(rawText = text, suggestedName = fileName)
            } else {
                viewModel.notifyMessage("No se pudo leer el archivo seleccionado")
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "VPN · WireGuard",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "1 conexión compartida para todos los perfiles",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("vpn_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Volver"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .widthIn(max = 680.dp)
                .alignCenterCompat()
        ) {
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Panel") },
                    modifier = Modifier.testTag("vpn_tab_panel")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Servidores") },
                    modifier = Modifier.testTag("vpn_tab_servers")
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Configs (${state.savedConfigs.size})") },
                    modifier = Modifier.testTag("vpn_tab_configs")
                )
            }

            when (selectedTab) {
                0 -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        VpnStatusHeroCard(
                            state = state,
                            onPrimaryAction = {
                                if (state.isActive) {
                                    viewModel.disconnect()
                                } else {
                                    val targetId = state.activeConfigId
                                        ?: state.savedConfigs.firstOrNull()?.id
                                    if (targetId != null) {
                                        requestConnectWithPermission(targetId)
                                    } else {
                                        selectedTab = 2
                                    }
                                }
                            },
                            onRecheckIp = viewModel::recheckIpAndDns,
                            onOpenSystemVpnSettings = {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                                }.onFailure {
                                    viewModel.notifyMessage("No se pudo abrir los ajustes VPN de Android")
                                }
                            }
                        )
                    }
                    item {
                        VpnConnectionInfoCard(
                            state = state,
                            onAutoReconnectChange = viewModel::setAutoReconnect,
                            onBlockDropChange = viewModel::setBlockWebTrafficOnDrop
                        )
                    }
                }

                1 -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Text(
                            text = "Solo los servidores con archivo .conf importado pueden conectarse. Los proveedores sin configuración requieren descarga manual oficial.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(state.serverItems, key = { it.id }) { item ->
                        VpnServerCard(
                            item = item,
                            onConnectConfig = { configId ->
                                requestConnectWithPermission(configId)
                                selectedTab = 0
                            },
                            onOpenOfficialUrl = { url ->
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }.onFailure {
                                    viewModel.notifyMessage("No se pudo abrir el enlace oficial")
                                }
                            }
                        )
                    }
                }

                2 -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    confFilePicker.launch(
                                        arrayOf("text/plain", "application/octet-stream", "*/*")
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("import_conf_file_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FileOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Importar .conf", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboardSeed = clipboard.primaryClip
                                        ?.takeIf { it.itemCount > 0 }
                                        ?.getItemAt(0)
                                        ?.text
                                        ?.toString()
                                        .orEmpty()
                                    showPasteDialog = true
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("paste_conf_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentPaste,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Pegar config", maxLines = 1)
                            }
                        }
                    }

                    if (state.savedConfigs.isEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Sin configuraciones WireGuard",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Importa un archivo .conf oficial (Proton VPN, Windscribe, VPNBook o tu servidor propio) o pega el texto copiado desde el portapapeles.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(state.savedConfigs, key = { it.id }) { config ->
                            val isActive = config.id == state.activeConfigId && state.isActive
                            VpnConfigCard(
                                config = config,
                                isActive = isActive,
                                onConnect = {
                                    requestConnectWithPermission(config.id)
                                    selectedTab = 0
                                },
                                onShowDetails = { configDetailsTarget = config },
                                onRename = { configRenameTarget = config },
                                onDelete = { configDeleteTarget = config }
                            )
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }
    }

    if (showPasteDialog) {
        PasteWireGuardDialog(
            initialClipboardText = clipboardSeed,
            onDismiss = { showPasteDialog = false },
            onConfirmImport = { name, rawText ->
                viewModel.importConfig(rawText = rawText, suggestedName = name.ifBlank { null })
            }
        )
    }

    configDetailsTarget?.let { target ->
        ConfigDetailsDialog(
            config = target,
            onDismiss = { configDetailsTarget = null }
        )
    }

    configRenameTarget?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { configRenameTarget = null },
            title = { Text("Renombrar configuración") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    label = { Text("Nombre") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.renameConfig(target.id, newName)
                        configRenameTarget = null
                    },
                    enabled = newName.isNotBlank()
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = { configRenameTarget = null }) { Text("Cancelar") }
            }
        )
    }

    configDeleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { configDeleteTarget = null },
            title = { Text("Eliminar configuración") },
            text = {
                Text("Se eliminará de forma permanente «${target.name}» y su clave cifrada.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteConfig(target.id)
                        configDeleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Eliminar")
                }
            },
            dismissButton = {
                TextButton(onClick = { configDeleteTarget = null }) { Text("Cancelar") }
            }
        )
    }
}

private fun Modifier.alignCenterCompat(): Modifier = this
