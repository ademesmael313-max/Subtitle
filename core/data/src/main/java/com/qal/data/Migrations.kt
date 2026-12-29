package com.qal.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Explicit migrations. Nothing in this app may destroy a creator's edits because a
 * schema changed, so every step is written by hand and tested against a v1 database.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `brand_presets` (
                `id` TEXT NOT NULL PRIMARY KEY,
                `name` TEXT NOT NULL,
                `style` TEXT NOT NULL,
                `updatedAtEpochMs` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        database.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `export_jobs` (
                `id` TEXT NOT NULL PRIMARY KEY,
                `projectId` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `progress` REAL NOT NULL,
                `outputPath` TEXT,
                `error` TEXT,
                `createdAtEpochMs` INTEGER NOT NULL,
                `updatedAtEpochMs` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        database.execSQL("CREATE INDEX IF NOT EXISTS `index_export_jobs_projectId` ON `export_jobs` (`projectId`)")
        database.execSQL("CREATE INDEX IF NOT EXISTS `index_export_jobs_status` ON `export_jobs` (`status`)")
    }
}

/** Phase 5: the app-side mirror of a backend transcription job. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS transcriptions (
                id TEXT NOT NULL PRIMARY KEY,
                projectId TEXT NOT NULL,
                backendJobId TEXT NOT NULL,
                sourceUri TEXT NOT NULL,
                language TEXT NOT NULL,
                targetLanguage TEXT,
                state TEXT NOT NULL,
                bytes INTEGER NOT NULL,
                percent INTEGER NOT NULL,
                errorCode TEXT,
                createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL
            )
            """
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_transcriptions_projectId ON transcriptions(projectId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_transcriptions_state ON transcriptions(state)")
    }
}
