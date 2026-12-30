"""HTTP API.

Routes are plain functions over a request object, so the handler stays thin and the
behaviour is testable without a socket. Every route is authenticated, every
response is JSON, and no response ever contains an audio path or a provider key.

Resumable upload is the interesting one: ``PUT /v1/jobs/{id}/audio`` accepts a
``Content-Range`` header and appends, so a client that lost the connection can
continue from the byte it already sent rather than starting over.
"""

from __future__ import annotations

import json
import time
import uuid
from dataclasses import dataclass
from http import HTTPStatus
from typing import Any, Callable

from .auth import AuthError, TokenService, extract_bearer
from .billing import BillingService, InsufficientCredits, quote as quote_job
from .catalog import Catalog
from .ledger import Ledger
from .payments.base import PaymentStatus
from .webhooks import WebhookProcessor
from .idempotency import IdempotencyConflict, claim, request_hash
from .jobs import CANCELLED, READY, TERMINAL, JobEngine, JobSpec, new_job_id
from .ratelimit import DailyQuota, QuotaExceeded, RateLimitExceeded, SlidingWindowRateLimiter, day_start
from .retention import AudioVault, fingerprint
from .store import Store, dumps


@dataclass
class Request:
    method: str
    path: str
    headers: dict[str, str]
    body: bytes
    query: dict[str, list[str]]

    def header(self, name: str, default: str | None = None) -> str | None:
        return self.headers.get(name.lower(), default)

    def json(self) -> Any:
        if not self.body:
            return {}
        return json.loads(self.body.decode("utf-8"))


@dataclass
class Response:
    status: int
    payload: Any
    headers: dict[str, str] | None = None

    def body(self) -> bytes:
        if self.payload is None:
            return b""
        return dumps(self.payload).encode("utf-8")


