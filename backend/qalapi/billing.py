"""Turning a job into credits, and settling it.

One credit is one **started** minute of transcription. "Started" is the important
word: a 5-second clip costs a credit, because the provider is called and bills for
it. Rounding up is the only rule that cannot be gamed by splitting a clip into
many tiny jobs.

Translation is priced separately and **shown before the user confirms**, because it
is an optional step and its cost depends on the target language. The quote endpoint
returns both numbers so the UI can say "this will use 2 credits" rather than
surprising anyone after the fact.
"""

from __future__ import annotations

import math
from dataclasses import dataclass

from .ledger import InsufficientCredits, Ledger

# Credits per started minute, by language. Ethiopic-script transcription costs more
# on every provider we looked at, so the price follows the cost rather than hiding it.
STT_CREDITS_PER_MINUTE: dict[str, int] = {
    "am": 1,
    "ti": 1,
    "om": 2,
    "so": 1,
    "en": 1,
}
DEFAULT_STT_CREDITS_PER_MINUTE = 1

# Translation is charged per started minute of *output*, at a lower rate than STT
# because it is a text operation, not an audio one.
TRANSLATION_CREDITS_PER_MINUTE: dict[str, int] = {
    "am": 1,
    "ti": 1,
    "om": 1,
    "so": 1,
    "en": 1,
}
DEFAULT_TRANSLATION_CREDITS_PER_MINUTE = 1


@dataclass(frozen=True)
class Quote:
    stt_credits: int
    translation_credits: int
    total: int
    audio_minutes: float

    def as_dict(self) -> dict:
        return {
            "stt_credits": self.stt_credits,
            "translation_credits": self.translation_credits,
            "total": self.total,
            "audio_minutes": round(self.audio_minutes, 3),
        }


def started_minutes(duration_ms: int) -> int:
    """Whole minutes, rounded up. A 1 ms clip is one minute."""
    if duration_ms <= 0:
        return 1
    return max(1, math.ceil(duration_ms / 60_000))


def stt_credits(language: str, duration_ms: int) -> int:
    return started_minutes(duration_ms) * STT_CREDITS_PER_MINUTE.get(language, DEFAULT_STT_CREDITS_PER_MINUTE)


def translation_credits(target_language: str | None, duration_ms: int) -> int:
    if not target_language:
        return 0
    return started_minutes(duration_ms) * TRANSLATION_CREDITS_PER_MINUTE.get(
        target_language, DEFAULT_TRANSLATION_CREDITS_PER_MINUTE
    )


def quote(language: str, duration_ms: int, target_language: str | None = None) -> Quote:
    stt = stt_credits(language, duration_ms)
    translation = translation_credits(target_language, duration_ms)
    return Quote(
        stt_credits=stt,
        translation_credits=translation,
        total=stt + translation,
        audio_minutes=duration_ms / 60_000,
    )


class BillingService:
    """Reserves, charges and releases credits around a job's life.

    The three operations are deliberately separate and each idempotent, because
    they happen at different times and any of them can be retried after a crash:

    * ``reserve`` when the job starts — the credits are held, not spent;
    * ``charge`` when the job succeeds — the hold becomes a debit;
    * ``release`` when the job fails or is cancelled — the hold is returned.

    A job that is charged and then retried charges once, because ``charge`` is
    keyed on the job id.
    """

    def __init__(self, ledger: Ledger):
        self.ledger = ledger

    def reserve(self, user_id: str, job_id: str, credits: int, *, idempotency_key: str | None = None) -> int:
        return self.ledger.reserve(user_id, job_id, credits, idempotency_key=idempotency_key)

    def charge(self, user_id: str, job_id: str, *, idempotency_key: str | None = None) -> int:
        return self.ledger.charge(user_id, job_id, idempotency_key=idempotency_key)

    def release(self, user_id: str, job_id: str) -> int:
        return self.ledger.release(user_id, job_id)

    def balance(self, user_id: str):
        return self.ledger.balance(user_id)


__all__ = [
    "Quote",
    "BillingService",
    "quote",
    "started_minutes",
    "stt_credits",
    "translation_credits",
    "InsufficientCredits",
]
