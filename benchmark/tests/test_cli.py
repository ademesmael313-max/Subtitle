import json

from qalbench.cli import main


def test_smoke_pipeline_end_to_end(tmp_path, capsys):
    out = tmp_path / "smoke"
    code = main(["smoke", "--out", str(out)])
    captured = capsys.readouterr()
    assert code == 0, captured.err
    assert (out / "fixture" / "manifest.json").exists()
    assert (out / "results" / "scores.json").exists()
    assert (out / "report.md").exists()
    scores = json.loads((out / "results" / "scores.json").read_text(encoding="utf-8"))
    assert scores["clips"], "expected scored clips"
    assert not scores["problems"], scores["problems"]
    report = (out / "report.md").read_text(encoding="utf-8")
    assert "# Qal STT benchmark report" in report
    assert "Amharic" in report
    assert "Prices used" in report


def test_validate_accepts_fixture_manifest(tmp_path, capsys):
    from qalbench.fixtures import build_demo_manifest

    fixture = build_demo_manifest(tmp_path / "fixture")
    code = main(["validate", "--manifest", str(fixture.path)])
    assert code == 0
    assert "ok:" in capsys.readouterr().out


def test_providers_command_lists_coverage(capsys):
    assert main(["providers"]) == 0
    out = capsys.readouterr().out
    assert "google" in out
    assert "deepgram" in out
    assert "dryrun" in out


def test_runner_cache_layout_and_legacy_raw(tmp_path):
    import json

    from qalbench.runner import load_records, record_path

    out = tmp_path / "results"
    record = {"status": "ok", "provider": "x", "model": "m", "clip_id": "c1", "language": "am"}
    path = record_path(out, "x", "m", "c1")
    assert "cache" in str(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(record), encoding="utf-8")
    legacy = out / "raw" / "x__m" / "c2.json"
    legacy.parent.mkdir(parents=True, exist_ok=True)
    legacy.write_text(json.dumps({"status": "ok", "clip_id": "c2"}), encoding="utf-8")
    records = load_records(out)
    assert {r["clip_id"] for r in records} == {"c1", "c2"}


def test_csv_exports_are_written(tmp_path, capsys):
    import csv

    from qalbench.cli import main
    from qalbench.fixtures import build_demo_manifest

    fixture = build_demo_manifest(tmp_path / "fixture")
    results = tmp_path / "results"
    code = main(["smoke", "--out", str(tmp_path / "smoke")])
    assert code == 0
    smoke_csv = tmp_path / "smoke" / "results" / "per-clip.csv"
    assert smoke_csv.exists()
    with smoke_csv.open(encoding="utf-8") as handle:
        rows = list(csv.DictReader(handle))
    assert rows, "expected per-clip rows"
    assert {"clip_id", "wer", "median_start_error_ms", "cost_usd"} <= set(rows[0])
    summary_csv = tmp_path / "smoke" / "results" / "summary.csv"
    assert summary_csv.exists()
    with summary_csv.open(encoding="utf-8") as handle:
        summary_rows = list(csv.DictReader(handle))
    assert {"language", "provider", "pooled_wer", "median_start_error_ms"} <= set(summary_rows[0])


def test_phase1_candidate_preset():
    from qalbench.cli import CANDIDATE_PRESETS

    assert CANDIDATE_PRESETS["phase1"] == ["addis", "elevenlabs", "google"]
