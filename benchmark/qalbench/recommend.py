"""Per-language recommendation with explicit gates.

Two ranking rules are supported, chosen by ``policy.json``:

``wer_first`` (default)
    Lowest WER wins.  Candidates within ``wer_tie_band`` (default 2 WER points)
    are separated by median timing error, then by cost.  A candidate whose
    median timing error exceeds ``max_median_timing_error_ms`` (default 300 ms)
    is rejected outright — the editor's timeline cannot be built on it.

``weighted``
    The earlier blend of accuracy, timing and cost, kept for comparison.

In both cases the gates are hard: a candidate that does not document the
language, does not return word timestamps, has too little evidence, or has no
verified price is **not** recommended, even if its WER is low.  When nothing
passes, the output says so and names the fallback.
"""

from __future__ import annotations

import json
from dataclasses import dataclass, field
from pathlib import Path

from .languages import LANGUAGES
from .manifest import Manifest, load_manifest
from .metrics import Summary

DEFAULT_POLICY = {
    "rule": "wer_first",
    "wer_tie_band": 0.02,
    "weights": {"wer": 0.5, "boundary_f1": 0.3, "cost": 0.2},
    "gates": {
        "min_clips": 10,
        "min_audio_minutes": 5.0,
        "require_word_timestamps": True,
        "max_median_timing_error_ms": 300.0,
        "max_cost_per_minute_usd": 0.05,
        "max_wer": 0.6,
        "require_known_price": True,
    },
    "boundary_tolerance_ms": 300.0,
}


@dataclass
class Candidate:
    summary: Summary
    score: float = 0.0
    within_tie_band: bool = False
    gate_failures: list[str] = field(default_factory=list)
    evidence: dict = field(default_factory=dict)

    @property
    def eligible(self) -> bool:
        return not self.gate_failures


@dataclass
class LanguageRecommendation:
    language: str
    winner: Candidate | None
    runner_up: Candidate | None
    candidates: list[Candidate]
    status: str  # "recommended" | "insufficient_evidence"
    rationale: str
    rule: str = "wer_first"


def load_policy(path: str | Path | None = None) -> dict:
    if path is None:
        return json.loads(json.dumps(DEFAULT_POLICY))
    policy = json.loads(Path(path).read_text(encoding="utf-8"))
    # Fill in defaults for keys an older policy file does not carry.
    merged = json.loads(json.dumps(DEFAULT_POLICY))
    merged.update(policy)
    merged["gates"] = {**DEFAULT_POLICY["gates"], **policy.get("gates", {})}
    return merged


def _evidence(manifest: Manifest, language: str, summary: Summary) -> dict:
    clips = manifest.for_language(language)
    return {
        "clips_in_language": len(clips),
        "audio_minutes": round(sum(c.duration_s for c in clips) / 60.0, 1),
        "speakers": sum(c.speakers or 0 for c in clips) or None,
        "word_level_refs": sum(1 for c in clips if c.reference.kind == "words"),
        "timestamp_source": summary.timestamp_source,
    }


def _gate(summary: Summary, policy: dict, manifest: Manifest, language: str) -> list[str]:
    gates = policy["gates"]
    failures: list[str] = []
    if summary.clips < gates["min_clips"]:
        failures.append(f"only {summary.clips} clips scored (need {gates['min_clips']})")
    if summary.audio_seconds / 60.0 < gates["min_audio_minutes"]:
        failures.append(
            f"only {summary.audio_seconds / 60.0:.1f} min of audio (need {gates['min_audio_minutes']})"
        )
    if gates["require_word_timestamps"] and summary.timestamp_source != "words":
        failures.append(f"timestamp evidence is {summary.timestamp_source!r}, not word-level")
    if gates.get("require_known_price", True) and summary.cost_per_minute <= 0 and summary.provider != "dryrun":
        failures.append(
            f"no price card for {summary.provider}/{summary.model}; cost is unknown and the "
            "candidate cannot be compared on cost"
        )
    if summary.cost_per_minute > gates["max_cost_per_minute_usd"]:
        failures.append(
            f"cost ${summary.cost_per_minute:.4f}/min exceeds ${gates['max_cost_per_minute_usd']:.4f}"
        )
    if summary.pooled_wer > gates["max_wer"]:
        failures.append(f"WER {summary.pooled_wer:.3f} exceeds {gates['max_wer']}")
    max_timing = gates.get("max_median_timing_error_ms")
    if max_timing is not None:
        if summary.median_start_error_ms is None:
            failures.append("no median timing error could be computed")
        elif summary.median_start_error_ms > max_timing:
            failures.append(
                f"median timing error {summary.median_start_error_ms:.0f} ms exceeds {max_timing:.0f} ms"
            )
    if summary.boundary_f1 is None:
        failures.append("no boundary F1 could be computed")
    return failures


