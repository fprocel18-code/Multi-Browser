package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class DownloadStatus {
    EN_PROGRESO,
    PAUSADA,
    COMPLETADA,
    FALLIDA
}

/**
 * Registro del gestor de descargas global de la aplicación.
 * Administra descargas iniciadas desde cualquier perfil indicando el perfil de origen.
 */
@Entity(tableName = "download_records")
data class DownloadRecord(
    @PrimaryKey
    val id: String,
    val systemDownloadId: Long,
    val fileName: String,
    val url: String,
    val mimeType: String,
    val profileId: String,
    val profileName: String,
    val status: DownloadStatus,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val localUri: String? = null,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)
