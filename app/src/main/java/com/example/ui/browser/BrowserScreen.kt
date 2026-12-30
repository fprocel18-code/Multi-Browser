package com.example.ui.browser

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.ScriptHandler
import com.example.R
import com.example.browser.BrowserVideoCapture
import com.example.browser.VideoHitInfo
import com.example.browser.WebMediaHelper
import com.example.browser.WebViewIsolationManager
import com.example.data.model.BrowserProfile
import com.example.fingerprint.FingerprintScriptBuilder
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ProfileAccentColors
import com.example.vpn.PublicIpVerifier
import com.example.vpn.VpnConnectionPhase
import com.example.vpn.VpnUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private const val VIDEO_BRIDGE_NAME = "PerfilVideoBridge"

private data class PendingVideoCapture(
    val webViewRef: WeakReference<WebView>,
    val downloadInsteadOfCopy: Boolean
)

private class TabWebViewSlot(
    val webView: WebView,
    var scriptHandler: ScriptHandler? = null,
    var configSignature: String = "",
    var hasLoadedInitialUrl: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    viewModel: BrowserViewModel,
    isolationManager: WebViewIsolationManager,
    vpnState: VpnUiState,
    onOpenVpn: () -> Unit,
    onReconnectVpn: () -> Unit,
    onDismissVpnBlock: () -> Unit,
    onOpenDownloads: () -> Unit,
    onNavigateBackToProfiles: () -> Unit
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isNativeMultiProfile by viewModel.isNativeMultiProfileSupported.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        isolationManager.warmUpAsync(context)
    }

    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var showTabsSheet by rememberSaveable { mutableStateOf(false) }
    var contextMenuTarget by remember { mutableStateOf<WebContextMenuTarget?>(null) }
    var previewUrl by remember { mutableStateOf<String?>(null) }
    var pendingFileUpload by remember { mutableStateOf<PendingFileUpload?>(null) }
    var activeUploadCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val finishUpload: (Array<Uri>?) -> Unit = { uris ->
        activeUploadCallback?.onReceiveValue(uris)
        activeUploadCallback = null
        pendingFileUpload = null
        pendingCameraUri = null
    }

    val singleMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        finishUpload(uri?.let { arrayOf(it) })
    }

    val multiMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        finishUpload(if (uris.isNotEmpty()) uris.toTypedArray() else null)
    }

    val singleDocPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        finishUpload(uri?.let { arrayOf(it) })
    }

    val multiDocPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        finishUpload(if (uris.isNotEmpty()) uris.toTypedArray() else null)
    }

    val takePhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        finishUpload(if (success && uri != null) arrayOf(uri) else null)
    }

    val recordVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success ->
        val uri = pendingCameraUri
        finishUpload(if (success && uri != null) arrayOf(uri) else null)
    }

    val tabSlots = remember { mutableStateMapOf<String, TabWebViewSlot>() }
    val pendingVideoRequests = remember { ConcurrentHashMap<String, PendingVideoCapture>() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun createVideoBridge(): Any = object {
        @JavascriptInterface
        fun onFrameCaptured(requestId: String, dataUrl: String, isLastFrame: Boolean) {
            val pending = pendingVideoRequests.remove(requestId) ?: return
            if (!dataUrl.startsWith("data:image/png;base64,", ignoreCase = true) || dataUrl.length > 25_000_000) {
                mainHandler.post {
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("No se pudo procesar el fotograma")
                    }
                }
                return
            }
            mainHandler.post {
                if (pending.downloadInsteadOfCopy) {
                    val prefix = if (isLastFrame) "ultimo_fotograma" else "fotograma"
                    viewModel.startDownload(
                        url = dataUrl,
                        contentDisposition = "attachment; filename=\"${prefix}_${System.currentTimeMillis()}.png\"",
                        mimeType = "image/png"
                    )
                } else {
                    coroutineScope.launch {
                        val ok = WebMediaHelper.copyDataUrlImageToClipboard(context, dataUrl)
                        snackbarHostState.showSnackbar(
                            when {
                                !ok -> "No se pudo copiar el fotograma"
                                isLastFrame -> "Último fotograma copiado al portapapeles"
                                else -> "Fotograma actual copiado al portapapeles"
                            }
                        )
                    }
                }
            }
        }

        @JavascriptInterface
        fun onNeedsNativeCapture(
            requestId: String,
            left: Float,
            top: Float,
            width: Float,
            height: Float,
            isLastFrame: Boolean
        ) {
            val pending = pendingVideoRequests.remove(requestId) ?: return
            val targetWebView = pending.webViewRef.get() ?: return
            mainHandler.post {
                BrowserVideoCapture.captureNativeVideoRect(
                    webView = targetWebView,
                    rectLeftCss = left,
                    rectTopCss = top,
                    rectWidthCss = width,
                    rectHeightCss = height
                ) { bitmap ->
                    targetWebView.evaluateJavascript(
                        BrowserVideoCapture.restoreAfterNativeCaptureScript(requestId),
                        null
                    )
                    if (bitmap == null) {
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("No se pudo capturar el fotograma")
                        }
                        return@captureNativeVideoRect
                    }
                    if (pending.downloadInsteadOfCopy) {
                        coroutineScope.launch {
                            val dataUrl = withContext(Dispatchers.Default) {
                                try {
                                    BrowserVideoCapture.bitmapToPngDataUrl(bitmap)
                                } finally {
                                    bitmap.recycle()
                                }
                            }
                            val prefix = if (isLastFrame) "ultimo_fotograma" else "fotograma"
                            viewModel.startDownload(
                                url = dataUrl,
                                contentDisposition = "attachment; filename=\"${prefix}_${System.currentTimeMillis()}.png\"",
                                mimeType = "image/png"
                            )
                        }
                    } else {
                        coroutineScope.launch {
                            val ok = try {
                                WebMediaHelper.copyBitmapToClipboard(context, bitmap)
                            } finally {
                                bitmap.recycle()
                            }
                            snackbarHostState.showSnackbar(
                                when {
                                    !ok -> "No se pudo copiar el fotograma"
                                    isLastFrame -> "Último fotograma copiado al portapapeles"
                                    else -> "Fotograma actual copiado al portapapeles"
                                }
                            )
                        }
                    }
                }
            }
        }

        @JavascriptInterface
        fun onFrameError(requestId: String, message: String) {
            pendingVideoRequests.remove(requestId) ?: return
            val safeMessage = message.take(120).ifBlank { "No se pudo capturar el fotograma" }
            mainHandler.post {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(safeMessage)
                }
            }
        }
    }

    fun triggerVideoFrameCapture(
        webView: WebView,
        captureLastFrame: Boolean,
        downloadInsteadOfCopy: Boolean
    ) {
        val requestId = UUID.randomUUID().toString().replace("-", "")
        pendingVideoRequests[requestId] = PendingVideoCapture(
            webViewRef = WeakReference(webView),
            downloadInsteadOfCopy = downloadInsteadOfCopy
        )
        webView.evaluateJavascript(
            BrowserVideoCapture.captureFrameScript(captureLastFrame, requestId),
            null
        )
    }

    // Al salir del navegador, limpiar trazas de historial y formularios de sesión
    DisposableEffect(Unit) {
        onDispose {
            pendingVideoRequests.clear()
            tabSlots.values.forEach { slot ->
                runCatching {
                    slot.webView.removeJavascriptInterface(VIDEO_BRIDGE_NAME)
                    slot.scriptHandler?.remove()
                    slot.webView.stopLoading()
                    isolationManager.wipeTransientSessionTraces(context, slot.webView)
                    (slot.webView.parent as? ViewGroup)?.removeView(slot.webView)
                    slot.webView.removeAllViews()
                    slot.webView.destroy()
                }
            }
            tabSlots.clear()
            activeUploadCallback?.onReceiveValue(null)
            activeUploadCallback = null
        }
    }

    LaunchedEffect(uiState.statusMessage, uiState.lastStartedDownloadName) {
        uiState.statusMessage?.let { message ->
            val hasDownload = uiState.lastStartedDownloadName != null
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = if (hasDownload) "Ver" else null
            )
            viewModel.consumeStatusMessage()
            if (hasDownload && result == SnackbarResult.ActionPerformed) {
                onOpenDownloads()
            }
        }
    }

    val activeTab = uiState.activeTab
    val activeWebView = activeTab?.let { tabSlots[it.id]?.webView }

    BackHandler {
        if (activeWebView != null && activeWebView.canGoBack()) {
            activeWebView.goBack()
        } else {
            onNavigateBackToProfiles()
        }
    }

    val currentProfile = profile
    if (currentProfile == null || activeTab == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            LinearProgressIndicator(modifier = Modifier.width(160.dp))
        }
        return
    }

    val profileConfigSignature = remember(currentProfile) {
        listOf(
            currentProfile.storageKey,
            currentProfile.fingerprintHash,
            currentProfile.desktopMode,
            currentProfile.customUserAgent,
            currentProfile.javaScriptEnabled,
            currentProfile.imagesEnabled,
            currentProfile.cookiesEnabled
        ).joinToString("|")
    }

    // Si la VPN cae con bloqueo de tráfico activado, detener cargas en curso
    LaunchedEffect(vpnState.webTrafficBlockedNow) {
        if (vpnState.webTrafficBlockedNow) {
            tabSlots.values.forEach { slot ->
                runCatching { slot.webView.stopLoading() }
            }
        }
    }

    // Reaplicar configuración y fingerprint si cambian los ajustes mientras hay pestañas abiertas
    LaunchedEffect(profileConfigSignature) {
        tabSlots.values.forEach { slot ->
            if (slot.configSignature != profileConfigSignature) {
                slot.scriptHandler = isolationManager.configureWebViewForProfile(
                    webView = slot.webView,
                    profile = currentProfile,
                    existingScriptHandler = slot.scriptHandler
                )
                slot.configSignature = profileConfigSignature
                if (slot.hasLoadedInitialUrl) {
                    slot.webView.reload()
                }
            }
        }
    }

    fun loadInActiveTab(rawInput: String) {
        if (vpnState.webTrafficBlockedNow) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Tráfico bloqueado porque la VPN se desconectó")
            }
            return
        }
        val targetUrl = viewModel.normalizeUrlOrSearch(rawInput)
        viewModel.setEditingUrl(false)
        focusManager.clearFocus()
        val headers = mapOf("Accept-Language" to currentProfile.languagesCsv)
        tabSlots[activeTab.id]?.webView?.loadUrl(targetUrl, headers)
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            BrowserTopBar(
                profile = currentProfile,
                vpnState = vpnState,
                addressInput = uiState.addressInput,
                currentUrl = activeTab.url,
                isLoading = activeTab.isLoading,
                progress = activeTab.progress,
                tabCount = uiState.tabs.size,
                onBackToProfiles = onNavigateBackToProfiles,
                onVpnBadgeClick = onOpenVpn,
                onAddressChange = viewModel::onAddressInputChange,
                onAddressFocusChange = { focused ->
                    if (focused) {
                        viewModel.setEditingUrl(true)
                    } else {
                        viewModel.setEditingUrl(false)
                    }
                },
                onClearAddress = { viewModel.onAddressInputChange("") },
                onSubmitUrl = { loadInActiveTab(uiState.addressInput) },
                onTabsClick = { showTabsSheet = true },
                onReloadOrStop = {
                    val wv = tabSlots[activeTab.id]?.webView
                    if (activeTab.isLoading) wv?.stopLoading() else wv?.reload()
                }
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                key(activeTab.id) {
                    IsolatedWebViewHost(
                        tab = activeTab,
                        profile = currentProfile,
                        configSignature = profileConfigSignature,
                        isolationManager = isolationManager,
                        getOrCreateSlot = { tabId ->
                            tabSlots[tabId] ?: run {
                                val createdWebView = WebView(context).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    addJavascriptInterface(createVideoBridge(), VIDEO_BRIDGE_NAME)
                                }
                                val handler = isolationManager.configureWebViewForProfile(
                                    webView = createdWebView,
                                    profile = currentProfile
                                )
                                TabWebViewSlot(
                                    webView = createdWebView,
                                    scriptHandler = handler,
                                    configSignature = profileConfigSignature
                                ).also { tabSlots[tabId] = it }
                            }
                        },
                        onStateUpdate = { url, title, progress, isLoading, canBack, canFwd, err, clearErr ->
                            viewModel.updateTabNavigationState(
                                tabId = activeTab.id,
                                url = url,
                                title = title,
                                progress = progress,
                                isLoading = isLoading,
                                canGoBack = canBack,
                                canGoForward = canFwd,
                                errorMessage = err,
                                clearError = clearErr
                            )
                        },
                        onDownloadRequest = { url, disposition, mimeType ->
                            viewModel.startDownload(url, disposition, mimeType)
                        },
                        onLongPressTarget = { target ->
                            contextMenuTarget = target
                        },
                        onShowFileChooser = { callback, params ->
                            activeUploadCallback?.onReceiveValue(null)
                            val request = PendingFileUpload.fromParams(callback, params)
                            activeUploadCallback = callback
                            pendingFileUpload = request
                            true
                        }
                    )
                }

                if (vpnState.webTrafficBlockedNow) {
                    VpnTrafficBlockedOverlay(
                        errorMessage = vpnState.errorMessage ?: "La conexión WireGuard se interrumpió.",
                        onReconnect = onReconnectVpn,
                        onOpenVpn = onOpenVpn,
                        onAllowDirectTraffic = onDismissVpnBlock
                    )
                } else {
                    activeTab.errorMessage?.let { errMsg ->
                        WebErrorOverlay(
                            message = errMsg,
                            onRetry = {
                                viewModel.updateTabNavigationState(
                                    tabId = activeTab.id,
                                    clearError = true
                                )
                                tabSlots[activeTab.id]?.webView?.reload()
                            }
                        )
                    }
                }
            }

            BrowserBottomBar(
                canGoBack = activeTab.canGoBack,
                canGoForward = activeTab.canGoForward,
                isDesktopMode = currentProfile.desktopMode,
                onBack = { tabSlots[activeTab.id]?.webView?.goBack() },
                onForward = { tabSlots[activeTab.id]?.webView?.goForward() },
                onToggleDesktopMode = viewModel::toggleDesktopMode,
                onClearData = {
                    viewModel.clearCurrentProfileData(tabSlots.values.map { it.webView })
                },
                onBackToProfiles = onNavigateBackToProfiles,
                onOpenMenu = { showSettingsSheet = true }
            )
        }
    }

    if (showSettingsSheet) {
        ProfileSettingsSheet(
            profile = currentProfile,
            vpnState = vpnState,
            isNativeMultiProfile = isNativeMultiProfile,
            onDismiss = { showSettingsSheet = false },
            onSaveNetworkSettings = viewModel::updateNetworkSettings,
            onRegenerateFingerprint = viewModel::regenerateFingerprint,
            onOpenVpn = onOpenVpn,
            onClearProfileData = {
                viewModel.clearCurrentProfileData(tabSlots.values.map { it.webView })
            },
            onOpenDownloads = onOpenDownloads,
            onExitProfile = onNavigateBackToProfiles
        )
    }

    if (showTabsSheet) {
        TabsModalSheet(
            tabs = uiState.tabs,
            activeTabId = activeTab.id,
            onDismiss = { showTabsSheet = false },
            onSelectTab = { tabId ->
                viewModel.selectTab(tabId)
                showTabsSheet = false
            },
            onNewTab = {
                viewModel.addNewTab()
                showTabsSheet = false
            },
            onCloseTab = { tabId ->
                viewModel.closeTab(tabId) { removedId ->
                    tabSlots.remove(removedId)?.let { removed ->
                        runCatching {
                            removed.webView.removeJavascriptInterface(VIDEO_BRIDGE_NAME)
                            removed.scriptHandler?.remove()
                            removed.webView.stopLoading()
                            isolationManager.wipeTransientSessionTraces(context, removed.webView)
                            (removed.webView.parent as? ViewGroup)?.removeView(removed.webView)
                            removed.webView.destroy()
                        }
                    }
                }
            }
        )
    }

    contextMenuTarget?.let { target ->
        BrowserContextMenuDialog(
            target = target,
            onDismiss = { contextMenuTarget = null },
            onOpenInNewTab = { url ->
                viewModel.addNewTab(initialUrl = url)
            },
            onPreviewPage = { url ->
                previewUrl = url
            },
            onCopyLinkUrl = { url ->
                WebMediaHelper.copyTextToClipboard(context, "Vínculo", url)
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Dirección del vínculo copiada")
                }
            },
            onCopyLinkText = { text ->
                WebMediaHelper.copyTextToClipboard(context, "Texto", text)
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Texto del vínculo copiado")
                }
            },
            onDownloadUrl = { url, mimeHint ->
                viewModel.startDownload(url, null, mimeHint)
            },
            onShareLink = { url, title ->
                WebMediaHelper.shareLink(context, url, title)
            },
            onCopyImage = { imgUrl ->
                coroutineScope.launch {
                    val ok = WebMediaHelper.copyImageToClipboard(
                        context = context,
                        profile = currentProfile,
                        isolationManager = isolationManager,
                        imageUrl = imgUrl
                    )
                    snackbarHostState.showSnackbar(
                        if (ok) "Imagen copiada al portapapeles"
                        else "No se pudo copiar la imagen"
                    )
                }
            },
            onCopyImageUrl = { imgUrl ->
                WebMediaHelper.copyTextToClipboard(context, "URL de imagen", imgUrl)
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Dirección de la imagen copiada")
                }
            },
            onShareImage = { imgUrl ->
                coroutineScope.launch {
                    WebMediaHelper.shareImage(
                        context = context,
                        profile = currentProfile,
                        isolationManager = isolationManager,
                        imageUrl = imgUrl
                    )
                }
            },
            onCopyVideoFrame = { captureLastFrame ->
                tabSlots[activeTab.id]?.webView?.let { wv ->
                    triggerVideoFrameCapture(
                        webView = wv,
                        captureLastFrame = captureLastFrame,
                        downloadInsteadOfCopy = false
                    )
                }
            },
            onDownloadVideoFrame = { captureLastFrame ->
                tabSlots[activeTab.id]?.webView?.let { wv ->
                    triggerVideoFrameCapture(
                        webView = wv,
                        captureLastFrame = captureLastFrame,
                        downloadInsteadOfCopy = true
                    )
                }
            }
        )
    }

    previewUrl?.let { urlToPreview ->
        PagePreviewSheet(
            url = urlToPreview,
            profile = currentProfile,
            isolationManager = isolationManager,
            onOpenInNewTab = { url -> viewModel.addNewTab(initialUrl = url) },
            onDismiss = { previewUrl = null }
        )
    }

    pendingFileUpload?.let { upload ->
        FileUploadChooserSheet(
            upload = upload,
            onTakePhoto = {
                pendingFileUpload = null
                runCatching {
                    val (_, uri) = WebMediaHelper.createTempCaptureUri(context, isVideo = false)
                    pendingCameraUri = uri
                    takePhotoLauncher.launch(uri)
                }.onFailure {
                    finishUpload(null)
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("No se pudo abrir la cámara")
                    }
                }
            },
            onRecordVideo = {
                pendingFileUpload = null
                runCatching {
                    val (_, uri) = WebMediaHelper.createTempCaptureUri(context, isVideo = true)
                    pendingCameraUri = uri
                    recordVideoLauncher.launch(uri)
                }.onFailure {
                    finishUpload(null)
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("No se pudo abrir la cámara de video")
                    }
                }
            },
            onPickPhotosOrVideos = {
                pendingFileUpload = null
                val mediaType = when {
                    upload.acceptsImages && !upload.acceptsVideos ->
                        ActivityResultContracts.PickVisualMedia.ImageOnly
                    upload.acceptsVideos && !upload.acceptsImages ->
                        ActivityResultContracts.PickVisualMedia.VideoOnly
                    else ->
                        ActivityResultContracts.PickVisualMedia.ImageAndVideo
                }
                val request = PickVisualMediaRequest(mediaType)
                if (upload.allowMultiple) {
                    multiMediaPicker.launch(request)
                } else {
                    singleMediaPicker.launch(request)
                }
            },
            onPickAnyFile = {
                pendingFileUpload = null
                val mimeTypes = resolveDocumentMimeTypes(upload.acceptTypes)
                if (upload.allowMultiple) {
                    multiDocPicker.launch(mimeTypes)
                } else {
                    singleDocPicker.launch(mimeTypes)
                }
            },
            onDismissCancel = {
                finishUpload(null)
            }
        )
    }
}

