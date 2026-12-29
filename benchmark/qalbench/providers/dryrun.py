"""Offline provider used by tests and the smoke command.

``perfect`` echoes the reference (a ceiling that must score 0 WER and 0 ms
timestamp error; if it does not, the metric pipeline is broken).
``noisy`` applies deterministic, index-based corruption so WER, confidence and
timestamp paths are exercised without any network access.
"""

from __future__ import annotations

from ..manifest import Clip
from ..metrics import HypothesisWord
from .base import ProviderResult, SttProvider

MODES = ("perfect", "noisy")


class DryrunProvider(SttProvider):
    name = "dryrun"
    model = "dryrun"
    credential_env = None

    def __init__(self, mode: str = "perfect", **options):
        super().__init__(**options)
        if mode not in MODES:
            raise ValueError(f"unknown dryrun mode {mode!r}; expected one of {MODES}")
        self.mode = mode

    def supports(self, language: str) -> tuple[bool, str | None]:
        return True, None

    def documented_languages(self) -> dict[str, str | None]:
        from ..languages import LANGUAGES

        return {code: code for code in LANGUAGES}

    def transcribe(self, clip: Clip) -> ProviderResult:
        words = self._reference_words(clip)
        if self.mode == "noisy":
            words = self._corrupt(words)
        return ProviderResult(
            provider=self.name,
            model=self.model,
            language=clip.language,
            text=" ".join(w.text for w in words),
            words=words,
            latency_ms=0.0,
            billed_seconds=clip.duration_s,
            cost_usd=0.0,
            language_code=clip.language,
            raw={"mode": self.mode},
        )

    @staticmethod
    def _reference_words(clip: Clip) -> list[HypothesisWord]:
        if clip.reference.words:
            return [
                HypothesisWord(text=w.text, start=w.start, end=w.end, confidence=w.confidence or 0.9)
                for w in clip.reference.words
            ]
        # No word timestamps in the reference: spread evenly across segments.
        words: list[HypothesisWord] = []
        for segment in clip.reference.segments:
            tokens = segment.text.split()
            if not tokens:
                continue
            span = segment.end - segment.start
            step = span / len(tokens)
            for index, token in enumerate(tokens):
                words.append(
                    HypothesisWord(
                        text=token,
                        start=segment.start + index * step,
                        end=segment.start + (index + 1) * step,
                        confidence=0.9,
                    )
                )
        return words

    @staticmethod
    def _corrupt(words: list[HypothesisWord]) -> list[HypothesisWord]:
        corrupted: list[HypothesisWord] = []
        for index, word in enumerate(words):
            if index % 5 == 4:  # deletion
                continue
            if index % 5 == 2:  # insertion of a spurious word
                corrupted.append(HypothesisWord(text="xxx", start=word.start, end=word.end, confidence=0.2))
            text = word.text
            confidence = word.confidence
            if index % 2 == 1:  # substitution
                text = f"{text}_wrong"
                confidence = 0.31
            start = None if word.start is None else word.start + 0.12
            end = None if word.end is None else word.end + 0.09
            corrupted.append(HypothesisWord(text=text, start=start, end=end, confidence=confidence))
        return corrupted
