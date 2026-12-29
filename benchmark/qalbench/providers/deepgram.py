"""Deepgram pre-recorded (batch) adapter.

Deepgram is billed per second of audio and returns word-level ``start``/``end``
in seconds with a per-word ``confidence``, which is what the editor's
confidence heatmap needs.
"""

from __future__ import annotations

import json
import os

from ..cost import price_card
from ..manifest import Clip
from ..metrics import HypothesisWord
from ._http import HttpError, guess_content_type, request, require_success
from .base import ProviderError, ProviderResult, SttProvider


class DeepgramProvider(SttProvider):
    name = "deepgram"
    model = "nova-3"
    credential_env = "DEEPGRAM_API_KEY"

    def transcribe(self, clip: Clip) -> ProviderResult:
        code = self.language_code(clip.language)
        if code is None:
            raise ProviderError(f"deepgram does not document support for {clip.language}")
        api_key = os.environ.get(self.credential_env or "")
        if not api_key:
            raise ProviderError(f"missing credential: set {self.credential_env}")
        query = (
            f"model={self.model}&language={code}&punctuate=true&smart_format=true"
            "&utterances=false"
        )
        url = f"https://api.deepgram.com/v1/listen?{query}"
        audio = clip.path.read_bytes()
        try:
            response = require_success(
                request(
                    "POST",
                    url,
                    headers={
                        "Authorization": f"Token {api_key}",
                        "Content-Type": guess_content_type(str(clip.path)),
                    },
                    body=audio,
                    timeout=300,
                ),
                what=f"deepgram listen ({self.model})",
            )
        except HttpError as exc:
            raise ProviderError(str(exc)) from exc
        payload = response.json()
        channels = payload.get("results", {}).get("channels") or []
        if not channels:
            raise ProviderError("deepgram returned no channels")
        alternative = (channels[0].get("alternatives") or [{}])[0]
        words = [
            HypothesisWord(
                text=str(word.get("word", "")).strip(),
                start=_as_float(word.get("start")),
                end=_as_float(word.get("end")),
                confidence=_as_float(word.get("confidence")),
            )
            for word in alternative.get("words", [])
        ]
        card = price_card(self.name, self.model)
        billed = payload.get("duration") or clip.duration_s
        return ProviderResult(
            provider=self.name,
            model=self.model,
            language=clip.language,
            text=str(alternative.get("transcript", "")).strip(),
            words=words,
            latency_ms=response.elapsed_ms,
            billed_seconds=float(billed) if billed else clip.duration_s,
            cost_usd=card.cost(float(billed)) if (card and billed) else None,
            language_code=code,
            raw={"deepgram_request_id": response.headers.get("x-dg-request-id", "")},
        )


def _as_float(value) -> float | None:
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


__all__ = ["DeepgramProvider"]
