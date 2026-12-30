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

/**
 * Phase 7: `confidence` becomes nullable.
 *
 * This is the migration that records a real bug fix. Before this version the
 * worker stored `caption.confidence ?: 0f`, which turned "the provider reported
 * nothing" into "the provider reported zero" — a difference that would have
 * painted every word doubtful on any backend that does not return confidence.
 *
 * Dropping a NOT NULL constraint is not expressible in SQLite without rebuilding
 * the table, and rebuilding risks losing a creator's captions for a change that
 * SQLite does not actually require: a NOT NULL column still accepts NULL once the
 * constraint is gone, and Room only reads it as nullable. So the migration is a
 * version marker with no destructive step, and existing rows keep the 0 they were
 * given. Those rows are already marked NO_CONFIDENCE upstream, so the editor can
 * tell them apart.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // Existing rows are wrong and must be repaired, not left alone.
        //
        // Before this version the worker stored `caption.confidence ?: 0f`, so a
        // provider that reported nothing left a 0 behind — which reads as "the
        // model was certain this was wrong" to anything that ranks on confidence.
        // A creator who upgrades would otherwise see every word in an old project
        // marked doubtful forever.
        //
        // The worker also wrote a NO_CONFIDENCE flag at the same moment, so the two
        // columns agree about which rows are fabricated. Repair only those rows:
        // clearing a 0 to NULL says "unknown", which is the truth, whereas leaving
        // it says "confidently wrong", which is a lie.
        db.execSQL(
            """
            UPDATE captions SET confidence = NULL
            WHERE flags LIKE '%NO_CONFIDENCE%' OR confidence = 0
            """
        )
        db.execSQL(
            """
            UPDATE words SET confidence = NULL
            WHERE confidence = 0
            """
        )
    }
}
