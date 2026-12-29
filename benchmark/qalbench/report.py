"""Markdown report generation.

The report is the artefact a human (and a product decision) is based on, so it
prints evidence strength next to every number: how many clips, how many
minutes, whether timestamps were word-level or segment-level, and the date each
price was read.  A number without its evidence is not allowed to look precise.
"""

from __future__ import annotations

from pathlib import Path

from .cost import PRICE_CARDS
from .languages import LANGUAGES
from .manifest import Manifest, load_manifest
from .metrics import Summary

COLUMNS = (
    ("Provider", "provider"),
    ("Model", "model"),
    ("Clips", "clips"),
    ("Audio min", None),
    ("WER", "pooled_wer"),
    ("WER relaxed", "pooled_relaxed_wer"),
    ("CER", "pooled_cer"),
    ("Boundary F1", "boundary_f1"),
    ("Start MAE ms", "start_mae_ms"),
    ("Median start ms", "median_start_error_ms"),
    ("Confidence", "confidence_mean"),
    ("Low-conf words", "low_confidence_ratio"),
    ("Cost/min", "cost_per_minute"),
    ("Cost/1k correct", "cost_per_1k_correct_words"),
    ("p50 latency ms", "latency_p50_ms"),
)


def _fmt(value, kind: str | None) -> str:
    if value is None:
        return "n/a"
    if kind is None:
        return f"{value:.1f}"
    if kind in ("pooled_wer", "pooled_relaxed_wer", "pooled_cer", "boundary_f1",
                "speech_coverage", "low_confidence_ratio"):
        return f"{value:.3f}"
    if kind == "confidence_mean":
        return f"{value:.2f}"
    if kind in ("start_mae_ms", "end_mae_ms", "median_start_error_ms", "latency_p50_ms"):
        return f"{value:.0f}"
    if kind in ("cost_per_minute", "cost_per_1k_correct_words"):
        return f"${value:.4f}"
    return str(value)


def _cell(summary: Summary, key: str | None) -> str:
    if key is None:
        return f"{summary.audio_seconds / 60.0:.1f}"
    return _fmt(getattr(summary, key), key)


def render_report(
    manifest: Manifest,
    summaries: list[Summary],
    *,
    run_info: dict | None = None,
    recommendation: str = "",
) -> str:
    lines: list[str] = []
    lines.append("# Qal STT benchmark report")
    lines.append("")
    lines.append(f"Generated: {run_info.get('finished_at', 'unknown') if run_info else 'unknown'}")
    lines.append("")
    lines.append("## Dataset")
    lines.append("")
    lines.append("| Language | Clips | Minutes | Word-level refs | Speakers |")
    lines.append("| --- | --- | --- | --- | --- |")
    for code in manifest.languages:
        clips = manifest.for_language(code)
        minutes = sum(c.duration_s for c in clips) / 60.0
        word_refs = sum(1 for c in clips if c.reference.kind == "words")
        speakers = sum(c.speakers or 0 for c in clips)
        lines.append(
            f"| {LANGUAGES[code].name} ({code}) | {len(clips)} | {minutes:.1f} | {word_refs} | {speakers or 'n/a'} |"
        )
    lines.append("")
    lines.append(
        "Metrics: **WER** is pooled (total errors / total reference tokens) on the strict "
        "normalization; **WER relaxed** additionally folds numbers and Amharic homophone "
        "glyphs. **Boundary F1** counts a word correct only when both its start and end are "
        "within the tolerance (default 300 ms)."
    )
    lines.append("")

    for code in manifest.languages:
        language_summaries = [s for s in summaries if s.language == code]
        if not language_summaries:
            continue
        lines.append(f"## {LANGUAGES[code].name} ({code})")
        lines.append("")
        header = "| " + " | ".join(name for name, _ in COLUMNS) + " |"
        divider = "| " + " | ".join("---" for _ in COLUMNS) + " |"
        lines.append(header)
        lines.append(divider)
        for summary in sorted(language_summaries, key=lambda s: (s.pooled_wer, s.cost_per_minute)):
            cells = [_cell(summary, key) for _, key in COLUMNS]
            lines.append("| " + " | ".join(cells) + " |")
        lines.append("")
        sources = {s.timestamp_source for s in language_summaries}
        if sources == {"segments"}:
            lines.append(
                "> Timestamp evidence is **segment-level** for this language. Treat boundary "
                "numbers as directional, not as a shipping gate."
            )
            lines.append("")
        if sources == {"none"}:
            lines.append(
                "> No timestamps were returned. This candidate cannot drive the editor's "
                "timeline and is not eligible for recommendation."
            )
            lines.append("")

    lines.append("## Prices used")
    lines.append("")
    lines.append("| Provider | Model | Rate | Billing unit | Checked | Source |")
    lines.append("| --- | --- | --- | --- | --- | --- |")
    for card in PRICE_CARDS.values():
        if card.local_per_1k_output_chars is not None:
            rate = (
                f"{card.local_per_1k_output_chars} {card.currency} / 1k output chars "
                f"(fx {card.fx_to_usd} USD/{card.currency}, placeholder)"
            )
        elif card.usd_per_audio_minute is None:
            rate = "unpriced (blocked by the price gate)"
        else:
            rate = f"${card.usd_per_audio_minute:.4f} / audio minute"
        lines.append(
            f"| {card.provider} | {card.model} | {rate} | {card.billing_unit} | "
            f"{card.checked_on} | {card.source_url} |"
        )
    lines.append("")
    lines.append(
        "Prices are dated inputs, not facts. Re-check them before any purchase decision; "
        "the ledger in production reads prices from the server, never from the app."
    )
    lines.append("")
    lines.append("## What each provider can support in the editor")
    lines.append("")
    lines.append(
        "These are documented capabilities, not measurements. They decide which editor "
        "features a provider can drive: punctuation feeds smart line breaks, per-word "
        "confidence feeds the confidence heatmap, word timestamps feed the timeline."
    )
    lines.append("")
    lines.append("| Provider | Model | Punctuation | Word confidence | Word timestamps |")
    lines.append("| --- | --- | --- | --- | --- |")
    from .providers import build_provider, default_models

    for name in sorted(default_models()):
        provider = build_provider(name, default_models()[name][0])
        caps = provider.capabilities()
        lines.append(
            f"| {name} | {provider.model} | {'yes' if caps['punctuation'] else 'no'} | "
            f"{'yes' if caps['word_confidence'] else 'no'} | "
            f"{'yes' if caps['word_timestamps'] else 'no'} |"
        )
    lines.append("")
    if recommendation:
        lines.append("## Recommendation")
        lines.append("")
        lines.append(recommendation)
        lines.append("")
    return "\n".join(lines)


def write_report(path: str | Path, content: str) -> None:
    target = Path(path)
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content, encoding="utf-8")
