"""Per-language recommendation with explicit gates.

The recommendation is deliberately conservative:

* a candidate that does not document the language, does not return word
  timestamps, or has too little evidence is **not** recommended, even if its
  WER is low;
* the score is a weighted blend of accuracy, timing and cost, with the weights
  in ``policy.json`` so the trade-off is a decision, not an accident;
* when nothing passes, the output says so and names the fallback.  Shipping an
  unverified provider for a launch language is a product failure, not a
  benchmark result.
"""

from __future__ import annotations

import json
from dataclasses import dataclass, field
from pathlib import Path

from .languages import LANGUAGES
from .manifest import Manifest, load_manifest
from .metrics import Summary

DEFAULT_POLICY = {
    "weights": {"wer": 0.5, "boundary_f1": 0.3, "cost": 0.2},
    "gates": {
        "min_clips": 10,
        "min_audio_minutes": 5.0,
        "require_word_timestamps": True,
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


def load_policy(path: str | Path | None = None) -> dict:
    if path is None:
        return json.loads(json.dumps(DEFAULT_POLICY))
    return json.loads(Path(path).read_text(encoding="utf-8"))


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
    if summary.cost_per_minute > gates["max_cost_per_minute_usd"]:
        failures.append(
            f"cost ${summary.cost_per_minute:.4f}/min exceeds ${gates['max_cost_per_minute_usd']:.4f}"
        )
    if summary.pooled_wer > gates["max_wer"]:
        failures.append(f"WER {summary.pooled_wer:.3f} exceeds {gates['max_wer']}")
    if gates.get("require_known_price", True) and summary.cost_per_minute <= 0 and summary.provider != "dryrun":
        failures.append(
            f"no price card for {summary.provider}/{summary.model}; cost is unknown and the "
            "candidate cannot be compared on cost"
        )
    if summary.boundary_f1 is None:
        failures.append("no boundary F1 could be computed")
    return failures


def recommend(manifest: Manifest, summaries: list[Summary], policy: dict) -> list[LanguageRecommendation]:
    weights = policy["weights"]
    results: list[LanguageRecommendation] = []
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
            max_cost = max(c.summary.cost_per_minute for c in eligible) or 1.0
            for candidate in eligible:
                accuracy = 1.0 - min(candidate.summary.pooled_wer, 1.0)
                timing = candidate.summary.boundary_f1 or 0.0
                cost = 1.0 - min(candidate.summary.cost_per_minute / max_cost, 1.0)
                candidate.score = (
                    weights["wer"] * accuracy
                    + weights["boundary_f1"] * timing
                    + weights["cost"] * cost
                )
            ranked = sorted(eligible, key=lambda c: c.score, reverse=True)
            winner, runner_up = ranked[0], (ranked[1] if len(ranked) > 1 else None)
            rationale = _rationale(winner, runner_up)
            results.append(
                LanguageRecommendation(
                    language=code,
                    winner=winner,
                    runner_up=runner_up,
                    candidates=sorted(candidates, key=lambda c: (not c.eligible, -c.score)),
                    status="recommended",
                    rationale=rationale,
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
                )
            )
    return results


def _rationale(winner: Candidate, runner_up: Candidate | None) -> str:
    s = winner.summary
    parts = [
        f"Winner {s.provider}/{s.model} for {LANGUAGES[s.language].name}: "
        f"WER {s.pooled_wer:.3f} (relaxed {s.pooled_relaxed_wer:.3f}), "
        f"boundary F1 {s.boundary_f1:.3f} at {s.timestamp_source}-level, "
        f"start MAE {s.start_mae_ms:.0f} ms, ${s.cost_per_minute:.4f}/min.",
        f"Evidence: {s.clips} clips, {s.audio_seconds / 60.0:.1f} min, "
        f"{winner.evidence.get('speakers') or 'unknown'} speakers.",
    ]
    if runner_up:
        r = runner_up.summary
        parts.append(
            f"Runner-up {r.provider}/{r.model}: WER {r.pooled_wer:.3f}, "
            f"boundary F1 {r.boundary_f1:.3f}, ${r.cost_per_minute:.4f}/min."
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
            lines.append("| Candidate | Score | WER | Boundary F1 | Cost/min | Gates |")
            lines.append("| --- | --- | --- | --- | --- | --- |")
            for candidate in rec.candidates:
                cs = candidate.summary
                gates = "pass" if candidate.eligible else ", ".join(candidate.gate_failures)
                lines.append(
                    f"| {cs.provider}/{cs.model} | {candidate.score:.3f} | {cs.pooled_wer:.3f} | "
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
