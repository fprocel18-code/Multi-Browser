package com.example.ui.browser

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.browser.VideoHitInfo
import com.example.browser.WebViewIsolationManager
import com.example.data.model.BrowserProfile
import com.example.ui.theme.JetBrainsMonoFontFamily

data class WebContextMenuTarget(
    val linkUrl: String? = null,
    val linkText: String? = null,
    val imageUrl: String? = null,
    val videoInfo: VideoHitInfo? = null
) {
    val hasLink: Boolean get() = !linkUrl.isNullOrBlank()
    val hasImage: Boolean get() = !imageUrl.isNullOrBlank()
    val hasVideo: Boolean get() = videoInfo != null
    val displayUrl: String
        get() = when {
            hasVideo && !videoInfo?.src.isNullOrBlank() -> videoInfo!!.src!!
            hasLink -> linkUrl.orEmpty()
            else -> imageUrl.orEmpty()
        }
    val displayTitle: String
        get() = when {
            hasVideo -> "Video (${videoInfo!!.formattedCurrentTime}" +
                if (videoInfo.hasValidDuration) " / ${videoInfo.formattedDuration})" else ")"
            !linkText.isNullOrBlank() -> linkText.trim()
            hasImage && !hasLink -> "Imagen"
            else -> displayUrl.removePrefix("https://").removePrefix("http://").substringBefore("/")
        }
    val initialChar: String
        get() {
            val host = displayUrl.removePrefix("https://").removePrefix("http://")
            return host.firstOrNull()?.uppercaseChar()?.toString() ?: "W"
        }
}

