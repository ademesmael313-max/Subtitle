"""Quotes, and the reserve/charge/release lifecycle around a job."""

from __future__ import annotations

import unittest

from qalapi.billing import quote, started_minutes, stt_credits, translation_credits

from .helpers import build, tmpdir


class QuoteTest(unittest.TestCase):
    def test_one_credit_per_started_minute(self):
        self.assertEqual(started_minutes(60_000), 1)
        self.assertEqual(started_minutes(60_001), 2)
        self.assertEqual(started_minutes(1), 1)
        self.assertEqual(started_minutes(0), 1)

    def test_ethiopic_languages_cost_more(self):
        self.assertGreater(stt_credits("om", 120_000), stt_credits("am", 120_000))

    def test_translation_is_priced_separately(self):
        q = quote("am", 120_000, "en")
        self.assertEqual(q.stt_credits, 2)
        self.assertEqual(q.translation_credits, 2)
        self.assertEqual(q.total, 4)

    def test_no_translation_when_target_is_absent(self):
        self.assertEqual(translation_credits(None, 120_000), 0)

    def test_quote_round_trips_to_json(self):
        payload = quote("am", 90_000, "en").as_dict()
        self.assertEqual(payload["audio_minutes"], 1.5)
        self.assertEqual(payload["total"], 4)


class JobBillingTest(unittest.TestCase):
    """A job holds credits while it runs and settles them on the way out."""

    def _run(self, registry=None, credits=10):
        with tmpdir() as tmp:
            api, engine, store, vault, _tokens, _settings, ledger, _webhooks, billing = build(
                tmp, registry=registry, credits=credits
            )
            job = engine.create(__import__("qalapi.jobs", fromlist=["JobSpec"]).JobSpec(
                __import__("qalapi.jobs", fromlist=["new_job_id"]).new_job_id(), "u1", "am", "en", 1.0
            ))
            vault.write(job["id"], b"x" * 100)
            engine.submit(job["id"])
            import time

            deadline = time.time() + 5
            while time.time() < deadline:
                if store.get_job(job["id"])["status"] in {"ready", "failed", "cancelled"}:
                    break
                time.sleep(0.01)
            return store.get_job(job["id"])["status"], ledger.balance("u1"), billing

    def test_successful_job_is_charged(self):
        status, balance, _billing = self._run()
        self.assertEqual(status, "ready")
        self.assertEqual(balance.total, 8)  # 10 granted, 2 charged
        self.assertEqual(balance.held, 0)

    def test_failed_job_releases_the_reservation(self):
        from qalapi.providers.base import Capabilities, ProviderError, Transcript
        from qalapi.providers.dryrun import DryRunTranslation

        class AlwaysFails:
            def __init__(self):
                self.capabilities = Capabilities("always", True, True, False)

            def supports(self, language):
                return True

            def transcribe(self, audio, language, *, request_id, timeout_s=300.0):
                raise ProviderError("boom", retryable=False)

        status, balance, _billing = self._run(registry={"dryrun": AlwaysFails(), "dryrun_translation": DryRunTranslation()})
        self.assertEqual(status, "failed")
        self.assertEqual(balance.total, 10)
        self.assertEqual(balance.held, 0)

    def test_job_without_credits_fails_before_calling_a_provider(self):
        from qalapi.providers.base import Capabilities, Transcript
        from qalapi.providers.dryrun import DryRunTranslation

        class Exploding:
            def __init__(self):
                self.capabilities = Capabilities("explode", True, True, False)
                self.called = False

            def supports(self, language):
                return True

            def transcribe(self, audio, language, *, request_id, timeout_s=300.0):
                self.called = True
                raise AssertionError("provider must not be called")

        provider = Exploding()
        status, balance, _billing = self._run(
            registry={"dryrun": provider, "dryrun_translation": DryRunTranslation()}, credits=0
        )
        self.assertEqual(status, "failed")
        self.assertFalse(provider.called)
        self.assertEqual(balance.total, 0)


if __name__ == "__main__":
    unittest.main()
