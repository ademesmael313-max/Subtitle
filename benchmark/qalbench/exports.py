"""CSV exports: one row per clip attempt, one row per language/provider summary.

The markdown report is for reading; the CSVs are for diffing runs, feeding a
spreadsheet, or checking a single clip by hand.
"""

from __future__ import annotations

import csv
from pathlib import Path

from .metrics import ClipScore, Summary

PER_CLIP_COLUMNS = [
    "clip_id",
    "language",
    "provider",
    "model",
    "audio_seconds",
    "latency_ms",
    "ref_tokens",
    "hyp_tokens",
    "hits",
    "substitutions",
    "deletions",
    "insertions",
    "wer",
    "relaxed_wer",
    "cer",
    "relaxed_cer",
    "timestamp_source",
    "start_mae_ms",
    "median_start_error_ms",
    "end_mae_ms",
    "start_p95_ms",
    "end_p95_ms",
    "boundary_f1",
    "boundary_precision",
    "boundary_recall",
    "speech_coverage",
    "speech_precision",
    "confidence_mean",
    "low_confidence_ratio",
    "cost_usd",
    "cost_per_1k_correct_words",
    "notes",
]

SUMMARY_COLUMNS = [
    "language",
    "provider",
    "model",
    "clips",
    "audio_seconds",
    "pooled_wer",
    "macro_wer",
    "pooled_relaxed_wer",
    "pooled_cer",
    "timestamp_source",
    "start_mae_ms",
    "median_start_error_ms",
    "end_mae_ms",
    "boundary_f1",
    "speech_coverage",
    "confidence_mean",
    "low_confidence_ratio",
    "cost_usd",
    "cost_per_minute",
    "cost_per_1k_correct_words",
    "latency_p50_ms",
]


def _row(record, columns: list[str]) -> dict:
    row = {}
    for column in columns:
        value = record.get(column)
        if isinstance(value, list):
            value = " | ".join(str(item) for item in value)
        row[column] = "" if value is None else value
    return row


def write_per_clip_csv(path: str | Path, scores: list[ClipScore]) -> None:
    target = Path(path)
    target.parent.mkdir(parents=True, exist_ok=True)
    with target.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=PER_CLIP_COLUMNS)
        writer.writeheader()
        for score in sorted(scores, key=lambda s: (s.language, s.provider, s.model, s.clip_id)):
            writer.writerow(_row(score.to_dict(), PER_CLIP_COLUMNS))


def write_summary_csv(path: str | Path, summaries: list[Summary]) -> None:
    target = Path(path)
    target.parent.mkdir(parents=True, exist_ok=True)
    with target.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=SUMMARY_COLUMNS)
        writer.writeheader()
        for summary in sorted(summaries, key=lambda s: (s.language, s.pooled_wer, s.cost_per_minute)):
            writer.writerow(_row(summary.to_dict(), SUMMARY_COLUMNS))


__all__ = ["PER_CLIP_COLUMNS", "SUMMARY_COLUMNS", "write_per_clip_csv", "write_summary_csv"]
