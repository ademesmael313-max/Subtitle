"""Deterministic offline providers.

These exist so the whole pipeline — job creation, upload, retry, idempotency,
caption building, translation redistribution, cost recording — can run and be
tested with no credentials and no network. They are not toys: the STT one emits
realistic word timestamps with deliberate pauses, so the caption builder is
exercised against the shape a real provider returns.

Select them with ``"provider": "dryrun"`` in the routing config.
"""

from __future__ import annotations

import hashlib

from ..captions import Word
from .base import Capabilities, Transcript

# Sample utterances per language. Realistic enough to exercise line breaking,
# including mixed script, which is the case the renderer has to get right.
_SAMPLES = {
    "am": "ሰላም ዛሬ ገበያውን እንጎለናለን እዚህ ያሉት ሻይ ከሰላም አካባቢ ይመጡል እባክህ አምሳይ አድርግ ጥሩ ነው",
    "om": "Akkam bultan har'a gabaa seenynna eega fi halluu qarshii kuma hin kafaltu maal maal jira",
    "ti": "ሰላም ሎሚ ሮይቲ ተበጽሒኒ ነይሩ ከኣቦይን ጋራ ተዝመብሊ ኣለው እዚ ዘለዎ ኣብንጊዜን ተቐቢሉ",
    "so": "Salaam aldiin maalin wanaagsan suuqa ayaan tagnay waxaan soo iibsannay hilib iyo yaanyo",
    "en": "Welcome back to the show today we are talking about the market and how prices changed",
}

# A 400 ms pause every few words, so the caption builder sees real boundaries.
_PAUSE_EVERY = 4
_PAUSE_MS = 450


class DryRunStt:
    """Returns a deterministic transcript with word timings. No network, no key."""

    def __init__(self) -> None:
        self.capabilities = Capabilities(
            name="dryrun",
            word_timestamps=True,
            confidence=True,
            punctuation=False,  # like Addis Scribe: no punctuation, ever
            max_seconds=180,
            max_bytes=25 * 1024 * 1024,
            concurrency=1,
        )
        # A fixed confidence per word so the heatmap has something to draw.
        self._confidence = 0.87

    def supports(self, language: str) -> bool:
        return language in _SAMPLES

    def transcribe(self, audio: bytes, language: str | None, *, request_id: str, timeout_s: float = 300.0) -> Transcript:
        lang = language or "en"
        if lang not in _SAMPLES:
            raise ValueError(f"dryrun has no sample for {lang}")
        text = _SAMPLES[lang]
        words = self._timings(text, duration_ms=max(1_000, len(audio) * 8))
        return Transcript(
            text=text,
            words=words,
            language=lang,
            detected_language=lang,
            audio_seconds=max(1.0, len(audio) * 8 / 1000),
            provider="dryrun",
            model="dryrun-v1",
        )

    def _timings(self, text: str, duration_ms: int) -> list[Word]:
        tokens = text.split()
        # Distribute the duration, inserting pauses every _PAUSE_EVERY words.
        base = duration_ms / max(1, len(tokens) + len(tokens) // _PAUSE_EVERY)
        cursor = 0
        words: list[Word] = []
        for i, token in enumerate(tokens):
            start = cursor
            end = start + int(base)
            words.append(Word(text=token, start_ms=start, end_ms=end, confidence=self._confidence, index=i))
            cursor = end + (_PAUSE_MS if (i + 1) % _PAUSE_EVERY == 0 else 0)
        return words


class DryRunTranslation:
    """Marks each word so redistribution is observable in tests.

    Output is the input with a language tag prefix per sentence, which lets a test
    assert that the translation actually happened and that the fragments landed on
    the right captions.
    """

    def __init__(self, *, target: str = "en") -> None:
        self.capabilities = Capabilities(
            name="dryrun",
            word_timestamps=False,
            confidence=False,
            punctuation=True,
            max_seconds=0,
            max_bytes=0,
            concurrency=1,
        )
        self.target = target

    def supports(self, source: str, target: str) -> bool:
        return source != target

    def translate(self, text: str, source: str, target: str, *, timeout_s: float = 60.0) -> str:
        if not text.strip():
            return ""
        return f"[{target}] {text}"
