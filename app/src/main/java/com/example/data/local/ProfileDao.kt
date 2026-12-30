package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.BrowserProfile
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {

    @Query("SELECT * FROM browser_profiles ORDER BY lastOpenedAt DESC, createdAt DESC")
    fun observeAllProfiles(): Flow<List<BrowserProfile>>

    @Query("SELECT * FROM browser_profiles ORDER BY lastOpenedAt DESC, createdAt DESC")
    suspend fun getAllProfiles(): List<BrowserProfile>

    @Query("SELECT * FROM browser_profiles WHERE id = :profileId LIMIT 1")
    fun observeProfileById(profileId: String): Flow<BrowserProfile?>

    @Query("SELECT * FROM browser_profiles WHERE id = :profileId LIMIT 1")
    suspend fun getProfileById(profileId: String): BrowserProfile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfile(profile: BrowserProfile)

    @Update
    suspend fun updateProfile(profile: BrowserProfile)

    @Query("DELETE FROM browser_profiles WHERE id = :profileId")
    suspend fun deleteProfileById(profileId: String)
}
