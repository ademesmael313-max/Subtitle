package com.qal.transcribe

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qal.data.TranscriptionDao
import com.qal.data.TranscriptionEntity
import com.qal.media.MediaProbe
import com.qal.model.LanguageTag
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject
import com.qal.model.TokenProvider

/**
 * The transcription screen's state.
 *
 * Three decisions belong here rather than in the UI:
 *
 * * **Which languages are offered.** Spoken language and caption language are
 *   separate, because "speak Amharic, caption in English" is a normal request and
 *   "speak English, caption in Amharic" is another.
 * * **When a job starts.** Nothing is sent until the user has seen the audio size,
 *   because uploading is the one step that costs the user something.
 * * **How auto-detect is represented.** It is a request to the backend, not a guess
 *   made on the device, so the UI shows "detecting" rather than a wrong answer.
 */
@HiltViewModel
class TranscriptionViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val dao: TranscriptionDao,
    private val probe: MediaProbe,
    private val api: TranscriptionApi,
    private val tokenProvider: TokenProvider,
    private val billing: com.qal.billing.BillingApi,
) : ViewModel() {

    data class UiState(
        val projectId: String = "",
        val sourceUri: String = "",
        val spokenLanguage: String = LanguageTag.AMHARIC.code,
        val captionLanguage: String = LanguageTag.ENGLISH.code,
        val autoDetect: Boolean = false,
        val durationMs: Long = 0,
        val estimatedUploadBytes: Long = 0,
        val stage: Stage = Stage.Idle,
        val percent: Int = 0,
        val errorMessage: String? = null,
        /**
         * Credits this job will cost, or null while it is unknown.
         *
         * Null is shown as "cost unknown", never as free: the quote comes from the
         * backend, and a client-side guess about a server-side price would be a
         * number the user is asked to approve without it being true.
         */
        val estimatedCredits: Int? = null,
        /** Credits the user can actually spend right now. */
        val availableCredits: Int? = null,
        /** Set when the job cannot start for lack of credits. */
        val creditBlock: CreditBlock? = null,
    )

    /** Shown instead of starting a job the user cannot afford. */
    data class CreditBlock(val needed: Int, val available: Int)

    enum class Stage { Idle, Preparing, Uploading, Transcribing, Translating, Ready, Failed }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    fun bind(projectId: String, sourceUri: String) {
        if (_state.value.projectId == projectId) return
        _state.update { it.copy(projectId = projectId, sourceUri = sourceUri) }

        viewModelScope.launch {
            val metadata = runCatching { probe.probe(Uri.parse(sourceUri)) }.getOrNull()
            _state.update {
                it.copy(
                    durationMs = metadata?.durationMs ?: 0,
                    estimatedUploadBytes = estimateUploadBytes(metadata?.durationMs ?: 0),
                )
            }
        }

        viewModelScope.launch {
            dao.observeForProject(projectId).collect { records ->
                val record = records.firstOrNull() ?: return@collect
                _state.update {
                    it.copy(
                        stage = stageOf(record.state),
                        percent = record.percent,
                        errorMessage = record.errorCode,
                    )
                }
            }
        }
    }

    fun selectSpokenLanguage(code: String) {
        _state.update { it.copy(spokenLanguage = code, autoDetect = false) }
    }

    fun selectCaptionLanguage(code: String) {
        _state.update { it.copy(captionLanguage = code) }
    }

    fun toggleAutoDetect() {
        _state.update { it.copy(autoDetect = !it.autoDetect) }
    }

    /**
     * Close the low-credit sheet.
     *
     * Dismissing does not start the job: the user has to press Transcribe again
     * after topping up, so the charge always follows a deliberate tap.
     */
    fun dismissCreditBlock() {
        _state.update { it.copy(creditBlock = null) }
    }

    /**
     * Ask the backend what this job costs, then decide whether it can run.
     *
     * The quote is the backend's, not a local calculation: the ledger's rates live
     * in one place and the user must be shown that price before it is charged.
     * A failed quote does not block the job — it proceeds and the backend enforces
     * the balance — but it also does not pretend the cost is known.
     */
    fun start() {
        val current = _state.value
        if (current.projectId.isBlank() || current.sourceUri.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(stage = Stage.Preparing, errorMessage = null, creditBlock = null) }

            val quote = runCatching {
                billing.quote(
                    language = if (current.autoDetect) "auto" else current.spokenLanguage,
                    durationMs = current.durationMs,
                    targetLanguage = current.captionLanguage,
                )
            }.getOrNull()
            val balance = runCatching { billing.balance() }.getOrNull()
            _state.update {
                it.copy(estimatedCredits = quote?.total, availableCredits = balance?.available)
            }

            if (quote != null && balance != null && balance.available < quote.total) {
                _state.update {
                    it.copy(stage = Stage.Idle, creditBlock = CreditBlock(quote.total, balance.available))
                }
                return@launch
            }

            val token = tokenProvider.token()
            val backendJobId = if (token != null) {
                api.createJob(
                    token = token,
                    language = if (current.autoDetect) "auto" else current.spokenLanguage,
                    targetLanguage = current.captionLanguage,
                    durationMs = current.durationMs,
                )
            } else {
                null
            }

            if (backendJobId == null) {
                _state.update { it.copy(stage = Stage.Failed, errorMessage = "could not create job") }
                return@launch
            }

            val id = UUID.randomUUID().toString()
            dao.upsert(
                TranscriptionEntity(
                    id = id,
                    projectId = current.projectId,
                    backendJobId = backendJobId,
                    sourceUri = current.sourceUri,
                    language = if (current.autoDetect) "auto" else current.spokenLanguage,
                    targetLanguage = current.captionLanguage,
                    state = "queued",
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                )
            )
            TranscriptionScheduler.enqueue(appContext, id)
        }
    }

    private fun stageOf(state: String): Stage = when (state) {
        "queued", "uploading" -> Stage.Uploading
        "transcribing" -> Stage.Transcribing
        "translating" -> Stage.Translating
        "ready" -> Stage.Ready
        "failed" -> Stage.Failed
        else -> Stage.Idle
    }

    private fun estimateUploadBytes(durationMs: Long): Long {
        // 64 kbps mono AAC is 8,000 bytes per second.
        return (durationMs / 1000) * 8_000
    }
}