def _rank(candidates: list[Candidate], policy: dict) -> list[Candidate]:
    rule = policy.get("rule", "weighted")
    if rule == "wer_first":
        band = policy.get("wer_tie_band", 0.02)
        best_wer = min(c.summary.pooled_wer for c in candidates)
        tied = [c for c in candidates if c.summary.pooled_wer <= best_wer + band]
        for candidate in tied:
            candidate.within_tie_band = candidate.summary.pooled_wer > best_wer
        tied.sort(
            key=lambda c: (
                c.summary.median_start_error_ms if c.summary.median_start_error_ms is not None else float("inf"),
                c.summary.cost_per_minute,
                c.summary.provider,
            )
        )
        rest = [c for c in candidates if c not in tied]
        rest.sort(key=lambda c: c.summary.pooled_wer)
        return tied + rest
    # weighted rule: keep the historical blend for comparison
    weights = policy["weights"]
    max_cost = max((c.summary.cost_per_minute for c in candidates), default=1.0) or 1.0
    for candidate in candidates:
        accuracy = 1.0 - min(candidate.summary.pooled_wer, 1.0)
        timing = candidate.summary.boundary_f1 or 0.0
        cost = 1.0 - min(candidate.summary.cost_per_minute / max_cost, 1.0)
        candidate.score = (
            weights["wer"] * accuracy + weights["boundary_f1"] * timing + weights["cost"] * cost
        )
    return sorted(candidates, key=lambda c: c.score, reverse=True)


def recommend(manifest: Manifest, summaries: list[Summary], policy: dict) -> list[LanguageRecommendation]:
    results: list[LanguageRecommendation] = []
    rule = policy.get("rule", "weighted")
    for code in manifest.languages:
        candidates: list[Candidate] = []
        for summary in summaries:
            if summary.language != code:
                continue
            candidate = Candidate(summary=summary, evidence=_evidence(manifest, code, summary))
            candidate.gate_failures = _gate(summary, policy, manifest, code)
            candidates.append(candidate)
        eligible = [c for c in candidates if c.eligible]
        if eligible:
            ranked = _rank(eligible, policy)
            winner = ranked[0]
            runner_up = ranked[1] if len(ranked) > 1 else None
            results.append(
                LanguageRecommendation(
                    language=code,
                    winner=winner,
                    runner_up=runner_up,
                    candidates=sorted(candidates, key=lambda c: (not c.eligible,)),
                    status="recommended",
                    rationale=_rationale(winner, runner_up, policy),
                    rule=rule,
                )
            )
        else:
            blocked = "; ".join(
                f"{c.summary.provider}/{c.summary.model}: {', '.join(c.gate_failures)}"
                for c in candidates
            ) or "no candidate produced scores"
            results.append(
                LanguageRecommendation(
                    language=code,
                    winner=None,
                    runner_up=None,
                    candidates=candidates,
                    status="insufficient_evidence",
                    rationale=(
                        "No candidate passes the gates. Do not enable this language on an "
                        f"unverified provider. Blocked: {blocked}. Fallback: ship English "
                        "captions plus manual entry for this language until the benchmark "
                        "has real creator footage and word-level references."
                    ),
                    rule=rule,
                )
            )
    return results