private fun resolveDocumentMimeTypes(acceptTypes: List<String>): Array<String> {
    val valid = acceptTypes.filter { it.contains("/") && !it.startsWith(".") }
    return if (valid.isNotEmpty()) valid.toTypedArray() else arrayOf("*/*")
}

private fun parseVideoHitInfo(rawResult: String?): VideoHitInfo? {
    if (rawResult.isNullOrBlank() || rawResult == "null") return null
    return runCatching {
        val inner = JSONTokener(rawResult).nextValue() as? String ?: return null
        if (inner.isBlank() || inner == "null") return null
        val json = JSONObject(inner)
        VideoHitInfo(
            src = json.optString("src").takeIf { it.isNotBlank() },
            poster = json.optString("poster").takeIf { it.isNotBlank() },
            currentTime = json.optDouble("currentTime", 0.0).takeIf { it.isFinite() } ?: 0.0,
            duration = json.optDouble("duration", 0.0).takeIf { it.isFinite() } ?: 0.0,
            videoWidth = json.optInt("videoWidth", 0),
            videoHeight = json.optInt("videoHeight", 0),
            rectLeftCss = json.optDouble("rectLeft", 0.0).toFloat(),
            rectTopCss = json.optDouble("rectTop", 0.0).toFloat(),
            rectWidthCss = json.optDouble("rectWidth", 0.0).toFloat(),
            rectHeightCss = json.optDouble("rectHeight", 0.0).toFloat()
        )
    }.getOrNull()
}

