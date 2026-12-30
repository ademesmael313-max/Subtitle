"""Build captions from word timestamps.

The whole point of this module is that it never depends on punctuation. Some
providers (Addis Scribe, for one) return transcripts with no punctuation at all,
so sentence-shaped splitting is impossible and a punctuation-driven implementation
would silently produce one caption for the entire clip. Instead we split on:

* **pauses** — a gap between two words larger than ``pause_split_ms`` is a natural
  boundary and is the primary signal;
* **length** — a caption may not exceed ``max_chars`` or ``max_lines``;
* **reading speed** — a caption must stay on screen long enough to be read
  (``chars / max_cps``), and if the audio leaves a following gap we extend into it
  rather than forcing an early break.

Punctuation is used only as a *tie-breaker* when a provider happens to return it
(``prefer_punctuation=True``); with punctuation absent the output is identical in
shape, which is the requirement.

Limits default to the same numbers the editor warns on
(``core/model/.../Warnings.kt``), so a freshly built caption does not immediately
trip the editor's own readability warnings.
"""

from __future__ import annotations

import math
from dataclasses import dataclass, field

# Mirrors ScriptLimits in core/model/src/main/java/com/qal/model/Warnings.kt.
LATIN = "latin"
ETHIOPIC = "ethiopic"


@dataclass(frozen=True)
class CaptionLimits:
    """How a caption may be shaped. One set per script."""

    max_chars: int
    max_lines: int
    max_cps: float
    min_duration_ms: int
    max_duration_ms: int
    pause_split_ms: int

    @property
    def min_words(self) -> int:
        return 1


# Latin: 17 cps / 32 chars / 2 lines / 600 ms. Ethiopic: 12 cps / 22 chars / 2 lines / 700 ms.
LIMITS = {
    LATIN: CaptionLimits(32, 2, 17.0, 600, 7_000, 400),
    ETHIOPIC: CaptionLimits(22, 2, 12.0, 700, 7_000, 400),
}

# A pause shorter than this is treated as a phrase boundary only when the caption
# is already readable; it keeps captions from running long in fast speech.
PHRASE_PAUSE_MS = 180
# How far a short caption may be extended into the following silence.
MAX_EXTENSION_MS = 1_200
# Keep this much silence before the next caption so subtitles do not touch.
GAP_PAD_MS = 40


@dataclass
class Word:
    text: str
    start_ms: int
    end_ms: int
    confidence: float | None = None
    index: int = 0


@dataclass
class Caption:
    text: str
    start_ms: int
    end_ms: int
    words: list[Word] = field(default_factory=list)
    confidence: float | None = None
    source: str = "transcript"
    stale: bool = False
    edited: bool = False

    @property
    def duration_ms(self) -> int:
        return max(0, self.end_ms - self.start_ms)

    def reading_ms(self, limits: CaptionLimits) -> int:
        return int(math.ceil(len(self.text) / limits.max_cps * 1000))


def _clean(words: list[Word], duration_ms: int) -> list[Word]:
    """Drop empties, clamp to non-negative, and order by start time.

    If the provider returned no usable timestamps at all (every word at 0), the
    words are distributed evenly across the clip so the pipeline still yields
    captions instead of collapsing to a single one.
    """
    words = [w for w in words if w.text and w.text.strip()]
    for i, w in enumerate(words):
        w.index = i
        w.end_ms = max(w.end_ms, w.start_ms)
    if not words:
        return []
    if any(w.start_ms > 0 or w.end_ms > 0 for w in words):
        words.sort(key=lambda w: (w.start_ms, w.index))
        for prev, cur in zip(words, words[1:]):
            if cur.start_ms < prev.end_ms:
                cur.start_ms = prev.end_ms  # keep order monotonic; keep the word
        return words
    if duration_ms <= 0:
        return words
    step = duration_ms // len(words)
    for i, w in enumerate(words):
        w.start_ms = i * step
        w.end_ms = (i + 1) * step if i < len(words) - 1 else duration_ms
    return words


def _estimated_lines(text: str, limits: CaptionLimits) -> int:
    if not text:
        return 0
    return max(1, math.ceil(len(text) / limits.max_chars))


def _ends_sentence(text: str) -> bool:
    return text.rstrip().endswith((".", "!", "?", ":", ";", "።", "፣", "፤", "፥"))


