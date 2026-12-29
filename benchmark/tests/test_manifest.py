import json

import pytest

from qalbench.manifest import ManifestError, load_manifest


def _write(tmp_path, payload):
    path = tmp_path / "manifest.json"
    path.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")
    return path


def _base(clip_overrides=None, reference=None):
    clip = {
        "id": "c1",
        "path": "audio.wav",
        "language": "am",
        "duration_s": 4.0,
        "license": "CC0-1.0",
        "source": "test",
        "split": "dev",
        "reference": reference or {"kind": "words", "text": "ሰላም", "words": [{"text": "ሰላም", "start": 0.0, "end": 1.0}]},
    }
    clip.update(clip_overrides or {})
    return {"version": 1, "clips": [clip]}


def test_valid_manifest_loads(tmp_path):
    manifest = load_manifest(_write(tmp_path, _base()), allow_missing_audio=True)
    assert len(manifest.clips) == 1
    assert manifest.clips[0].language == "am"
    assert manifest.clips[0].reference.has_word_timestamps


def test_duplicate_ids_rejected(tmp_path):
    payload = _base()
    payload["clips"].append(dict(payload["clips"][0]))
    with pytest.raises(ManifestError, match="duplicate clip id"):
        load_manifest(_write(tmp_path, payload), allow_missing_audio=True)


def test_unsupported_language_rejected(tmp_path):
    with pytest.raises(ManifestError, match="unsupported language"):
        load_manifest(_write(tmp_path, _base({"language": "xx"})), allow_missing_audio=True)


def test_missing_license_rejected(tmp_path):
    with pytest.raises(ManifestError, match="license"):
        load_manifest(_write(tmp_path, _base({"license": ""})), allow_missing_audio=True)


def test_segment_end_beyond_duration_rejected(tmp_path):
    reference = {"kind": "segments", "segments": [{"start": 0.0, "end": 9.0, "text": "x"}]}
    with pytest.raises(ManifestError, match="exceeds clip duration"):
        load_manifest(_write(tmp_path, _base(reference=reference)), allow_missing_audio=True)


def test_missing_audio_rejected_unless_allowed(tmp_path):
    with pytest.raises(ManifestError, match="audio file not found"):
        load_manifest(_write(tmp_path, _base()))
    assert load_manifest(_write(tmp_path, _base()), allow_missing_audio=True)


def test_words_kind_requires_words(tmp_path):
    with pytest.raises(ManifestError, match="requires at least one word"):
        load_manifest(_write(tmp_path, _base(reference={"kind": "words", "text": "x"})), allow_missing_audio=True)


def test_split_filtering(tmp_path):
    payload = _base()
    payload["clips"].append(dict(payload["clips"][0], id="c2", split="test"))
    manifest = load_manifest(_write(tmp_path, payload), allow_missing_audio=True)
    assert [c.id for c in manifest.for_split("dev")] == ["c1"]
    assert len(manifest.for_split("all")) == 2