@Composable
private fun BrowserTopBar(
    profile: BrowserProfile,
    vpnState: VpnUiState,
    addressInput: String,
    currentUrl: String,
    isLoading: Boolean,
    progress: Int,
    tabCount: Int,
    onBackToProfiles: () -> Unit,
    onVpnBadgeClick: () -> Unit,
    onAddressChange: (String) -> Unit,
    onAddressFocusChange: (Boolean) -> Unit,
    onClearAddress: () -> Unit,
    onSubmitUrl: () -> Unit,
    onTabsClick: () -> Unit,
    onReloadOrStop: () -> Unit
) {
    val accentColor = ProfileAccentColors[profile.accentColorIndex.mod(ProfileAccentColors.size)]
    val isHttps = currentUrl.startsWith("https://", ignoreCase = true)

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Botón directo para regresar a la lista de perfiles (48dp touch target)
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onBackToProfiles)
                        .background(accentColor.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .testTag("back_to_profiles_badge"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.exit_profile),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(15.dp)
                        )
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(accentColor)
                        )
                        Text(
                            text = profile.name.take(7),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                }

                val vpnConnected = vpnState.phase == VpnConnectionPhase.CONNECTED
                val vpnWarn = vpnState.phase == VpnConnectionPhase.CONNECTED_UNVERIFIED ||
                    vpnState.phase == VpnConnectionPhase.CONNECTING ||
                    vpnState.phase == VpnConnectionPhase.VERIFYING_IP ||
                    vpnState.phase == VpnConnectionPhase.RECONNECTING
                val vpnError = vpnState.phase == VpnConnectionPhase.ERROR
                val badgeBg = when {
                    vpnConnected -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                    vpnWarn -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f)
                    vpnError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                }
                val badgeTint = when {
                    vpnConnected -> MaterialTheme.colorScheme.secondary
                    vpnWarn -> MaterialTheme.colorScheme.tertiary
                    vpnError -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onVpnBadgeClick)
                        .background(badgeBg)
                        .padding(horizontal = 7.dp, vertical = 7.dp)
                        .testTag("active_vpn_badge"),
                    contentAlignment = Alignment.Center
                ) {
                    if (vpnConnected && !vpnState.activeCountry.isNullOrBlank()) {
                        Text(
                            text = PublicIpVerifier.countryCodeToFlag(vpnState.activeCountry),
                            style = MaterialTheme.typography.labelMedium
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.VpnLock,
                            contentDescription = "VPN WireGuard",
                            tint = badgeTint,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // Barra de direcciones minimalista
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(21.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isHttps) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = if (isHttps) "HTTPS" else "HTTP",
                            tint = if (isHttps) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.tertiary
                            },
                            modifier = Modifier.size(15.dp)
                        )

                        BasicTextField(
                            value = addressInput,
                            onValueChange = onAddressChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Go
                            ),
                            keyboardActions = KeyboardActions(
                                onGo = { onSubmitUrl() }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .onFocusChanged { onAddressFocusChange(it.isFocused) }
                                .testTag("address_bar_input"),
                            decorationBox = { innerTextField ->
                                if (addressInput.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.url_hint),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                innerTextField()
                            }
                        )

                        if (addressInput.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .clickable(onClick = onClearAddress),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Limpiar URL",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // Selector de pestañas del perfil
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onTabsClick)
                        .testTag("tabs_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.onSurfaceVariant),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Text(
                            text = tabCount.toString(),
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }

                // Recargar / Detener
                IconButton(
                    onClick = onReloadOrStop,
                    modifier = Modifier.testTag("reload_button")
                ) {
                    Icon(
                        imageVector = if (isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                        contentDescription = stringResource(
                            if (isLoading) R.string.stop else R.string.reload
                        ),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (isLoading) {
                LinearProgressIndicator(
                    progress = { (progress / 100f).coerceIn(0.05f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
        }
    }
}

@Composable
private fun BrowserBottomBar(
    canGoBack: Boolean,
    canGoForward: Boolean,
    isDesktopMode: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onClearData: () -> Unit,
    onBackToProfiles: () -> Unit,
    onOpenMenu: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                enabled = canGoBack,
                modifier = Modifier.testTag("nav_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onForward,
                enabled = canGoForward,
                modifier = Modifier.testTag("nav_forward_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = stringResource(R.string.forward),
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onToggleDesktopMode,
                modifier = Modifier.testTag("desktop_mode_toggle")
            ) {
                Icon(
                    imageVector = if (isDesktopMode) {
                        Icons.Rounded.DesktopWindows
                    } else {
                        Icons.Rounded.Smartphone
                    },
                    contentDescription = stringResource(R.string.desktop_mode),
                    tint = if (isDesktopMode) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.size(21.dp)
                )
            }

            IconButton(
                onClick = onClearData,
                modifier = Modifier.testTag("clear_data_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.CleaningServices,
                    contentDescription = stringResource(R.string.clear_profile_data),
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(21.dp)
                )
            }

            IconButton(
                onClick = onBackToProfiles,
                modifier = Modifier.testTag("bottom_profiles_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Group,
                    contentDescription = stringResource(R.string.exit_profile),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onOpenMenu,
                modifier = Modifier.testTag("browser_menu_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.menu),
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun IsolatedWebViewHost(
    tab: BrowserTabUi,
    profile: BrowserProfile,
    configSignature: String,
    isolationManager: WebViewIsolationManager,
    getOrCreateSlot: (String) -> TabWebViewSlot,
    onStateUpdate: (
        url: String?,
        title: String?,
        progress: Int?,
        isLoading: Boolean?,
        canGoBack: Boolean?,
        canGoForward: Boolean?,
        errorMessage: String?,
        clearError: Boolean
    ) -> Unit,
    onDownloadRequest: (url: String, contentDisposition: String?, mimeType: String?) -> Unit,
    onLongPressTarget: (WebContextMenuTarget) -> Unit,
    onShowFileChooser: (
        ValueCallback<Array<Uri>>,
        WebChromeClient.FileChooserParams?
    ) -> Boolean
) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = {
            val slot = getOrCreateSlot(tab.id)
            val webView = slot.webView
            (webView.parent as? ViewGroup)?.removeView(webView)

            webView.setDownloadListener { url, _, contentDisposition, mimetype, _ ->
                if (!url.isNullOrBlank()) {
                    onDownloadRequest(url, contentDisposition, mimetype)
                }
            }

            var lastTouchX = 0f
            var lastTouchY = 0f
            @SuppressLint("ClickableViewAccessibility")
            webView.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    lastTouchX = event.x
                    lastTouchY = event.y
                }
                false
            }

            webView.setOnLongClickListener { view ->
                val wv = view as? WebView ?: return@setOnLongClickListener false
                val hit = wv.hitTestResult
                when (hit.type) {
                    WebView.HitTestResult.IMAGE_TYPE -> {
                        val imgUrl = hit.extra
                        if (!imgUrl.isNullOrBlank()) {
                            onLongPressTarget(WebContextMenuTarget(imageUrl = imgUrl))
                            true
                        } else {
                            false
                        }
                    }

                    WebView.HitTestResult.SRC_ANCHOR_TYPE,
                    WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                        val handler = Handler(Looper.getMainLooper()) { msg ->
                            val data = msg.data
                            val linkUrl = data.getString("url")?.takeIf { it.isNotBlank() }
                                ?: if (hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE) hit.extra else null
                            val imgUrl = data.getString("src")?.takeIf { it.isNotBlank() }
                                ?: if (hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) hit.extra else null
                            val linkText = data.getString("title")?.trim()?.takeIf { it.isNotBlank() }

                            if (!linkUrl.isNullOrBlank() || !imgUrl.isNullOrBlank()) {
                                onLongPressTarget(
                                    WebContextMenuTarget(
                                        linkUrl = linkUrl,
                                        linkText = linkText,
                                        imageUrl = imgUrl
                                    )
                                )
                            }
                            true
                        }
                        val message = Message.obtain(handler)
                        wv.requestFocusNodeHref(message)
                        true
                    }

                    else -> {
                        if (profile.javaScriptEnabled) {
                            val density = wv.resources.displayMetrics.density.coerceAtLeast(1f)
                            val cssX = lastTouchX / density
                            val cssY = lastTouchY / density
                            wv.evaluateJavascript(
                                BrowserVideoCapture.probeVideoAtPointScript(cssX, cssY)
                            ) { rawResult ->
                                val videoInfo = parseVideoHitInfo(rawResult)
                                if (videoInfo != null) {
                                    onLongPressTarget(WebContextMenuTarget(videoInfo = videoInfo))
                                }
                            }
                        }
                        false
                    }
                }
            }

            webView.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest
                ): Boolean {
                    val scheme = request.url.scheme?.lowercase()
                    // Permitir HTTP y HTTPS dentro del WebView aislado; bloquear esquemas externos inseguros
                    return scheme != "http" && scheme != "https"
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (profile.javaScriptEnabled) {
                        view.evaluateJavascript(
                            FingerprintScriptBuilder.buildInjectionScript(profile),
                            null
                        )
                    }
                    onStateUpdate(
                        url,
                        null,
                        10,
                        true,
                        view.canGoBack(),
                        view.canGoForward(),
                        null,
                        true
                    )
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    super.onPageFinished(view, url)
                    val title = view.title.orEmpty()
                    onStateUpdate(
                        url,
                        title,
                        100,
                        false,
                        view.canGoBack(),
                        view.canGoForward(),
                        null,
                        false
                    )
                }

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError
                ) {
                    super.onReceivedError(view, request, error)
                    if (request.isForMainFrame) {
                        onStateUpdate(
                            request.url.toString(),
                            null,
                            100,
                            false,
                            view.canGoBack(),
                            view.canGoForward(),
                            error.description?.toString()?.ifBlank { "Error de red" },
                            false
                        )
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView,
                    detail: RenderProcessGoneDetail
                ): Boolean {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        (view.parent as? ViewGroup)?.removeView(view)
                        view.destroy()
                        onStateUpdate(
                            null,
                            null,
                            100,
                            false,
                            false,
                            false,
                            "El proceso del navegador se reinició.",
                            false
                        )
                        return true
                    }
                    return super.onRenderProcessGone(view, detail)
                }
            }

            webView.webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    onStateUpdate(
                        null,
                        null,
                        newProgress,
                        newProgress < 100,
                        view?.canGoBack(),
                        view?.canGoForward(),
                        null,
                        false
                    )
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    onStateUpdate(
                        null,
                        title,
                        null,
                        null,
                        view?.canGoBack(),
                        view?.canGoForward(),
                        null,
                        false
                    )
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    if (filePathCallback == null) return false
                    return onShowFileChooser(filePathCallback, fileChooserParams)
                }
            }

            if (slot.configSignature != configSignature) {
                slot.scriptHandler = isolationManager.configureWebViewForProfile(
                    webView = webView,
                    profile = profile,
                    existingScriptHandler = slot.scriptHandler
                )
                slot.configSignature = configSignature
            }

            if (!slot.hasLoadedInitialUrl) {
                slot.hasLoadedInitialUrl = true
                val headers = mapOf("Accept-Language" to profile.languagesCsv)
                webView.loadUrl(tab.url, headers)
            }

            webView
        }
    )
}

