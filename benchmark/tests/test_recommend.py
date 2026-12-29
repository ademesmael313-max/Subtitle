from pathlib import Path

from qalbench.manifest import Clip, Reference, RefWord
from qalbench.metrics import Summary
from qalbench.recommend import load_policy, recommend, render_recommendation


def _manifest(languages=("am", "en"), clips_per_language=12):
    clips = []
    for code in languages:
        for index in range(clips_per_language):
            clips.append(
                Clip(
                    id=f"{code}-{index}",
                    path=Path("a.wav"),
                    language=code,
                    duration_s=30.0,
                    license="CC0-1.0",
                    source="test",
                    split="dev",
                    reference=Reference(kind="words", text="x", words=[RefWord("x", 0.0, 1.0)]),
                    speakers=1,
                )
            )
    from qalbench.manifest import Manifest

    return Manifest(path=Path("m.json"), clips=clips)


def _summary(language, provider, model, wer, f1, cost, clips=12, source="words"):
    return Summary(
        language=language,
        provider=provider,
        model=model,
        clips=clips,
        audio_seconds=360.0,
        pooled_wer=wer,
        macro_wer=wer,
        pooled_relaxed_wer=wer,
        pooled_cer=wer / 3,
        timestamp_source=source,
        start_mae_ms=120.0,
        end_mae_ms=140.0,
        median_start_error_ms=150.0,
        boundary_f1=f1,
        speech_coverage=None,
        confidence_mean=0.8,
        low_confidence_ratio=0.1,
        cost_usd=cost * 6,
        cost_per_minute=cost,
        cost_per_1k_correct_words=1.0,
        latency_p50_ms=900.0,
    )


def test_best_accuracy_wins_when_cost_is_close():
    manifest = _manifest()
    summaries = [
        _summary("am", "a", "m", 0.20, 0.85, 0.01),
        _summary("am", "b", "m", 0.30, 0.80, 0.01),
    ]
    recs = recommend(manifest, summaries, load_policy())
    am = [r for r in recs if r.language == "am"][0]
    assert am.status == "recommended"
    assert am.winner.summary.provider == "a"


def test_segment_only_candidate_is_blocked():
    manifest = _manifest()
    summaries = [_summary("am", "a", "m", 0.10, 0.90, 0.01, source="segments")]
    recs = recommend(manifest, summaries, load_policy())
    am = [r for r in recs if r.language == "am"][0]
    assert am.status == "insufficient_evidence"
    assert "word-level" in am.rationale


def test_too_few_clips_is_blocked():
    manifest = _manifest()
    summaries = [_summary("am", "a", "m", 0.10, 0.90, 0.01, clips=3)]
    recs = recommend(manifest, summaries, load_policy())
    am = [r for r in recs if r.language == "am"][0]
    assert am.status == "insufficient_evidence"
    assert "clips" in am.rationale


def test_no_scores_for_a_language_reports_insufficient_evidence():
    manifest = _manifest()
    recs = recommend(manifest, [], load_policy())
    assert all(r.status == "insufficient_evidence" for r in recs)
    markdown = render_recommendation(recs)
    assert "insufficient evidence" in markdown


def test_policy_is_readable_and_has_gates():
    policy = load_policy()
    assert policy["gates"]["require_word_timestamps"] is True
    assert set(policy["weights"]) == {"wer", "boundary_f1", "cost"}


def test_unpriced_candidate_is_blocked():
    manifest = _manifest()
    unpriced = _summary("am", "openai", "gpt-transcribe", 0.10, 0.90, 0.0)
    recs = recommend(manifest, [unpriced], load_policy())
    am = [r for r in recs if r.language == "am"][0]
    assert am.status == "insufficient_evidence"
    assert "no price card" in am.rationale


def test_wer_first_tie_band_separates_on_timing_then_cost():
    manifest = _manifest()
    # a and b are within 2 WER points; b has better timing but higher cost.
    summaries = [
        _summary("am", "a", "m", 0.20, 0.85, 0.010),
        _summary("am", "b", "m", 0.21, 0.90, 0.020),
    ]
    summaries[1].median_start_error_ms = 90.0
    recs = recommend(manifest, summaries, load_policy())
    am = [r for r in recs if r.language == "am"][0]
    assert am.winner.summary.provider == "b"
    assert am.winner.within_tie_band is True


def test_wer_first_rejects_bad_median_timing():
    manifest = _manifest()
    bad_timing = _summary("am", "slow", "m", 0.10, 0.80, 0.010)
    bad_timing.median_start_error_ms = 450.0
    good = _summary("am", "ok", "m", 0.15, 0.85, 0.010)
    recs = recommend(manifest, [bad_timing, good], load_policy())
    am = [r for r in recs if r.language == "am"][0]
    assert am.winner.summary.provider == "ok"
    assert any("median timing error" in c.gate_failures[0] for c in am.candidates if c.summary.provider == "slow")


def test_default_policy_is_wer_first():
    policy = load_policy()
    assert policy["rule"] == "wer_first"
    assert policy["wer_tie_band"] == 0.02
    assert policy["gates"]["max_median_timing_error_ms"] == 300.0


def test_weighted_rule_still_available():
    import json
    import tempfile
    from pathlib import Path

    policy = dict(load_policy())
    policy["rule"] = "weighted"
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp) / "policy.json"
        path.write_text(json.dumps(policy), encoding="utf-8")
        loaded = load_policy(path)
    assert loaded["rule"] == "weighted"
