"""Retries must never create a second job."""

from __future__ import annotations

import unittest

from qalapi.api import Api, Request
from qalapi.idempotency import IdempotencyConflict, claim, request_hash

from .helpers import build, tmpdir


def _request(path: str, method: str, body: bytes = b"", headers: dict | None = None) -> Request:
    return Request(method=method, path=path, headers={k.lower(): v for k, v in (headers or {}).items()}, body=body, query={})


class IdempotencyTest(unittest.TestCase):
    def _api(self, tmp):
        api, engine, store, vault, tokens, settings, _ledger, _webhooks, _billing = build(tmp)
        token = tokens.issue("u1")
        return api, store, token

    def test_same_key_same_body_returns_the_same_job(self):
        with tmpdir() as tmp:
            api, store, token = self._api(tmp)
            body = b'{"language":"am","duration_ms":1000}'
            headers = {"authorization": f"Bearer {token}", "idempotency-key": "k1"}
            first = api.handle(_request("/v1/jobs", "POST", body, headers))
            second = api.handle(_request("/v1/jobs", "POST", body, headers))
            self.assertEqual(first.status, 201)
            self.assertEqual(second.status, 200)
            self.assertEqual(first.payload["id"], second.payload["id"])
            self.assertEqual(second.headers.get("Idempotent-Replay"), "true")
            self.assertEqual(len(store.list_jobs("u1")), 1)

    def test_same_key_different_body_conflicts(self):
        with tmpdir() as tmp:
            api, _store, token = self._api(tmp)
            headers = {"authorization": f"Bearer {token}", "idempotency-key": "k2"}
            api.handle(_request("/v1/jobs", "POST", b'{"language":"am","duration_ms":1000}', headers))
            conflict = api.handle(_request("/v1/jobs", "POST", b'{"language":"om","duration_ms":1000}', headers))
            self.assertEqual(conflict.status, 409)
            self.assertEqual(conflict.payload["error"], "idempotency_conflict")

    def test_claim_detects_replay(self):
        with tmpdir() as tmp:
            _api, store, _token = self._api(tmp)
            first = claim(store, "u1", "k3", b'{"a":1}')
            self.assertFalse(first.replayed)
            store.record_idempotency("u1", "k3", "job_x", request_hash(b'{"a":1}'), 0.0)
            second = claim(store, "u1", "k3", b'{"a":1}')
            self.assertTrue(second.replayed)
            self.assertEqual(second.job_id, "job_x")

    def test_no_key_still_creates_a_job(self):
        with tmpdir() as tmp:
            api, store, token = self._api(tmp)
            headers = {"authorization": f"Bearer {token}"}
            response = api.handle(_request("/v1/jobs", "POST", b'{"language":"am","duration_ms":1000}', headers))
            self.assertEqual(response.status, 201)
            self.assertEqual(len(store.list_jobs("u1")), 1)


if __name__ == "__main__":
    unittest.main()
