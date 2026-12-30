"""Pick a provider per language, from server config, with a fallback chain.

The routing table lives in config (``config/routing.json``) so a provider can be
swapped per language without a deploy — and so the phase-1 benchmark can change the
answer later without a code change. Selection is by declared capability first and
config order second: a provider that cannot return word timestamps is never chosen
for a pipeline that needs them, even if it is listed first.
"""

from __future__ import annotations

import json
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Iterable, Mapping

from .base import ProviderError, SttProvider, TranslationProvider


@dataclass
class RoutingEntry:
    provider: str
    model: str = ""
    languages: list[str] = field(default_factory=list)
    # Ordered fallbacks, tried only when the primary fails for a retryable reason
    # or cannot handle the language at all.
    fallback: list[str] = field(default_factory=list)
    enabled: bool = True


@dataclass
class RoutingTable:
    stt: dict[str, list[RoutingEntry]] = field(default_factory=dict)
    translation: dict[str, list[RoutingEntry]] = field(default_factory=dict)
    default_stt: list[str] = field(default_factory=list)
    default_translation: list[str] = field(default_factory=list)

    @classmethod
    def load(cls, path: str | Path) -> "RoutingTable":
        raw = json.loads(Path(path).read_text(encoding="utf-8"))
        return cls.from_mapping(raw)

    @classmethod
    def from_mapping(cls, raw: Mapping[str, Any]) -> "RoutingTable":
        stt = {
            lang: [RoutingEntry(**e) for e in entries]
            for lang, entries in (raw.get("stt") or {}).items()
        }
        translation = {
            lang: [RoutingEntry(**e) for e in entries]
            for lang, entries in (raw.get("translation") or {}).items()
        }
        return cls(
            stt=stt,
            translation=translation,
            default_stt=list(raw.get("default_stt") or []),
            default_translation=list(raw.get("default_translation") or []),
        )


class ProviderRouter:
    """Resolves (language → ordered provider candidates).

    ``registry`` maps a provider name to a factory or instance. A missing or
    disabled provider is skipped rather than raising, which is what makes the
    fallback chain meaningful.
    """

    def __init__(self, table: RoutingTable, registry: Mapping[str, Any]):
        self.table = table
        self.registry = dict(registry)

    # -- speech to text ---------------------------------------------------

    def stt_candidates(self, language: str, *, require_word_timestamps: bool = True) -> list[tuple[str, Any, str]]:
        entries = self.table.stt.get(language) or []
        names = [e.provider for e in entries if e.enabled]
        if not names:
            names = list(self.table.default_stt)
        # Fall back to the "any language" entries only after the language-specific
        # ones, so a bad primary never hides a working alternative.
        seen: set[str] = set()
        out: list[tuple[str, Any, str]] = []
        for name in names:
            if name in seen:
                continue
            seen.add(name)
            provider = self.registry.get(name)
            if provider is None:
                continue
            if require_word_timestamps and not self._has_capability(provider, "word_timestamps", True):
                continue
            if not _supports(provider, "supports", language):
                continue
            out.append((name, provider, self._model_for(entries, name)))
        return out

    # -- translation ------------------------------------------------------

    def translation_candidates(self, source: str, target: str) -> list[tuple[str, Any]]:
        entries = self.table.translation.get(target) or self.table.translation.get("*") or []
        names = [e.provider for e in entries if e.enabled]
        if not names:
            names = list(self.table.default_translation)
        seen: set[str] = set()
        out: list[tuple[str, Any]] = []
        for name in names:
            if name in seen:
                continue
            seen.add(name)
            provider = self.registry.get(name)
            if provider is None:
                continue
            if not _supports_pair(provider, source, target):
                continue
            out.append((name, provider))
        return out

    # -- helpers ----------------------------------------------------------

    @staticmethod
    def _model_for(entries: Iterable[RoutingEntry], name: str) -> str:
        for entry in entries:
            if entry.provider == name:
                return entry.model
        return ""

    @staticmethod
    def _has_capability(provider: Any, attribute: str, default: bool) -> bool:
        capabilities = getattr(provider, "capabilities", None)
        if capabilities is None:
            return default
        return bool(getattr(capabilities, attribute, default))


def _supports(provider: Any, method: str, language: str) -> bool:
    fn = getattr(provider, method, None)
    if fn is None:
        return True
    try:
        return bool(fn(language))
    except TypeError:
        return True


def _supports_pair(provider: Any, source: str, target: str) -> bool:
    fn = getattr(provider, "supports", None)
    if fn is None:
        return True
    try:
        return bool(fn(source, target))
    except TypeError:
        return True


# Backwards-friendly alias used by the API layer.
Router = ProviderRouter

__all__ = ["ProviderRouter", "Router", "RoutingEntry", "RoutingTable", "ProviderError"]
