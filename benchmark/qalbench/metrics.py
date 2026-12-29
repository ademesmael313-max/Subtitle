"""Scoring: word error rate, timestamp accuracy and derived cost metrics.

All metrics are computed per clip and then aggregated two ways, because they
answer different questions:

* **pooled** WER (total errors / total reference tokens) is the number you
  would quote for "accuracy on this language".
* **macro** averages (mean of per-clip values) show consistency: a provider
  that is excellent on 90 % of clips and unusable on the rest has a good
  pooled score and a bad macro score.

Timestamp metrics only exist when the reference has timestamps.  When the
reference is segment-level, the harness reports segment-boundary error and
speech-time coverage and labels the evidence weaker instead of inventing
word-level numbers.
"""

from __future__ import annotations

import statistics

from dataclasses import dataclass, field

from .alignment import paired_indices
from .cost import cost_per_thousand_correct_words
from .manifest import Clip
from .normalize import RELAXED, STRICT, normalize_text, tokenize

DEFAULT_BOUNDARY_TOLERANCE_MS = 300.0
LOW_CONFIDENCE_THRESHOLD = 0.5


@dataclass
class HypothesisWord:
    text: str
    start: float | None = None
    end: float | None = None
    confidence: float | None = None


@dataclass
class Hypothesis:
    text: str
    words: list[HypothesisWord] = field(default_factory=list)


@dataclass
class ClipScore:
    clip_id: str
    language: str
    provider: str
    model: str
    audio_seconds: float
    billed_seconds: float
    latency_ms: float | None
    ref_tokens: int
    hyp_tokens: int
    hits: int
    substitutions: int
    deletions: int
    insertions: int
    wer: float
    relaxed_wer: float
    relaxed_errors: int
    relaxed_ref_tokens: int
    cer: float
    relaxed_cer: float
    timestamp_source: str  # "words" | "segments" | "none"
    start_mae_ms: float | None = None
    end_mae_ms: float | None = None
    median_start_error_ms: float | None = None
    start_p95_ms: float | None = None
    end_p95_ms: float | None = None
    boundary_f1: float | None = None
    boundary_precision: float | None = None
    boundary_recall: float | None = None
    speech_coverage: float | None = None
    speech_precision: float | None = None
    confidence_mean: float | None = None
    low_confidence_ratio: float | None = None
    cost_usd: float = 0.0
    cost_per_1k_correct_words: float | None = None
    notes: list[str] = field(default_factory=list)

    def to_dict(self) -> dict:
        return self.__dict__.copy()


@dataclass
class Summary:
    language: str
    provider: str
    model: str
    clips: int
    audio_seconds: float
    pooled_wer: float
    macro_wer: float
    pooled_relaxed_wer: float
    pooled_cer: float
    timestamp_source: str
    start_mae_ms: float | None
    end_mae_ms: float | None
    median_start_error_ms: float | None
    boundary_f1: float | None
    speech_coverage: float | None
    confidence_mean: float | None
    low_confidence_ratio: float | None
    cost_usd: float
    cost_per_minute: float
    cost_per_1k_correct_words: float | None
    latency_p50_ms: float | None

    def to_dict(self) -> dict:
        return self.__dict__.copy()


def _percentile(values: list[float], pct: float) -> float | None:
    if not values:
        return None
    ordered = sorted(values)
    if len(ordered) == 1:
        return ordered[0]
    rank = (len(ordered) - 1) * pct / 100.0
    low = int(rank)
    high = min(low + 1, len(ordered) - 1)
    weight = rank - low
    return ordered[low] * (1 - weight) + ordered[high] * weight


def _merge_intervals(intervals: list[tuple[float, float]]) -> list[tuple[float, float]]:
    if not intervals:
        return []
    ordered = sorted(intervals)
    merged = [ordered[0]]
    for start, end in ordered[1:]:
        last_start, last_end = merged[-1]
        if start <= last_end:
            merged[-1] = (last_start, max(last_end, end))
        else:
            merged.append((start, end))
    return merged


