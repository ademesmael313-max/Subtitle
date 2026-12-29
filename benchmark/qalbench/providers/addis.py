"""Addis AI Scribe adapter.

Addis is the only vendor that documents Amharic, Afaan Oromo **and** Tigrinya,
which is why it is a first-choice candidate for three of the five launch
languages.  The product consequences of its output shape are recorded here so
the editor can be designed around them:

* **no punctuation** — smart line breaks must fall back to pauses and phrase
  heuristics, and translation may need a punctuation pass first;
* **no per-word confidence** — the confidence heatmap needs another signal
  (provider disagreement, or a limit to providers that return a score);
* **timing bias** — the vendor notes that on long Amharic audio captions tend
  to start ~0.15 s late and end ~0.4 s early, so padding is required and must
  be measured, not assumed.

CONTRACT STATUS: the HTTP contract below is **unverified**.  The vendor's
published SDK calls ``scribe.transcribe({audio, language, requestId})``; this
adapter maps that onto a REST call with a configurable base URL so the first
real run can confirm the endpoint and field names before any money is spent.
Set ``ADDIS_BASE_URL`` if the vendor's endpoint differs.
"""

from __future__ import annotations

import os

from ..cost import price_card
from ..manifest import Clip
from ..metrics import HypothesisWord
from ._http import HttpError, encode_multipart, guess_content_type, request, require_success
from .base import ProviderError, ProviderResult, SttProvider

DEFAULT_BASE_URL = "https://api.addis.ai/v1"
TRANSCRIBE_PATH = "/scribe/transcribe"

# Vendor-reported behaviour, carried into every result so the report can show it
# next to the measured numbers instead of hiding it in a README.
VENDOR_NOTES = [
    "no punctuation in output",
    "no per-word confidence scores",
    "vendor notes ~0.15 s late start and ~0.4 s early end on long Amharic audio",
]


class AddisProvider(SttProvider):
    name = "addis"
    model = "scribe"
    credential_env = "ADDIS_API_KEY"
    CAPABILITIES = {
        "punctuation": False,
        "word_confidence": False,
        "word_timestamps": True,
    }

    def __init__(self, model: str | None = None, *, base_url: str | None = None):
        super().__init__(model)
        self.base_url = (base_url or os.environ.get("ADDIS_BASE_URL") or DEFAULT_BASE_URL).rstrip("/")

    def transcribe(self, clip: Clip) -> ProviderResult:
        code = self.language_code(clip.language)
        if code is None:
            raise ProviderError(f"addis does not document support for {clip.language}")
        api_key = os.environ.get(self.credential_env or "")
        if not api_key:
            raise ProviderError(f"missing credential: set {self.credential_env}")
        audio = clip.path.read_bytes()
        body, content_type = encode_multipart(
            fields={"language": code, "request_id": clip.id},
            files={"file": (clip.path.name, audio, guess_content_type(str(clip.path)))},
        )
        try:
            response = require_success(
                request(
                    "POST",
                    f"{self.base_url}{TRANSCRIBE_PATH}",
                    headers={"Authorization": f"Bearer {api_key}", "Content-Type": content_type},
                    body=body,
                    timeout=300,
                ),
                what=f"addis scribe ({code})",
            )
        except HttpError as exc:
            raise ProviderError(str(exc)) from exc
        payload = response.json()
        result = payload.get("result") if isinstance(payload.get("result"), dict) else payload
        words = _parse_words(result.get("words") or payload.get("words") or [])
        text = str(result.get("text") or payload.get("text") or "").strip()
        if not text and words:
            text = " ".join(w.text for w in words)
        card = price_card(self.name, self.model)
        return ProviderResult(
            provider=self.name,
            model=self.model,
            language=clip.language,
            text=text,
            words=words,
            latency_ms=response.elapsed_ms,
            billed_seconds=clip.duration_s,
            cost_usd=card.cost(clip.duration_s, output_chars=len(text)) if card else None,
            language_code=code,
            capabilities=self.capabilities(),
            notes=list(VENDOR_NOTES),
            raw={"model": result.get("model"), "contract_verified": False},
        )


def _parse_words(raw_words: list) -> list[HypothesisWord]:
    words: list[HypothesisWord] = []
    for word in raw_words:
        if not isinstance(word, dict):
            continue
        text = str(word.get("text") or word.get("word") or "").strip()
        if not text:
            continue
        start = _number(word.get("start"), word.get("start_ms"), word.get("startMs"))
        end = _number(word.get("end"), word.get("end_ms"), word.get("endMs"))
        words.append(HypothesisWord(text=text, start=start, end=end, confidence=None))
    return words


def _number(seconds, milliseconds, camel_ms) -> float | None:
    if seconds is not None:
        try:
            return float(seconds)
        except (TypeError, ValueError):
            pass
    for value in (milliseconds, camel_ms):
        if value is not None:
            try:
                return float(value) / 1000.0
            except (TypeError, ValueError):
                continue
    return None


__all__ = ["AddisProvider", "VENDOR_NOTES"]
