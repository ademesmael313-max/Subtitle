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
