"""OpenAI audio transcription adapter.

Two shapes are supported because OpenAI is mid-migration:

``gpt-transcribe`` (current)
    Takes ``languages`` (a list), returns ``text`` and detected ``languages``.
    It does **not** expose word timestamps, so the harness records
    ``timestamp_source="none"`` and the recommendation gate blocks it from
    winning the editor timeline.

``whisper-1`` (legacy, scheduled shutdown 2027-02-26)
    Supports ``verbose_json`` plus ``timestamp_granularities[]=word``.  Kept as
    a timing-capable baseline for this benchmark only.
"""

from __future__ import annotations

import os

from ..cost import price_card
from ..manifest import Clip
from ..metrics import HypothesisWord
from ._http import HttpError, encode_multipart, guess_content_type, request, require_success
from .base import ProviderError, ProviderResult, SttProvider

LEGACY_WORD_TIMESTAMP_MODELS = ("whisper-1",)


class OpenAiTranscribeProvider(SttProvider):
    name = "openai"
    model = "gpt-transcribe"
    credential_env = "OPENAI_API_KEY"
    endpoint = "https://api.openai.com/v1/audio/transcriptions"

    @property
    def supports_word_timestamps(self) -> bool:
        return self.model in LEGACY_WORD_TIMESTAMP_MODELS

    def transcribe(self, clip: Clip) -> ProviderResult:
        code = self.language_code(clip.language)
        if code is None:
            raise ProviderError(f"openai does not document support for {clip.language}")
        api_key = os.environ.get(self.credential_env or "")
        if not api_key:
            raise ProviderError(f"missing credential: set {self.credential_env}")
        audio = clip.path.read_bytes()
        fields: dict[str, str | list[str]] = {"model": self.model}
        if self.supports_word_timestamps:
            fields["language"] = code
            fields["response_format"] = "verbose_json"
            fields["timestamp_granularities"] = ["word"]
        else:
            fields["languages"] = [code]
            fields["response_format"] = "json"
        body, content_type = encode_multipart(
            fields=fields,
            files={"file": (clip.path.name, audio, guess_content_type(str(clip.path)))},
        )
        try:
            response = require_success(
                request(
                    "POST",
                    self.endpoint,
                    headers={"Authorization": f"Bearer {api_key}", "Content-Type": content_type},
                    body=body,
                    timeout=300,
                ),
                what=f"openai transcription ({self.model})",
            )
        except HttpError as exc:
            raise ProviderError(str(exc)) from exc
        payload = response.json()
        words = [
            HypothesisWord(
                text=str(word.get("word", "")).strip(),
                start=_as_float(word.get("start")),
                end=_as_float(word.get("end")),
                confidence=None,  # the API does not expose per-word confidence
            )
            for word in payload.get("words", [])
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
            language_code=code,
            raw={
                "has_word_timestamps": bool(words),
                "detected_languages": [
                    item.get("code") for item in payload.get("languages", []) if isinstance(item, dict)
                ],
            },
        )


def _as_float(value) -> float | None:
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


__all__ = ["OpenAiTranscribeProvider"]