def build_captions(
    words: list[Word],
    limits: CaptionLimits,
    duration_ms: int = 0,
    prefer_punctuation: bool = True,
) -> list[Caption]:
    """Group words into readable captions.

    ``prefer_punctuation`` only ever *adds* break opportunities; when the
    transcript has no punctuation the result is unchanged.
    """
    words = _clean(list(words), duration_ms)
    if not words:
        return []

    groups: list[list[Word]] = []
    current: list[Word] = []
    for word in words:
        if not current:
            current.append(word)
            continue
        prev = current[-1]
        gap = word.start_ms - prev.end_ms
        candidate = " ".join(w.text for w in current) + " " + word.text
        duration = word.end_ms - current[0].start_ms

        break_here = False
        if gap >= limits.pause_split_ms:
            break_here = True  # primary signal: a real pause
        elif len(candidate) > limits.max_chars:
            break_here = True  # too long for one caption
        elif _estimated_lines(candidate, limits) > limits.max_lines:
            break_here = True
        elif duration > limits.max_duration_ms:
            break_here = True
        elif gap >= PHRASE_PAUSE_MS and prefer_punctuation and _ends_sentence(prev.text):
            break_here = True  # bonus only when punctuation exists
        elif gap >= PHRASE_PAUSE_MS and _readable(current, limits):
            break_here = True  # phrase boundary, and the caption can already be read

        if break_here:
            groups.append(current)
            current = [word]
        else:
            current.append(word)
    if current:
        groups.append(current)

    captions = [_to_caption(g) for g in groups]
    return _polish(captions, limits, duration_ms)


def _readable(words: list[Word], limits: CaptionLimits) -> bool:
    text = " ".join(w.text for w in words)
    duration = words[-1].end_ms - words[0].start_ms
    return duration >= min(limits.min_duration_ms, int(math.ceil(len(text) / limits.max_cps * 1000)))


def _to_caption(words: list[Word]) -> Caption:
    confidences = [w.confidence for w in words if w.confidence is not None]
    return Caption(
        text=" ".join(w.text for w in words),
        start_ms=words[0].start_ms,
        end_ms=words[-1].end_ms,
        words=list(words),
        confidence=(sum(confidences) / len(confidences)) if len(confidences) == len(words) else None,
    )


def _polish(captions: list[Caption], limits: CaptionLimits, duration_ms: int) -> list[Caption]:
    """Merge fragments too short to read, then extend into following silence."""
    merged = _merge_short(captions, limits)
    return _extend(merged, limits, duration_ms)


def _merge_short(captions: list[Caption], limits: CaptionLimits) -> list[Caption]:
    out: list[Caption] = []
    for caption in captions:
        if out and caption.duration_ms < limits.min_duration_ms:
            prev = out[-1]
            gap = caption.start_ms - prev.end_ms
            if (
                gap <= limits.pause_split_ms
                and len(prev.text) + 1 + len(caption.text) <= limits.max_chars
                and prev.source == caption.source
            ):
                out[-1] = Caption(
                    text=f"{prev.text} {caption.text}",
                    start_ms=prev.start_ms,
                    end_ms=caption.end_ms,
                    words=prev.words + caption.words,
                    confidence=_mean_confidence(prev, caption),
                    source=prev.source,
                )
                continue
        out.append(caption)
    return out


def _mean_confidence(a: Caption, b: Caption) -> float | None:
    if a.confidence is None or b.confidence is None:
        return None
    return (a.confidence + b.confidence) / 2


def _extend(captions: list[Caption], limits: CaptionLimits, duration_ms: int) -> list[Caption]:
    """Give readable captions enough screen time using the silence after them."""
    for i, caption in enumerate(captions):
        needed = max(limits.min_duration_ms, caption.reading_ms(limits))
        if caption.duration_ms >= needed:
            continue
        if i + 1 < len(captions):
            next_start = captions[i + 1].start_ms
        else:
            next_start = duration_ms if duration_ms > caption.end_ms else caption.end_ms + MAX_EXTENSION_MS
        ceiling = next_start - GAP_PAD_MS if next_start > caption.end_ms else caption.end_ms + MAX_EXTENSION_MS
        target = min(caption.end_ms + MAX_EXTENSION_MS, ceiling)
        if target > caption.end_ms:
            caption.end_ms = max(caption.end_ms, min(target, caption.start_ms + needed))
    return captions


def caption_text(caption: Caption) -> str:
    return caption.text
