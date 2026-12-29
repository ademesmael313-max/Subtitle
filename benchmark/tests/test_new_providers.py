import json
from pathlib import Path

import pytest

from qalbench.manifest import Clip, Reference, RefWord
from qalbench.providers.addis import AddisProvider, VENDOR_NOTES
from qalbench.providers.elevenlabs import ElevenLabsProvider
from qalbench.providers import _http


def _clip(tmp_path: Path, language: str = "am") -> Clip:
    audio = tmp_path / "clip.wav"
    audio.write_bytes(b"RIFF....WAVEfmt ")
    return Clip(
        id="c1",
        path=audio,
        language=language,
        duration_s=4.0,
        license="CC0-1.0",
        source="test",
        split="dev",
        reference=Reference(kind="words", text="ሰላም", words=[RefWord("ሰላም", 0.0, 1.0)]),
    )


class _Response:
    def __init__(self, payload: dict):
        self._payload = payload
        self.status = 200
        self.body = json.dumps(payload).encode()
        self.headers = {}
        self.elapsed_ms = 12.5

    def json(self):
        return self._payload


def test_addis_parses_words_and_records_capabilities(tmp_path, monkeypatch):
    monkeypatch.setenv("ADDIS_API_KEY", "test-key")
    captured = {}

    def fake_request(method, url, **kwargs):
        captured["url"] = url
        captured["headers"] = kwargs.get("headers")
        return _Response(
            {
                "text": "ሰላም እኔ ነኝ",
                "words": [
                    {"text": "ሰላም", "start": 0.0, "end": 0.5},
                    {"text": "እኔ", "start_ms": 600, "end_ms": 900},
                    {"text": "ነኝ", "start": 1.0, "end": 1.4},
                ],
                "model": "addis-scribe-amharic",
            }
        )

    monkeypatch.setattr(_http, "request", fake_request)
    monkeypatch.setattr("qalbench.providers.addis.request", fake_request)
    result = AddisProvider().transcribe(_clip(tmp_path))
    assert result.text == "ሰላም እኔ ነኝ"
    assert [w.text for w in result.words] == ["ሰላም", "እኔ", "ነኝ"]
    assert result.words[1].start == pytest.approx(0.6)
    assert result.capabilities["punctuation"] is False
    assert result.capabilities["word_confidence"] is False
    assert result.capabilities["word_timestamps"] is True
    assert result.notes == VENDOR_NOTES
    assert captured["headers"]["Authorization"] == "Bearer test-key"


def test_addis_supports_tigrinya_where_others_do_not():
    provider = AddisProvider()
    assert provider.language_code("ti") == "ti"
    assert provider.language_code("om") == "om"
    assert provider.language_code("so") is None


def test_addis_missing_key_is_a_skip():
    provider = AddisProvider()
    supported, reason = provider.supports("am")
    # Environment may or may not have a key; the contract is either supported or explained.
    assert isinstance(supported, bool)
    if not supported:
        assert "missing credential" in reason


def test_elevenlabs_parses_words_and_filters_non_word_events(tmp_path, monkeypatch):
    monkeypatch.setenv("ELEVENLABS_API_KEY", "test-key")

    def fake_request(method, url, **kwargs):
        return _Response(
            {
                "language_code": "amh",
                "text": "ሰላም እኔ ነኝ",
                "words": [
                    {"text": "ሰላም", "start": 0.0, "end": 0.5, "type": "word"},
                    {"text": "<laughter>", "start": 0.5, "end": 0.9, "type": "audio_event"},
                    {"text": "ነኝ", "start": 1.0, "end": 1.4, "type": "word"},
                ],
            }
        )

    monkeypatch.setattr("qalbench.providers.elevenlabs.request", fake_request)
    result = ElevenLabsProvider().transcribe(_clip(tmp_path))
    assert [w.text for w in result.words] == ["ሰላም", "ነኝ"]
    assert result.language_code == "amh"
    assert result.capabilities["word_confidence"] is False


def test_elevenlabs_does_not_claim_oromo_or_tigrinya():
    provider = ElevenLabsProvider()
    assert provider.language_code("am") == "amh"
    assert provider.language_code("so") == "som"
    assert provider.language_code("om") is None
    assert provider.language_code("ti") is None