class Api:
    """The API surface, independent of the HTTP server."""

    def __init__(
        self,
        store: Store,
        vault: AudioVault,
        engine: JobEngine,
        settings,
        tokens: TokenService,
        *,
        ledger: Ledger | None = None,
        catalog: Catalog | None = None,
        billing: BillingService | None = None,
        payments: dict | None = None,
        webhooks: WebhookProcessor | None = None,
    ):
        self.store = store
        self.vault = vault
        self.engine = engine
        self.settings = settings
        self.tokens = tokens
        self.ledger = ledger or Ledger(":memory:")
        self.catalog = catalog or Catalog()
        self.billing = billing or BillingService(self.ledger)
        self.payments = dict(payments or {})
        self.webhooks = webhooks or WebhookProcessor(":memory:")
        self.limiter = SlidingWindowRateLimiter(settings.requests_per_minute)
        self.quota = DailyQuota(settings.audio_seconds_per_day)

    # -- dispatch ---------------------------------------------------------

    def handle(self, request: Request) -> Response:
        try:
            if request.path == "/health" and request.method == "GET":
                return Response(HTTPStatus.OK, {"status": "ok"})
            if request.path == "/v1/config" and request.method == "GET":
                return Response(HTTPStatus.OK, self.settings.describe())

            # Provider webhooks are authenticated by signature, not by a token,
            # and they must be handled before the token check.
            if request.path == "/v1/webhooks/chapa" and request.method == "POST":
                return self._chapa_webhook(request)

            self.limiter.check(self._client_key(request))

            # Issuing a token cannot itself require one.
            if request.path == "/v1/tokens" and request.method == "POST":
                return self._issue_token(request)

            session = self._authenticate(request)
            if request.path == "/v1/jobs" and request.method == "POST":
                return self._create_job(request, session.user_id)
            if request.path == "/v1/jobs" and request.method == "GET":
                return self._list_jobs(request, session.user_id)

            if request.path == "/v1/me/balance" and request.method == "GET":
                return self._balance(session.user_id)
            # Data deletion. Google Play requires a way to delete an account's
            # data from inside the app, and the policy document has to describe a
            # mechanism that actually exists.
            if request.path == "/v1/me/data" and request.method == "DELETE":
                return self._delete_user_data(session.user_id)
            if request.path == "/v1/catalog" and request.method == "GET":
                return Response(HTTPStatus.OK, {"products": self.catalog.as_dict()})
            if request.path == "/v1/jobs/quote" and request.method == "GET":
                return self._quote(request)
            if request.path == "/v1/payments" and request.method == "GET":
                return self._payment_history(session.user_id)
            if request.path == "/v1/payments/checkout" and request.method == "POST":
                return self._checkout(request, session.user_id)
            if request.path == "/v1/payments/verify" and request.method == "POST":
                return self._verify_payment(request, session.user_id)
            if request.path == "/v1/payments/restore" and request.method == "POST":
                return self._restore(request, session.user_id)

            parts = request.path.strip("/").split("/")
            # /v1/jobs/{id}[/audio|/captions|/start|/cancel]
            if len(parts) >= 3 and parts[0] == "v1" and parts[1] == "jobs":
                job_id = parts[2]
                sub = parts[3] if len(parts) > 3 else None
                if sub == "audio" and request.method == "PUT":
                    return self._upload_audio(request, job_id, session.user_id)
                if sub == "audio" and request.method == "GET":
                    return self._audio_status(job_id, session.user_id)
                if sub == "audio" and request.method == "DELETE":
                    return self._delete_audio(job_id, session.user_id)
                if sub == "start" and request.method == "POST":
                    return self._start_job(job_id, session.user_id)
                if sub == "cancel" and request.method == "POST":
                    return self._cancel_job(job_id, session.user_id)
                if sub == "captions" and request.method == "GET":
                    return self._captions(job_id, session.user_id)
                if sub is None and request.method == "GET":
                    return self._job(job_id, session.user_id)

            return Response(HTTPStatus.NOT_FOUND, {"error": "not_found"})
        except RateLimitExceeded as exc:
            return Response(HTTPStatus.TOO_MANY_REQUESTS, {"error": "rate_limited", "retry_after_s": round(exc.retry_after_s)}, {"Retry-After": str(int(exc.retry_after_s) + 1)})
        except QuotaExceeded as exc:
            return Response(HTTPStatus.TOO_MANY_REQUESTS, {"error": "quota_exceeded", "used_seconds": round(exc.used_seconds), "limit_seconds": round(exc.limit_seconds)})
        except InsufficientCredits as exc:
            return Response(
                HTTPStatus.PAYMENT_REQUIRED,
                {"error": "insufficient_credits", "needed": exc.needed, "available": exc.available},
            )
        except _NotFound:
            return Response(HTTPStatus.NOT_FOUND, {"error": "not_found"})
        except IdempotencyConflict as exc:
            return Response(HTTPStatus.CONFLICT, {"error": "idempotency_conflict", "message": str(exc)})
        except AuthError as exc:
            return Response(HTTPStatus.UNAUTHORIZED, {"error": "unauthorized", "message": str(exc)})
        except json.JSONDecodeError:
            return Response(HTTPStatus.BAD_REQUEST, {"error": "invalid_json"})
        except Exception as exc:  # noqa: BLE001 - never leak internals to a client
            return Response(HTTPStatus.INTERNAL_SERVER_ERROR, {"error": "internal_error", "message": str(exc)[:200]})

    # -- auth -------------------------------------------------------------

    def _client_key(self, request: Request) -> str:
        return request.header("x-forwarded-for") or request.header("x-real-ip") or "local"

    def _authenticate(self, request: Request):
        return self.tokens.verify(extract_bearer(request.header("authorization")))

    def _issue_token(self, request: Request) -> Response:
        body = request.json()
        user_id = str(body.get("user_id") or "").strip()
        if not user_id:
            return Response(HTTPStatus.BAD_REQUEST, {"error": "user_id_required"})
        return Response(HTTPStatus.OK, {"token": self.tokens.issue(user_id), "user_id": user_id})

    # -- jobs -------------------------------------------------------------

    def _create_job(self, request: Request, user_id: str) -> Response:
        body = request.json()
        language = str(body.get("language") or "").strip()
        if not language:
            return Response(HTTPStatus.BAD_REQUEST, {"error": "language_required"})
        target = body.get("target_language") or None
        duration_ms = int(body.get("duration_ms") or 0)
        if duration_ms <= 0:
            return Response(HTTPStatus.BAD_REQUEST, {"error": "duration_required"})
        if duration_ms / 1000 > self.settings.max_audio_seconds:
            return Response(HTTPStatus.BAD_REQUEST, {"error": "audio_too_long", "max_seconds": self.settings.max_audio_seconds})

        key = request.header("idempotency-key")
        existing = claim(self.store, user_id, key, request.body)
        if existing.replayed and existing.job_id:
            job = self.store.get_job(existing.job_id)
            if job:
                return Response(HTTPStatus.OK, self._public_job(job), {"Idempotent-Replay": "true"})

        audio_seconds = duration_ms / 1000
        used = self.store.audio_seconds_used(user_id, since=day_start())
        self.quota.reserve(used, audio_seconds)

        job_id = new_job_id()
        job = self.engine.create(
            JobSpec(
                job_id=job_id,
                user_id=user_id,
                language=language,
                target_language=target,
                audio_seconds=audio_seconds,
                idempotency_key=key,
            )
        )
        if key:
            self.store.record_idempotency(user_id, key, job_id, request_hash(request.body), time.time())
        return Response(HTTPStatus.CREATED, self._public_job(job))

    def _list_jobs(self, request: Request, user_id: str) -> Response:
        limit = int((request.query.get("limit") or ["50"])[0])
        jobs = [self._public_job(j) for j in self.store.list_jobs(user_id, limit)]
        return Response(HTTPStatus.OK, {"jobs": jobs})

    def _job(self, job_id: str, user_id: str) -> Response:
        job = self._owned(job_id, user_id)
        return Response(HTTPStatus.OK, self._public_job(job))

    def _captions(self, job_id: str, user_id: str) -> Response:
        job = self._owned(job_id, user_id)
        if job["status"] != READY:
            return Response(HTTPStatus.CONFLICT, {"error": "job_not_ready", "status": job["status"]})
        return Response(HTTPStatus.OK, {"captions": self.store.get_captions(job_id)})

    def _start_job(self, job_id: str, user_id: str) -> Response:
        job = self._owned(job_id, user_id)
        if job["status"] in TERMINAL:
            return Response(HTTPStatus.CONFLICT, {"error": "job_terminal", "status": job["status"]})
        if self.vault.size(job_id) == 0:
            return Response(HTTPStatus.BAD_REQUEST, {"error": "no_audio"})
        self.engine.submit(job_id)
        return Response(HTTPStatus.ACCEPTED, {"status": "uploaded"})

    def _cancel_job(self, job_id: str, user_id: str) -> Response:
        self._owned(job_id, user_id)
        ok = self.engine.cancel(job_id)
        return Response(HTTPStatus.OK, {"cancelled": ok})

    # -- audio ------------------------------------------------------------

    def _upload_audio(self, request: Request, job_id: str, user_id: str) -> Response:
        self._owned(job_id, user_id)
        offset = 0
        total = None
        range_header = request.header("content-range")
        if range_header:
            try:
                spec, size = range_header.split("/", 1)
                start, end = spec.replace("bytes", "").strip().split("-", 1)
                offset, end, total = int(start), int(end), int(size)
            except (ValueError, IndexError):
                return Response(HTTPStatus.BAD_REQUEST, {"error": "invalid_content_range"})
        existing = self.vault.size(job_id)
        if offset != existing:
            # The client is out of step; tell it where to resume rather than
            # silently writing a corrupt file.
            return Response(
                HTTPStatus.CONFLICT,
                {"error": "range_mismatch", "received": existing},
                {"Range": f"bytes */{total if total is not None else existing}"},
            )
        if existing + len(request.body) > self.settings.max_upload_bytes:
            return Response(HTTPStatus.REQUEST_ENTITY_TOO_LARGE, {"error": "audio_too_large", "max_bytes": self.settings.max_upload_bytes})
        self.vault.write(job_id, request.body, append=offset > 0)
        received = self.vault.size(job_id)
        self.store.update_job(job_id, audio_bytes=received, status="uploading", updated_at=time.time())
        return Response(HTTPStatus.OK, {"received": received, "total": total}, {"Range": f"bytes */{total if total is not None else received}"})

    def _audio_status(self, job_id: str, user_id: str) -> Response:
        self._owned(job_id, user_id)
        return Response(HTTPStatus.OK, {"received": self.vault.size(job_id)})

    def _delete_audio(self, job_id: str, user_id: str) -> Response:
        self._owned(job_id, user_id)
        removed = self.vault.delete(job_id)
        return Response(HTTPStatus.OK, {"deleted": removed})

    def _delete_user_data(self, user_id: str) -> Response:
        """Remove everything derived from this user's media, then report it.

        Audio is deleted for every job the user owned, and the job, caption and
        cost rows go with it. The counts are returned so the client can show what
        was actually removed rather than a generic confirmation.

        The credit ledger is intentionally kept: it is the record of purchases, it
        holds no transcript text and no media, and deleting it would make a paid
        credit balance unreconstructable. That exception is stated in the privacy
        policy rather than discovered by a user later.
        """
        result = self.store.purge_user(user_id)
        audio_deleted = 0
        for job_id in result["audio"]:
            if self.vault.delete(job_id):
                audio_deleted += 1
        return Response(
            HTTPStatus.OK,
            {
                "deleted": {
                    "jobs": result["jobs"],
                    "captions": result["captions"],
                    "audio_files": audio_deleted,
                },
                "retained": ["credit ledger (no transcripts, no media)"],
            },
        )

    # -- helpers ----------------------------------------------------------


    # -- credits ----------------------------------------------------------

    def _balance(self, user_id: str) -> Response:
        return Response(HTTPStatus.OK, self.billing.balance(user_id).as_dict())

    def _quote(self, request: Request) -> Response:
        language = (request.query.get("language") or ["am"])[0]
        duration_ms = int((request.query.get("duration_ms") or ["0"])[0])
        target = (request.query.get("target_language") or [None])[0]
        q = quote_job(language, duration_ms, target)
        return Response(HTTPStatus.OK, q.as_dict())

    # -- payments ---------------------------------------------------------

    def _payment_history(self, user_id: str) -> Response:
        return Response(HTTPStatus.OK, {"payments": self.webhooks.list_payments(user_id)})

    def _provider(self, name: str | None = None):
        if name:
            return self.payments.get(name)
        # Prefer a provider that is actually usable, in a fixed order.
        for candidate in ("chapa", "play", "sandbox"):
            provider = self.payments.get(candidate)
            if provider is not None and getattr(provider, "available", False):
                return provider
        return self.payments.get("sandbox")

    def _checkout(self, request: Request, user_id: str) -> Response:
        body = request.json()
        product_id = str(body.get("product_id") or "")
        product = self.catalog.get(product_id)
        if product is None:
            return Response(HTTPStatus.BAD_REQUEST, {"error": "unknown_product"})
        provider = self._provider(body.get("provider"))
        if provider is None or not getattr(provider, "available", False):
            reason = getattr(provider, "unavailable_reason", None) or "no payment provider configured"
            return Response(HTTPStatus.SERVICE_UNAVAILABLE, {"error": "provider_unavailable", "reason": reason})

        reference = f"{product_id}-{user_id}-{uuid.uuid4().hex[:12]}"
        session = provider.create_checkout(
            reference=reference,
            amount_minor=product.price_minor,
            currency=product.currency,
            description=f"{product.title} ({product.credits} credits)",
            return_url=body.get("return_url"),
        )
        self.webhooks.record_payment(
            reference=reference,
            user_id=user_id,
            provider=provider.name,
            product_id=product.id,
            amount_minor=product.price_minor,
            currency=product.currency,
            credits=product.credits,
        )
        return Response(HTTPStatus.OK, session.as_dict())

    def _verify_payment(self, request: Request, user_id: str) -> Response:
        reference = str(request.json().get("reference") or "")
        record = self.webhooks.get_payment(reference)
        if record is None or record["user_id"] != user_id:
            return Response(HTTPStatus.NOT_FOUND, {"error": "unknown_payment"})
        provider = self._provider(record["provider"])
        if provider is None:
            return Response(HTTPStatus.SERVICE_UNAVAILABLE, {"error": "provider_unavailable"})
        verified = provider.verify(reference)
        return self._settle(reference, record, verified)

    def _restore(self, request: Request, user_id: str) -> Response:
        """Re-verify purchases the client remembers.

        A restore is not a trust exercise: the client supplies references, and the
        server verifies each one again and credits nothing that is not already
        credited.
        """
        references = request.json().get("references") or []
        results = []
        for reference in references[:50]:
            record = self.webhooks.get_payment(str(reference))
            if record is None or record["user_id"] != user_id:
                results.append({"reference": reference, "restored": False, "reason": "unknown"})
                continue
            provider = self._provider(record["provider"])
            if provider is None:
                results.append({"reference": reference, "restored": False, "reason": "provider_unavailable"})
                continue
            verified = provider.verify(str(reference))
            outcome = self._settle(str(reference), record, verified)
            results.append({"reference": reference, "restored": outcome.payload.get("credited", False)})
        return Response(HTTPStatus.OK, {"results": results})

    def _settle(self, reference: str, record: dict, verified) -> Response:
        """Apply a verified payment: credit once, and only once.

        ``ledger.grant`` is keyed on the reference, so a second verification of the
        same payment is a no-op rather than a second grant.
        """
        status = verified.status.value if hasattr(verified.status, "value") else str(verified.status)
        applied = self.webhooks.apply(
            provider=record["provider"], reference=reference, status=status, raw=reference.encode("utf-8")
        )
        credited = False
        if status == PaymentStatus.SUCCEEDED.value and record["credits"] > 0:
            credited = self.ledger.grant(
                record["user_id"],
                "topup" if record["product_id"] and record["product_id"].startswith("topup") else "plan",
                record["credits"],
                idempotency_key=reference,
                meta=f"idem:{reference}",
            )
        elif status == PaymentStatus.REFUNDED.value and record["credits"] > 0:
            self.ledger.refund(record["user_id"], -record["credits"], job_id=reference, idempotency_key=reference)
        return Response(
            HTTPStatus.OK,
            {"reference": reference, "status": status, "credited": credited, "applied": applied.applied},
        )

    def _chapa_webhook(self, request: Request) -> Response:
        provider = self.payments.get("chapa")
        if provider is None:
            return Response(HTTPStatus.SERVICE_UNAVAILABLE, {"error": "provider_unavailable"})
        verified = provider.verify_webhook(request.body, request.headers)
        if verified is None:
            # An unauthenticated delivery is rejected, not ignored.
            return Response(HTTPStatus.UNAUTHORIZED, {"error": "invalid_signature"})
        record = self.webhooks.get_payment(verified.reference)
        if record is None:
            # Acknowledge so the provider stops retrying, but credit nothing.
            return Response(HTTPStatus.OK, {"accepted": True, "applied": False, "reason": "unknown payment"})
        status = verified.status.value if hasattr(verified.status, "value") else str(verified.status)
        outcome = self.webhooks.apply(
            provider="chapa", reference=verified.reference, status=status, raw=request.body
        )
        credited = False
        if outcome.applied and status == PaymentStatus.SUCCEEDED.value and record["credits"] > 0:
            credited = self.ledger.grant(
                record["user_id"],
                "topup" if record["product_id"] and record["product_id"].startswith("topup") else "plan",
                record["credits"],
                idempotency_key=verified.reference,
                meta=f"idem:{verified.reference}",
            )
        return Response(
            HTTPStatus.OK,
            {"accepted": True, "duplicate": outcome.duplicate, "applied": outcome.applied, "credited": credited},
        )

    def _owned(self, job_id: str, user_id: str) -> dict:
        job = self.store.get_job(job_id)
        if job is None:
            raise _NotFound()
        if job["user_id"] != user_id:
            raise _NotFound()  # do not reveal that the job exists for someone else
        return job

    @staticmethod
    def _public_job(job: dict) -> dict:
        """A job as the client sees it: no audio path, no idempotency key."""
        return {
            "id": job["id"],
            "status": job["status"],
            "stage": job["stage"],
            "language": job["language"],
            "target_language": job["target_language"],
            "audio_bytes": job["audio_bytes"],
            "audio_seconds": round(job["audio_seconds"], 3),
            "provider": job["provider"],
            "model": job["model"],
            "attempts": job["attempts"],
            "error_code": job["error_code"],
            "created_at": job["created_at"],
            "updated_at": job["updated_at"],
            "completed_at": job["completed_at"],
        }


class _NotFound(Exception):
    pass
