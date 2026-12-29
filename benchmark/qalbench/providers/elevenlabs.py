"""ElevenLabs Scribe adapter.

Scribe v2/v3 documents 90+ languages including Amharic (``amh``) and Somali
(``som``), and returns word-level timings when
``timestamps_granularity=word`` is requested.  It does not return per-word
confidence, so the confidence heatmap cannot be driven from it.

Note: Scribe's documented language list does **not** include Afaan Oromo or
Tigrinya.  Those two are therefore ``None`` in ``languages.py`` and the harness
skips them with a reason rather than sending an unsupported locale.
"""

from __future__ import annotations

import os

from ..cost import price_card
from ..manifest import Clip
from ..metrics import HypothesisWord
from ._http import HttpError, encode_multipart, guess_content_type, request, require_success
from .base import ProviderError, ProviderResult, SttProvider

ENDPOINT = "https://api.elevenlabs.io/v1/speech-to-text"


class ElevenLabsProvider(SttProvider):
    name = "elevenlabs"
    model = "scribe_v2"
    credential_env = "ELEVENLABS_API_KEY"
    CAPABILITIES = {
        "punctuation": True,
        "word_confidence": False,
        "word_timestamps": True,
    }

    def transcribe(self, clip: Clip) -> ProviderResult:
        code = self.language_code(clip.language)
        if code is None:
            raise ProviderError(f"elevenlabs scribe does not document support for {clip.language}")
        api_key = os.environ.get(self.credential_env or "")
        if not api_key:
            raise ProviderError(f"missing credential: set {self.credential_env}")
        audio = clip.path.read_bytes()
        body, content_type = encode_multipart(
            fields={
                "model_id": self.model,
                "language_code": code,
                "timestamps_granularity": "word",
                "tag_audio_events": "false",
            },
            files={"file": (clip.path.name, audio, guess_content_type(str(clip.path)))},
        )
        try:
            response = require_success(
                request(
                    "POST",
                    ENDPOINT,
                    headers={"xi-api-key": api_key, "Content-Type": content_type},
                    body=body,
                    timeout=300,
                ),
                what=f"elevenlabs scribe ({code})",
            )
        except HttpError as exc:
            raise ProviderError(str(exc)) from exc
        payload = response.json()
        words = [
            HypothesisWord(
                text=str(word.get("text", "")).strip(),
                start=_as_float(word.get("start")),
                end=_as_float(word.get("end")),
                confidence=None,
            )
            for word in payload.get("words", [])
            if word.get("type", "word") == "word"
        ]
        card = price_card(self.name, self.model)
        return ProviderResult(
            provider=self.name,
            model=self.model,
            language=clip.language,
            text=str(payload.get("text", "")).strip(),
            words=words,
            latency_ms=response.elapsed_ms,
            billed_seconds=clip.duration_s,
            cost_usd=card.cost(clip.duration_s) if card else None,
            language_code=payload.get("language_code") or code,
            capabilities=self.capabilities(),
            notes=["no per-word confidence scores"],
            raw={"detected_language": payload.get("language_code")},
        )


def _as_float(value) -> float | None:
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


__all__ = ["ElevenLabsProvider"]
