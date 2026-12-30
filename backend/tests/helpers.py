"""Shared fixtures for the backend tests."""

from __future__ import annotations

import json
import tempfile
from pathlib import Path

from qalapi.api import Api
from qalapi.auth import TokenService
from qalapi.config import Settings
from qalapi.billing import BillingService
from qalapi.catalog import Catalog
from qalapi.jobs import JobEngine
from qalapi.ledger import Ledger
from qalapi.payments.chapa import ChapaProvider
from qalapi.payments.play import PlayBillingProvider
from qalapi.payments.sandbox import SandboxProvider
from qalapi.webhooks import WebhookProcessor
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


def build(tmp, *, registry: dict | None = None, credits: int = 1_000, **overrides):
    tmp = Path(tmp)
    settings = make_settings(tmp, **overrides)
    store = Store(settings.database_path)
    vault = AudioVault(settings.audio_root, settings.retention)
    tokens = TokenService(secret=b"test-secret")
    registry = dict(registry or {"dryrun": DryRunStt(), "dryrun_translation": DryRunTranslation()})
    router = ProviderRouter(settings.routing_table(), registry)

    ledger = Ledger(tmp / "ledger.db")
    webhooks = WebhookProcessor(tmp / "payments.db")
    billing = BillingService(ledger)
    if credits:
        ledger.grant("u1", "topup", credits, idempotency_key="seed")
        ledger.grant("user-1", "topup", credits, idempotency_key="seed")
        ledger.grant("user-2", "topup", credits, idempotency_key="seed")
        ledger.grant("user-3", "topup", credits, idempotency_key="seed")
    engine = JobEngine(store, vault, router, settings, billing=billing, sleep=lambda _s: None)
    api = Api(
        store, vault, engine, settings, tokens,
        ledger=ledger,
        catalog=Catalog(),
        billing=billing,
        webhooks=webhooks,
        payments={"sandbox": SandboxProvider(), "chapa": ChapaProvider(secret_key=None), "play": PlayBillingProvider(enabled=False)},
    )
    return api, engine, store, vault, tokens, settings, ledger, webhooks, billing


def tmpdir() -> tempfile.TemporaryDirectory:
    return tempfile.TemporaryDirectory()
