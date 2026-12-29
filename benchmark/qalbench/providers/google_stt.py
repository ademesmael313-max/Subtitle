"""Google Cloud Speech-to-Text v2 adapter.

Uses the synchronous ``recognize`` method with inline audio, which is exactly
what the app's backend does for short clips: the phone uploads compressed
audio (target <= 1 MB for a 3-minute clip), never video.

Credentials: ``GOOGLE_ACCESS_TOKEN`` (an OAuth bearer token) or the ``gcloud``
CLI on PATH (``gcloud auth print-access-token``).  ``GOOGLE_CLOUD_PROJECT`` is
required.  No key material is ever read from the repository.
"""

from __future__ import annotations

import base64
import json
import os
import subprocess

from ..cost import price_card
from ..manifest import Clip
from ..metrics import HypothesisWord
from ._http import HttpError, guess_content_type, request, require_success
from .base import ProviderError, ProviderResult, SttProvider, parse_google_duration

INLINE_AUDIO_LIMIT_BYTES = 10 * 1024 * 1024  # documented v2 inline limit


class GoogleSttProvider(SttProvider):
    name = "google"
    model = "chirp_2"
    credential_env = "GOOGLE_ACCESS_TOKEN"

    def __init__(self, model: str | None = None, *, project: str | None = None, location: str = "global"):
        super().__init__(model)
        self.project = project or os.environ.get("GOOGLE_CLOUD_PROJECT")

    def _access_token(self) -> str:
        token = os.environ.get("GOOGLE_ACCESS_TOKEN")
        if token:
            return token
        try:
            result = subprocess.run(
                ["gcloud", "auth", "print-access-token"],
                capture_output=True,
                text=True,
                timeout=30,
                check=True,
            )
        except (FileNotFoundError, subprocess.CalledProcessError, subprocess.TimeoutExpired) as exc:
            raise ProviderError(
                "no Google access token: set GOOGLE_ACCESS_TOKEN or run `gcloud auth login`"
            ) from exc
        return result.stdout.strip()

    def transcribe(self, clip: Clip) -> ProviderResult:
        code = self.language_code(clip.language)
        if code is None:
            raise ProviderError(f"google does not document support for {clip.language}")
        if not self.project:
            raise ProviderError("GOOGLE_CLOUD_PROJECT is not set")
        audio = clip.path.read_bytes()
        if len(audio) > INLINE_AUDIO_LIMIT_BYTES:
            raise ProviderError(
                f"audio is {len(audio) / 1e6:.1f} MB, above the {INLINE_AUDIO_LIMIT_BYTES} byte inline limit; "
                "compress before sending (the app targets <= 1 MB for 3 minutes)"
            )
        body = {
            "config": {
                "language_codes": [code],
                "model": self.model,
                "enable_word_time_offsets": True,
                "auto_decoding_config": {},
            },
            "content": base64.b64encode(audio).decode("ascii"),
        }
        url = (
            f"https://speech.googleapis.com/v2/projects/{self.project}"
            f"/locations/global/recognizers/_:recognize"
        )
        try:
            response = require_success(
                request(
                    "POST",
                    url,
                    headers={
                        "Authorization": f"Bearer {self._access_token()}",
                        "Content-Type": "application/json",
                        "X-Goog-Api-Client": "qalbench/0.1",
                    },
                    body=json.dumps(body).encode("utf-8"),
                    timeout=300,
                ),
                what=f"google speech recognize ({self.model})",
            )
        except HttpError as exc:
            raise ProviderError(str(exc)) from exc
        payload = response.json()
        words: list[HypothesisWord] = []
        transcript_parts: list[str] = []
        for result in payload.get("results", []):
            alternatives = result.get("alternatives") or []
            if not alternatives:
                continue
            alternative = alternatives[0]
            transcript_parts.append(alternative.get("transcript", ""))
            for word in alternative.get("words", []):
                confidence = word.get("confidence")
                words.append(
                    HypothesisWord(
                        text=str(word.get("word", "")).strip(),
                        start=parse_google_duration(word.get("startOffset", "")),
                        end=parse_google_duration(word.get("endOffset", "")),
                        confidence=float(confidence) if confidence is not None else None,
                    )
                )
        card = price_card(self.name, self.model)
        return ProviderResult(
            provider=self.name,
            model=self.model,
            language=clip.language,
            text=" ".join(part for part in transcript_parts if part).strip(),
            words=words,
            latency_ms=response.elapsed_ms,
            billed_seconds=clip.duration_s,
            cost_usd=card.cost(clip.duration_s) if card else None,
            language_code=code,
            raw={"content_type": guess_content_type(str(clip.path))},
        )
