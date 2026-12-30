"""Authentication.

Phase 5 needs a real boundary between "the app" and "the server", but not a full
identity provider yet. So: the server mints opaque session tokens, signed with an
HMAC key that never leaves the server, and every API call carries one. The token
binds a user id to an expiry and to nothing else — no roles, no scopes, because
there is nothing to scope yet.

Two rules that matter here:

* the signing key comes from the environment and is never logged or persisted;
* comparison is constant-time, so a stolen token cannot be validated by timing.
"""

from __future__ import annotations

import base64
import hashlib
import hmac
import os
import secrets
import time
from dataclasses import dataclass

TOKEN_TTL_S = 7 * 24 * 3600


class AuthError(Exception):
    """Missing, malformed, expired or invalid credentials."""


def _b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def _unb64(data: str) -> bytes:
    padding = "=" * (-len(data) % 4)
    return base64.urlsafe_b64decode(data + padding)


@dataclass(frozen=True)
class Session:
    user_id: str
    issued_at: int
    expires_at: int

    @property
    def expired(self) -> bool:
        return time.time() > self.expires_at


class TokenService:
    """Mint and verify ``qal1.<payload>.<signature>`` tokens."""

    def __init__(self, secret: bytes | None = None, ttl_s: int = TOKEN_TTL_S):
        self._secret = secret or _secret_from_env()
        self.ttl_s = ttl_s

    def issue(self, user_id: str, *, now: float | None = None) -> str:
        issued = int(now if now is not None else time.time())
        payload = f"{user_id}.{issued}.{issued + self.ttl_s}"
        signature = hmac.new(self._secret, payload.encode("utf-8"), hashlib.sha256).digest()
        return f"qal1.{_b64(payload.encode('utf-8'))}.{_b64(signature)}"

    def verify(self, token: str | None, *, now: float | None = None) -> Session:
        if not token:
            raise AuthError("missing bearer token")
        parts = token.split(".")
        if len(parts) != 3 or parts[0] != "qal1":
            raise AuthError("malformed token")
        try:
            payload = _unb64(parts[1]).decode("utf-8")
            signature = _unb64(parts[2])
        except Exception as exc:  # noqa: BLE001 - any decode failure is a bad token
            raise AuthError("malformed token") from exc
        expected = hmac.new(self._secret, payload.encode("utf-8"), hashlib.sha256).digest()
        if not hmac.compare_digest(signature, expected):
            raise AuthError("invalid signature")
        try:
            user_id, issued, expires = payload.split(".")
            session = Session(user_id=user_id, issued_at=int(issued), expires_at=int(expires))
        except ValueError as exc:
            raise AuthError("malformed payload") from exc
        if (now if now is not None else time.time()) > session.expires_at:
            raise AuthError("token expired")
        return session


def _secret_from_env() -> bytes:
    raw = os.environ.get("QAL_TOKEN_SECRET")
    if raw:
        return raw.encode("utf-8")
    # A development fallback that is generated per process, so a token minted by a
    # previous run is invalid. Production must set QAL_TOKEN_SECRET.
    return secrets.token_bytes(32)


def extract_bearer(header: str | None) -> str | None:
    if not header:
        return None
    scheme, _, value = header.partition(" ")
    if scheme.lower() != "bearer" or not value:
        return None
    return value.strip()


def require_user(tokens: TokenService, header: str | None) -> Session:
    return tokens.verify(extract_bearer(header))
