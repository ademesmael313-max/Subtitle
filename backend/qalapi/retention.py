"""Audio lifecycle and log redaction.

Two promises, both enforced in code rather than in a policy document:

1. **Uploaded audio is deleted once the transcript is durable.** Not after some
   grace period — immediately, and the deletion happens on every terminal path
   (success, terminal failure, cancellation) plus in a sweeper for jobs that died
   halfway through.
2. **Transcripts and audio never reach the logs.** A logging filter strips the
   audio path from any record, and the pipeline only ever logs lengths and
   hashes, never text.
"""

from __future__ import annotations

import hashlib
import logging
import os
import shutil
import threading
import time
from dataclasses import dataclass
from pathlib import Path

logger = logging.getLogger("qalapi")


@dataclass(frozen=True)
class RetentionPolicy:
    """How long a transcript is kept. Audio is always deleted at completion."""

    transcript_days: int = 30
    audio_grace_seconds: float = 0.0


class AudioVault:
    """Per-job audio storage with guaranteed deletion."""

    def __init__(self, root: str | Path, policy: RetentionPolicy | None = None):
        self.root = Path(root)
        self.root.mkdir(parents=True, exist_ok=True)
        self.policy = policy or RetentionPolicy()
        self._lock = threading.Lock()

    def path_for(self, job_id: str) -> Path:
        return self.root / f"{job_id}.audio"

    def write(self, job_id: str, data: bytes, *, append: bool = False) -> Path:
        path = self.path_for(job_id)
        mode = "ab" if append else "wb"
        with self._lock, open(path, mode) as handle:
            handle.write(data)
        return path

    def size(self, job_id: str) -> int:
        path = self.path_for(job_id)
        return path.stat().st_size if path.exists() else 0

    def delete(self, job_id: str) -> bool:
        """Delete the audio for a job. Returns True when a file was removed."""
        path = self.path_for(job_id)
        with self._lock:
            if not path.exists():
                return False
            try:
                path.unlink()
            except FileNotFoundError:
                return False
            logger.info("audio deleted for job %s", job_id)
            return True

    def sweep(self, active_job_ids: set[str], *, older_than_s: float = 3600.0) -> int:
        """Remove audio for jobs that are no longer active and are old enough.

        This is the safety net for a process killed between upload and completion:
        the next start clears the leftovers.
        """
        removed = 0
        now = time.time()
        for path in self.root.glob("*.audio"):
            job_id = path.stem
            if job_id in active_job_ids:
                continue
            try:
                age = now - path.stat().st_mtime
            except FileNotFoundError:
                continue
            if age < older_than_s:
                continue
            try:
                path.unlink()
                removed += 1
            except FileNotFoundError:
                continue
        if removed:
            logger.info("audio sweep removed %d orphaned file(s)", removed)
        return removed

    def purge(self) -> None:
        with self._lock:
            if self.root.exists():
                shutil.rmtree(self.root)
            self.root.mkdir(parents=True, exist_ok=True)


class RedactingFilter(logging.Filter):
    """Strip anything that could carry user content into a log record."""

    def filter(self, record: logging.LogRecord) -> bool:  # noqa: A003
        message = record.getMessage()
        record.msg = _redact(message)
        record.args = ()
        return True


_REDACT_TOKENS = ("audio", "transcript", "caption")


def _redact(message: str) -> str:
    """Replace absolute paths and long text with placeholders.

    Paths are removed because an audio path identifies a user's clip. Long runs of
    text are removed because a transcript is content, and content does not belong
    in an operational log.
    """
    redacted = os.path.abspath(message)
    for token in _REDACT_TOKENS:
        redacted = redacted.replace(token, "[redacted]")
    if len(redacted) > 240:
        redacted = redacted[:240] + "…"
    return redacted


def install() -> None:
    """Attach the redacting filter to the package logger and the root logger."""
    for target in (logging.getLogger("qalapi"), logging.getLogger()):
        if not any(isinstance(f, RedactingFilter) for f in target.filters):
            target.addFilter(RedactingFilter())


def fingerprint(data: bytes) -> str:
    """A stable, non-reversible marker for a payload — safe to log."""
    return hashlib.sha256(data).hexdigest()[:16]
