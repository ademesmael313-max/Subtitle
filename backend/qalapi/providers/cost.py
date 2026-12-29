"""Record what each job cost, in audio minutes and in money.

No payments in phase 5 — this only writes the ledger row so the numbers exist when
the credits phase arrives. Every job gets exactly one cost row, and the row is
keyed by job id, so a retried job that runs twice never double-counts.

Prices are per provider and per language where the provider bills that way: Addis
bills per output character and charges roughly twice as much for Latin-script
languages, which is why the character rate is looked up by language.
"""

from __future__ import annotations

from dataclasses import dataclass

# Prices as documented on 2026-12-29. These are *reference* values used to
# estimate cost, not invoices; a real charge must be reconciled against the
# provider's own usage record.
@dataclass(frozen=True)
class PriceCard:
    provider: str
    currency: str
    # Either a per-minute rate or a per-character rate, never both.
    per_audio_minute: float | None = None
    per_million_chars: float | None = None
    note: str = ""

    def cost(self, *, audio_seconds: float, characters: int, language: str = "") -> float:
        if self.per_audio_minute is not None:
            return round(self.per_audio_minute * (audio_seconds / 60.0), 6)
        if self.per_million_chars is not None:
            return round(self.per_million_chars * characters / 1_000_000, 6)
        return 0.0


# Addis: 3.5 ETB per 1,000 output characters. A 60-second Amharic clip produces
# roughly 1,000 characters, which is where the ~ETB 1.40/min figure comes from;
# Latin-script output runs about 2x the character count for the same audio.
PRICES: dict[tuple[str, str], PriceCard] = {
    ("addis", "am"): PriceCard("addis", "ETB", per_million_chars=3_500.0, note="3.5 ETB per 1,000 characters"),
    ("addis", "om"): PriceCard("addis", "ETB", per_million_chars=7_000.0, note="~2x Amharic for Latin script"),
    ("addis", "ti"): PriceCard("addis", "ETB", per_million_chars=3_500.0, note="same script as Amharic"),
    ("addis", "so"): PriceCard("addis", "ETB", per_million_chars=7_000.0, note="~2x Amharic for Latin script"),
    ("addis", "en"): PriceCard("addis", "ETB", per_million_chars=7_000.0, note="~2x Amharic for Latin script"),
    ("google", "*"): PriceCard("google", "USD", per_audio_minute=0.016, note="with data logging enabled"),
    ("elevenlabs", "*"): PriceCard("elevenlabs", "USD", per_audio_minute=0.22 / 60, note="Scribe v2 batch, $0.22 per audio hour"),
    ("dryrun", "*"): PriceCard("dryrun", "USD", per_audio_minute=0.0, note="offline provider, no charge"),
}


def price_for(provider: str, language: str = "") -> PriceCard | None:
    return PRICES.get((provider, language)) or PRICES.get((provider, "*"))


@dataclass
class CostRecord:
    job_id: str
    provider: str
    model: str
    language: str
    audio_seconds: float
    characters: int
    currency: str
    amount: float
    stage: str  # "stt" | "translation"

    def as_row(self) -> dict[str, object]:
        return {
            "job_id": self.job_id,
            "provider": self.provider,
            "model": self.model,
            "language": self.language,
            "audio_seconds": round(self.audio_seconds, 3),
            "characters": self.characters,
            "currency": self.currency,
            "amount": self.amount,
            "stage": self.stage,
        }


def estimate(
    job_id: str,
    provider: str,
    model: str,
    language: str,
    *,
    audio_seconds: float,
    characters: int,
    stage: str = "stt",
) -> CostRecord | None:
    card = price_for(provider, language)
    if card is None:
        return None
    return CostRecord(
        job_id=job_id,
        provider=provider,
        model=model,
        language=language,
        audio_seconds=audio_seconds,
        characters=characters,
        currency=card.currency,
        amount=card.cost(audio_seconds=audio_seconds, characters=characters, language=language),
        stage=stage,
    )
