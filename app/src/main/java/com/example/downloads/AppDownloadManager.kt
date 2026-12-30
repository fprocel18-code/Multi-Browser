package com.example.downloads

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import com.example.browser.WebViewIsolationManager
import com.example.data.local.DownloadDao
import com.example.data.model.BrowserProfile
import com.example.data.model.DownloadRecord
import com.example.data.model.DownloadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Gestor de descargas global para toda la aplicación.
 * Administra descargas iniciadas desde cualquier perfil utilizando las cookies y User-Agent
 * propios de ese perfil, sin requerir permisos de almacenamiento amplios.
 */
class AppDownloadManager(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val isolationManager: WebViewIsolationManager
) {
    private val systemDownloadManager: DownloadManager =
        context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null

    val allDownloads: Flow<List<DownloadRecord>> = downloadDao.observeAllDownloads()

    fun enqueueDownload(
        profile: BrowserProfile,
        url: String,
        contentDisposition: String?,
        mimeType: String?
    ): String {
        val safeMimeType = mimeType?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
        val fileName = sanitizeFileName(URLUtil.guessFileName(url, contentDisposition, safeMimeType))

        if (url.startsWith("data:", ignoreCase = true)) {
            scope.launch {
                saveDataUriDownload(profile, url, fileName, safeMimeType)
            }
            return fileName
        }

        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) {
            return fileName
        }

        val request = DownloadManager.Request(Uri.parse(url)).apply {
            setTitle(fileName)
            setDescription("Perfil: ${profile.name}")
            setMimeType(safeMimeType)
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setAllowedOverMetered(true)
            setAllowedOverRoaming(true)

            isolationManager.getCookiesForUrl(profile, url)?.takeIf { it.isNotBlank() }?.let { cookies ->
                addRequestHeader("Cookie", cookies)
            }
            addRequestHeader("User-Agent", profile.customUserAgent)
            addRequestHeader("Accept-Language", profile.languagesCsv)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            } else {
                setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName)
            }
        }

        val systemId = runCatching { systemDownloadManager.enqueue(request) }.getOrDefault(-1L)
        val record = DownloadRecord(
            id = UUID.randomUUID().toString(),
            systemDownloadId = systemId,
            fileName = fileName,
            url = url,
            mimeType = safeMimeType,
            profileId = profile.id,
            profileName = profile.name,
            status = if (systemId > 0) DownloadStatus.EN_PROGRESO else DownloadStatus.FALLIDA,
            errorMessage = if (systemId <= 0) "No se pudo iniciar la descarga" else null
        )

        scope.launch {
            downloadDao.insertOrReplace(record)
            if (systemId > 0) {
                ensurePollingActive()
            }
        }
        return fileName
    }

    fun startSyncPollingIfNeeded() {
        scope.launch {
            if (downloadDao.getActiveDownloads().isNotEmpty()) {
                ensurePollingActive()
            }
        }
    }

    private fun ensurePollingActive() {
        if (pollingJob?.isActive == true) return
        pollingJob = scope.launch {
            while (isActive) {
                val active = downloadDao.getActiveDownloads()
                if (active.isEmpty()) break

                active.forEach { record ->
                    if (record.systemDownloadId > 0) {
                        queryAndUpdateRecord(record)
                    }
                }
                delay(700L)
            }
        }
    }

    private suspend fun queryAndUpdateRecord(record: DownloadRecord) {
        val query = DownloadManager.Query().setFilterById(record.systemDownloadId)
        var cursor: Cursor? = null
        try {
            cursor = systemDownloadManager.query(query)
            if (cursor != null && cursor.moveToFirst()) {
                val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                val bytesIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val uriIdx = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                val reasonIdx = cursor.getColumnIndex(DownloadManager.COLUMN_REASON)

                val sysStatus = if (statusIdx >= 0) cursor.getInt(statusIdx) else DownloadManager.STATUS_FAILED
                val downloaded = if (bytesIdx >= 0) cursor.getLong(bytesIdx) else 0L
                val total = if (totalIdx >= 0) cursor.getLong(totalIdx) else -1L
                val localUri = if (uriIdx >= 0) cursor.getString(uriIdx) else null
                val reason = if (reasonIdx >= 0) cursor.getInt(reasonIdx) else 0

                val mappedStatus = when (sysStatus) {
                    DownloadManager.STATUS_SUCCESSFUL -> DownloadStatus.COMPLETADA
                    DownloadManager.STATUS_PAUSED -> DownloadStatus.PAUSADA
                    DownloadManager.STATUS_FAILED -> DownloadStatus.FALLIDA
                    else -> DownloadStatus.EN_PROGRESO
                }

                val errorMsg = if (mappedStatus == DownloadStatus.FALLIDA) {
                    "Error de descarga (código $reason)"
                } else {
                    null
                }

                downloadDao.updateProgress(
                    id = record.id,
                    status = mappedStatus,
                    downloadedBytes = downloaded,
                    totalBytes = total,
                    localUri = localUri,
                    errorMessage = errorMsg
                )
            } else {
                downloadDao.updateProgress(
                    id = record.id,
                    status = DownloadStatus.FALLIDA,
                    downloadedBytes = record.downloadedBytes,
                    totalBytes = record.totalBytes,
                    localUri = record.localUri,
                    errorMessage = "Descarga cancelada o eliminada"
                )
            }
        } finally {
            cursor?.close()
        }
    }

    private suspend fun saveDataUriDownload(
        profile: BrowserProfile,
        dataUrl: String,
        fileName: String,
        mimeType: String
    ) = withContext(Dispatchers.IO) {
        val recordId = UUID.randomUUID().toString()
        runCatching {
            val commaIndex = dataUrl.indexOf(',')
            require(commaIndex > 0) { "URI data inválida" }
            val meta = dataUrl.substring(5, commaIndex)
            val payload = dataUrl.substring(commaIndex + 1)
            val bytes = if (meta.contains(";base64", ignoreCase = true)) {
                Base64.decode(payload, Base64.DEFAULT)
            } else {
                Uri.decode(payload).toByteArray(Charsets.UTF_8)
            }

            val savedUri: String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("No se pudo crear archivo en Descargas")
                resolver.openOutputStream(itemUri)?.use { it.write(bytes) }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
                itemUri.toString()
            } else {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: context.filesDir
                dir.mkdirs()
                val target = File(dir, fileName)
                target.writeBytes(bytes)
                Uri.fromFile(target).toString()
            }

            downloadDao.insertOrReplace(
                DownloadRecord(
                    id = recordId,
                    systemDownloadId = -1L,
                    fileName = fileName,
                    url = "data:...",
                    mimeType = mimeType,
                    profileId = profile.id,
                    profileName = profile.name,
                    status = DownloadStatus.COMPLETADA,
                    downloadedBytes = bytes.size.toLong(),
                    totalBytes = bytes.size.toLong(),
                    localUri = savedUri
                )
            )
        }.onFailure { err ->
            downloadDao.insertOrReplace(
                DownloadRecord(
                    id = recordId,
                    systemDownloadId = -1L,
                    fileName = fileName,
                    url = "data:...",
                    mimeType = mimeType,
                    profileId = profile.id,
                    profileName = profile.name,
                    status = DownloadStatus.FALLIDA,
                    errorMessage = err.message ?: "Error al guardar archivo"
                )
            )
        }
    }

    fun openDownload(record: DownloadRecord): Boolean {
        val uri: Uri? = if (record.systemDownloadId > 0) {
            runCatching {
                systemDownloadManager.getUriForDownloadedFile(record.systemDownloadId)
            }.getOrNull() ?: record.localUri?.let { Uri.parse(it) }
        } else {
            record.localUri?.let { Uri.parse(it) }
        }

        if (uri == null) return false

        val resolvedMime = record.mimeType.takeIf { it.isNotBlank() && it != "*/*" }
            ?: MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(record.fileName.substringAfterLast('.', ""))
            ?: "*/*"

        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, resolvedMime)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    suspend fun removeDownload(record: DownloadRecord) {
        if (record.systemDownloadId > 0) {
            runCatching { systemDownloadManager.remove(record.systemDownloadId) }
        }
        downloadDao.deleteById(record.id)
    }

    suspend fun clearAllDownloads(currentRecords: List<DownloadRecord>) {
        currentRecords.forEach { record ->
            if (record.systemDownloadId > 0) {
                runCatching { systemDownloadManager.remove(record.systemDownloadId) }
            }
        }
        downloadDao.deleteAll()
    }

    private fun sanitizeFileName(raw: String): String {
        val clean = raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        return clean.ifBlank { "archivo_${System.currentTimeMillis()}" }
    }
}