def _total_length(intervals: list[tuple[float, float]]) -> float:
    return sum(end - start for start, end in intervals)


def _intersection(a: list[tuple[float, float]], b: list[tuple[float, float]]) -> float:
    merged_a, merged_b = _merge_intervals(a), _merge_intervals(b)
    i = j = 0
    total = 0.0
    while i < len(merged_a) and j < len(merged_b):
        start = max(merged_a[i][0], merged_b[j][0])
        end = min(merged_a[i][1], merged_b[j][1])
        if end > start:
            total += end - start
        if merged_a[i][1] < merged_b[j][1]:
            i += 1
        else:
            j += 1
    return total


def _hypothesis_intervals(words: list[HypothesisWord]) -> list[tuple[float, float]]:
    return [(w.start, w.end) for w in words if w.start is not None and w.end is not None and w.end > w.start]


def score_clip(
    clip: Clip,
    hypothesis: Hypothesis,
    *,
    provider: str,
    model: str,
    latency_ms: float | None = None,
    billed_seconds: float | None = None,
    cost_usd: float = 0.0,
    tolerance_ms: float = DEFAULT_BOUNDARY_TOLERANCE_MS,
) -> ClipScore:
    """Score one clip.  ``hypothesis`` is what the provider returned."""
    from .alignment import align

    language = clip.language
    ref_strict = tokenize(clip.reference.text, language, STRICT)
    hyp_strict = tokenize(hypothesis.text, language, STRICT)
    alignment = align(ref_strict, hyp_strict)

    ref_relaxed = tokenize(clip.reference.text, language, RELAXED)
    hyp_relaxed = tokenize(hypothesis.text, language, RELAXED)
    relaxed_alignment = align(ref_relaxed, hyp_relaxed)
    relaxed_wer = relaxed_alignment.error_rate

    ref_chars = list(normalize_text(clip.reference.text, language, STRICT))
    hyp_chars = list(normalize_text(hypothesis.text, language, STRICT))
    cer = align(ref_chars, hyp_chars).error_rate
    relaxed_cer = align(
        list(normalize_text(clip.reference.text, language, RELAXED)),
        list(normalize_text(hypothesis.text, language, RELAXED)),
    ).error_rate

    score = ClipScore(
        clip_id=clip.id,
        language=language,
        provider=provider,
        model=model,
        audio_seconds=clip.duration_s,
        billed_seconds=billed_seconds if billed_seconds is not None else clip.duration_s,
        latency_ms=latency_ms,
        ref_tokens=len(ref_strict),
        hyp_tokens=len(hyp_strict),
        hits=alignment.hits,
        substitutions=alignment.substitutions,
        deletions=alignment.deletions,
        insertions=alignment.insertions,
        wer=alignment.error_rate,
        relaxed_wer=relaxed_wer,
        relaxed_errors=relaxed_alignment.errors,
        relaxed_ref_tokens=len(ref_relaxed),
        cer=cer,
        relaxed_cer=relaxed_cer,
        timestamp_source="none",
        cost_usd=cost_usd,
        cost_per_1k_correct_words=cost_per_thousand_correct_words(cost_usd, alignment.hits),
    )

    notes: list[str] = []
    if clip.reference.kind == "words" and clip.reference.words:
        _score_word_timestamps(score, clip, hypothesis, alignment, tolerance_ms, notes)
    elif clip.reference.kind == "segments" and clip.reference.segments:
        _score_segment_timestamps(score, clip, hypothesis, tolerance_ms, notes)
    else:  # pragma: no cover - manifest validation prevents this
        notes.append("reference has no timestamps")

    confidences = [
        w.confidence for w in hypothesis.words if w.confidence is not None
    ]
    if confidences:
        score.confidence_mean = sum(confidences) / len(confidences)
        score.low_confidence_ratio = sum(
            1 for c in confidences if c < LOW_CONFIDENCE_THRESHOLD
        ) / len(confidences)
    score.notes = notes
    return score


