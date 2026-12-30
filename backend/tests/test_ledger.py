"""The credit ledger: append-only, derived balances, and no overspend."""

from __future__ import annotations

import threading
import unittest

from qalapi.ledger import InsufficientCredits, Ledger, PLAN, TOPUP, TRIAL

from .helpers import tmpdir


class BalanceTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tmpdir()
        self.addCleanup(self._tmp.cleanup)
        self.ledger = Ledger(":memory:")

    def test_balance_is_derived_from_entries(self):
        self.ledger.grant("u1", TOPUP, 10, idempotency_key="g1")
        balance = self.ledger.balance("u1")
        self.assertEqual(balance.total, 10)
        self.assertEqual(balance.by_bucket[TOPUP], 10)

    def test_grant_is_idempotent(self):
        self.assertTrue(self.ledger.grant("u1", TOPUP, 10, idempotency_key="g1"))
        self.assertFalse(self.ledger.grant("u1", TOPUP, 10, idempotency_key="g1"))
        self.assertEqual(self.ledger.balance("u1").total, 10)

    def test_spend_order_is_trial_then_plan_then_topup(self):
        self.ledger.grant("u1", TOPUP, 10, idempotency_key="t")
        self.ledger.grant("u1", PLAN, 10, idempotency_key="p")
        self.ledger.grant("u1", TRIAL, 10, idempotency_key="r")
        self.ledger.reserve("u1", "job-1", 5)
        self.ledger.charge("u1", "job-1")
        buckets = self.ledger.balance("u1").by_bucket
        self.assertEqual(buckets[TRIAL], 5)
        self.assertEqual(buckets[PLAN], 10)
        self.assertEqual(buckets[TOPUP], 10)

    def test_spend_spills_into_the_next_bucket(self):
        self.ledger.grant("u1", TRIAL, 2, idempotency_key="r")
        self.ledger.grant("u1", TOPUP, 10, idempotency_key="t")
        self.ledger.reserve("u1", "job-1", 5)
        self.ledger.charge("u1", "job-1")
        buckets = self.ledger.balance("u1").by_bucket
        self.assertEqual(buckets[TRIAL], 0)
        self.assertEqual(buckets[TOPUP], 7)


class HoldTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tmpdir()
        self.addCleanup(self._tmp.cleanup)
        self.ledger = Ledger(":memory:")
        self.ledger.grant("u1", TOPUP, 10, idempotency_key="g")

    def test_reserve_holds_and_reduces_available(self):
        self.ledger.reserve("u1", "job-1", 3)
        balance = self.ledger.balance("u1")
        self.assertEqual(balance.held, 3)
        self.assertEqual(balance.available, 7)
        self.assertEqual(balance.total, 10)

    def test_reserve_is_idempotent_per_job(self):
        self.ledger.reserve("u1", "job-1", 3)
        self.ledger.reserve("u1", "job-1", 3)
        self.assertEqual(self.ledger.balance("u1").held, 3)

    def test_release_returns_the_hold(self):
        self.ledger.reserve("u1", "job-1", 3)
        self.ledger.release("u1", "job-1")
        balance = self.ledger.balance("u1")
        self.assertEqual(balance.held, 0)
        self.assertEqual(balance.available, 10)

    def test_release_twice_is_a_no_op(self):
        self.ledger.reserve("u1", "job-1", 3)
        self.assertEqual(self.ledger.release("u1", "job-1"), 3)
        self.assertEqual(self.ledger.release("u1", "job-1"), 0)

    def test_charge_debits_once(self):
        self.ledger.reserve("u1", "job-1", 3)
        self.ledger.charge("u1", "job-1")
        self.ledger.charge("u1", "job-1")
        self.assertEqual(self.ledger.balance("u1").total, 7)

    def test_cannot_reserve_more_than_available(self):
        self.ledger.reserve("u1", "job-1", 8)
        with self.assertRaises(InsufficientCredits):
            self.ledger.reserve("u1", "job-2", 5)

    def test_refund_is_idempotent(self):
        self.assertTrue(self.ledger.refund("u1", 5, idempotency_key="r1"))
        self.assertFalse(self.ledger.refund("u1", 5, idempotency_key="r1"))
        self.assertEqual(self.ledger.balance("u1").total, 15)


class TrialAbuseTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tmpdir()
        self.addCleanup(self._tmp.cleanup)
        self.ledger = Ledger(":memory:")

    def test_trial_is_granted_once_per_user(self):
        self.assertTrue(self.ledger.grant_trial("u1", 3, "phone-hash-1"))
        self.assertFalse(self.ledger.grant_trial("u1", 3, "phone-hash-1"))

    def test_trial_is_granted_once_per_phone(self):
        self.assertTrue(self.ledger.grant_trial("u1", 3, "phone-hash-1"))
        self.assertFalse(self.ledger.grant_trial("u2", 3, "phone-hash-1"))

    def test_trial_expires(self):
        now = [0.0]
        ledger = Ledger(":memory:", clock=lambda: now[0])
        ledger.grant_trial("u1", 3, "phone-hash-1", now=0.0)
        expiring = ledger.balance("u1", now=0.0).expiring
        self.assertEqual(expiring[0][0], TRIAL)
        self.assertAlmostEqual(expiring[0][2], 7 * 24 * 3600)


class ConcurrencyTest(unittest.TestCase):
    """Two jobs starting at once must not both spend the same credit."""

    def test_concurrent_reservations_cannot_overspend(self):
        self._tmp = tmpdir()
        self.addCleanup(self._tmp.cleanup)
        ledger = Ledger(":memory:")
        ledger.grant("u1", TOPUP, 5, idempotency_key="seed")

        results: list[str] = []
        barrier = threading.Barrier(2)

        def worker(index: int) -> None:
            barrier.wait()
            try:
                ledger.reserve("u1", f"job-{index}", 3)
                results.append("ok")
            except InsufficientCredits:
                results.append("insufficient")

        threads = [threading.Thread(target=worker, args=(i,)) for i in range(2)]
        for thread in threads:
            thread.start()
        for thread in threads:
            thread.join()

        self.assertEqual(sorted(results), ["insufficient", "ok"])
        self.assertEqual(ledger.balance("u1").held, 3)

    def test_concurrent_charges_charge_once(self):
        self._tmp = tmpdir()
        self.addCleanup(self._tmp.cleanup)
        ledger = Ledger(":memory:")
        ledger.grant("u1", TOPUP, 10, idempotency_key="seed")
        ledger.reserve("u1", "job-1", 4)

        barrier = threading.Barrier(4)
        outcomes: list[int] = []

        def worker() -> None:
            barrier.wait()
            try:
                outcomes.append(ledger.charge("u1", "job-1"))
            except Exception as error:  # noqa: BLE001
                outcomes.append(type(error).__name__)

        threads = [threading.Thread(target=worker) for _ in range(4)]
        for thread in threads:
            thread.start()
        for thread in threads:
            thread.join()

        self.assertEqual(ledger.balance("u1").total, 6)
        # Every caller is told the same amount; the balance moves exactly once.
        self.assertEqual(set(outcomes), {4})


if __name__ == "__main__":
    unittest.main()
