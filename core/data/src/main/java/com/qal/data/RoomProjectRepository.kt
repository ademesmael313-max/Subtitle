package com.qal.data

import com.qal.model.BrandPresetRecord
import com.qal.model.Caption
import com.qal.model.ExportJob
import com.qal.model.ExportStatus
import com.qal.model.EditorDocument
import com.qal.model.EditorStateRecord
import com.qal.model.Project
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomProjectRepository @Inject constructor(
    private val database: QalDatabase,
) : ProjectRepository {

    private val projectDao get() = database.projectDao()
    private val captionDao get() = database.captionDao()
    private val editorStateDao get() = database.editorStateDao()

    override fun observeProjects(): Flow<List<Project>> =
        projectDao.observeAll().map { entities -> entities.map { it.toModel() } }

    override suspend fun projects(): List<Project> =
        projectDao.all().map { it.toModel() }

    override suspend fun project(id: String): Project? = projectDao.byId(id)?.toModel()

    override suspend fun createProject(project: Project) = projectDao.upsert(project.toEntity())

    override suspend fun updateProject(project: Project) = projectDao.upsert(project.toEntity())

    override suspend fun deleteProject(id: String) {
        projectDao.deleteCaptions(id)
        projectDao.deleteWords(id)
        projectDao.delete(id)
    }

    override suspend fun captions(projectId: String): List<Caption> {
        val entities = captionDao.forProject(projectId)
        val words = captionDao.wordsForProject(projectId).map { it.toModel() }
        val wordsByCaption = words.groupBy { it.captionId }
        return entities.map { entity ->
            entity.toModel().copy(words = wordsByCaption[entity.id].orEmpty())
        }
    }

    override fun observeCaptions(projectId: String): Flow<List<Caption>> =
        combine(
            captionDao.observeForProject(projectId),
            captionDao.observeWords(projectId),
        ) { entities, words ->
            val wordsByCaption = words.map { it.toModel() }.groupBy { it.captionId }
            entities.map { entity -> entity.toModel().copy(words = wordsByCaption[entity.id].orEmpty()) }
        }

    override suspend fun saveCaptions(document: EditorDocument) {
        val captionEntities = document.captions.map { it.toEntity(document.projectId) }
        val wordEntities = document.captions.flatMap { caption ->
            caption.words.map { it.toEntity(document.projectId) }
        }
        captionDao.replaceAll(document.projectId, captionEntities, wordEntities)
        projectDao.updateCaptionCount(
            id = document.projectId,
            count = document.captionCount,
            updatedAt = System.currentTimeMillis(),
        )
    }

    override suspend fun saveEditorState(state: EditorStateRecord) {
        editorStateDao.upsert(state.copy(updatedAtEpochMs = System.currentTimeMillis()).toEntity())
    }

    override suspend fun editorState(projectId: String): EditorStateRecord? =
        editorStateDao.byProject(projectId)?.toModel()

    override fun observeBrandPresets(): Flow<List<BrandPresetRecord>> =
        database.brandPresetDao().observeAll().map { entities -> entities.map { it.toModel() } }

    override suspend fun brandPresets(): List<BrandPresetRecord> =
        database.brandPresetDao().all().map { it.toModel() }

    override suspend fun saveBrandPreset(preset: BrandPresetRecord) =
        database.brandPresetDao().upsert(preset.toEntity())

    override suspend fun deleteBrandPreset(id: String) = database.brandPresetDao().delete(id)

    override fun observeExportJobs(): Flow<List<ExportJob>> =
        database.exportJobDao().observeAll().map { entities -> entities.map { it.toModel() } }

    override suspend fun exportJobs(projectId: String): List<ExportJob> =
        database.exportJobDao().forProject(projectId).map { it.toModel() }

    override suspend fun exportJob(id: String): ExportJob? = database.exportJobDao().byId(id)?.toModel()

    override suspend fun createExportJob(job: ExportJob) =
        database.exportJobDao().upsert(job.toEntity())

    override suspend fun updateExportJob(job: ExportJob) {
        val now = System.currentTimeMillis()
        database.exportJobDao().updateProgress(
            id = job.id,
            status = job.status.name,
            progress = job.progress,
            outputPath = job.outputPath,
            error = job.error,
            updatedAt = now,
        )
    }
}
