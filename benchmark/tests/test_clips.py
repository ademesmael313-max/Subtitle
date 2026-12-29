import json

from qalbench.clips import build_manifest_from_clips
from qalbench.fixtures import write_tone_wav


def _make_clip(clips_dir, language, name, text, words=None, duration=3.0):
    folder = clips_dir / language
    folder.mkdir(parents=True, exist_ok=True)
    audio = folder / f"{name}.wav"
    write_tone_wav(audio, duration)
    (folder / f"{name}.txt").write_text(text, encoding="utf-8")
    if words is not None:
        (folder / f"{name}.words.json").write_text(json.dumps({"words": words}), encoding="utf-8")
    return audio


def test_builds_manifest_with_word_timestamps(tmp_path):
    _make_clip(
        tmp_path,
        "am",
        "market",
        "ሰላም እኔ ነኝ",
        words=[{"text": "ሰላም", "start": 0.0, "end": 0.5}, {"text": "እኔ", "start": 0.5, "end": 1.0}],
    )
    manifest, warnings = build_manifest_from_clips(tmp_path, license="CC0-1.0", source="test")
    assert warnings == []
    assert len(manifest.clips) == 1
    clip = manifest.clips[0]
    assert clip.id == "am-market"
    assert clip.reference.kind == "words"
    assert clip.reference.has_word_timestamps
    assert clip.duration_s == 3.0


def test_missing_words_file_becomes_segment_reference(tmp_path):
    _make_clip(tmp_path, "en", "hello", "hello world")
    manifest, warnings = build_manifest_from_clips(tmp_path, license="CC0-1.0", source="test")
    assert manifest.clips[0].reference.kind == "segments"
    assert any("word timings" in w for w in warnings) or warnings == []


def test_missing_transcript_is_skipped_with_warning(tmp_path):
    _make_clip(tmp_path, "so", "quiet", "salaan")
    (tmp_path / "so" / "orphan.wav").write_bytes(b"")
    manifest, warnings = build_manifest_from_clips(tmp_path, license="CC0-1.0", source="test")
    assert len(manifest.clips) == 1
    assert any("missing" in w for w in warnings)


def test_unknown_language_folder_is_an_error(tmp_path):
    with __import__("pytest").raises(SystemExit, match="unknown language"):
        build_manifest_from_clips(tmp_path, license="x", source="y", languages=["zz"])


def test_manifest_round_trips_through_loader(tmp_path):
    from qalbench.manifest import dump_manifest, load_manifest

    _make_clip(tmp_path, "ti", "shop", "ሰላም", words=[{"text": "ሰላም", "start": 0.0, "end": 0.4}])
    manifest, _ = build_manifest_from_clips(tmp_path, license="CC0-1.0", source="test")
    out = tmp_path / "manifest.json"
    dump_manifest(manifest, out)
    loaded = load_manifest(out)
    assert len(loaded.clips) == 1
    assert loaded.clips[0].language == "ti"
