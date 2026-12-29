"""Benchmark execution with a resumable on-disk cache.

Every (provider, model, clip) attempt is written as its own JSON file before
the next one starts, so a run can be interrupted, resumed and audited.  A
failed provider records an ``error`` record and the run continues; one bad key
must never cost you the other four providers' results.
"""

from __future__ import annotations

import json
import os
import tempfile
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path

from .cost import price_card
from .manifest import Clip, Manifest, load_manifest
from .metrics import ClipScore, Hypothesis, HypothesisWord, score_clip, summarize_all
from .providers import ProviderError, build_provider, default_models, provider_names

RECORD_VERSION = 1
STATUS_OK = "ok"
STATUS_SKIPPED = "skipped"
STATUS_ERROR = "error"


@dataclass
class RunOptions:
    providers: list[str]
    models: dict[str, str] | None = None
    split: str = "dev"
    force: bool = False
    tolerance_ms: float = 300.0
    languages: list[str] | None = None
    sleep_s: float = 0.0
    provider_options: dict[str, dict] | None = None

    def model_for(self, provider: str) -> str:
        if self.models and provider in self.models:
            return self.models[provider]
        return default_models().get(provider, [""])[0]


def _now() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


def _atomic_write(path: Path, payload: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    fd, tmp = tempfile.mkstemp(dir=str(path.parent), suffix=".tmp")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as handle:
            json.dump(payload, handle, ensure_ascii=False, indent=2)
        os.replace(tmp, path)
    finally:
        if os.path.exists(tmp):
            os.unlink(tmp)


def record_path(out_dir: Path, provider: str, model: str, clip_id: str) -> Path:
    """Where one attempt is cached.  Delete this directory to re-query providers."""
    return out_dir / "cache" / f"{provider}__{model}" / f"{clip_id}.json"


def _select_clips(manifest: Manifest, options: RunOptions) -> list[Clip]:
    clips = manifest.for_split(options.split)
    if options.languages:
        wanted = set(options.languages)
        clips = [c for c in clips if c.language in wanted]
    return clips


def run_benchmark(
    manifest_path: str | Path,
    out_dir: str | Path,
    options: RunOptions,
) -> dict:
    """Run (or resume) the benchmark and return a summary of the run."""
    manifest = load_manifest(manifest_path)
    out = Path(out_dir)
    clips = _select_clips(manifest, options)
    if not clips:
        raise SystemExit(f"no clips match split={options.split!r} languages={options.languages}")
    unknown = [p for p in options.providers if p not in provider_names()]
    if unknown:
        raise SystemExit(f"unknown provider(s): {', '.join(unknown)}; known: {', '.join(provider_names())}")

    provider_cache: dict[tuple[str, str], object] = {}
    counts = {STATUS_OK: 0, STATUS_SKIPPED: 0, STATUS_ERROR: 0, "cached": 0}
    started = datetime.now(timezone.utc)
    for provider_name in options.providers:
        model = options.model_for(provider_name)
        key = (provider_name, model)
        if key not in provider_cache:
            provider_cache[key] = build_provider(
                provider_name, model, **(options.provider_options or {}).get(provider_name, {})
            )
        provider = provider_cache[key]
        for clip in clips:
            path = record_path(out, provider_name, model, clip.id)
            if path.exists() and not options.force:
                counts["cached"] += 1
                continue
            record: dict = {
                "version": RECORD_VERSION,
                "provider": provider_name,
                "model": model,
                "clip_id": clip.id,
                "language": clip.language,
                "started_at": _now(),
            }
            supported, reason = provider.supports(clip.language)
            if not supported:
                record.update(status=STATUS_SKIPPED, reason=reason)
                counts[STATUS_SKIPPED] += 1
                _atomic_write(path, record)
                continue
            try:
                result = provider.transcribe(clip)
            except ProviderError as exc:
                record.update(status=STATUS_ERROR, reason=str(exc))
                counts[STATUS_ERROR] += 1
                _atomic_write(path, record)
                continue
            except Exception as exc:  # noqa: BLE001 - a provider bug must not abort the run
                record.update(status=STATUS_ERROR, reason=f"{type(exc).__name__}: {exc}")
                counts[STATUS_ERROR] += 1
                _atomic_write(path, record)
                continue
            record.update(
                status=STATUS_OK,
                result=result.to_dict(),
                finished_at=_now(),
            )
            counts[STATUS_OK] += 1
            _atomic_write(path, record)
            if options.sleep_s:
                import time

                time.sleep(options.sleep_s)
    finished = datetime.now(timezone.utc)
    summary = {
        "manifest": str(manifest_path),
        "out_dir": str(out),
        "split": options.split,
        "providers": options.providers,
        "models": {p: options.model_for(p) for p in options.providers},
        "clips": len(clips),
        "counts": counts,
        "started_at": started.isoformat(timespec="seconds"),
        "finished_at": finished.isoformat(timespec="seconds"),
        "duration_s": round((finished - started).total_seconds(), 1),
    }
    _atomic_write(out / "run.json", summary)
    return summary


def load_records(out_dir: str | Path) -> list[dict]:
    base = Path(out_dir)
    # "cache" is the current layout; "raw" is accepted for older runs.
    roots = [base / "cache", base / "raw"]
    records: list[dict] = []
    for root in roots:
        if not root.exists():
            continue
        for path in sorted(root.glob("*/*.json")):
            try:
                records.append(json.loads(path.read_text(encoding="utf-8")))
            except json.JSONDecodeError:
                continue
    return records


def score_run(
    manifest_path: str | Path,
    out_dir: str | Path,
    *,
    tolerance_ms: float = 300.0,
) -> tuple[list[ClipScore], list[dict]]:
    """Score every successful record; returns (scores, skipped_or_failed)."""
    manifest = load_manifest(manifest_path, allow_missing_audio=True)
    clips = {c.id: c for c in manifest.clips}
    scores: list[ClipScore] = []
    problems: list[dict] = []
    for record in load_records(out_dir):
        clip = clips.get(record.get("clip_id"))
        if clip is None:
            continue
        if record.get("status") != STATUS_OK:
            problems.append(record)
            continue
        result = record.get("result") or {}
        hypothesis = Hypothesis(
            text=str(result.get("text", "")),
            words=[
                HypothesisWord(
                    text=str(w.get("text", "")),
                    start=_float_or_none(w.get("start")),
                    end=_float_or_none(w.get("end")),
                    confidence=_float_or_none(w.get("confidence")),
                )
                for w in result.get("words", [])
            ],
        )
        provider = record.get("provider", "")
        model = record.get("model", "")
        card = price_card(provider, model)
        cost = result.get("cost_usd")
        if cost is None:
            # Character-priced providers (Addis) need the observed output length.
            cost = card.cost(clip.duration_s, output_chars=len(str(result.get("text", "")))) if card else 0.0
            if cost is None:
                cost = 0.0
        scores.append(
            score_clip(
                clip,
                hypothesis,
                provider=provider,
                model=model,
                latency_ms=_float_or_none(result.get("latency_ms")),
                billed_seconds=_float_or_none(result.get("billed_seconds")),
                cost_usd=float(cost),
                tolerance_ms=tolerance_ms,
            )
        )
    return scores, problems


def write_scores(manifest_path: str | Path, out_dir: str | Path, *, tolerance_ms: float = 300.0) -> dict:
    scores, problems = score_run(manifest_path, out_dir, tolerance_ms=tolerance_ms)
    out = Path(out_dir)
    summaries = summarize_all(scores)
    payload = {
        "clips": [s.to_dict() for s in scores],
        "summaries": [s.to_dict() for s in summaries],
        "problems": problems,
    }
    _atomic_write(out / "scores.json", payload)
    # CSVs are written on every score so a rerun always leaves a diffable artefact.
    from .exports import write_per_clip_csv, write_summary_csv

    write_per_clip_csv(out / "per-clip.csv", scores)
    write_summary_csv(out / "summary.csv", summaries)
    return payload


def _float_or_none(value) -> float | None:
    try:
        return float(value)
    except (TypeError, ValueError):
        return None
