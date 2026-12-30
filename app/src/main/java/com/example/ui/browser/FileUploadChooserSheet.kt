package com.example.ui.browser

import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R

data class PendingFileUpload(
    val callback: ValueCallback<Array<Uri>>,
    val acceptTypes: List<String>,
    val allowMultiple: Boolean
) {
    val acceptsImages: Boolean
        get() = acceptTypes.isEmpty() || acceptTypes.any {
            it == "*/*" || it.startsWith("image/") || it.equals(".jpg", true) ||
                it.equals(".jpeg", true) || it.equals(".png", true) || it.equals(".webp", true)
        }

    val acceptsVideos: Boolean
        get() = acceptTypes.isEmpty() || acceptTypes.any {
            it == "*/*" || it.startsWith("video/") || it.equals(".mp4", true) ||
                it.equals(".mov", true) || it.equals(".webm", true)
        }

    companion object {
        fun fromParams(
            callback: ValueCallback<Array<Uri>>,
            params: WebChromeClient.FileChooserParams?
        ): PendingFileUpload {
            val cleanedTypes = params?.acceptTypes
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            val multiple = params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
            return PendingFileUpload(
                callback = callback,
                acceptTypes = cleanedTypes,
                allowMultiple = multiple
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileUploadChooserSheet(
    upload: PendingFileUpload,
    onTakePhoto: () -> Unit,
    onRecordVideo: () -> Unit,
    onPickPhotosOrVideos: () -> Unit,
    onPickAnyFile: () -> Unit,
    onDismissCancel: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismissCancel,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Text(
                text = stringResource(R.string.upload_chooser_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("upload_chooser_title")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                if (upload.acceptsImages) {
                    UploadActionTile(
                        icon = Icons.Rounded.PhotoCamera,
                        label = stringResource(R.string.upload_camera_photo),
                        accent = Color(0xFFF43F5E),
                        testTag = "upload_camera_photo_button",
                        onClick = onTakePhoto
                    )
                }

                if (upload.acceptsVideos) {
                    UploadActionTile(
                        icon = Icons.Rounded.Videocam,
                        label = stringResource(R.string.upload_camera_video),
                        accent = Color(0xFFFB7185),
                        testTag = "upload_camera_video_button",
                        onClick = onRecordVideo
                    )
                }

                if (upload.acceptsImages || upload.acceptsVideos) {
                    UploadActionTile(
                        icon = Icons.Rounded.PermMedia,
                        label = stringResource(R.string.upload_photos_videos),
                        accent = MaterialTheme.colorScheme.primary,
                        testTag = "upload_media_picker_button",
                        onClick = onPickPhotosOrVideos
                    )
                }

                UploadActionTile(
                    icon = Icons.Rounded.FolderOpen,
                    label = stringResource(R.string.upload_files),
                    accent = MaterialTheme.colorScheme.secondary,
                    testTag = "upload_files_picker_button",
                    onClick = onPickAnyFile
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun UploadActionTile(
    icon: ImageVector,
    label: String,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