def _rationale(winner: Candidate, runner_up: Candidate | None, policy: dict) -> str:
    s = winner.summary
    rule = policy.get("rule", "weighted")
    if rule == "wer_first":
        headline = (
            f"Lowest WER wins for {LANGUAGES[s.language].name}: {s.provider}/{s.model} "
            f"at WER {s.pooled_wer:.3f}"
        )
        if winner.within_tie_band:
            headline += " (within the tie band, separated by timing then cost)"
    else:
        headline = (
            f"Winner {s.provider}/{s.model} for {LANGUAGES[s.language].name}: "
            f"WER {s.pooled_wer:.3f} (relaxed {s.pooled_relaxed_wer:.3f})"
        )
    parts = [
        headline + ".",
        f"Timing: median start error {s.median_start_error_ms:.0f} ms, mean "
        f"{s.start_mae_ms:.0f} ms, boundary F1 {s.boundary_f1:.3f} ({s.timestamp_source}-level).",
        f"Cost: ${s.cost_per_minute:.4f}/min, ${s.cost_per_1k_correct_words:.4f} per 1k correct words.",
        f"Evidence: {s.clips} clips, {s.audio_seconds / 60.0:.1f} min, "
        f"{winner.evidence.get('speakers') or 'unknown'} speakers.",
    ]
    if runner_up:
        r = runner_up.summary
        parts.append(
            f"Runner-up {r.provider}/{r.model}: WER {r.pooled_wer:.3f}, median timing "
            f"{r.median_start_error_ms:.0f} ms, ${r.cost_per_minute:.4f}/min."
        )
    return " ".join(parts)


def render_recommendation(recommendations: list[LanguageRecommendation]) -> str:
    lines: list[str] = []
    for rec in recommendations:
        name = LANGUAGES[rec.language].name
        if rec.status == "recommended" and rec.winner:
            s = rec.winner.summary
            lines.append(f"### {name} ({rec.language}) — {s.provider}/{s.model}")
            lines.append("")
            lines.append(rec.rationale)
            lines.append("")
            lines.append("| Candidate | Rule rank | WER | Median timing ms | Boundary F1 | Cost/min | Gates |")
            lines.append("| --- | --- | --- | --- | --- | --- | --- |")
            ranked = [rec.winner]
            if rec.runner_up:
                ranked.append(rec.runner_up)
            ranked += [c for c in rec.candidates if c not in ranked]
            for position, candidate in enumerate(ranked, start=1):
                cs = candidate.summary
                gates = "pass" if candidate.eligible else ", ".join(candidate.gate_failures)
                rank_label = f"{position}" if candidate.eligible else "—"
                if candidate.within_tie_band:
                    rank_label += " (tie band)"
                median = f"{cs.median_start_error_ms:.0f}" if cs.median_start_error_ms is not None else "n/a"
                lines.append(
                    f"| {cs.provider}/{cs.model} | {rank_label} | {cs.pooled_wer:.3f} | {median} | "
                    f"{cs.boundary_f1 if cs.boundary_f1 is not None else float('nan'):.3f} | "
                    f"${cs.cost_per_minute:.4f} | {gates} |"
                )
            lines.append("")
        else:
            lines.append(f"### {name} ({rec.language}) — insufficient evidence")
            lines.append("")
            lines.append(rec.rationale)
            lines.append("")
    return "\n".join(lines)


def recommend_from_files(
    manifest_path: str | Path,
    scores_path: str | Path,
    policy_path: str | Path | None = None,
) -> list[LanguageRecommendation]:
    from .metrics import Summary

    manifest = load_manifest(manifest_path, allow_missing_audio=True)
    payload = json.loads(Path(scores_path).read_text(encoding="utf-8"))
    summaries = [Summary(**item) for item in payload["summaries"]]
    return recommend(manifest, summaries, load_policy(policy_path))
