"""Provider registry.

Adding a provider means adding one module plus one entry here; nothing in the
scoring, reporting or recommendation code changes.
"""

from __future__ import annotations

from .base import ProviderError, ProviderResult, SttProvider

_REGISTRY: dict[str, type[SttProvider]] = {}


def _register(cls: type[SttProvider]) -> type[SttProvider]:
    _REGISTRY[cls.name] = cls
    return cls


from .addis import AddisProvider  # noqa: E402
from .assemblyai import AssemblyAiProvider  # noqa: E402
from .azure_speech import AzureSpeechProvider  # noqa: E402
from .deepgram import DeepgramProvider  # noqa: E402
from .elevenlabs import ElevenLabsProvider  # noqa: E402
from .dryrun import DryrunProvider  # noqa: E402
from .google_stt import GoogleSttProvider  # noqa: E402
from .openai_whisper import OpenAiTranscribeProvider  # noqa: E402

_register(DryrunProvider)
_register(GoogleSttProvider)
_register(DeepgramProvider)
_register(AzureSpeechProvider)
_register(OpenAiTranscribeProvider)
_register(AssemblyAiProvider)
_register(AddisProvider)
_register(ElevenLabsProvider)


def provider_names() -> list[str]:
    return sorted(_REGISTRY)


def build_provider(name: str, model: str | None = None, **options) -> SttProvider:
    try:
        cls = _REGISTRY[name]
    except KeyError:
        raise ProviderError(
            f"unknown provider {name!r}; known providers: {', '.join(provider_names())}"
        ) from None
    return cls(model=model, **options)


def default_models() -> dict[str, list[str]]:
    """Models the runner sweeps when ``--models`` is not given."""
    return {
        "dryrun": ["dryrun"],
        "google": ["chirp_2"],
        "deepgram": ["nova-3"],
        "azure": ["fast-transcription"],
        "openai": ["gpt-transcribe"],
        "assemblyai": ["best"],
        "addis": ["scribe"],
        "elevenlabs": ["scribe_v2"],
    }


__all__ = [
    "AddisProvider",
    "AssemblyAiProvider",
    "AzureSpeechProvider",
    "DeepgramProvider",
    "ElevenLabsProvider",
    "DryrunProvider",
    "GoogleSttProvider",
    "OpenAiTranscribeProvider",
    "ProviderError",
    "ProviderResult",
    "SttProvider",
    "build_provider",
    "default_models",
    "provider_names",
]
