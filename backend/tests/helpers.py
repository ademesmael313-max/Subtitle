"""Shared fixtures for the backend tests."""

from __future__ import annotations

import json
import tempfile
from pathlib import Path

from qalapi.api import Api
from qalapi.auth import TokenService
from qalapi.config import Settings
from qalapi.jobs import JobEngine
from qalapi.providers.dryrun import DryRunStt, DryRunTranslation
from qalapi.providers.router import ProviderRouter, RoutingTable
from qalapi.retention import AudioVault
from qalapi.store import Store

ROUTING = {
    "stt": {
        "am": [{"provider": "dryrun"}],
        "om": [{"provider": "dryrun"}],
        "ti": [{"provider": "dryrun"}],
        "so": [{"provider": "dryrun"}],
        "en": [{"provider": "dryrun"}],
    },
    "translation": {
        "en": [{"provider": "dryrun_translation"}],
        "am": [{"provider": "dryrun_translation"}],
    },
    "default_stt": ["dryrun"],
    "default_translation": ["dryrun_translation"],
}


def make_settings(tmp, **overrides) -> Settings:
    tmp = Path(tmp)
    routing = tmp / "routing.json"
    routing.write_text(json.dumps(ROUTING), encoding="utf-8")
    settings = Settings(
        database_path=str(tmp / "qal.db"),
        audio_root=str(tmp / "audio"),
        routing_path=str(routing),
        **overrides,
    )
    return settings


def build(tmp, *, registry: dict | None = None, **overrides):
    settings = make_settings(tmp, **overrides)
    store = Store(settings.database_path)
    vault = AudioVault(settings.audio_root, settings.retention)
    tokens = TokenService(secret=b"test-secret")
    registry = dict(registry or {"dryrun": DryRunStt(), "dryrun_translation": DryRunTranslation()})
    router = ProviderRouter(settings.routing_table(), registry)
    engine = JobEngine(store, vault, router, settings, sleep=lambda _s: None)
    api = Api(store, vault, engine, settings, tokens)
    return api, engine, store, vault, tokens, settings


def tmpdir() -> tempfile.TemporaryDirectory:
    return tempfile.TemporaryDirectory()
