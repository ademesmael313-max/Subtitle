"""Provider contracts.

Both interfaces are deliberately narrow: a provider takes text or audio plus a
language and returns text plus timings. Everything else — caption shaping,
glossary, cost accounting, retries — lives outside the adapter, so a provider can
be swapped without touching the pipeline.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Protocol, runtime_checkable

from ..captions import Word


class ProviderError(Exception):
    """A provider call failed.

    ``retryable`` drives the retry policy: rate limits, 5xx and timeouts are worth
    another attempt with the same idempotency key; a bad key or an unsupported
    language is not, and retrying would only burn quota.
    """

    def __init__(self, message: str, *, retryable: bool = False, status: int | None = None):
        super().__init__(message)
        self.retryable = retryable
        self.status = status


@dataclass(frozen=True)
class Capabilities:
    """What a provider can actually return.

    The app shows a confidence heatmap only when a provider reports word
    confidence, and only shows punctuation-aware grouping when punctuation exists,
    so these flags are part of the contract rather than an implementation detail.
    """

    name: str
    word_timestamps: bool
    confidence: bool
    punctuation: bool
    speaker_labels: bool = False
    max_seconds: int = 0
    max_bytes: int = 0
    concurrency: int = 1

    @property
    def summary(self) -> str:
        parts = [
            "word timestamps" if self.word_timestamps else "no word timestamps",
            "confidence" if self.confidence else "no confidence",
            "punctuation" if self.punctuation else "no punctuation",
        ]
        return f"{self.name}: " + ", ".join(parts)


@dataclass
class Transcript:
    text: str
    words: list[Word] = field(default_factory=list)
    language: str = ""
    detected_language: str | None = None
    audio_seconds: float = 0.0
    characters: int = 0
    provider: str = ""
    model: str = ""

    def __post_init__(self) -> None:
        if not self.characters:
            self.characters = len(self.text)


@runtime_checkable
class SttProvider(Protocol):
    capabilities: Capabilities

    def supports(self, language: str) -> bool: ...

    def transcribe(
        self,
        audio: bytes,
        language: str | None,
        *,
        request_id: str,
        timeout_s: float = 300.0,
    ) -> Transcript: ...


@runtime_checkable
class TranslationProvider(Protocol):
    capabilities: Capabilities

    def supports(self, source: str, target: str) -> bool: ...

    def translate(self, text: str, source: str, target: str, *, timeout_s: float = 60.0) -> str: ...