def _score_word_timestamps(
    score: ClipScore,
    clip: Clip,
    hypothesis: Hypothesis,
    alignment,
    tolerance_ms: float,
    notes: list[str],
) -> None:
    if not hypothesis.words:
        notes.append("provider returned no word timestamps")
        return
    if not clip.reference.has_word_timestamps:
        notes.append("reference words lack timestamps; falling back to segment metrics")
        return
    score.timestamp_source = "words"
    tolerance_s = tolerance_ms / 1000.0
    ref_words = clip.reference.words
    hyp_words = hypothesis.words

    start_deltas: list[float] = []
    end_deltas: list[float] = []
    true_positives = 0
    false_positives = 0
    false_negatives = 0
    matched_ref_indices: set[int] = set()

    for ref_index, hyp_index in paired_indices(alignment):
        if ref_index >= len(ref_words) or hyp_index >= len(hyp_words):
            continue
        ref_word, hyp_word = ref_words[ref_index], hyp_words[hyp_index]
        if ref_word.start is None or ref_word.end is None:
            continue
        matched_ref_indices.add(ref_index)
        if hyp_word.start is None or hyp_word.end is None:
            false_negatives += 1
            continue
        start_delta = abs(hyp_word.start - ref_word.start)
        end_delta = abs(hyp_word.end - ref_word.end)
        start_deltas.append(start_delta)
        end_deltas.append(end_delta)
        if start_delta <= tolerance_s and end_delta <= tolerance_s:
            true_positives += 1
        else:
            false_positives += 1

    # Reference words with timestamps that the hypothesis never produced.
    for index, ref_word in enumerate(ref_words):
        if ref_word.start is None or ref_word.end is None:
            continue
        if index not in matched_ref_indices:
            false_negatives += 1
    # Hypothesis words with timestamps that match nothing (spurious timing).
    matched_hyp = {h for _, h in paired_indices(alignment)}
    for index, hyp_word in enumerate(hyp_words):
        if index in matched_hyp:
            continue
        if hyp_word.start is not None and hyp_word.end is not None:
            false_positives += 1

    score.start_mae_ms = 1000 * (sum(start_deltas) / len(start_deltas)) if start_deltas else None
    score.median_start_error_ms = 1000 * statistics.median(start_deltas) if start_deltas else None
    score.end_mae_ms = 1000 * (sum(end_deltas) / len(end_deltas)) if end_deltas else None
    score.start_p95_ms = 1000 * _percentile(start_deltas, 95) if start_deltas else None
    score.end_p95_ms = 1000 * _percentile(end_deltas, 95) if end_deltas else None
    precision = true_positives / (true_positives + false_positives) if (true_positives + false_positives) else 0.0
    recall = true_positives / (true_positives + false_negatives) if (true_positives + false_negatives) else 0.0
    score.boundary_precision = precision
    score.boundary_recall = recall
    score.boundary_f1 = (2 * precision * recall / (precision + recall)) if (precision + recall) else 0.0


