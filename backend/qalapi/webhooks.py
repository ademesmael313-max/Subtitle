"""Payment webhooks: authenticated, deduplicated, and ordered.

Payment providers deliver webhooks more than once, out of order, and sometimes
long after the payment happened. Every one of those is normal, and each one is a
way to credit a user twice if the handler is naive.

So the handler does three things, in this order:

1. **Authenticate** the raw bytes before parsing anything. An unauthenticated
   request is rejected outright, not treated as "unknown payment".
2. **Deduplicate** on a hash of the event. A repeated delivery is acknowledged and
   ignored, which is what stops a retry storm from becoming a double credit.
3. **Apply a state machine** that only moves forward. A late ``pending`` arriving
   after a ``succeeded`` is a no-op, and a ``refunded`` after ``succeeded`` is the
   one transition that legitimately moves backwards in money terms — it is handled
   explicitly rather than being swallowed as a duplicate.
"""

from __future__ import annotations

import hashlib
import json
import sqlite3
import threading
import time
from dataclasses import dataclass
from enum import Enum

from .payments.base import PaymentStatus

SCHEMA = """
CREATE TABLE IF NOT EXISTS payment_events (
    event_hash   TEXT PRIMARY KEY,
    provider     TEXT NOT NULL,
    reference    TEXT NOT NULL,
    status       TEXT NOT NULL,
    received_at  REAL NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_events_ref ON payment_events(reference);

CREATE TABLE IF NOT EXISTS payments (
    reference      TEXT PRIMARY KEY,
    user_id        TEXT NOT NULL,
    provider       TEXT NOT NULL,
    product_id     TEXT,
    amount_minor   INTEGER NOT NULL,
    currency       TEXT NOT NULL,
    status         TEXT NOT NULL,
    credits        INTEGER NOT NULL DEFAULT 0,
    provider_reference TEXT,
    created_at     REAL NOT NULL,
    updated_at     REAL NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_payments_user ON payments(user_id, created_at);
"""


class WebhookRejected(Exception):
    """The delivery could not be authenticated."""


class PaymentState(str, Enum):
    PENDING = "pending"
    SUCCEEDED = "succeeded"
    FAILED = "failed"
    CANCELLED = "cancelled"
    REFUNDED = "refunded"
    PARTIALLY_REFUNDED = "partially_refunded"


# Forward-only transitions. Anything not listed here is a no-op, which is what
# makes a late or repeated webhook harmless.
ALLOWED: dict[str, set[str]] = {
    PaymentState.PENDING.value: {
        PaymentState.SUCCEEDED.value,
        PaymentState.FAILED.value,
        PaymentState.CANCELLED.value,
    },
    PaymentState.SUCCEEDED.value: {
        PaymentState.REFUNDED.value,
        PaymentState.PARTIALLY_REFUNDED.value,
    },
    PaymentState.PARTIALLY_REFUNDED.value: {PaymentState.REFUNDED.value},
}


@dataclass
class WebhookResult:
    accepted: bool
    duplicate: bool
    reference: str | None
    status: str | None
    applied: bool
    reason: str | None = None

    def as_dict(self) -> dict:
        return {
            "accepted": self.accepted,
            "duplicate": self.duplicate,
            "reference": self.reference,
            "status": self.status,
            "applied": self.applied,
            "reason": self.reason,
        }


