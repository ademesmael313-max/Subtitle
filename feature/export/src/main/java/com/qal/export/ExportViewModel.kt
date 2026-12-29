package com.qal.export

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qal.data.ProjectRepository
import com.qal.model.BrandPresetRecord
import com.qal.model.ExportJob
import com.qal.model.ExportStatus
import com.qal.model.LanguageTag
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import com.qal.render.CaptionStyle
import com.qal.render.FrameSpec
import com.qal.render.decodeCaptionStyle
import com.qal.render.encode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

/** What the export screen shows. */
data class ExportUiState(
    val phase: Phase = Phase.Idle,
    val progress: Float = 0f,
    val outputPath: String? = null,
    val errorMessage: String? = null,
    val includeSrt: Boolean = false,
    val includeVtt: Boolean = false,
    val brandPresets: List<BrandPresetRecord> = emptyList(),
    val project: com.qal.model.Project? = null,
    val frame: FrameSpec = FrameSpec(1080, 1920),
    val language: com.qal.model.LanguageTag = com.qal.model.LanguageTag.ENGLISH,
) {
    enum class Phase { Idle, Running, Done, Failed, Cancelled }
}

/**
 * Owns the export screen.
 *
 * The job itself runs in [ExportWorker]; this ViewModel only enqueues it, watches
 * the job row for progress, and offers cancel. Because the row is in Room, progress
 * survives the screen being recreated and the app being killed.
 */
@HiltViewModel
class ExportViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: ProjectRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val projectId: String = savedStateHandle.get<String>(KEY_PROJECT_ID) ?: error("projectId required")

    private val _state = MutableStateFlow(ExportUiState())
    val state: StateFlow<ExportUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val project = repository.project(projectId)
            _state.emit(
                _state.value.copy(
                    brandPresets = repository.brandPresets(),
                    project = project,
                    language = project?.language ?: com.qal.model.LanguageTag.ENGLISH,
                    frame = project?.let { p ->
                        FrameSpec(
                            widthPx = p.width.takeIf { it > 0 } ?: 1080,
                            heightPx = p.height.takeIf { it > 0 } ?: 1920,
                        )
                    } ?: FrameSpec(1080, 1920),
                ),
            )
        }
    }

    fun start(style: CaptionStyle, frame: FrameSpec, language: LanguageTag) {
        if (_state.value.phase == ExportUiState.Phase.Running) return
        viewModelScope.launch {
            val project = repository.project(projectId) ?: run {
                _state.emit(_state.value.copy(phase = ExportUiState.Phase.Failed, errorMessage = "Project missing"))
                return@launch
            }
            val captions = repository.captions(projectId)
            val jobId = UUID.randomUUID().toString()
            val request = ExportRequest(
                projectId = projectId,
                sourcePath = project.sourcePath.orEmpty(),
                durationMs = project.durationMs,
                frame = frame,
                style = style,
                captions = captions,
                isEthiopic = language.isEthiopic,
                includeSrt = _state.value.includeSrt,
                includeVtt = _state.value.includeVtt,
            )
            repository.createExportJob(
                ExportJob(
                    id = jobId,
                    projectId = projectId,
                    status = ExportStatus.QUEUED,
                    createdAtEpochMs = System.currentTimeMillis(),
                    updatedAtEpochMs = System.currentTimeMillis(),
                ),
            )
            ExportWorker.enqueue(context, request, jobId)
            _state.emit(_state.value.copy(phase = ExportUiState.Phase.Running, progress = 0f))
            observeJob(jobId)
        }
    }

    private fun observeJob(jobId: String) {
        viewModelScope.launch {
            // Poll the row: WorkManager progress is not observable from here, and the
            // row is the single source of truth anyway.
            while (true) {
                val job = repository.exportJob(jobId)
                if (job == null) break
                _state.emit(
                    _state.value.copy(
                        progress = job.progress,
                        phase = when (job.status) {
                            ExportStatus.QUEUED, ExportStatus.RUNNING -> ExportUiState.Phase.Running
                            ExportStatus.COMPLETED -> ExportUiState.Phase.Done
                            ExportStatus.FAILED -> ExportUiState.Phase.Failed
                            ExportStatus.CANCELLED -> ExportUiState.Phase.Cancelled
                        },
                        outputPath = job.outputPath,
                        errorMessage = job.error,
                    ),
                )
                if (job.isFinished) break
                kotlinx.coroutines.delay(400)
            }
        }
    }

    fun cancel() {
        viewModelScope.launch {
            repository.exportJobs(projectId).lastOrNull { it.status == ExportStatus.RUNNING }?.let { job ->
                repository.updateExportJob(job.copy(status = ExportStatus.CANCELLED))
            ExportWorker.cancel(context, job.id)
            }
            _state.emit(_state.value.copy(phase = ExportUiState.Phase.Cancelled))
        }
    }

    fun setIncludeSrt(value: Boolean) {
        _state.emit(_state.value.copy(includeSrt = value))
    }

    fun setIncludeVtt(value: Boolean) {
        _state.emit(_state.value.copy(includeVtt = value))
    }

    fun saveBrandPreset(name: String, style: CaptionStyle) {
        viewModelScope.launch {
            repository.saveBrandPreset(
                BrandPresetRecord(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    style = style.encode(),
                    updatedAtEpochMs = System.currentTimeMillis(),
                ),
            )
            _state.emit(_state.value.copy(brandPresets = repository.brandPresets()))
        }
    }

    fun decodedPreset(record: BrandPresetRecord): CaptionStyle = decodeCaptionStyle(record.style)

    private companion object {
        const val KEY_PROJECT_ID = "projectId"
    }
}