@Composable
fun BrowserContextMenuDialog(
    target: WebContextMenuTarget,
    onDismiss: () -> Unit,
    onOpenInNewTab: (String) -> Unit,
    onPreviewPage: (String) -> Unit,
    onCopyLinkUrl: (String) -> Unit,
    onCopyLinkText: (String) -> Unit,
    onDownloadUrl: (String, String?) -> Unit,
    onShareLink: (String, String?) -> Unit,
    onCopyImage: (String) -> Unit,
    onCopyImageUrl: (String) -> Unit,
    onShareImage: (String) -> Unit,
    onCopyVideoFrame: (captureLastFrame: Boolean) -> Unit,
    onDownloadVideoFrame: (captureLastFrame: Boolean) -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .padding(vertical = 24.dp)
                .testTag("web_context_menu_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 8.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                // Header estilo Chrome: avatar/icono + título + URL truncada
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        if (target.hasVideo) {
                            Icon(
                                imageVector = Icons.Rounded.Videocam,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        } else if (target.hasImage && !target.hasLink) {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            Text(
                                text = target.initialChar,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = target.displayTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = target.displayUrl,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

                // Acciones de enlace (cuando el toque largo incluye un <a href="...">)
                target.linkUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    ContextMenuItem(
                        icon = Icons.Rounded.OpenInNew,
                        label = stringResource(R.string.ctx_open_new_tab),
                        testTag = "ctx_open_link_new_tab",
                        onClick = {
                            onDismiss()
                            onOpenInNewTab(url)
                        }
                    )
                    ContextMenuItem(
                        icon = Icons.Rounded.Visibility,
                        label = stringResource(R.string.ctx_preview_page),
                        testTag = "ctx_preview_page",
                        onClick = {
                            onDismiss()
                            onPreviewPage(url)
                        }
                    )
                    ContextMenuItem(
                        icon = Icons.Rounded.Link,
                        label = stringResource(R.string.ctx_copy_link_url),
                        testTag = "ctx_copy_link_url",
                        onClick = {
                            onDismiss()
                            onCopyLinkUrl(url)
                        }
                    )
                    target.linkText?.takeIf { it.isNotBlank() }?.let { text ->
                        ContextMenuItem(
                            icon = Icons.Rounded.TextFields,
                            label = stringResource(R.string.ctx_copy_link_text),
                            testTag = "ctx_copy_link_text",
                            onClick = {
                                onDismiss()
                                onCopyLinkText(text)
                            }
                        )
                    }
                    ContextMenuItem(
                        icon = Icons.Rounded.Download,
                        label = stringResource(R.string.ctx_download_link),
                        testTag = "ctx_download_link",
                        onClick = {
                            onDismiss()
                            onDownloadUrl(url, null)
                        }
                    )
                    ContextMenuItem(
                        icon = Icons.Rounded.Share,
                        label = stringResource(R.string.ctx_share_link),
                        testTag = "ctx_share_link",
                        onClick = {
                            onDismiss()
                            onShareLink(url, target.linkText)
                        }
                    )
                }

                // Separador si es una imagen dentro de un enlace (SRC_IMAGE_ANCHOR_TYPE)
                if (target.hasLink && target.hasImage) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                    )
                }

                // Acciones de imagen (IMAGE_TYPE o SRC_IMAGE_ANCHOR_TYPE)
                target.imageUrl?.takeIf { it.isNotBlank() }?.let { imgUrl ->
                    ContextMenuItem(
                        icon = Icons.Rounded.Image,
                        label = stringResource(R.string.ctx_open_image_new_tab),
                        testTag = "ctx_open_image_new_tab",
                        onClick = {
                            onDismiss()
                            onOpenInNewTab(imgUrl)
                        }
                    )
                    ContextMenuItem(
                        icon = Icons.Rounded.ContentCopy,
                        label = stringResource(R.string.ctx_copy_image),
                        testTag = "ctx_copy_image",
                        onClick = {
                            onDismiss()
                            onCopyImage(imgUrl)
                        }
                    )
                    ContextMenuItem(
                        icon = Icons.Rounded.Link,
                        label = stringResource(R.string.ctx_copy_image_url),
                        testTag = "ctx_copy_image_url",
                        onClick = {
                            onDismiss()
                            onCopyImageUrl(imgUrl)
                        }
                    )
                    ContextMenuItem(
                        icon = Icons.Rounded.Download,
                        label = stringResource(R.string.ctx_download_image),
                        testTag = "ctx_download_image",
                        onClick = {
                            onDismiss()
                            onDownloadUrl(imgUrl, "image/*")
                        }
                    )
                    ContextMenuItem(
                        icon = Icons.Rounded.Share,
                        label = stringResource(R.string.ctx_share_image),
                        testTag = "ctx_share_image",
                        onClick = {
                            onDismiss()
                            onShareImage(imgUrl)
                        }
                    )
                }

                // Acciones de video (copiar fotograma actual, último fotograma y descarga)
                target.videoInfo?.let { video ->
                    if (target.hasLink || target.hasImage) {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 4.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                        )
                    }
                    ContextMenuItem(
                        icon = Icons.Rounded.PhotoCamera,
                        label = "${stringResource(R.string.ctx_copy_current_frame)} (${video.formattedCurrentTime})",
                        testTag = "ctx_copy_current_frame",
                        onClick = {
                            onDismiss()
                            onCopyVideoFrame(false)
                        }
                    )
                    if (video.hasValidDuration) {
                        ContextMenuItem(
                            icon = Icons.Rounded.SkipNext,
                            label = "${stringResource(R.string.ctx_copy_last_frame)} (${video.formattedDuration})",
                            testTag = "ctx_copy_last_frame",
                            onClick = {
                                onDismiss()
                                onCopyVideoFrame(true)
                            }
                        )
                    }
                    ContextMenuItem(
                        icon = Icons.Rounded.Download,
                        label = "${stringResource(R.string.ctx_download_current_frame)} (${video.formattedCurrentTime})",
                        testTag = "ctx_download_current_frame",
                        onClick = {
                            onDismiss()
                            onDownloadVideoFrame(false)
                        }
                    )
                    if (video.hasValidDuration) {
                        ContextMenuItem(
                            icon = Icons.Rounded.Download,
                            label = "${stringResource(R.string.ctx_download_last_frame)} (${video.formattedDuration})",
                            testTag = "ctx_download_last_frame",
                            onClick = {
                                onDismiss()
                                onDownloadVideoFrame(true)
                            }
                        )
                    }
                    if (video.hasDirectUrl && !video.src.isNullOrBlank()) {
                        ContextMenuItem(
                            icon = Icons.Rounded.Link,
                            label = stringResource(R.string.ctx_copy_video_url),
                            testTag = "ctx_copy_video_url",
                            onClick = {
                                onDismiss()
                                onCopyLinkUrl(video.src)
                            }
                        )
                        ContextMenuItem(
                            icon = Icons.Rounded.Download,
                            label = stringResource(R.string.ctx_download_video),
                            testTag = "ctx_download_video",
                            onClick = {
                                onDismiss()
                                onDownloadUrl(video.src, "video/*")
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun ContextMenuItem(
    icon: ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagePreviewSheet(
    url: String,
    profile: BrowserProfile,
    isolationManager: WebViewIsolationManager,
    onOpenInNewTab: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val previewHolder = remember(url, profile.id) { arrayOfNulls<WebView>(1) }

    DisposableEffect(Unit) {
        onDispose {
            previewHolder[0]?.let { wv ->
                runCatching {
                    wv.stopLoading()
                    isolationManager.wipeTransientSessionTraces(context, wv)
                    (wv.parent as? ViewGroup)?.removeView(wv)
                    wv.destroy()
                }
            }
            previewHolder[0] = null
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
                .fillMaxHeight(0.76f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.ctx_preview_page),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = url,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = {
                        onDismiss()
                        onOpenInNewTab(url)
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
                        contentDescription = stringResource(R.string.ctx_open_new_tab),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cancel)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        isolationManager.configureWebViewForProfile(this, profile)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest
                            ): Boolean {
                                val scheme = request.url.scheme?.lowercase()
                                return scheme != "http" && scheme != "https"
                            }
                        }
                        loadUrl(url, mapOf("Accept-Language" to profile.languagesCsv))
                        previewHolder[0] = this
                    }
                }
            )
        }
    }
}
