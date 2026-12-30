"""Data deletion: the endpoint the privacy policy promises.

Google Play requires that a user can delete the account data an app holds. A
per-job audio delete is not that, and a policy document describing a mechanism
that does not exist is worse than no policy. These tests pin the behaviour the
document claims.
"""

from __future__ import annotations

import unittest

from qalapi.api import Request

from .helpers import build, tmpdir


def _request(path: str, method: str, headers: dict | None = None) -> Request:
    return Request(
        method=method,
        path=path,
        headers={k.lower(): v for k, v in (headers or {}).items()},
        body=b"",
        query={},
    )


class DataDeletionTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tmpdir()
        self.api, self.engine, self.store, self.vault, self.tokens, self.settings, self.ledger, self.webhooks, self.billing = build(self._tmp.name)
        self.token = self.tokens.issue("user-1")
        self.auth = {"authorization": f"Bearer {self.token}"}

    def tearDown(self):
        self.engine.shutdown()
        self._tmp.cleanup()

    def _job(self, language="am", duration_ms=1000, target=None):
        target_json = "null" if target is None else f'"{target}"'
        body = f'{{"language":"{language}","target_language":{target_json},"duration_ms":{duration_ms}}}'.encode()
        response = self.api.handle(Request(
            method="POST", path="/v1/jobs",
            headers={k.lower(): v for k, v in self.auth.items()},
            body=body, query={},
        ))
        return response.payload["id"]

    def test_deleting_a_user_removes_their_jobs_and_captions(self):
        job_id = self._job()
        self.store.replace_captions(job_id, [{"text": "ሰላም", "start_ms": 0, "end_ms": 500, "source": "transcript"}])

        response = self.api.handle(_request("/v1/me/data", "DELETE", self.auth))

        self.assertEqual(200, response.status)
        self.assertEqual(1, response.payload["deleted"]["jobs"])
        self.assertEqual(1, response.payload["deleted"]["captions"])
        self.assertIsNone(self.store.get_job(job_id))
        self.assertEqual([], self.store.get_captions(job_id))

    def test_deleting_a_user_removes_uploaded_audio(self):
        job_id = self._job()
        self.vault.write(job_id, b"fake audio bytes")
        self.assertEqual(16, self.vault.size(job_id))

        response = self.api.handle(_request("/v1/me/data", "DELETE", self.auth))

        self.assertEqual(1, response.payload["deleted"]["audio_files"])
        self.assertEqual(0, self.vault.size(job_id))

    def test_one_users_deletion_does_not_touch_another_users_data(self):
        mine = self._job()
        other = self._job_other("user-2")
        self.store.replace_captions(mine, [{"text": "mine", "start_ms": 0, "end_ms": 500, "source": "transcript"}])
        self.store.replace_captions(other, [{"text": "theirs", "start_ms": 0, "end_ms": 500, "source": "transcript"}])

        self.api.handle(_request("/v1/me/data", "DELETE", self.auth))

        self.assertIsNone(self.store.get_job(mine))
        self.assertIsNotNone(self.store.get_job(other))
        self.assertEqual(1, len(self.store.get_captions(other)))

    def test_the_credit_ledger_is_retained_and_said_so(self):
        before = self.ledger.balance("user-1")
        self._job()

        response = self.api.handle(_request("/v1/me/data", "DELETE", self.auth))

        # Purchased credit is a financial record, not user content. Deleting it
        # would make a paid balance unreconstructable, so it is kept and the
        # response says so explicitly rather than leaving the user to find out.
        self.assertEqual(before, self.ledger.balance("user-1"))
        retained = " ".join(response.payload["retained"])
        self.assertIn("credit ledger", retained)

    def test_deletion_is_idempotent(self):
        self._job()
        first = self.api.handle(_request("/v1/me/data", "DELETE", self.auth))
        second = self.api.handle(_request("/v1/me/data", "DELETE", self.auth))

        self.assertEqual(200, second.status)
        self.assertEqual(0, second.payload["deleted"]["jobs"])
        self.assertEqual(1, first.payload["deleted"]["jobs"])

    def test_deletion_requires_authentication(self):
        response = self.api.handle(_request("/v1/me/data", "DELETE"))
        self.assertEqual(401, response.status)

    def _job_other(self, user_id: str) -> str:
        """Create a job as a different user, so isolation can be tested."""
        saved = self.auth
        try:
            self.auth = {"authorization": f"Bearer {self.tokens.issue(user_id)}"}
            return self._job()
        finally:
            self.auth = saved


if __name__ == "__main__":
    unittest.main()
