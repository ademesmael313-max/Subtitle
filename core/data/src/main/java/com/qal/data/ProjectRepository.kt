package com.qal.data

import com.qal.model.Caption
import com.qal.model.EditorDocument
import com.qal.model.EditorStateRecord
import com.qal.model.BrandPresetRecord
import com.qal.model.ExportJob
import com.qal.model.Project
import kotlinx.coroutines.flow.Flow

/**
 * Storage for projects and their captions.
 *
 * The interface lives with the implementation for now: there is exactly one
 * backend (local Room) and inventing a second module boundary would only add
 * indirection. When the backend arrives in phase 5 it implements this same
 * interface, and the editor keeps compiling.
 */
interface ProjectRepository {

    fun observeProjects(): Flow<List<Project>>

    suspend fun projects(): List<Project>

    suspend fun project(id: String): Project?

    /** Creates the row immediately, before validation or transcription finish. */
    suspend fun createProject(project: Project)

    suspend fun updateProject(project: Project)

    suspend fun deleteProject(id: String)

    suspend fun captions(projectId: String): List<Caption>

    fun observeCaptions(projectId: String): Flow<List<Caption>>

    /**
     * Replaces a project's captions and words in one transaction. Called on every
     * autosave tick, so a process death can never leave captions without words.
     */
    suspend fun saveCaptions(document: EditorDocument)

    suspend fun saveEditorState(state: EditorStateRecord)

    suspend fun editorState(projectId: String): EditorStateRecord?

    // --- brand presets ----------------------------------------------------

    fun observeBrandPresets(): Flow<List<BrandPresetRecord>>

    suspend fun brandPresets(): List<BrandPresetRecord>

    suspend fun saveBrandPreset(preset: BrandPresetRecord)

    suspend fun deleteBrandPreset(id: String)

    // --- export jobs ------------------------------------------------------

    fun observeExportJobs(): Flow<List<ExportJob>>

    suspend fun exportJobs(projectId: String): List<ExportJob>

    suspend fun exportJob(id: String): ExportJob?

    suspend fun createExportJob(job: ExportJob)

    suspend fun updateExportJob(job: ExportJob)
}
