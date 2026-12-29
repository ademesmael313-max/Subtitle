package com.qal.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects ORDER BY updatedAtEpochMs DESC")
    suspend fun all(): List<ProjectEntity>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun byId(id: String): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(project: ProjectEntity)

    @Query("UPDATE projects SET captionCount = :count, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun updateCaptionCount(id: String, count: Int, updatedAt: Long)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM captions WHERE projectId = :projectId")
    suspend fun deleteCaptions(projectId: String)

    @Query("DELETE FROM words WHERE projectId = :projectId")
    suspend fun deleteWords(projectId: String)
}

@Dao
interface CaptionDao {
    @Query("SELECT * FROM captions WHERE projectId = :projectId ORDER BY startMs, endMs, id")
    fun observeForProject(projectId: String): Flow<List<CaptionEntity>>

    @Query("SELECT * FROM captions WHERE projectId = :projectId ORDER BY startMs, endMs, id")
    suspend fun forProject(projectId: String): List<CaptionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(captions: List<CaptionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWords(words: List<WordEntity>)

    /** Captions and words are replaced together so a half-saved edit is impossible. */
    @Transaction
    suspend fun replaceAll(
        projectId: String,
        captions: List<CaptionEntity>,
        words: List<WordEntity>,
    ) {
        deleteCaptions(projectId)
        deleteWords(projectId)
        insertAll(captions)
        insertWords(words)
    }

    @Query("SELECT * FROM words WHERE projectId = :projectId ORDER BY startMs")
    suspend fun wordsForProject(projectId: String): List<WordEntity>

    @Query("SELECT * FROM words WHERE projectId = :projectId ORDER BY startMs")
    fun observeWords(projectId: String): Flow<List<WordEntity>>
}

@Dao
interface EditorStateDao {
    @Query("SELECT * FROM editor_state WHERE projectId = :projectId")
    suspend fun byProject(projectId: String): EditorStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: EditorStateEntity)
}

@Dao
interface BrandPresetDao {
    @Query("SELECT * FROM brand_presets ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<BrandPresetEntity>>

    @Query("SELECT * FROM brand_presets ORDER BY updatedAtEpochMs DESC")
    suspend fun all(): List<BrandPresetEntity>

    @Query("SELECT * FROM brand_presets WHERE id = :id")
    suspend fun byId(id: String): BrandPresetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(preset: BrandPresetEntity)

    @Query("DELETE FROM brand_presets WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface ExportJobDao {
    @Query("SELECT * FROM export_jobs ORDER BY createdAtEpochMs DESC")
    fun observeAll(): Flow<List<ExportJobEntity>>

    @Query("SELECT * FROM export_jobs WHERE projectId = :projectId ORDER BY createdAtEpochMs DESC")
    suspend fun forProject(projectId: String): List<ExportJobEntity>

    @Query("SELECT * FROM export_jobs WHERE id = :id")
    suspend fun byId(id: String): ExportJobEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(job: ExportJobEntity)

    @Query("UPDATE export_jobs SET status = :status, progress = :progress, outputPath = :outputPath, error = :error, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun updateProgress(
        id: String,
        status: String,
        progress: Float,
        outputPath: String?,
        error: String?,
        updatedAt: Long,
    )
}

@Dao
interface TranscriptionDao {
    @Query("SELECT * FROM transcriptions WHERE id = :id")
    suspend fun get(id: String): TranscriptionEntity?

    @Query("SELECT * FROM transcriptions WHERE projectId = :projectId ORDER BY createdAt DESC")
    fun observeForProject(projectId: String): Flow<List<TranscriptionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TranscriptionEntity)

    @Query("UPDATE transcriptions SET bytes = :bytes, percent = :percent, state = :stage, updatedAt = :now WHERE id = :id")
    suspend fun updateProgress(id: String, bytes: Long, percent: Int, stage: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE transcriptions SET state = :stage, updatedAt = :now WHERE id = :id")
    suspend fun updateStage(id: String, stage: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE transcriptions SET state = 'failed', errorCode = :code, updatedAt = :now WHERE id = :id")
    suspend fun fail(id: String, code: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE transcriptions SET state = 'ready', updatedAt = :now WHERE id = :id")
    suspend fun markReady(id: String, now: Long = System.currentTimeMillis())
}