@Composable
private fun WebErrorOverlay(
    message: String,
    onRetry: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.WifiOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(44.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.error_loading_page),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = message,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onRetry,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("retry_load_button")
            ) {
                Text(stringResource(R.string.retry))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabsModalSheet(
    tabs: List<BrowserTabUi>,
    activeTabId: String,
    onDismiss: () -> Unit,
    onSelectTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onCloseTab: (String) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${stringResource(R.string.tabs)} (${tabs.size})",
                    style = MaterialTheme.typography.titleLarge
                )
                Button(
                    onClick = onNewTab,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("new_tab_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.new_tab))
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(tabs, key = { it.id }) { tab ->
                    val isActive = tab.id == activeTabId
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectTab(tab.id) },
                        color = if (isActive) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tab.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = tab.url,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            IconButton(onClick = { onCloseTab(tab.id) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.close_tab),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VpnTrafficBlockedOverlay(
    errorMessage: String,
    onReconnect: () -> Unit,
    onOpenVpn: () -> Unit,
    onAllowDirectTraffic: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("vpn_blocked_overlay"),
        color = MaterialTheme.colorScheme.background.copy(alpha = 0.96f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.VpnLock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = stringResource(R.string.vpn_blocked_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "$errorMessage\nEl bloqueo local impide nuevas cargas desde la app hasta restablecer el túnel o permitir tráfico directo.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(22.dp))

            Button(
                onClick = onReconnect,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vpn_blocked_reconnect_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.vpn_blocked_reconnect))
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedButton(
                onClick = onOpenVpn,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vpn_blocked_open_button")
            ) {
                Text(stringResource(R.string.vpn_blocked_open_settings))
            }

            Spacer(modifier = Modifier.height(6.dp))

            TextButton(
                onClick = onAllowDirectTraffic,
                modifier = Modifier.testTag("vpn_blocked_allow_direct_button")
            ) {
                Text(stringResource(R.string.vpn_blocked_allow_direct))
            }
        }
    }
}

