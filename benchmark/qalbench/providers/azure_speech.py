"""Azure AI Speech adapter (short-audio REST).

Azure documents ``am-ET`` and ``so-SO`` for fast transcription and returns
word-level ``Offset``/``Duration`` in 100 ns units, so it is a useful second
candidate for Amharic and Somali.  The short-audio endpoint accepts at most
~60 seconds per request; longer clips must be chunked, which the app's backend
does on the phone-side audio file.
"""

from __future__ import annotations

import os

from ..cost import price_card
from ..manifest import Clip
from ..metrics import HypothesisWord
from ._http import HttpError, request, require_success
from .base import ProviderError, ProviderResult, SttProvider

SHORT_AUDIO_LIMIT_S = 60.0


class AzureSpeechProvider(SttProvider):
    name = "azure"
    model = "fast-transcription"
    credential_env = "AZURE_SPEECH_KEY"

    def __init__(self, model: str | None = None, *, region: str | None = None):
        super().__init__(model)
        self.region = region or os.environ.get("AZURE_SPEECH_REGION")

    def transcribe(self, clip: Clip) -> ProviderResult:
        code = self.language_code(clip.language)
        if code is None:
            raise ProviderError(f"azure does not document support for {clip.language}")
        key = os.environ.get(self.credential_env or "")
        if not key:
            raise ProviderError(f"missing credential: set {self.credential_env}")
        if not self.region:
            raise ProviderError("AZURE_SPEECH_REGION is not set")
        if clip.duration_s > SHORT_AUDIO_LIMIT_S:
            raise ProviderError(
                f"clip is {clip.duration_s:.0f}s; the short-audio endpoint accepts up to "
                f"{SHORT_AUDIO_LIMIT_S:.0f}s. Chunk the audio (backend job) before benchmarking."
            )
        url = (
            f"https://{self.region}.t2t.speech.microsoft.com/speech/recognition/"
            f"conversation/cognitiveservices/v1?language={code}&format=detailed&wordLevelTimestamps=true"
        )
        audio = clip.path.read_bytes()
        content_type = _content_type(clip.path.suffix)
        try:
            response = require_success(
                request(
                    "POST",
                    url,
                    headers={
                        "Ocp-Apim-Subscription-Key": key,
                        "Content-Type": content_type,
                        "Accept": "application/json",
                    },
                    body=audio,
                    timeout=300,
                ),
                what=f"azure speech recognition ({code})",
            )
        except HttpError as exc:
            raise ProviderError(str(exc)) from exc
        payload = response.json()
        status = payload.get("RecognitionStatus")
        if status != "Success":
            raise ProviderError(f"azure recognition status {status!r}: {payload.get('ErrorDetails', '')}")
        nbest = payload.get("NBest") or []
        words: list[HypothesisWord] = []
        if nbest:
            for word in nbest[0].get("Words", []):
                offset = word.get("Offset")
                duration = word.get("Duration")
                words.append(
                    HypothesisWord(
                        text=str(word.get("Word", "")).strip(),
                        start=None if offset is None else int(offset) / 10_000_000.0,
                        end=None if (offset is None or duration is None) else (int(offset) + int(duration)) / 10_000_000.0,
                        confidence=_as_float(word.get("Confidence")),
                    )
                )
        card = price_card(self.name, self.model)
        return ProviderResult(
            provider=self.name,
            model=self.model,
            language=clip.language,
            text=str(payload.get("DisplayText", "")).strip(),
            words=words,
            latency_ms=response.elapsed_ms,
            billed_seconds=clip.duration_s,
            cost_usd=card.cost(clip.duration_s) if card else None,
            language_code=code,
            raw={"recognition_status": status},
        )


def _content_type(suffix: str) -> str:
    suffix = suffix.lower()
    if suffix == ".wav":
        return "audio/wav; codec=audio/pcm; samplerate=16000"
    if suffix in (".ogg", ".opus"):
        return "audio/ogg; codec=opus"
    return "audio/mpeg"


def _as_float(value) -> float | None:
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


__all__ = ["AzureSpeechProvider"]
