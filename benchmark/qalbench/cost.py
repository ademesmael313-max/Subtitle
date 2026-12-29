"""Cost model.

Prices are *inputs*, not truths: they are dated, sourced cards that a human
refreshes.  The harness reports cost per minute of audio and, more usefully,
cost per thousand correctly transcribed words, because a cheap engine that
hallucinates is the most expensive option on the list.

Billing units differ per provider (per second, per started 15 s, per started
minute).  ``billed_seconds`` is captured from the provider response when the
provider reports it and otherwise derived from audio duration, so the ledger
math is reproducible.
"""

from __future__ import annotations

import math
from dataclasses import dataclass


@dataclass(frozen=True)
class PriceCard:
    provider: str
    model: str
    #: USD per audio minute.  None when the provider bills per output character.
    usd_per_audio_minute: float | None = None
    #: Local-currency price per 1,000 output characters (Addis bills this way).
    local_per_1k_output_chars: float | None = None
    currency: str = "USD"
    #: Placeholder FX rate; the report prints the date it was read.
    fx_to_usd: float = 1.0
    billing_unit: str = "second"  # "second" | "started_15s" | "started_minute"
    source_url: str = ""
    checked_on: str = ""
    notes: str = ""

    def cost(self, audio_seconds: float, output_chars: int | None = None) -> float | None:
        """Cost in USD.  None when the card cannot price this clip."""
        if self.local_per_1k_output_chars is not None:
            if not output_chars:
                return None
            return output_chars / 1000.0 * self.local_per_1k_output_chars * self.fx_to_usd
        if self.usd_per_audio_minute is None:
            return None
        if self.billing_unit == "second":
            return audio_seconds / 60.0 * self.usd_per_audio_minute
        if self.billing_unit == "started_15s":
            return math.ceil(audio_seconds / 15.0) * (15.0 / 60.0) * self.usd_per_audio_minute
        return math.ceil(audio_seconds / 60.0) * self.usd_per_audio_minute


# Rates below were read from provider pricing pages on the date shown.  They
# are placeholders for the first run and MUST be re-checked before a purchase
# decision; the report prints the date next to every price.
PRICE_CARDS: dict[tuple[str, str], PriceCard] = {
    ("addis", "scribe"): PriceCard(
        provider="addis",
        model="scribe",
        local_per_1k_output_chars=3.5,
        currency="ETB",
        # PLACEHOLDER: replace with the bank rate on the day of the run.
        fx_to_usd=0.0195,
        billing_unit="second",
        source_url="https://addisassistant.com/pricing",
        checked_on="2026-12-29",
        notes=(
            "3.5 ETB per 1,000 output characters. Latin-script languages produce "
            "roughly twice the characters per minute of Amharic, so the per-minute "
            "cost differs by language; the harness measures output characters from "
            "the run instead of assuming a rate."
        ),
    ),
    ("google", "chirp_2"): PriceCard(
        provider="google",
        model="chirp_2",
        # Privacy-safe default: the documented rate without the data-logging opt-in.
        usd_per_audio_minute=0.024,
        billing_unit="second",
        source_url="https://cloud.google.com/speech-to-text/pricing",
        checked_on="2026-12-29",
        notes=(
            "Documented standard rate is $0.016/min with the data-logging opt-in and "
            "$0.024/min without it; the no-logging rate is used here because the product "
            "does not opt in. First 60 minutes/month are free. Confirm the chirp_2 tier."
        ),
    ),
    ("google", "chirp_3"): PriceCard(
        provider="google",
        model="chirp_3",
        usd_per_audio_minute=0.024,
        billing_unit="second",
        source_url="https://cloud.google.com/speech-to-text/pricing",
        checked_on="2026-12-29",
        notes=(
            "Same no-logging rate as chirp_2; the exact chirp_3 tier was not confirmed "
            "from the pricing page, so treat this as a placeholder to verify."
        ),
    ),
    ("deepgram", "nova-3"): PriceCard(
        provider="deepgram",
        model="nova-3",
        usd_per_audio_minute=0.0043,
        billing_unit="second",
        source_url="https://developers.deepgram.com/pricing",
        checked_on="2026-12-29",
        notes="Pre-recorded monolingual rate; multilingual mode is billed higher.",
    ),
    ("openai", "gpt-4o-transcribe"): PriceCard(
        provider="openai",
        model="gpt-4o-transcribe",
        usd_per_audio_minute=0.006,
        billing_unit="second",
        source_url="https://openai.com/api/pricing/",
        checked_on="2026-12-29",
        notes="Deprecated model (shutdown 2027-02-26); kept as a timing-capable baseline.",
    ),
    # gpt-transcribe has no price card on purpose: an unpriced provider cannot
    # win the recommendation.  Add the verified rate before a decision.
    ("azure", "fast-transcription"): PriceCard(
        provider="azure",
        model="fast-transcription",
        usd_per_audio_minute=0.0167,
        billing_unit="second",
        source_url="https://azure.microsoft.com/pricing/details/cognitive-services/speech-services/",
        checked_on="2026-12-29",
        notes="Placeholder derived from the standard hourly rate; confirm the tier and region.",
    ),
    ("openai", "whisper-1"): PriceCard(
        provider="openai",
        model="whisper-1",
        usd_per_audio_minute=0.006,
        billing_unit="second",
        source_url="https://openai.com/api/pricing/",
        checked_on="2026-12-29",
        notes="Legacy model kept as a baseline.",
    ),
    ("assemblyai", "best"): PriceCard(
        provider="assemblyai",
        model="best",
        usd_per_audio_minute=0.0062,
        billing_unit="second",
        source_url="https://www.assemblyai.com/pricing",
        checked_on="2026-12-29",
        notes="Confirm the speech-to-text tier; word timestamps are included.",
    ),
    ("dryrun", "dryrun"): PriceCard(
        provider="dryrun",
        model="dryrun",
        usd_per_audio_minute=0.0,
        billing_unit="second",
        source_url="local",
        checked_on="2026-12-29",
        notes="Offline stub used by the smoke test; never a real candidate.",
    ),
}


def price_card(provider: str, model: str) -> PriceCard | None:
    return PRICE_CARDS.get((provider, model))


def cost_per_minute(provider: str, model: str) -> float | None:
    card = price_card(provider, model)
    return None if card is None else card.usd_per_audio_minute


def cost_per_thousand_correct_words(cost_usd: float, correct_words: int) -> float | None:
    """Lower is better.  None when no words were correct (infinite cost)."""
    if correct_words <= 0:
        return None
    return cost_usd / (correct_words / 1000.0)


def credits_for(audio_seconds: float) -> int:
    """Product rule: 1 credit = 1 started minute of transcription."""
    if audio_seconds <= 0:
        return 0
    return math.ceil(audio_seconds / 60.0)
