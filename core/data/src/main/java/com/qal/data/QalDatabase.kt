package com.qal.data

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * The single source of truth for projects, captions, words and editor state.
 *
 * `exportSchema = false` is deliberate for now: the schema is versioned by
 * [version] and migrations are written as explicit `Migration` objects when the
 * shape changes, which is the only way to keep a creator's edits across upgrades.
 */
@Database(
    entities = [
        ProjectEntity::class,
        CaptionEntity::class,
        WordEntity::class,
        EditorStateEntity::class,
        BrandPresetEntity::class,
        ExportJobEntity::class,
    TranscriptionEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class QalDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun captionDao(): CaptionDao
    abstract fun editorStateDao(): EditorStateDao
    abstract fun brandPresetDao(): BrandPresetDao
    abstract fun exportJobDao(): ExportJobDao
    abstract fun transcriptionDao(): TranscriptionDao
}
