"""Provider interface.

Every candidate speech engine implements this small surface.  The Android app
uses the same shape in Kotlin (``SttProvider`` in ``:speech:api``), so a
provider chosen by this harness maps one-to-one onto a shipping adapter.

A provider must be honest about three things:

* whether it documents support for the requested language,
* whether it returned word-level timestamps (the editor needs them),
* how long the audio was billed for (the credit ledger needs it).
"""

from __future__ import annotations

import os
from abc import ABC, abstractmethod
from dataclasses import dataclass, field

from ..languages import get_language, provider_code
from ..manifest import Clip
from ..metrics import Hypothesis, HypothesisWord


class ProviderError(RuntimeError):
    """Raised when a provider cannot serve a clip (missing key, unsupported)."""


@dataclass
class ProviderResult:
    provider: str
    model: str
    language: str
    text: str
    words: list[HypothesisWord] = field(default_factory=list)
    latency_ms: float | None = None
    billed_seconds: float | None = None
    cost_usd: float | None = None
    language_code: str | None = None
    capabilities: dict[str, bool] = field(default_factory=dict)
    notes: list[str] = field(default_factory=list)
    raw: dict = field(default_factory=dict)

    @property
    def hypothesis(self) -> Hypothesis:
        return Hypothesis(text=self.text, words=self.words)

    def to_dict(self) -> dict:
        return {
            "provider": self.provider,
            "model": self.model,
            "language": self.language,
            "language_code": self.language_code,
            "text": self.text,
            "words": [
                {"text": w.text, "start": w.start, "end": w.end, "confidence": w.confidence}
                for w in self.words
            ],
            "latency_ms": self.latency_ms,
            "billed_seconds": self.billed_seconds,
            "cost_usd": self.cost_usd,
            "capabilities": self.capabilities,
            "notes": self.notes,
        }


class SttProvider(ABC):
    name: str = ""
    model: str = ""
    #: Environment variable holding the credential, if the provider needs one.
    credential_env: str | None = None
    #: What the product can build on.  The editor's features depend on these:
    #: punctuation feeds smart line breaks, per-word confidence feeds the
    #: confidence heatmap, word timestamps feed the timeline.
    CAPABILITIES: dict[str, bool] = {
        "punctuation": True,
        "word_confidence": True,
        "word_timestamps": True,
    }

    def __init__(self, model: str | None = None, **options):
        if model:
            self.model = model
        self.options = options

    # -- capability ---------------------------------------------------
    def language_code(self, language: str) -> str | None:
        return provider_code(language, self.name)

    def supports(self, language: str) -> tuple[bool, str | None]:
        code = self.language_code(language)
        if code is None:
            return False, (
                f"{self.name} does not document support for "
                f"{get_language(language).name} ({language}); skipped rather than guessed"
            )
        if self.credential_env and not os.environ.get(self.credential_env):
            return False, f"missing credential: set {self.credential_env}"
        return True, None

    def capabilities(self) -> dict[str, bool]:
        return dict(self.CAPABILITIES)

    def documented_languages(self) -> dict[str, str | None]:
        """Documented language codes, independent of whether a key is present."""
        return {code: self.language_code(code) for code in _all_languages()}

    def describe(self) -> dict:
        return {
            "provider": self.name,
            "model": self.model,
            "credential_env": self.credential_env,
            "languages": self.documented_languages(),
        }

    # -- transcription ------------------------------------------------
    @abstractmethod
    def transcribe(self, clip: Clip) -> ProviderResult:
        """Transcribe one clip.  Raise ProviderError on unrecoverable failure."""

    def __repr__(self) -> str:  # pragma: no cover - debugging aid
        return f"<{type(self).__name__} {self.name}/{self.model}>"


def _all_languages() -> list[str]:
    from ..languages import LANGUAGES

    return list(LANGUAGES)


def parse_google_duration(value: str) -> float | None:
    """Parse protobuf duration JSON such as ``1.300s`` or ``120ms``."""
    if not value:
        return None
    text = value.strip()
    try:
        if text.endswith("ms"):
            return float(text[:-2]) / 1000.0
        if text.endswith("us"):
            return float(text[:-2]) / 1_000_000.0
        if text.endswith("s"):
            return float(text[:-1])
    except ValueError:
        return None
    return None
