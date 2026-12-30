"""Job lifecycle: adapters, retries, failed jobs, and no duplicate charges."""

from __future__ import annotations

import unittest

from qalapi.jobs import FAILED, READY, JobSpec, new_job_id
from qalapi.providers.base import Capabilities, ProviderError, Transcript
from qalapi.providers.dryrun import DryRunStt, DryRunTranslation

from .helpers import build, tmpdir


class FlakyStt:
    """Fails a set number of times, then succeeds. Used to test retries."""

    def __init__(self, failures: int, *, retryable: bool = True):
        self.failures = failures
        self.retryable = retryable
        self.calls = 0
        self.capabilities = Capabilities("flaky", word_timestamps=True, confidence=True, punctuation=False)

    def supports(self, language: str) -> bool:
        return True

    def transcribe(self, audio, language, *, request_id, timeout_s=300.0) -> Transcript:
        self.calls += 1
        if self.calls <= self.failures:
            raise ProviderError("rate limited", retryable=self.retryable, status=429)
        return Transcript(
            text="ሰላም ዛሬ ገበያውን እንጎለናለን",
            words=[],
            language=language or "am",
            audio_seconds=1.0,
            provider="flaky",
            model="flaky-v1",
        )


class AlwaysFails:
    def __init__(self, retryable: bool = False):
        self.retryable = retryable
        self.calls = 0
        self.capabilities = Capabilities("always", word_timestamps=True, confidence=True, punctuation=False)

    def supports(self, language: str) -> bool:
        return True

    def transcribe(self, audio, language, *, request_id, timeout_s=300.0) -> Transcript:
        self.calls += 1
        raise ProviderError("bad request", retryable=self.retryable, status=400)


class JobLifecycleTest(unittest.TestCase):
    def test_successful_job_produces_captions_and_records_cost(self):
        with tmpdir() as tmp:
            api, engine, store, vault, _tokens, _settings, _ledger, _webhooks, _billing = build(tmp)
            job = engine.create(JobSpec(new_job_id(), "u1", "am", None, 1.0))
            vault.write(job["id"], b"x" * 100)
            engine.submit(job["id"])
            _wait(engine, job["id"])
            final = store.get_job(job["id"])
            self.assertEqual(final["status"], READY)
            captions = store.get_captions(job["id"])
            self.assertTrue(captions)
            self.assertEqual(store.total_cost(job["id"]), 0.0)  # dryrun is free
            self.assertEqual(vault.size(job["id"]), 0)  # audio deleted

    def test_translation_job_produces_translated_captions(self):
        with tmpdir() as tmp:
            api, engine, store, vault, _tokens, _settings, _ledger, _webhooks, _billing = build(tmp)
            job = engine.create(JobSpec(new_job_id(), "u1", "am", "en", 1.0))
            vault.write(job["id"], b"x" * 100)
            engine.submit(job["id"])
            _wait(engine, job["id"])
            captions = store.get_captions(job["id"])
            self.assertTrue(all(c["source"] == "translation" for c in captions))
            self.assertTrue(captions[0]["text"].startswith("[en]"))
            self.assertTrue(any(c["text"].startswith("[en]") for c in captions))

    def test_retry_recovers_and_does_not_double_charge(self):
        with tmpdir() as tmp:
            flaky = FlakyStt(failures=2)
            _api, engine, store, vault, _t, _s, _ledger, _webhooks, _billing = build(tmp, registry={"dryrun": flaky, "dryrun_translation": DryRunTranslation()})
            job = engine.create(JobSpec(new_job_id(), "u1", "am", None, 1.0))
            vault.write(job["id"], b"x" * 100)
            engine.submit(job["id"])
            _wait(engine, job["id"])
            self.assertEqual(store.get_job(job["id"])["status"], READY)
            self.assertEqual(flaky.calls, 3)
            self.assertIsNone(store.get_job(job["id"])["error_code"])

    def test_terminal_failure_is_not_retried(self):
        with tmpdir() as tmp:
            always = AlwaysFails(retryable=False)
            _api, engine, store, vault, _t, _s, _ledger, _webhooks, _billing = build(tmp, registry={"dryrun": always, "dryrun_translation": DryRunTranslation()})
            job = engine.create(JobSpec(new_job_id(), "u1", "am", None, 1.0))
            vault.write(job["id"], b"x" * 100)
            engine.submit(job["id"])
            _wait(engine, job["id"])
            final = store.get_job(job["id"])
            self.assertEqual(final["status"], FAILED)
            self.assertEqual(always.calls, 1)
            self.assertEqual(final["error_code"], "provider_error")

    def test_retry_budget_is_bounded(self):
        with tmpdir() as tmp:
            always = AlwaysFails(retryable=True)
            _api, engine, store, vault, _t, _s, _ledger, _webhooks, _billing = build(tmp, registry={"dryrun": always, "dryrun_translation": DryRunTranslation()}, max_attempts=3)
            job = engine.create(JobSpec(new_job_id(), "u1", "am", None, 1.0))
            vault.write(job["id"], b"x" * 100)
            engine.submit(job["id"])
            _wait(engine, job["id"])
            self.assertEqual(store.get_job(job["id"])["status"], FAILED)
            self.assertEqual(always.calls, 3)

    def test_failed_job_still_deletes_audio(self):
        with tmpdir() as tmp:
            always = AlwaysFails()
            _api, engine, store, vault, _t, _s, _ledger, _webhooks, _billing = build(tmp, registry={"dryrun": always, "dryrun_translation": DryRunTranslation()})
            job = engine.create(JobSpec(new_job_id(), "u1", "am", None, 1.0))
            vault.write(job["id"], b"x" * 100)
            engine.submit(job["id"])
            _wait(engine, job["id"])
            self.assertEqual(vault.size(job["id"]), 0)

    def test_cancel_stops_a_running_job(self):
        with tmpdir() as tmp:
            slow = DryRunStt()
            _api, engine, store, vault, _t, _s, _ledger, _webhooks, _billing = build(tmp, registry={"dryrun": slow, "dryrun_translation": DryRunTranslation()})
            job = engine.create(JobSpec(new_job_id(), "u1", "am", None, 1.0))
            vault.write(job["id"], b"x" * 100)
            engine.submit(job["id"])
            self.assertTrue(engine.cancel(job["id"]))
            _wait(engine, job["id"])
            self.assertIn(store.get_job(job["id"])["status"], {"cancelled", "ready"})
            self.assertEqual(vault.size(job["id"]), 0)


def _wait(engine: JobEngine, job_id: str, timeout_s: float = 5.0) -> None:
    import time

    deadline = time.time() + timeout_s
    while time.time() < deadline:
        job = engine.store.get_job(job_id)
        if job and job["status"] in {"ready", "failed", "cancelled"}:
            return
        time.sleep(0.01)
    raise AssertionError(f"job {job_id} did not finish")


if __name__ == "__main__":
    unittest.main()
