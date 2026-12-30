package com.example.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.data.model.BrowserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Utilidades para copiar/compartir enlaces e imágenes desde el menú contextual
 * y crear archivos temporales seguros (vía FileProvider) para subidas desde cámara.
 */
object WebMediaHelper {

    fun authority(context: Context): String = "${context.packageName}.fileprovider"

    fun copyTextToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun shareLink(context: Context, url: String, title: String? = null) {
        val shareText = if (!title.isNullOrBlank()) "$title\n$url" else url
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
            if (!title.isNullOrBlank()) {
                putExtra(Intent.EXTRA_SUBJECT, title)
            }
        }
        context.startActivity(Intent.createChooser(intent, "Compartir vínculo"))
    }

    fun createTempCaptureUri(context: Context, isVideo: Boolean): Pair<File, Uri> {
        val dir = File(context.cacheDir, "camera_uploads").apply { mkdirs() }
        val ext = if (isVideo) "mp4" else "jpg"
        val file = File(dir, "capture_${System.currentTimeMillis()}.$ext")
        val uri = FileProvider.getUriForFile(context, authority(context), file)
        return file to uri
    }

    suspend fun copyBitmapToClipboard(context: Context, bitmap: Bitmap): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = sharedImagesDir(context)
                val file = File(dir, "frame_${System.currentTimeMillis()}.png")
                file.outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                val uri = FileProvider.getUriForFile(context, authority(context), file)
                withContext(Dispatchers.Main) {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, "Fotograma", uri))
                }
                true
            }.getOrDefault(false)
        }

    suspend fun copyDataUrlImageToClipboard(context: Context, dataUrl: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val commaIdx = dataUrl.indexOf(',')
                if (commaIdx <= 0) return@withContext false
                val meta = dataUrl.substring(5, commaIdx)
                val mime = meta.substringBefore(';').ifBlank { "image/png" }
                val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "png"
                val payload = dataUrl.substring(commaIdx + 1)
                val bytes = if (meta.contains(";base64", ignoreCase = true)) {
                    Base64.decode(payload, Base64.DEFAULT)
                } else {
                    Uri.decode(payload).toByteArray(Charsets.UTF_8)
                }
                val file = File(sharedImagesDir(context), "frame_${System.currentTimeMillis()}.$ext")
                file.writeBytes(bytes)
                val uri = FileProvider.getUriForFile(context, authority(context), file)
                withContext(Dispatchers.Main) {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, "Fotograma", uri))
                }
                true
            }.getOrDefault(false)
        }

    private fun sharedImagesDir(context: Context): File =
        File(context.cacheDir, "shared_images").apply {
            mkdirs()
            listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 300_000L }
                ?.forEach { it.delete() }
        }

    suspend fun copyImageToClipboard(
        context: Context,
        profile: BrowserProfile,
        isolationManager: WebViewIsolationManager,
        imageUrl: String
    ): Boolean = withContext(Dispatchers.IO) {
        val saved = downloadImageToCache(context, profile, isolationManager, imageUrl)
            ?: return@withContext false
        val uri = FileProvider.getUriForFile(context, authority(context), saved.first)
        withContext(Dispatchers.Main) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newUri(context.contentResolver, "Imagen", uri)
            clipboard.setPrimaryClip(clip)
        }
        true
    }

    suspend fun shareImage(
        context: Context,
        profile: BrowserProfile,
        isolationManager: WebViewIsolationManager,
        imageUrl: String
    ) = withContext(Dispatchers.IO) {
        val saved = downloadImageToCache(context, profile, isolationManager, imageUrl)
        withContext(Dispatchers.Main) {
            if (saved != null) {
                val uri = FileProvider.getUriForFile(context, authority(context), saved.first)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = saved.second
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Compartir imagen"))
            } else {
                shareLink(context, imageUrl, "Imagen")
            }
        }
    }

    private fun downloadImageToCache(
        context: Context,
        profile: BrowserProfile,
        isolationManager: WebViewIsolationManager,
        imageUrl: String
    ): Pair<File, String>? {
        return runCatching {
            val dir = File(context.cacheDir, "shared_images").apply {
                mkdirs()
                // Limpiar archivos antiguos para no acumular caché
                listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 300_000L }
                    ?.forEach { it.delete() }
            }

            if (imageUrl.startsWith("data:", ignoreCase = true)) {
                val commaIdx = imageUrl.indexOf(',')
                if (commaIdx <= 0) return null
                val meta = imageUrl.substring(5, commaIdx)
                val mime = meta.substringBefore(';').ifBlank { "image/png" }
                val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "png"
                val payload = imageUrl.substring(commaIdx + 1)
                val bytes = if (meta.contains(";base64", ignoreCase = true)) {
                    Base64.decode(payload, Base64.DEFAULT)
                } else {
                    Uri.decode(payload).toByteArray(Charsets.UTF_8)
                }
                val file = File(dir, "img_${System.currentTimeMillis()}.$ext")
                file.writeBytes(bytes)
                return file to mime
            }

            if (!imageUrl.startsWith("http://", ignoreCase = true) &&
                !imageUrl.startsWith("https://", ignoreCase = true)
            ) {
                return null
            }

            val connection = (URL(imageUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", profile.customUserAgent)
                setRequestProperty("Accept-Language", profile.languagesCsv)
                isolationManager.getCookiesForUrl(profile, imageUrl)?.takeIf { it.isNotBlank() }?.let {
                    setRequestProperty("Cookie", it)
                }
            }

            try {
                if (connection.responseCode !in 200..299) return null
                val mime = connection.contentType
                    ?.substringBefore(';')
                    ?.trim()
                    ?.takeIf { it.startsWith("image/") }
                    ?: guessImageMime(imageUrl)
                val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "jpg"
                val file = File(dir, "img_${System.currentTimeMillis()}.$ext")
                connection.inputStream.use { input ->
                    file.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                file to mime
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    private fun guessImageMime(url: String): String {
        val clean = url.substringBefore('?').substringBefore('#')
        val ext = clean.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "svg" -> "image/svg+xml"
            else -> "image/jpeg"
        }
    }
}
