"""A deterministic payment provider with no network.

This is what the tests and the sandbox walkthrough use. It is not a mock that
returns success unconditionally: it models the states that actually break payment
code — pending, failed, cancelled, duplicate, refunded — so the server's handling
of each is exercised rather than assumed.

A reference ending in a known suffix selects the outcome, which keeps tests
readable:

    ``ref-pending``  -> stays pending
    ``ref-failed``   -> failed
    ``ref-cancel``   -> cancelled
    ``ref-refund``   -> succeeded, then refunded
    anything else    -> succeeded
"""

from __future__ import annotations

import time

from .base import CheckoutSession, PaymentStatus, VerifiedPayment


class SandboxProvider:
    name = "sandbox"
    available = True
    unavailable_reason = None

    def __init__(self) -> None:
        self._payments: dict[str, dict] = {}

    def create_checkout(
        self,
        *,
        reference: str,
        amount_minor: int,
        currency: str,
        description: str,
        return_url: str | None = None,
        customer: dict | None = None,
    ) -> CheckoutSession:
        status = _outcome_for(reference)
        self._payments[reference] = {
            "reference": reference,
            "amount_minor": amount_minor,
            "currency": currency,
            "status": status,
            "provider_reference": f"sb_{reference}",
            "created_at": time.time(),
        }
        return CheckoutSession(
            reference=reference,
            checkout_url=f"https://sandbox.invalid/checkout/{reference}",
            provider=self.name,
            expires_at=time.time() + 1800,
        )

    def verify(self, reference: str) -> VerifiedPayment:
        record = self._payments.get(reference)
        if record is None:
            return VerifiedPayment(
                reference=reference,
                status=PaymentStatus.FAILED,
                amount_minor=0,
                currency="ETB",
                provider=self.name,
            )
        return VerifiedPayment(
            reference=reference,
            status=record["status"],
            amount_minor=record["amount_minor"],
            currency=record["currency"],
            provider=self.name,
            provider_reference=record["provider_reference"],
        )

    def verify_webhook(self, raw_body: bytes, headers: dict[str, str]) -> VerifiedPayment | None:
        # The sandbox signs with the literal string "sandbox" so a test can produce
        # a valid signature without a secret.
        import hashlib
        import hmac

        signature = headers.get("x-sandbox-signature") or headers.get("X-Sandbox-Signature") or ""
        expected = hmac.new(b"sandbox", raw_body, hashlib.sha256).hexdigest()
        if not hmac.compare_digest(signature, expected):
            return None
        import json

        try:
            payload = json.loads(raw_body.decode("utf-8"))
        except ValueError:
            return None
        reference = payload.get("reference")
        if not reference:
            return None
        return self.verify(reference)

    def refund(self, reference: str) -> None:
        if reference in self._payments:
            self._payments[reference]["status"] = PaymentStatus.REFUNDED


def _outcome_for(reference: str) -> PaymentStatus:
    lowered = reference.lower()
    if lowered.endswith("pending"):
        return PaymentStatus.PENDING
    if lowered.endswith("failed"):
        return PaymentStatus.FAILED
    if lowered.endswith("cancel"):
        return PaymentStatus.CANCELLED
    if lowered.endswith("refund"):
        return PaymentStatus.REFUNDED
    return PaymentStatus.SUCCEEDED
