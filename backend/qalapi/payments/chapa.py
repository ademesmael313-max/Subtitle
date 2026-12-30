"""Chapa — the payment path that actually works for an Ethiopian merchant.

Chapa's API v2 (``api.chapa.global``) takes amounts in **integer cents**, requires
an ``Idempotency-Key`` header on payment operations, and caps
``merchant_reference`` at 20 characters. Those three details are easy to get wrong
and each one produces a confusing failure, so they are handled here rather than
left to the caller.

Two rules from Chapa's own docs are implemented exactly as written:

* a webhook is a **signal**, never proof. The server calls ``verify`` before
  crediting anything;
* the webhook signature is ``HMAC-SHA256(webhook_secret, raw_body)`` sent as
  lowercase hex in ``x-chapa-signature``. It must be checked against the **exact
  request bytes**, before parsing, with a constant-time comparison. Re-serialising
  the JSON produces different bytes and the signature will not match.
"""

from __future__ import annotations

import hashlib
import hmac
import json
import time
import urllib.error
import urllib.request

from .base import CheckoutSession, PaymentStatus, VerifiedPayment

BASE_URL = "https://api.chapa.global/v2"
REFERENCE_MAX = 20


class ChapaProvider:
    name = "chapa"

    def __init__(
        self,
        secret_key: str | None = None,
        webhook_secret: str | None = None,
        *,
        base_url: str = BASE_URL,
        timeout_s: float = 30.0,
        currency: str = "ETB",
    ):
        self._secret = secret_key
        self._webhook_secret = webhook_secret
        self._base_url = base_url.rstrip("/")
        self._timeout = timeout_s
        self._currency = currency

    @property
    def available(self) -> bool:
        return bool(self._secret)

    @property
    def unavailable_reason(self) -> str | None:
        return None if self._secret else "CHAPA_SECRET_KEY is not configured"

    # -- checkout ---------------------------------------------------------

    def create_checkout(
        self,
        *,
        reference: str,
        amount_minor: int,
        currency: str | None = None,
        description: str,
        return_url: str | None = None,
        customer: dict | None = None,
    ) -> CheckoutSession:
        if not self._secret:
            raise RuntimeError("Chapa is not configured")
        payload = {
            "amount": amount_minor,
            "currency": currency or self._currency,
            "merchant_reference": reference[:REFERENCE_MAX],
            "meta": {"description": description},
        }
        if return_url:
            payload["return_url"] = return_url
        if customer:
            payload["customer"] = customer

        response = self._request("POST", "/payments/hosted", payload, idempotency_key=reference)
        data = response.get("data") or {}
        return CheckoutSession(
            reference=reference,
            checkout_url=data.get("checkout_url"),
            provider=self.name,
            expires_at=_parse_expiry(data.get("expires_at")),
        )

    # -- verification -----------------------------------------------------

    def verify(self, reference: str) -> VerifiedPayment:
        if not self._secret:
            return VerifiedPayment(reference, PaymentStatus.FAILED, 0, self._currency, self.name)
        try:
            response = self._request("GET", f"/payments/{reference}/verify")
        except _ChapaError as error:
            return VerifiedPayment(reference, PaymentStatus.FAILED, 0, self._currency, self.name, raw={"error": str(error)})
        data = response.get("data") or {}
        status = str(data.get("status", "")).lower()
        return VerifiedPayment(
            reference=reference,
            status=_status_for(status),
            amount_minor=int(data.get("amount") or 0),
            currency=str(data.get("currency") or self._currency),
            provider=self.name,
            provider_reference=data.get("reference"),
            raw=data,
        )

    def verify_webhook(self, raw_body: bytes, headers: dict[str, str]) -> VerifiedPayment | None:
        """Authenticate a webhook and return the payment it describes.

        Returns ``None`` for an unauthenticated request, which the caller must
        treat as a 401 rather than as "no payment".
        """
        if not self._webhook_secret:
            return None
        signature = headers.get("x-chapa-signature") or headers.get("X-Chapa-Signature") or ""
        expected = hmac.new(self._webhook_secret.encode("utf-8"), raw_body, hashlib.sha256).hexdigest()
        if not hmac.compare_digest(expected, signature):
            return None
        try:
            payload = json.loads(raw_body.decode("utf-8"))
        except (ValueError, UnicodeDecodeError):
            return None
        reference = payload.get("merchant_reference") or payload.get("reference")
        if not reference:
            return None
        # A webhook is a signal. Go and ask Chapa what the payment actually is.
        return self.verify(reference)

    # -- transport --------------------------------------------------------

    def _request(self, method: str, path: str, payload: dict | None = None, *, idempotency_key: str | None = None) -> dict:
        url = f"{self._base_url}{path}"
        body = json.dumps(payload).encode("utf-8") if payload is not None else None
        request = urllib.request.Request(url, data=body, method=method)
        request.add_header("Authorization", f"Bearer {self._secret}")
        request.add_header("Content-Type", "application/json")
        if idempotency_key:
            request.add_header("Idempotency-Key", idempotency_key)
        try:
            with urllib.request.urlopen(request, timeout=self._timeout) as response:
                return json.loads(response.read().decode("utf-8"))
        except urllib.error.HTTPError as error:
            detail = error.read().decode("utf-8", "replace")[:300]
            raise _ChapaError(f"{error.code}: {detail}") from error
        except urllib.error.URLError as error:
            raise _ChapaError(str(error.reason)) from error


class _ChapaError(Exception):
    pass


def _status_for(raw: str) -> PaymentStatus:
    mapping = {
        "success": PaymentStatus.SUCCEEDED,
        "succeeded": PaymentStatus.SUCCEEDED,
        "pending": PaymentStatus.PENDING,
        "failed": PaymentStatus.FAILED,
        "cancelled": PaymentStatus.CANCELLED,
        "canceled": PaymentStatus.CANCELLED,
        "refunded": PaymentStatus.REFUNDED,
        "partially_refunded": PaymentStatus.PARTIALLY_REFUNDED,
    }
    return mapping.get(raw, PaymentStatus.FAILED)


def _parse_expiry(value) -> float | None:
    if not value:
        return None
    try:
        # ISO8601 with a Z suffix; datetime.fromisoformat in 3.11 accepts it.
        from datetime import datetime

        return datetime.fromisoformat(str(value).replace("Z", "+00:00")).timestamp()
    except ValueError:
        return None