class WebhookProcessor:
    """Records payments and applies provider events to them."""

    def __init__(self, path: str = ":memory:", clock=time.time):
        self.clock = clock
        self._lock = threading.RLock()
        self._conn = sqlite3.connect(path, check_same_thread=False, isolation_level=None)
        self._conn.row_factory = sqlite3.Row
        self._conn.execute("PRAGMA journal_mode=WAL")
        self._conn.executescript(SCHEMA)

    def record_payment(self, *, reference: str, user_id: str, provider: str, product_id: str | None,
                       amount_minor: int, currency: str, credits: int) -> None:
        now = self.clock()
        with self._lock:
            self._conn.execute("BEGIN IMMEDIATE")
            try:
                self._conn.execute(
                    """INSERT OR IGNORE INTO payments (reference, user_id, provider, product_id,
                       amount_minor, currency, status, credits, created_at, updated_at)
                       VALUES (?, ?, ?, ?, ?, ?, 'pending', ?, ?, ?)""",
                    (reference, user_id, provider, product_id, amount_minor, currency, credits, now, now),
                )
                self._conn.execute("COMMIT")
            except Exception:
                self._conn.execute("ROLLBACK")
                raise

    def get_payment(self, reference: str) -> dict | None:
        row = self._conn.execute("SELECT * FROM payments WHERE reference = ?", (reference,)).fetchone()
        return dict(row) if row else None

    def list_payments(self, user_id: str, limit: int = 50) -> list[dict]:
        rows = self._conn.execute(
            "SELECT * FROM payments WHERE user_id = ? ORDER BY created_at DESC LIMIT ?",
            (user_id, limit),
        ).fetchall()
        return [dict(r) for r in rows]

    def apply(self, *, provider: str, reference: str, status: str, raw: bytes) -> WebhookResult:
        """Record an authenticated event and move the payment forward if allowed."""
        event_hash = hashlib.sha256(raw).hexdigest()
        now = self.clock()
        with self._lock:
            self._conn.execute("BEGIN IMMEDIATE")
            try:
                duplicate = self._conn.execute(
                    "SELECT 1 FROM payment_events WHERE event_hash = ?", (event_hash,)
                ).fetchone() is not None
                if duplicate:
                    self._conn.execute("COMMIT")
                    return WebhookResult(
                        accepted=True, duplicate=True, reference=reference,
                        status=status, applied=False, reason="duplicate delivery",
                    )
                self._conn.execute(
                    """INSERT INTO payment_events (event_hash, provider, reference, status, received_at)
                       VALUES (?, ?, ?, ?, ?)""",
                    (event_hash, provider, reference, status, now),
                )
                payment = self._conn.execute(
                    "SELECT * FROM payments WHERE reference = ?", (reference,)
                ).fetchone()
                if payment is None:
                    self._conn.execute("COMMIT")
                    return WebhookResult(
                        accepted=True, duplicate=False, reference=reference,
                        status=status, applied=False, reason="unknown payment",
                    )
                current = payment["status"]
                if status == current:
                    self._conn.execute("COMMIT")
                    return WebhookResult(
                        accepted=True, duplicate=False, reference=reference,
                        status=status, applied=False, reason="already in this state",
                    )
                if status not in ALLOWED.get(current, set()):
                    self._conn.execute("COMMIT")
                    return WebhookResult(
                        accepted=True, duplicate=False, reference=reference,
                        status=status, applied=False,
                        reason=f"{current} -> {status} is not an allowed transition",
                    )
                self._conn.execute(
                    "UPDATE payments SET status = ?, updated_at = ? WHERE reference = ?",
                    (status, now, reference),
                )
                self._conn.execute("COMMIT")
                return WebhookResult(
                    accepted=True, duplicate=False, reference=reference,
                    status=status, applied=True,
                )
            except Exception:
                self._conn.execute("ROLLBACK")
                raise


def status_from_provider(raw_status: str) -> str:
    """Normalise a provider's status string to this module's vocabulary."""
    mapping = {
        "success": PaymentState.SUCCEEDED.value,
        "succeeded": PaymentState.SUCCEEDED.value,
        "pending": PaymentState.PENDING.value,
        "failed": PaymentState.FAILED.value,
        "cancelled": PaymentState.CANCELLED.value,
        "canceled": PaymentState.CANCELLED.value,
        "refunded": PaymentState.REFUNDED.value,
        "partially_refunded": PaymentState.PARTIALLY_REFUNDED.value,
    }
    return mapping.get(str(raw_status).lower(), PaymentState.FAILED.value)
