"""End-to-end API behaviour: auth, create, resumable upload, status, results."""

from __future__ import annotations

import time
import unittest

from qalapi.api import Request

from .helpers import build, tmpdir


def _request(path: str, method: str, body: bytes = b"", headers: dict | None = None, query: dict | None = None) -> Request:
    return Request(
        method=method,
        path=path,
        headers={k.lower(): v for k, v in (headers or {}).items()},
        body=body,
        query=query or {},
    )


class ApiTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tmpdir()
        self.api, self.engine, self.store, self.vault, self.tokens, self.settings, self.ledger, self.webhooks, self.billing = build(self._tmp.name)
        self.token = self.tokens.issue("user-1")
        self.auth = {"authorization": f"Bearer {self.token}"}

    def tearDown(self):
        self.engine.shutdown()
        self._tmp.cleanup()

    def _create(self, language="am", target=None, duration_ms=1000, key=None):
        headers = dict(self.auth)
        if key:
            headers["idempotency-key"] = key
        body = f'{{"language":"{language}","target_language":{_json_str(target)},"duration_ms":{duration_ms}}}'.encode()
        return self.api.handle(_request("/v1/jobs", "POST", body, headers))

    def _wait(self, job_id: str, timeout_s: float = 5.0) -> str:
        deadline = time.time() + timeout_s
        while time.time() < deadline:
            status = self.store.get_job(job_id)["status"]
            if status in {"ready", "failed", "cancelled"}:
                return status
            time.sleep(0.01)
        raise AssertionError("job did not finish")

    # -- auth -------------------------------------------------------------

    def test_health_needs_no_token(self):
        self.assertEqual(self.api.handle(_request("/health", "GET")).status, 200)

    def test_missing_token_is_rejected(self):
        response = self.api.handle(_request("/v1/jobs", "POST", b'{"language":"am","duration_ms":1000}'))
        self.assertEqual(response.status, 401)

    def test_invalid_token_is_rejected(self):
        response = self.api.handle(_request("/v1/jobs", "POST", b'{"language":"am","duration_ms":1000}', {"authorization": "Bearer nope"}))
        self.assertEqual(response.status, 401)

    def test_token_can_be_issued(self):
        response = self.api.handle(_request("/v1/tokens", "POST", b'{"user_id":"user-2"}'))
        self.assertEqual(response.status, 200)
        self.assertTrue(response.payload["token"].startswith("qal1."))

    # -- create -----------------------------------------------------------

    def test_create_requires_language_and_duration(self):
        self.assertEqual(self.api.handle(_request("/v1/jobs", "POST", b"{}", self.auth)).status, 400)
        self.assertEqual(self.api.handle(_request("/v1/jobs", "POST", b'{"language":"am"}', self.auth)).status, 400)

    def test_create_rejects_overlong_audio(self):
        response = self._create(duration_ms=200_000)
        self.assertEqual(response.status, 400)
        self.assertEqual(response.payload["error"], "audio_too_long")

    def test_create_returns_a_job_without_secrets(self):
        response = self._create()
        self.assertEqual(response.status, 201)
        job = response.payload
        self.assertNotIn("audio_path", job)
        self.assertNotIn("idempotency_key", job)
        self.assertEqual(job["status"], "queued")

    def test_other_users_job_is_not_found(self):
        job_id = self._create().payload["id"]
        other = self.tokens.issue("user-2")
        response = self.api.handle(_request(f"/v1/jobs/{job_id}", "GET", headers={"authorization": f"Bearer {other}"}))
        self.assertEqual(response.status, 404)

    # -- upload -----------------------------------------------------------

    def test_upload_then_start_produces_captions(self):
        job_id = self._create().payload["id"]
        upload = self.api.handle(_request(f"/v1/jobs/{job_id}/audio", "PUT", b"audio-bytes", self.auth))
        self.assertEqual(upload.status, 200)
        self.assertEqual(upload.payload["received"], 11)
        self.assertEqual(self.api.handle(_request(f"/v1/jobs/{job_id}/start", "POST", b"", self.auth)).status, 202)
        self.assertEqual(self._wait(job_id), "ready")
        captions = self.api.handle(_request(f"/v1/jobs/{job_id}/captions", "GET", headers=self.auth))
        self.assertEqual(captions.status, 200)
        self.assertTrue(captions.payload["captions"])
        self.assertEqual(self.store.audio_seconds_used("user-1", since=0), 1.0)

    def test_upload_resumes_from_the_byte_offset(self):
        job_id = self._create().payload["id"]
        first = self.api.handle(_request(f"/v1/jobs/{job_id}/audio", "PUT", b"abc", self.auth))
        self.assertEqual(first.payload["received"], 3)
        resume = self.api.handle(
            _request(
                f"/v1/jobs/{job_id}/audio",
                "PUT",
                b"def",
                {**self.auth, "content-range": "bytes 3-5/6"},
            )
        )
        self.assertEqual(resume.status, 200)
        self.assertEqual(resume.payload["received"], 6)

    def test_out_of_step_upload_is_rejected_with_the_offset(self):
        job_id = self._create().payload["id"]
        self.api.handle(_request(f"/v1/jobs/{job_id}/audio", "PUT", b"abc", self.auth))
        response = self.api.handle(
            _request(f"/v1/jobs/{job_id}/audio", "PUT", b"xyz", {**self.auth, "content-range": "bytes 0-2/6"})
        )
        self.assertEqual(response.status, 409)
        self.assertEqual(response.payload["received"], 3)

    def test_start_without_audio_is_rejected(self):
        job_id = self._create().payload["id"]
        response = self.api.handle(_request(f"/v1/jobs/{job_id}/start", "POST", b"", self.auth))
        self.assertEqual(response.status, 400)

    def test_captions_are_unavailable_until_ready(self):
        job_id = self._create().payload["id"]
        response = self.api.handle(_request(f"/v1/jobs/{job_id}/captions", "GET", headers=self.auth))
        self.assertEqual(response.status, 409)

    # -- rate limit and quota --------------------------------------------

    def test_rate_limit_returns_429(self):
        for _ in range(self.settings.requests_per_minute):
            self._create()
        response = self._create()
        self.assertEqual(response.status, 429)
        self.assertEqual(response.payload["error"], "rate_limited")

    def test_quota_is_enforced(self):
        # A 120-second clip fits the 180-second limit but not a 60-second daily quota.
        api, engine, store, vault, tokens, settings, _ledger, _webhooks, _billing = build(self._tmp.name, audio_seconds_per_day=60)
        self.addCleanup(engine.shutdown)
        token = tokens.issue("user-3")
        body = b'{"language":"am","target_language":null,"duration_ms":120000}'
        response = api.handle(_request("/v1/jobs", "POST", body, {"authorization": f"Bearer {token}"}))
        self.assertEqual(response.status, 429)
        self.assertEqual(response.payload["error"], "quota_exceeded")

    # -- config -----------------------------------------------------------

    def test_config_never_leaks_keys(self):
        response = self.api.handle(_request("/v1/config", "GET", headers=self.auth))
        self.assertEqual(response.status, 200)
        self.assertNotIn("addis_api_key", response.payload)
        self.assertIn("providers_configured", response.payload)


def _json_str(value: str | None) -> str:
    return "null" if value is None else f'"{value}"'


if __name__ == "__main__":
    unittest.main()
