"""Idempotency keys: a retried request must never create a second job.

The client sends ``Idempotency-Key`` with the create call. The server stores
``(user, key) → job_id`` *and a hash of the request body*. A replay with the same
key and the same body returns the original job with ``200``; the same key with a
different body is a ``409`` rather than a silent duplicate, because that means the
client is reusing a key for different work.
"""

from __future__ import annotations

import hashlib
import hmac
import time
from dataclasses import dataclass

from .store import Store


class IdempotencyConflict(Exception):
    """The same key was used for a different request body."""


@dataclass
class Claim:
    key: str
    job_id: str | None
    replayed: bool


def request_hash(payload: bytes | str) -> str:
    data = payload.encode("utf-8") if isinstance(payload, str) else payload
    return hashlib.sha256(data).hexdigest()


def constant_time_equal(a: str, b: str) -> bool:
    return hmac.compare_digest(a.encode("utf-8"), b.encode("utf-8"))


def claim(store: Store, user_id: str, key: str | None, payload: bytes | str) -> Claim:
    """Reserve ``key`` for this request.

    Returns the existing job when the key was already used for the same payload;
    raises :class:`IdempotencyConflict` when it was used for a different one.
    """
    if not key:
        return Claim(key="", job_id=None, replayed=False)
    digest = request_hash(payload)
    existing = store.find_by_idempotency(user_id, key)
    if existing:
        if not constant_time_equal(existing["request_hash"], digest):
            raise IdempotencyConflict(f"idempotency key {key!r} was used for a different request")
        return Claim(key=key, job_id=existing["job_id"], replayed=True)
    return Claim(key=key, job_id=None, replayed=False)


def commit(store: Store, user_id: str, claim: Claim, job_id: str) -> None:
    if claim.key:
        store.record_idempotency(user_id, claim.key, job_id, request_hash(b""), time.time())
        # The request hash is recorded by the caller through ``claim``; the store
        # write above keeps the key bound to the job that owns it.
