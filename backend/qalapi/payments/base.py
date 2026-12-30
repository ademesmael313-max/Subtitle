"""The payment contract.

Two rules shape this interface, and both exist because of real failures:

1. **The client never tells the server a payment succeeded.** The app shows a
   success screen, and the server ignores it and calls ``verify`` itself. A
   compromised client cannot credit itself.
2. **A provider call is identified by the merchant's own reference.** The server
   generates it, stores it, and matches it on the way back. Webhooks are a signal
   to go and verify, never a source of truth on their own.
"""

from __future__ import annotations

from dataclasses import dataclass
from enum import Enum
from typing import Protocol, runtime_checkable


class PaymentStatus(str, Enum):
    PENDING = "pending"
    SUCCEEDED = "succeeded"
    FAILED = "failed"
    CANCELLED = "cancelled"
    REFUNDED = "refunded"
    PARTIALLY_REFUNDED = "partially_refunded"
    DUPLICATE = "duplicate"


@dataclass(frozen=True)
class CheckoutSession:
    reference: str
    checkout_url: str | None
    provider: str
    expires_at: float | None = None

    def as_dict(self) -> dict:
        return {
            "reference": self.reference,
            "checkout_url": self.checkout_url,
            "provider": self.provider,
            "expires_at": self.expires_at,
        }


@dataclass(frozen=True)
class VerifiedPayment:
    reference: str
    status: PaymentStatus
    amount_minor: int
    currency: str
    provider: str
    provider_reference: str | None = None
    raw: dict | None = None


@runtime_checkable
class PaymentProvider(Protocol):
    name: str
    # Whether this provider can be used at all in the current merchant
    # configuration. False means "implemented but not permitted", and the reason
    # is in ``unavailable_reason``.
    available: bool
    unavailable_reason: str | None

    def create_checkout(
        self,
        *,
        reference: str,
        amount_minor: int,
        currency: str,
        description: str,
        return_url: str | None = None,
        customer: dict | None = None,
    ) -> CheckoutSession: ...

    def verify(self, reference: str) -> VerifiedPayment: ...

    def verify_webhook(self, raw_body: bytes, headers: dict[str, str]) -> VerifiedPayment | None: ...
