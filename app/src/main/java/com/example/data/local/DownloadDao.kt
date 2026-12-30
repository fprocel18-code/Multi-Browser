package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.model.DownloadRecord
import com.example.data.model.DownloadStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM download_records ORDER BY createdAt DESC")
    fun observeAllDownloads(): Flow<List<DownloadRecord>>

    @Query("SELECT * FROM download_records WHERE status IN ('EN_PROGRESO', 'PAUSADA')")
    suspend fun getActiveDownloads(): List<DownloadRecord>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrReplace(record: DownloadRecord)

    @Query(
        "UPDATE download_records SET status = :status, downloadedBytes = :downloadedBytes, " +
            "totalBytes = :totalBytes, localUri = :localUri, errorMessage = :errorMessage " +
            "WHERE id = :id"
    )
    suspend fun updateProgress(
        id: String,
        status: DownloadStatus,
        downloadedBytes: Long,
        totalBytes: Long,
        localUri: String?,
        errorMessage: String?
    )

    @Query("DELETE FROM download_records WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM download_records")
    suspend fun deleteAll()
}
