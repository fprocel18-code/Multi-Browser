package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.BrowserProfile
import com.example.data.model.DownloadRecord

@Database(
    entities = [BrowserProfile::class, DownloadRecord::class],
    version = 4,
    exportSchema = false
)
abstract class PerfilDatabase : RoomDatabase() {

    abstract fun profileDao(): ProfileDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        @Volatile
        private var INSTANCE: PerfilDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Eliminar por completo cualquier historial previo
                db.execSQL("DROP TABLE IF EXISTS profile_history")

                // Recrear browser_profiles sin lastUrl
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS browser_profiles_new (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        storageKey TEXT NOT NULL,
                        accentColorIndex INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        lastOpenedAt INTEGER NOT NULL,
                        desktopMode INTEGER NOT NULL,
                        customUserAgent TEXT NOT NULL,
                        javaScriptEnabled INTEGER NOT NULL,
                        imagesEnabled INTEGER NOT NULL,
                        cookiesEnabled INTEGER NOT NULL,
                        fingerprintSeed INTEGER NOT NULL,
                        fingerprintHash TEXT NOT NULL,
                        platform TEXT NOT NULL,
                        screenWidth INTEGER NOT NULL,
                        screenHeight INTEGER NOT NULL,
                        devicePixelRatio REAL NOT NULL,
                        colorDepth INTEGER NOT NULL,
                        locale TEXT NOT NULL,
                        languagesCsv TEXT NOT NULL,
                        timezoneId TEXT NOT NULL,
                        timezoneOffsetMinutes INTEGER NOT NULL,
                        hardwareConcurrency INTEGER NOT NULL,
                        deviceMemoryGb INTEGER NOT NULL,
                        maxTouchPoints INTEGER NOT NULL,
                        webglVendor TEXT NOT NULL,
                        webglRenderer TEXT NOT NULL,
                        canvasNoiseSeed INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO browser_profiles_new (
                        id, name, storageKey, accentColorIndex, createdAt, lastOpenedAt,
                        desktopMode, customUserAgent, javaScriptEnabled, imagesEnabled, cookiesEnabled,
                        fingerprintSeed, fingerprintHash, platform, screenWidth, screenHeight,
                        devicePixelRatio, colorDepth, locale, languagesCsv, timezoneId,
                        timezoneOffsetMinutes, hardwareConcurrency, deviceMemoryGb, maxTouchPoints,
                        webglVendor, webglRenderer, canvasNoiseSeed
                    )
                    SELECT
                        id, name, storageKey, accentColorIndex, createdAt, lastOpenedAt,
                        desktopMode, customUserAgent, javaScriptEnabled, imagesEnabled, cookiesEnabled,
                        fingerprintSeed, fingerprintHash, platform, screenWidth, screenHeight,
                        devicePixelRatio, colorDepth, locale, languagesCsv, timezoneId,
                        timezoneOffsetMinutes, hardwareConcurrency, deviceMemoryGb, maxTouchPoints,
                        webglVendor, webglRenderer, canvasNoiseSeed
                    FROM browser_profiles
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE browser_profiles")
                db.execSQL("ALTER TABLE browser_profiles_new RENAME TO browser_profiles")

                // Crear tabla global de descargas
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS download_records (
                        id TEXT NOT NULL PRIMARY KEY,
                        systemDownloadId INTEGER NOT NULL,
                        fileName TEXT NOT NULL,
                        url TEXT NOT NULL,
                        mimeType TEXT NOT NULL,
                        profileId TEXT NOT NULL,
                        profileName TEXT NOT NULL,
                        status TEXT NOT NULL,
                        downloadedBytes INTEGER NOT NULL,
                        totalBytes INTEGER NOT NULL,
                        localUri TEXT,
                        errorMessage TEXT,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE browser_profiles ADD COLUMN proxyEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE browser_profiles ADD COLUMN proxyAddress TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE browser_profiles ADD COLUMN proxyCountry TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE browser_profiles ADD COLUMN proxyProtocol TEXT NOT NULL DEFAULT 'http'")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS browser_profiles_v4 (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        storageKey TEXT NOT NULL,
                        accentColorIndex INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        lastOpenedAt INTEGER NOT NULL,
                        desktopMode INTEGER NOT NULL,
                        customUserAgent TEXT NOT NULL,
                        javaScriptEnabled INTEGER NOT NULL,
                        imagesEnabled INTEGER NOT NULL,
                        cookiesEnabled INTEGER NOT NULL,
                        fingerprintSeed INTEGER NOT NULL,
                        fingerprintHash TEXT NOT NULL,
                        platform TEXT NOT NULL,
                        screenWidth INTEGER NOT NULL,
                        screenHeight INTEGER NOT NULL,
                        devicePixelRatio REAL NOT NULL,
                        colorDepth INTEGER NOT NULL,
                        locale TEXT NOT NULL,
                        languagesCsv TEXT NOT NULL,
                        timezoneId TEXT NOT NULL,
                        timezoneOffsetMinutes INTEGER NOT NULL,
                        hardwareConcurrency INTEGER NOT NULL,
                        deviceMemoryGb INTEGER NOT NULL,
                        maxTouchPoints INTEGER NOT NULL,
                        webglVendor TEXT NOT NULL,
                        webglRenderer TEXT NOT NULL,
                        canvasNoiseSeed INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO browser_profiles_v4 (
                        id, name, storageKey, accentColorIndex, createdAt, lastOpenedAt,
                        desktopMode, customUserAgent, javaScriptEnabled, imagesEnabled, cookiesEnabled,
                        fingerprintSeed, fingerprintHash, platform, screenWidth, screenHeight,
                        devicePixelRatio, colorDepth, locale, languagesCsv, timezoneId,
                        timezoneOffsetMinutes, hardwareConcurrency, deviceMemoryGb, maxTouchPoints,
                        webglVendor, webglRenderer, canvasNoiseSeed
                    )
                    SELECT
                        id, name, storageKey, accentColorIndex, createdAt, lastOpenedAt,
                        desktopMode, customUserAgent, javaScriptEnabled, imagesEnabled, cookiesEnabled,
                        fingerprintSeed, fingerprintHash, platform, screenWidth, screenHeight,
                        devicePixelRatio, colorDepth, locale, languagesCsv, timezoneId,
                        timezoneOffsetMinutes, hardwareConcurrency, deviceMemoryGb, maxTouchPoints,
                        webglVendor, webglRenderer, canvasNoiseSeed
                    FROM browser_profiles
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE browser_profiles")
                db.execSQL("ALTER TABLE browser_profiles_v4 RENAME TO browser_profiles")
            }
        }

        fun getInstance(context: Context): PerfilDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PerfilDatabase::class.java,
                    "perfil_browser.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
