"""The job engine: queued, asynchronous, retried, and bounded.

A job moves through explicit states so the API can report progress honestly and so
a crash mid-job is visible rather than silent:

    QUEUED -> UPLOADING -> UPLOADED -> TRANSCRIBING -> TRANSLATING -> READY
                                   \\-> FAILED
    any -> CANCELLED

Retries apply to a *provider attempt*, not to the job. The job keeps its identity
and its idempotency key across retries, which is what stops a retry from becoming
a second job: the provider is called with the same ``request_id`` every time, so a
provider that supports idempotent replay (Addis does, for 24 hours) returns the
original settled result instead of charging again.
"""

from __future__ import annotations

import random
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from typing import Callable

from .billing import BillingService, InsufficientCredits, quote
from .captions import ETHIOPIC, LATIN, Caption, CaptionLimits, LIMITS, Word, build_captions
from .providers.base import ProviderError, Transcript
from .providers.cost import CostRecord, estimate
from .providers.router import ProviderRouter
from .retention import AudioVault
from .store import Store
from .translation import Glossary, looks_ethiopic, translate_captions

QUEUED = "queued"
UPLOADING = "uploading"
UPLOADED = "uploaded"
TRANSCRIBING = "transcribing"
TRANSLATING = "translating"
READY = "ready"
FAILED = "failed"
CANCELLED = "cancelled"

TERMINAL = {READY, FAILED, CANCELLED}


def new_job_id() -> str:
    return f"job_{uuid.uuid4().hex[:20]}"


def script_for(language: str) -> str:
    return ETHIOPIC if language in {"am", "ti"} else LATIN


def limits_for(language: str) -> CaptionLimits:
    return LIMITS[script_for(language)]


@dataclass
class JobSpec:
    job_id: str
    user_id: str
    language: str
    target_language: str | None
    audio_seconds: float
    idempotency_key: str | None = None


