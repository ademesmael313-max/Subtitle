"""AssemblyAI adapter: upload, create transcript, poll.

Included because it is a common third candidate for low-resource African
languages and because it exercises a different API shape (asynchronous job
with polling), which is the same shape the Qal backend will use for long jobs.
"""

from __future__ import annotations

import os
import time

from ..cost import price_card
from ..manifest import Clip
from ..metrics import HypothesisWord
from ._http import HttpError, guess_content_type, request, require_success
from .base import ProviderError, ProviderResult, SttProvider

UPLOAD_URL = "https://api.assemblyai.com/v2/upload"
TRANSCRIPT_URL = "https://api.assemblyai.com/v2/transcript"
POLL_INTERVAL_S = 2.0
POLL_TIMEOUT_S = 300.0


class AssemblyAiProvider(SttProvider):
    name = "assemblyai"
    model = "best"
    credential_env = "ASSEMBLYAI_API_KEY"

    def _headers(self, content_type: str | None = None) -> dict[str, str]:
        api_key = os.environ.get(self.credential_env or "")
        if not api_key:
            raise ProviderError(f"missing credential: set {self.credential_env}")
        headers = {"Authorization": api_key}
        if content_type:
            headers["Content-Type"] = content_type
        return headers

    def transcribe(self, clip: Clip) -> ProviderResult:
        code = self.language_code(clip.language)
        if code is None:
            raise ProviderError(f"assemblyai does not document support for {clip.language}")
        audio = clip.path.read_bytes()
        try:
            upload = require_success(
                request(
                    "POST",
                    UPLOAD_URL,
                    headers=self._headers("application/octet-stream"),
                    body=audio,
                    timeout=300,
                ),
                what="assemblyai upload",
            ).json()
            upload_url = upload.get("upload_url")
            if not upload_url:
                raise ProviderError("assemblyai upload returned no upload_url")
            created = require_success(
                request(
                    "POST",
                    TRANSCRIPT_URL,
                    headers=self._headers("application/json"),
                    body=b'{"audio_url":"' + upload_url.encode() + b'","language_code":"' + code.encode() + b'"}',
                    timeout=120,
                ),
                what="assemblyai transcript create",
            ).json()
            transcript_id = created.get("id")
            if not transcript_id:
                raise ProviderError("assemblyai transcript create returned no id")
        except HttpError as exc:
            raise ProviderError(str(exc)) from exc

        started = time.monotonic()
        while True:
            try:
                poll = require_success(
                    request(
                        "GET",
                        f"{TRANSCRIPT_URL}/{transcript_id}",
                        headers=self._headers(),
                        timeout=120,
                    ),
                    what="assemblyai transcript poll",
                ).json()
            except HttpError as exc:
                raise ProviderError(str(exc)) from exc
            status = poll.get("status")
            if status == "completed":
                break
            if status == "error":
                raise ProviderError(f"assemblyai job failed: {poll.get('error', 'unknown error')}")
            if time.monotonic() - started > POLL_TIMEOUT_S:
                raise ProviderError(f"assemblyai job timed out after {POLL_TIMEOUT_S:.0f}s")
            time.sleep(POLL_INTERVAL_S)

        words = [
            HypothesisWord(
                text=str(word.get("text", "")).strip(),
                start=_as_float(word.get("start"), scale=1000.0),
                end=_as_float(word.get("end"), scale=1000.0),
                confidence=_as_float(word.get("confidence")),
            )
            for word in poll.get("words", [])
        ]
        card = price_card(self.name, self.model)
        audio_duration = _as_float(poll.get("audio_duration")) or clip.duration_s
        return ProviderResult(
            provider=self.name,
            model=self.model,
            language=clip.language,
            text=str(poll.get("text", "")).strip(),
            words=words,
            latency_ms=(time.monotonic() - started) * 1000.0,
            billed_seconds=audio_duration,
            cost_usd=card.cost(audio_duration) if card else None,
            language_code=code,
            raw={"transcript_id": transcript_id, "content_type": guess_content_type(str(clip.path))},
        )


def _as_float(value, scale: float = 1.0) -> float | None:
    try:
        return float(value) / scale
    except (TypeError, ValueError):
        return None


__all__ = ["AssemblyAiProvider"]