def _score_segment_timestamps(
    score: ClipScore,
    clip: Clip,
    hypothesis: Hypothesis,
    tolerance_ms: float,
    notes: list[str],
) -> None:
    if not hypothesis.words:
        notes.append("provider returned no word timestamps")
        return
    score.timestamp_source = "segments"
    ref_intervals = [(s.start, s.end) for s in clip.reference.segments]
    hyp_intervals = _hypothesis_intervals(hypothesis.words)
    if not hyp_intervals:
        notes.append("hypothesis has no usable word intervals")
        return
    ref_length = _total_length(_merge_intervals(ref_intervals))
    hyp_length = _total_length(_merge_intervals(hyp_intervals))
    overlap = _intersection(ref_intervals, hyp_intervals)
    score.speech_coverage = overlap / ref_length if ref_length else None
    score.speech_precision = overlap / hyp_length if hyp_length else None

    boundary_errors: list[float] = []
    for segment in clip.reference.segments:
        overlapping = [
            w for w in hypothesis.words
            if w.start is not None and w.end is not None and w.end > segment.start and w.start < segment.end
        ]
        if not overlapping:
            continue
        boundary_errors.append(abs(overlapping[0].start - segment.start))
        boundary_errors.append(abs(overlapping[-1].end - segment.end))
    if boundary_errors:
        score.start_mae_ms = 1000 * (sum(boundary_errors) / len(boundary_errors))
        score.start_p95_ms = 1000 * _percentile(boundary_errors, 95)
        score.end_mae_ms = score.start_mae_ms
        score.end_p95_ms = score.start_p95_ms
    notes.append("segment-level reference: timestamp evidence is weaker than word-level")


def _mean(values: list[float]) -> float | None:
    return sum(values) / len(values) if values else None


def aggregate(scores: list[ClipScore], *, language: str, provider: str, model: str) -> Summary:
    subset = [s for s in scores if s.language == language and s.provider == provider and s.model == model]
    if not subset:
        raise ValueError(f"no scores for {language}/{provider}/{model}")
    total_ref = sum(s.ref_tokens for s in subset)
    total_errors = sum(s.substitutions + s.deletions + s.insertions for s in subset)
    total_ref_relaxed = sum(s.relaxed_ref_tokens for s in subset)
    total_errors_relaxed = sum(s.relaxed_errors for s in subset)
    total_hits = sum(s.hits for s in subset)
    total_cost = sum(s.cost_usd for s in subset)
    total_audio = sum(s.audio_seconds for s in subset)
    word_level = [s for s in subset if s.timestamp_source == "words"]
    segment_level = [s for s in subset if s.timestamp_source == "segments"]
    if word_level:
        timestamp_source = "words"
    elif segment_level:
        timestamp_source = "segments"
    else:
        timestamp_source = "none"
    return Summary(
        language=language,
        provider=provider,
        model=model,
        clips=len(subset),
        audio_seconds=total_audio,
        pooled_wer=total_errors / total_ref if total_ref else 0.0,
        macro_wer=_mean([s.wer for s in subset]) or 0.0,
        pooled_relaxed_wer=total_errors_relaxed / total_ref if total_ref else 0.0,
        pooled_cer=_mean([s.cer for s in subset]) or 0.0,
        timestamp_source=timestamp_source,
        start_mae_ms=_mean([s.start_mae_ms for s in subset if s.start_mae_ms is not None]),
        median_start_error_ms=statistics.median(
            [s.median_start_error_ms for s in subset if s.median_start_error_ms is not None]
        )
        if any(s.median_start_error_ms is not None for s in subset)
        else None,
        end_mae_ms=_mean([s.end_mae_ms for s in subset if s.end_mae_ms is not None]),
        boundary_f1=_mean([s.boundary_f1 for s in subset if s.boundary_f1 is not None]),
        speech_coverage=_mean([s.speech_coverage for s in subset if s.speech_coverage is not None]),
        confidence_mean=_mean([s.confidence_mean for s in subset if s.confidence_mean is not None]),
        low_confidence_ratio=_mean([s.low_confidence_ratio for s in subset if s.low_confidence_ratio is not None]),
        cost_usd=total_cost,
        cost_per_minute=(total_cost / (total_audio / 60.0)) if total_audio else 0.0,
        cost_per_1k_correct_words=cost_per_thousand_correct_words(total_cost, total_hits),
        latency_p50_ms=_percentile([s.latency_ms for s in subset if s.latency_ms is not None], 50),
    )


def summarize_all(scores: list[ClipScore]) -> list[Summary]:
    keys = sorted({(s.language, s.provider, s.model) for s in scores})
    return [aggregate(scores, language=k[0], provider=k[1], model=k[2]) for k in keys]
