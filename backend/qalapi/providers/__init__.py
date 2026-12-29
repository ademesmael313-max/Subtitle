"""Provider adapters for speech-to-text and translation.

Every adapter declares what it can do (``capabilities``) and what it covers
(``supports``). The router uses those declarations rather than hardcoded language
lists, so adding a provider is a new file and a config entry — never a change to
the routing logic.

Provider keys are read from the environment inside the adapter and are never
logged, never returned in an API response, and never written to the database.
"""

from .base import Capabilities, SttProvider, TranslationProvider, ProviderError
from .router import Router, ProviderRouter
from .dryrun import DryRunStt, DryRunTranslation

__all__ = [
    "Capabilities",
    "SttProvider",
    "TranslationProvider",
    "ProviderError",
    "Router",
    "ProviderRouter",
    "DryRunStt",
    "DryRunTranslation",
]
