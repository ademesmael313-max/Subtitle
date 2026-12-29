from pathlib import Path

from qalbench.manifest import Clip, Reference, RefSegment, RefWord
from qalbench.metrics import Hypothesis, HypothesisWord, aggregate, score_clip, summarize_all
from qalbench.providers.dryrun import DryrunProvider


def _clip(reference: Reference, language: str = "am", duration: float = 4.0, clip_id: str = "c1") -> Clip:
    return Clip(
        id=clip_id,
        path=Path("audio.wav"),
        language=language,
        duration_s=duration,
        license="CC0-1.0",
        source="test",
        split="dev",
        reference=reference,
        speakers=1,
    )


def _word_reference() -> Reference:
    words = [
        RefWord("ሰላም", 0.0, 1.0),
        RefWord("እኔ", 1.0, 2.0),
        RefWord("ነኝ", 2.0, 3.0),
    ]
    return Reference(kind="words", text="ሰላም እኔ ነኝ", words=words)


def test_reference_echo_scores_zero_and_exact_timestamps():
    clip = _clip(_word_reference())
    hypothesis = Hypothesis(
        text="ሰላም እኔ ነኝ",
        words=[HypothesisWord(w.text, w.start, w.end, 0.9) for w in clip.reference.words],
    )
    score = score_clip(clip, hypothesis, provider="x", model="m", cost_usd=0.01)
    assert score.wer == 0.0
    assert score.cer == 0.0
    assert score.timestamp_source == "words"
    assert score.start_mae_ms == 0.0
    assert score.end_mae_ms == 0.0
    assert score.boundary_f1 == 1.0
    assert score.confidence_mean == 0.9


def test_substitution_and_timing_error_are_measured():
    clip = _clip(_word_reference())
    hypothesis = Hypothesis(
        text="ሰላም ሀገር ነኝ",
        words=[
            HypothesisWord("ሰላም", 0.0, 1.0, 0.9),
            HypothesisWord("ሀገር", 1.5, 2.5, 0.2),
            HypothesisWord("ነኝ", 2.0, 3.0, 0.8),
        ],
    )
    score = score_clip(clip, hypothesis, provider="x", model="m")
    assert score.substitutions == 1
    assert score.wer == pytest_approx(1 / 3)
    assert score.start_mae_ms == pytest_approx(500.0 / 3.0)
    assert score.end_mae_ms == pytest_approx(500.0 / 3.0)
    assert score.boundary_f1 == pytest_approx(0.8)
    assert score.low_confidence_ratio == pytest_approx(1 / 3)


def test_boundary_tolerance_decides_f1():
    clip = _clip(_word_reference())
    hypothesis = Hypothesis(
        text="ሰላም እኔ ነኝ",
        words=[HypothesisWord(w.text, w.start + 0.25, w.end + 0.25, 0.9) for w in clip.reference.words],
    )
    strict = score_clip(clip, hypothesis, provider="x", model="m", tolerance_ms=300)
    loose = score_clip(clip, hypothesis, provider="x", model="m", tolerance_ms=100)
    assert strict.boundary_f1 == 1.0
    assert loose.boundary_f1 == 0.0


def test_missing_word_timestamps_fall_back_to_none():
    clip = _clip(_word_reference())
    hypothesis = Hypothesis(text="ሰላም እኔ ነኝ", words=[])
    score = score_clip(clip, hypothesis, provider="x", model="m")
    assert score.timestamp_source == "none"
    assert score.boundary_f1 is None


def test_segment_reference_reports_coverage_and_boundary_error():
    reference = Reference(kind="segments", text="hello world", segments=[RefSegment(0.0, 4.0, "hello world")])
    clip = _clip(reference, language="en")
    hypothesis = Hypothesis(
        text="hello world",
        words=[HypothesisWord("hello", 0.5, 2.0), HypothesisWord("world", 2.0, 3.5)],
    )
    score = score_clip(clip, hypothesis, provider="x", model="m")
    assert score.timestamp_source == "segments"
    assert score.speech_coverage == pytest_approx(0.75)
    assert score.speech_precision == pytest_approx(1.0)
    assert score.start_mae_ms == pytest_approx(500.0)


def test_aggregate_reports_pooled_and_macro_wer():
    reference = _word_reference()
    perfect = score_clip(_clip(reference, clip_id="a"), Hypothesis("ሰላም እኔ ነኝ", [HypothesisWord("ሰላም", 0, 1), HypothesisWord("እኔ", 1, 2), HypothesisWord("ነኝ", 2, 3)]), provider="p", model="m")
    broken = score_clip(_clip(reference, clip_id="b"), Hypothesis("ሰላም", [HypothesisWord("ሰላም", 0, 1)]), provider="p", model="m")
    summary = aggregate([perfect, broken], language="am", provider="p", model="m")
    assert summary.clips == 2
    assert summary.pooled_wer == pytest_approx((0 + 2 / 3) / 2)
    assert summary.macro_wer == pytest_approx((0 + 2 / 3) / 2)


def test_summarize_all_groups_by_provider_and_model():
    reference = _word_reference()
    scores = [
        score_clip(_clip(reference, clip_id="a"), Hypothesis("ሰላም እኔ ነኝ", []), provider="p1", model="m1"),
        score_clip(_clip(reference, clip_id="a"), Hypothesis("ሰላም እኔ ነኝ", []), provider="p2", model="m1"),
    ]
    summaries = summarize_all(scores)
    assert {s.provider for s in summaries} == {"p1", "p2"}


def test_dryrun_noisy_mode_produces_nonzero_errors():
    clip = _clip(_word_reference())
    provider = DryrunProvider(mode="noisy")
    result = provider.transcribe(clip)
    score = score_clip(clip, result.hypothesis, provider="dryrun", model="dryrun-noisy")
    assert score.wer > 0.0
    assert score.timestamp_source == "words"


def test_dryrun_perfect_mode_is_a_true_ceiling():
    clip = _clip(_word_reference())
    result = DryrunProvider(mode="perfect").transcribe(clip)
    score = score_clip(clip, result.hypothesis, provider="dryrun", model="dryrun-perfect")
    assert score.wer == 0.0
    assert score.boundary_f1 == 1.0


def pytest_approx(value, tol=1e-9):
    import pytest

    return pytest.approx(value, abs=tol)
