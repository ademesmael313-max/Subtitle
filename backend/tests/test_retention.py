"""Audio deletion and log redaction."""

from __future__ import annotations

import logging
import unittest
from pathlib import Path

from qalapi.retention import AudioVault, RedactingFilter, RetentionPolicy, fingerprint, install


class AudioVaultTest(unittest.TestCase):
    def setUp(self):
        import tempfile

        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)

    def tearDown(self):
        self._tmp.cleanup()

    def test_write_then_delete(self):
        vault = AudioVault(self.root / "audio")
        vault.write("job_1", b"hello")
        self.assertEqual(vault.size("job_1"), 5)
        self.assertTrue(vault.delete("job_1"))
        self.assertEqual(vault.size("job_1"), 0)

    def test_delete_is_idempotent(self):
        vault = AudioVault(self.root / "audio")
        vault.write("job_1", b"hello")
        self.assertTrue(vault.delete("job_1"))
        self.assertFalse(vault.delete("job_1"))

    def test_append_resumes_an_upload(self):
        vault = AudioVault(self.root / "audio")
        vault.write("job_1", b"abc")
        vault.write("job_1", b"def", append=True)
        self.assertEqual(vault.size("job_1"), 6)

    def test_sweep_removes_orphans_only(self):
        vault = AudioVault(self.root / "audio")
        vault.write("job_1", b"a")
        vault.write("job_2", b"b")
        removed = vault.sweep(active_job_ids={"job_1"}, older_than_s=0)
        self.assertEqual(removed, 1)
        self.assertEqual(vault.size("job_1"), 1)
        self.assertEqual(vault.size("job_2"), 0)

    def test_sweep_leaves_active_jobs_alone(self):
        vault = AudioVault(self.root / "audio")
        vault.write("job_1", b"a")
        self.assertEqual(vault.sweep(active_job_ids={"job_1"}, older_than_s=0), 0)
        self.assertEqual(vault.size("job_1"), 1)


class RedactionTest(unittest.TestCase):
    def test_filter_strips_audio_paths(self):
        record = logging.LogRecord("qalapi", logging.INFO, __file__, 1, "audio written to /tmp/qal/audio/job_1.audio", (), None)
        self.assertTrue(RedactingFilter().filter(record))
        self.assertIn("[redacted]", record.getMessage())
        self.assertNotIn("job_1.audio", record.getMessage())

    def test_long_content_is_truncated(self):
        record = logging.LogRecord("qalapi", logging.INFO, __file__, 1, "transcript " + "word " * 200, (), None)
        RedactingFilter().filter(record)
        self.assertLessEqual(len(record.getMessage()), 260)

    def test_install_is_idempotent(self):
        install()
        install()
        filters = [f for f in logging.getLogger("qalapi").filters if isinstance(f, RedactingFilter)]
        self.assertEqual(len(filters), 1)

    def test_fingerprint_is_stable_and_short(self):
        self.assertEqual(fingerprint(b"abc"), fingerprint(b"abc"))
        self.assertNotEqual(fingerprint(b"abc"), fingerprint(b"abd"))
        self.assertEqual(len(fingerprint(b"abc")), 16)


class PolicyTest(unittest.TestCase):
    def test_defaults(self):
        policy = RetentionPolicy()
        self.assertEqual(policy.transcript_days, 30)
        self.assertEqual(policy.audio_grace_seconds, 0.0)


if __name__ == "__main__":
    unittest.main()