class JobEngine:
    """Runs transcription and translation jobs in a bounded thread pool."""

    def __init__(
        self,
        store: Store,
        vault: AudioVault,
        router: ProviderRouter,
        settings,
        billing: BillingService | None = None,
        *,
        workers: int = 4,
        clock: Callable[[], float] = time.time,
        sleep: Callable[[float], None] = time.sleep,
    ):
        self.store = store
        self.vault = vault
        self.router = router
        self.settings = settings
        self.billing = billing
        self.clock = clock
        self.sleep = sleep
        self._pool = ThreadPoolExecutor(max_workers=workers, thread_name_prefix="qal-job")
        self._cancelled: set[str] = set()

    # -- lifecycle --------------------------------------------------------

    def create(self, spec: JobSpec) -> dict:
        now = self.clock()
        job = {
            "id": spec.job_id,
            "user_id": spec.user_id,
            "idempotency_key": spec.idempotency_key,
            "status": QUEUED,
            "stage": "stt",
            "language": spec.language,
            "target_language": spec.target_language,
            "audio_bytes": 0,
            "audio_seconds": spec.audio_seconds,
            "audio_path": None,
            "provider": None,
            "model": None,
            "attempts": 0,
            "error_code": None,
            "error_message": None,
            "created_at": now,
            "updated_at": now,
            "completed_at": None,
        }
        self.store.create_job(job)
        return job

    def submit(self, job_id: str) -> None:
        """Queue the job. Returns immediately; the API reports progress by polling.

        Credits are reserved here, before any provider is called, so a job that
        cannot pay never reaches a provider. The reservation is held rather than
        spent: it becomes a debit on success and is returned on failure.
        """
        self._cancelled.discard(job_id)
        self.store.update_job(job_id, status=UPLOADED, updated_at=self.clock())
        self._pool.submit(self._run, job_id)

    def _reserve(self, job: dict) -> int:
        """Reserve credits for a job. Returns 0 when billing is not configured."""
        if self.billing is None:
            return 0
        duration_ms = int(job["audio_seconds"] * 1000)
        q = quote(job["language"], duration_ms, job.get("target_language"))
        return self.billing.reserve(job["user_id"], job["id"], q.total)

    def cancel(self, job_id: str) -> bool:
        job = self.store.get_job(job_id)
        if job is None or job["status"] in TERMINAL:
            return False
        self._cancelled.add(job_id)
        self.store.update_job(job_id, status=CANCELLED, completed_at=self.clock(), updated_at=self.clock())
        self.vault.delete(job_id)
        return True

    def shutdown(self) -> None:
        self._pool.shutdown(wait=False, cancel_futures=True)

    # -- execution --------------------------------------------------------

    def _run(self, job_id: str) -> None:
        job = self.store.get_job(job_id)
        if job is None or job["status"] in TERMINAL:
            return
        try:
            try:
                self._reserve(job)
            except InsufficientCredits as exc:
                # A job that cannot pay never reaches a provider. The reason is
                # recorded so the client can show the top-up sheet instead of a
                # generic failure.
                self._fail(job_id, "insufficient_credits", f"need {exc.needed}, have {exc.available}")
                return
            transcript = self._transcribe(job)
            captions = self._build_captions(transcript, job)
            if job.get("target_language") and job["target_language"] != job["language"]:
                captions = self._translate(captions, job)
            self.store.replace_captions(job_id, [_caption_row(c, i) for i, c in enumerate(captions)])
            if self.billing is not None:
                self.billing.charge(job["user_id"], job_id)
            self.store.update_job(
                job_id,
                status=READY,
                stage="done",
                provider=transcript.provider,
                model=transcript.model,
                audio_seconds=transcript.audio_seconds,
                completed_at=self.clock(),
                updated_at=self.clock(),
            )
        except ProviderError as exc:
            self._release(job)
            self._fail(job_id, "provider_error", str(exc))
        except _Cancelled:
            self._release(job)
            self.store.update_job(job_id, status=CANCELLED, completed_at=self.clock(), updated_at=self.clock())
        except Exception as exc:  # noqa: BLE001 - a job must never take the worker down
            self._release(job)
            self._fail(job_id, "internal_error", str(exc))
        finally:
            # Audio is deleted on every terminal path. The transcript is already
            # durable, so there is nothing left to keep the audio for.
            self.vault.delete(job_id)

    def _check_cancelled(self, job_id: str) -> None:
        if job_id in self._cancelled:
            raise _Cancelled()

    def _transcribe(self, job: dict) -> Transcript:
        job_id = job["id"]
        language = job["language"]
        audio = self.vault.path_for(job_id).read_bytes()
        candidates = self.router.stt_candidates(language, require_word_timestamps=True)
        if not candidates:
            raise ProviderError(f"no speech-to-text provider is configured for {language}", retryable=False)
        last_error: ProviderError | None = None
        for name, provider, model in candidates:
            self._check_cancelled(job_id)
            self.store.update_job(job_id, status=TRANSCRIBING, provider=name, model=model, updated_at=self.clock())
            try:
                transcript = self._with_retries(
                    job_id,
                    lambda: provider.transcribe(
                        audio,
                        language,
                        request_id=f"{job_id}:stt",
                        timeout_s=self.settings.stt_timeout_s,
                    ),
                )
                transcript.provider = name
                transcript.model = model or getattr(provider.capabilities, "name", name)
                self._record_cost(job_id, name, transcript.model, language, transcript, stage="stt")
                return transcript
            except ProviderError as exc:
                last_error = exc
                if not exc.retryable:
                    break  # a terminal error is not worth another provider
        raise last_error or ProviderError("transcription failed", retryable=False)

    def _build_captions(self, transcript: Transcript, job: dict) -> list[Caption]:
        limits = limits_for(job["language"])
        return build_captions(
            transcript.words,
            limits,
            duration_ms=int(transcript.audio_seconds * 1000),
        )

    def _translate(self, captions: list[Caption], job: dict) -> list[Caption]:
        job_id = job["id"]
        source, target = job["language"], job["target_language"]
        candidates = self.router.translation_candidates(source, target)
        if not candidates:
            raise ProviderError(f"no translation provider is configured for {source}->{target}", retryable=False)
        limits = limits_for(target)
        target_is_latin = script_for(target) == LATIN
        glossary = self._glossary(job)
        last_error: ProviderError | None = None
        for name, provider in candidates:
            self._check_cancelled(job_id)
            self.store.update_job(job_id, status=TRANSLATING, updated_at=self.clock())

            def translate(text: str) -> str:
                return provider.translate(text, source, target, timeout_s=self.settings.translation_timeout_s)

            try:
                result = translate_captions(
                    captions, limits, translate, glossary=glossary, target_is_latin=target_is_latin
                )
                self._record_translation_cost(job_id, name, source, target, result)
                return result
            except ProviderError as exc:
                last_error = exc
                if not exc.retryable:
                    break
        raise last_error or ProviderError("translation failed", retryable=False)

    def _glossary(self, job: dict) -> Glossary:
        raw = job.get("glossary")
        if not raw:
            return Glossary()
        try:
            import json

            return Glossary(dict(json.loads(raw)))
        except (TypeError, ValueError):
            return Glossary()

    # -- retries ----------------------------------------------------------

    def _with_retries(self, job_id: str, call: Callable[[], object]):
        """Retry with exponential backoff and full jitter.

        Full jitter matters here: without it every client that failed at the same
        time retries at the same time and re-creates the spike that caused the 429.
        """
        attempts = self.settings.max_attempts
        for attempt in range(1, attempts + 1):
            self._check_cancelled(job_id)
            self.store.update_job(job_id, attempts=attempt, updated_at=self.clock())
            try:
                return call()
            except ProviderError as exc:
                if not exc.retryable or attempt == attempts:
                    raise
                delay = min(self.settings.max_backoff_s, self.settings.base_backoff_s * (2 ** (attempt - 1)))
                self.sleep(random.uniform(0, delay))
        raise ProviderError("retry budget exhausted", retryable=False)

    # -- cost -------------------------------------------------------------

    def _record_cost(self, job_id: str, provider: str, model: str, language: str, transcript: Transcript, *, stage: str) -> None:
        record = estimate(
            job_id,
            provider,
            model,
            language,
            audio_seconds=transcript.audio_seconds,
            characters=transcript.characters,
            stage=stage,
        )
        if record is not None:
            self.store.record_cost(record.as_row())

    def _record_translation_cost(self, job_id: str, provider: str, source: str, target: str, captions: list[Caption]) -> None:
        characters = sum(len(c.text) for c in captions)
        record = estimate(
            job_id,
            provider,
            "translate",
            target,
            audio_seconds=0.0,
            characters=characters,
            stage="translation",
        )
        if record is not None:
            self.store.record_cost(record.as_row())

    # -- failure ----------------------------------------------------------

    def _release(self, job: dict) -> None:
        if self.billing is not None:
            self.billing.release(job["user_id"], job["id"])

    def _fail(self, job_id: str, code: str, message: str) -> None:
        # The message is kept short and never contains transcript text.
        self.store.update_job(
            job_id,
            status=FAILED,
            error_code=code,
            error_message=message[:300],
            completed_at=self.clock(),
            updated_at=self.clock(),
        )


class _Cancelled(Exception):
    pass


def _caption_row(caption: Caption, position: int) -> dict:
    return {
        "text": caption.text,
        "start_ms": caption.start_ms,
        "end_ms": caption.end_ms,
        "confidence": caption.confidence,
        "source": caption.source,
        "stale": caption.stale,
        "edited": caption.edited,
    }
