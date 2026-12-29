"""Command line interface.

Typical first run::

    python -m qalbench smoke --out .qalbench/demo          # offline pipeline check
    python -m qalbench validate --manifest data/manifest.json
    python -m qalbench run --manifest data/manifest.json --out results \\
        --providers google,deepgram,openai --split dev
    python -m qalbench report --manifest data/manifest.json --out results
    python -m qalbench recommend --manifest data/manifest.json --out results
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

from .clips import build_manifest_from_clips
from .languages import LANGUAGES
from .manifest import ManifestError, load_manifest
from .metrics import summarize_all
from .providers import build_provider, default_models, provider_names
from .recommend import recommend, render_recommendation, recommend_from_files
from .report import render_report, write_report
from .runner import RunOptions, run_benchmark, score_run, write_scores


def _split(value: str) -> list[str]:
    return [item.strip() for item in value.split(",") if item.strip()]


def _parse_models(values: list[str] | None) -> dict[str, str]:
    models: dict[str, str] = {}
    for item in values or []:
        if "=" not in item:
            raise SystemExit(f"--models expects provider=model, got {item!r}")
        provider, model = item.split("=", 1)
        models[provider.strip()] = model.strip()
    return models


def cmd_manifest_from_clips(args: argparse.Namespace) -> int:
    manifest, warnings = build_manifest_from_clips(
        args.clips,
        license=args.license,
        source=args.source,
        languages=_split(args.languages) if args.languages else None,
        dev_ratio=args.dev_ratio,
    )
    from .manifest import dump_manifest

    dump_manifest(manifest, args.out)
    print(f"wrote {args.out}: {len(manifest.clips)} clips across {len(manifest.languages)} languages")
    for warning in warnings:
        print(f"  warning: {warning}", file=sys.stderr)
    return 0


def cmd_providers(args: argparse.Namespace) -> int:
    for name in provider_names():
        provider = build_provider(name, default_models().get(name, [""])[0])
        coverage = provider.documented_languages()
        supported = [code for code in sorted(LANGUAGES) if coverage.get(code)]
        missing = [code for code in sorted(LANGUAGES) if not coverage.get(code)]
        print(f"{name:12s} model={provider.model:20s} supports: {', '.join(supported) or 'none'}")
        if missing:
            print(f"{'':12s} not documented: {', '.join(missing)}")
    return 0


def cmd_validate(args: argparse.Namespace) -> int:
    try:
        manifest = load_manifest(args.manifest, allow_missing_audio=args.allow_missing_audio)
    except ManifestError as exc:
        print(f"invalid manifest: {exc}", file=sys.stderr)
        return 1
    print(f"ok: {len(manifest.clips)} clips across {len(manifest.languages)} languages")
    for code in manifest.languages:
        clips = manifest.for_language(code)
        minutes = sum(c.duration_s for c in clips) / 60.0
        word_refs = sum(1 for c in clips if c.reference.kind == "words")
        print(f"  {code:3s} {LANGUAGES[code].name:14s} clips={len(clips):3d} minutes={minutes:6.1f} word_refs={word_refs}")
    return 0


# Presets keep the phase-1 candidate set explicit instead of relying on whoever
# remembers which providers were in scope.
CANDIDATE_PRESETS = {
    "phase1": ["addis", "elevenlabs", "google"],
    "all": None,  # every registered provider
}


def cmd_run(args: argparse.Namespace) -> int:
    providers = _split(args.providers) if args.providers else []
    if args.candidates:
        preset = CANDIDATE_PRESETS.get(args.candidates)
        if preset is None:
            raise SystemExit(f"unknown candidate preset {args.candidates!r}; known: {', '.join(CANDIDATE_PRESETS)}")
        providers = list(preset)
    if not providers:
        raise SystemExit("provide --providers or --candidates")
    options = RunOptions(
        providers=providers,
        models=_parse_models(args.models),
        split=args.split,
        force=args.force,
        tolerance_ms=args.tolerance_ms,
        languages=_split(args.languages) if args.languages else None,
        sleep_s=args.sleep,
    )
    summary = run_benchmark(args.manifest, args.out, options)
    print(json.dumps(summary, indent=2))
    return 0


def cmd_score(args: argparse.Namespace) -> int:
    payload = write_scores(args.manifest, args.out, tolerance_ms=args.tolerance_ms)
    print(f"scored {len(payload['clips'])} clip attempts; {len(payload['summaries'])} language/provider summaries")
    if payload["problems"]:
        print(f"{len(payload['problems'])} attempts were skipped or failed; see scores.json")
    return 0


def cmd_report(args: argparse.Namespace) -> int:
    manifest = load_manifest(args.manifest, allow_missing_audio=True)
    scores_path = Path(args.out) / "scores.json"
    if not scores_path.exists():
        print("no scores yet; run `score` first", file=sys.stderr)
        return 1
    payload = json.loads(scores_path.read_text(encoding="utf-8"))
    from .metrics import Summary

    summaries = [Summary(**item) for item in payload["summaries"]]
    run_info = None
    run_path = Path(args.out) / "run.json"
    if run_path.exists():
        run_info = json.loads(run_path.read_text(encoding="utf-8"))
    recommendation_md = ""
    if args.with_recommendation:
        from .recommend import load_policy

        recs = recommend(manifest, summaries, load_policy(args.policy))
        recommendation_md = render_recommendation(recs)
    content = render_report(manifest, summaries, run_info=run_info, recommendation=recommendation_md)
    write_report(args.markdown, content)
    print(f"wrote {args.markdown}")
    return 0


def cmd_recommend(args: argparse.Namespace) -> int:
    manifest = load_manifest(args.manifest, allow_missing_audio=True)
    scores_path = Path(args.out) / "scores.json"
    if not scores_path.exists():
        print("no scores yet; run `score` first", file=sys.stderr)
        return 1
    recs = recommend_from_files(args.manifest, scores_path, args.policy)
    markdown = render_recommendation(recs)
    if args.markdown:
        write_report(args.markdown, markdown)
        print(f"wrote {args.markdown}")
    print(markdown)
    blocked = [r for r in recs if r.status != "recommended"]
    if blocked and args.fail_on_insufficient:
        print(
            f"{len(blocked)} language(s) have insufficient evidence: "
            + ", ".join(r.language for r in blocked),
            file=sys.stderr,
        )
        return 2
    return 0


def cmd_smoke(args: argparse.Namespace) -> int:
    """Offline end-to-end check: fixture -> run -> score -> report -> recommend."""
    from .fixtures import build_demo_manifest, write_fixture_note

    out = Path(args.out)
    fixture_dir = out / "fixture"
    manifest = build_demo_manifest(fixture_dir)
    write_fixture_note(fixture_dir / "FIXTURE.json")
    results = out / "results"
    for mode in ("perfect", "noisy"):
        options = RunOptions(
            providers=["dryrun"],
            models={"dryrun": f"dryrun-{mode}"},
            provider_options={"dryrun": {"mode": mode}},
            split="all",
            tolerance_ms=args.tolerance_ms,
        )
        summary = run_benchmark(manifest.path, results, options)
        print(f"dryrun/{mode}: {summary['counts']}")
    payload = write_scores(manifest.path, results, tolerance_ms=args.tolerance_ms)
    manifest_obj = load_manifest(manifest.path)
    from .metrics import Summary

    summaries = [Summary(**item) for item in payload["summaries"]]
    from .recommend import load_policy

    recs = recommend(manifest_obj, summaries, load_policy(args.policy))
    markdown = render_report(
        manifest_obj,
        summaries,
        run_info={"finished_at": "smoke run"},
        recommendation=render_recommendation(recs),
    )
    write_report(out / "report.md", markdown)
    perfect = [s for s in summaries if s.model == "dryrun-perfect"]
    if not perfect:
        print("smoke failed: no perfect-mode scores", file=sys.stderr)
        return 1
    worst = max(s.pooled_wer for s in perfect)
    worst_ts = max((s.start_mae_ms or 0.0) for s in perfect)
    if worst > 1e-9 or worst_ts > 1e-6:
        print(
            f"smoke failed: reference echo must score 0 WER / 0 ms, got WER {worst:.4f}, "
            f"start MAE {worst_ts:.2f} ms",
            file=sys.stderr,
        )
        return 1
    print(f"smoke test passed: {len(payload['clips'])} scored attempts, {len(summaries)} summaries")
    print(f"artifacts in {out}")
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="qalbench", description="Qal STT benchmark harness")
    parser.add_argument("--version", action="version", version="qalbench 0.1.0")
    sub = parser.add_subparsers(dest="command", required=True)

    p = sub.add_parser("providers", help="list providers and documented language coverage")
    p.set_defaults(func=cmd_providers)

    p = sub.add_parser("validate", help="validate a manifest")
    p.add_argument("--manifest", required=True)
    p.add_argument("--allow-missing-audio", action="store_true")
    p.set_defaults(func=cmd_validate)

    p = sub.add_parser("manifest-from-clips", help="build a manifest from clips/<language>/")
    p.add_argument("--clips", required=True, help="directory containing language folders")
    p.add_argument("--out", default="data/manifest.json")
    p.add_argument("--license", required=True, help="licence or consent reference for every clip")
    p.add_argument("--source", default="clips directory")
    p.add_argument("--languages", help="comma separated language filter")
    p.add_argument("--dev-ratio", type=float, default=0.8)
    p.set_defaults(func=cmd_manifest_from_clips)

    p = sub.add_parser("run", help="run (or resume) the benchmark")
    p.add_argument("--manifest", required=True)
    p.add_argument("--out", default="results")
    p.add_argument("--providers", help="comma separated, e.g. addis,elevenlabs,google")
    p.add_argument("--candidates", help="preset: phase1 (addis,elevenlabs,google) or all")
    p.add_argument("--models", action="append", help="provider=model override, repeatable")
    p.add_argument("--split", default="dev", choices=["dev", "test", "all"])
    p.add_argument("--languages", help="comma separated language filter")
    p.add_argument("--tolerance-ms", type=float, default=300.0)
    p.add_argument("--sleep", type=float, default=0.0, help="seconds between requests")
    p.add_argument("--force", action="store_true", help="ignore cached results")
    p.set_defaults(func=cmd_run)

    p = sub.add_parser("score", help="score cached results")
    p.add_argument("--manifest", required=True)
    p.add_argument("--out", default="results")
    p.add_argument("--tolerance-ms", type=float, default=300.0)
    p.set_defaults(func=cmd_score)

    p = sub.add_parser("report", help="render the markdown report")
    p.add_argument("--manifest", required=True)
    p.add_argument("--out", default="results")
    p.add_argument("--markdown", default="report.md")
    p.add_argument("--policy", default=None)
    p.add_argument("--with-recommendation", action="store_true")
    p.set_defaults(func=cmd_report)

    p = sub.add_parser("recommend", help="per-language provider recommendation")
    p.add_argument("--manifest", required=True)
    p.add_argument("--out", default="results")
    p.add_argument("--policy", default=None)
    p.add_argument("--markdown", default=None)
    p.add_argument("--fail-on-insufficient", action="store_true")
    p.set_defaults(func=cmd_recommend)

    p = sub.add_parser("smoke", help="offline end-to-end pipeline check")
    p.add_argument("--out", default=".qalbench/smoke")
    p.add_argument("--policy", default=None)
    p.add_argument("--tolerance-ms", type=float, default=300.0)
    p.set_defaults(func=cmd_smoke)
    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    return args.func(args)


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
