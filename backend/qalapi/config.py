"""Server configuration, all of it from the environment.

Provider keys live only here, read once at start-up, and are never placed in a
response, a log line, or the database. ``config.example.json`` documents the
routing table shape; the routing table itself is data, so a provider swap is a
config edit rather than a deploy.
"""

from __future__ import annotations

import json
import os
from dataclasses import dataclass, field
from pathlib import Path

from .providers.cost import PriceCard, PRICES
from .providers.router import RoutingTable
from .retention import RetentionPolicy


@dataclass
class Settings:
    host: str = "127.0.0.1"
    port: int = 8080
    database_path: str = "qal.db"
    audio_root: str = "audio"
    routing_path: str = "config/routing.json"
    retention: RetentionPolicy = field(default_factory=RetentionPolicy)
    prices: dict[tuple[str, str], PriceCard] = field(default_factory=lambda: dict(PRICES))
    max_upload_bytes: int = 25 * 1024 * 1024  # Addis Scribe's documented ceiling
    max_audio_seconds: float = 180.0
    stt_timeout_s: float = 300.0
    translation_timeout_s: float = 60.0
    max_attempts: int = 4
    base_backoff_s: float = 1.0
    max_backoff_s: float = 30.0
    requests_per_minute: int = 60
    audio_seconds_per_day: float = 60 * 60
    # Provider credentials. Read from the environment; never logged.
    addis_api_key: str | None = None
    google_api_key: str | None = None
    elevenlabs_api_key: str | None = None
    azure_translator_key: str | None = None
    azure_translator_region: str | None = None
    # Payments
    ledger_path: str = "qal_ledger.db"
    payments_path: str = "qal_payments.db"
    chapa_secret_key: str | None = None
    chapa_webhook_secret: str | None = None
    play_billing_enabled: bool = False
    play_service_account: str | None = None
    play_package_name: str | None = None
    sandbox_payments: bool = True

    @classmethod
    def from_env(cls) -> "Settings":
        def env_int(name: str, default: int) -> int:
            value = os.environ.get(name)
            return int(value) if value else default

        def env_float(name: str, default: float) -> float:
            value = os.environ.get(name)
            return float(value) if value else default

        return cls(
            host=os.environ.get("QAL_HOST", "127.0.0.1"),
            port=env_int("QAL_PORT", 8080),
            database_path=os.environ.get("QAL_DB", "qal.db"),
            audio_root=os.environ.get("QAL_AUDIO_ROOT", "audio"),
            routing_path=os.environ.get("QAL_ROUTING", "config/routing.json"),
            retention=RetentionPolicy(transcript_days=env_int("QAL_TRANSCRIPT_DAYS", 30)),
            max_upload_bytes=env_int("QAL_MAX_UPLOAD_BYTES", 25 * 1024 * 1024),
            max_audio_seconds=env_float("QAL_MAX_AUDIO_SECONDS", 180.0),
            stt_timeout_s=env_float("QAL_STT_TIMEOUT", 300.0),
            translation_timeout_s=env_float("QAL_TRANSLATION_TIMEOUT", 60.0),
            max_attempts=env_int("QAL_MAX_ATTEMPTS", 4),
            base_backoff_s=env_float("QAL_BASE_BACKOFF", 1.0),
            max_backoff_s=env_float("QAL_MAX_BACKOFF", 30.0),
            requests_per_minute=env_int("QAL_RATE_LIMIT", 60),
            audio_seconds_per_day=env_float("QAL_QUOTA_SECONDS", 60 * 60),
            addis_api_key=os.environ.get("ADDIS_API_KEY"),
            google_api_key=os.environ.get("GOOGLE_API_KEY"),
            elevenlabs_api_key=os.environ.get("ELEVENLABS_API_KEY"),
            azure_translator_key=os.environ.get("AZURE_TRANSLATOR_KEY"),
            azure_translator_region=os.environ.get("AZURE_TRANSLATOR_REGION"),
            ledger_path=os.environ.get("QAL_LEDGER", "qal_ledger.db"),
            payments_path=os.environ.get("QAL_PAYMENTS", "qal_payments.db"),
            chapa_secret_key=os.environ.get("CHAPA_SECRET_KEY"),
            chapa_webhook_secret=os.environ.get("CHAPA_WEBHOOK_SECRET"),
            play_billing_enabled=os.environ.get("QAL_PLAY_BILLING", "0") == "1",
            play_service_account=os.environ.get("QAL_PLAY_SERVICE_ACCOUNT"),
            play_package_name=os.environ.get("QAL_PLAY_PACKAGE"),
            sandbox_payments=os.environ.get("QAL_SANDBOX_PAYMENTS", "1") == "1",
        )

    def routing_table(self) -> RoutingTable:
        path = Path(self.routing_path)
        if not path.exists():
            return RoutingTable()
        return RoutingTable.load(path)

    def provider_secrets(self) -> dict[str, str | None]:
        """Only the configured keys, for the adapters that need them."""
        return {
            "addis": self.addis_api_key,
            "google": self.google_api_key,
            "elevenlabs": self.elevenlabs_api_key,
            "azure_translator": self.azure_translator_key,
        }

    def describe(self) -> dict[str, object]:
        """A redacted view of the configuration, safe to return from an endpoint."""
        return {
            "host": self.host,
            "port": self.port,
            "database": self.database_path,
            "max_upload_bytes": self.max_upload_bytes,
            "max_audio_seconds": self.max_audio_seconds,
            "max_attempts": self.max_attempts,
            "requests_per_minute": self.requests_per_minute,
            "audio_seconds_per_day": self.audio_seconds_per_day,
            "providers_configured": sorted(k for k, v in self.provider_secrets().items() if v),
        }
