"""Webhook delivery: duplicates, late events, refunds, and unknown payments."""

from __future__ import annotations

import unittest

from qalapi.webhooks import WebhookProcessor, status_from_provider


class DedupeTest(unittest.TestCase):
    def setUp(self):
        self.processor = WebhookProcessor(":memory:")
        self.processor.record_payment(
            reference="ref-1", user_id="u1", provider="sandbox",
            product_id="topup_10", amount_minor=3500, currency="ETB", credits=10,
        )

    def test_first_delivery_is_applied(self):
        result = self.processor.apply(
            provider="sandbox", reference="ref-1", status="succeeded", raw=b"event-1"
        )
        self.assertTrue(result.applied)
        self.assertFalse(result.duplicate)
        self.assertEqual(self.processor.get_payment("ref-1")["status"], "succeeded")

    def test_repeated_delivery_is_a_duplicate_and_credits_nothing_more(self):
        first = self.processor.apply(provider="sandbox", reference="ref-1", status="succeeded", raw=b"event-1")
        second = self.processor.apply(provider="sandbox", reference="ref-1", status="succeeded", raw=b"event-1")
        self.assertTrue(first.applied)
        self.assertTrue(second.duplicate)
        self.assertFalse(second.applied)
        self.assertEqual(self.processor.get_payment("ref-1")["status"], "succeeded")

    def test_different_events_are_not_deduplicated(self):
        self.processor.apply(provider="sandbox", reference="ref-1", status="succeeded", raw=b"event-1")
        refund = self.processor.apply(provider="sandbox", reference="ref-1", status="refunded", raw=b"event-2")
        self.assertTrue(refund.applied)
        self.assertEqual(self.processor.get_payment("ref-1")["status"], "refunded")


class OrderingTest(unittest.TestCase):
    def setUp(self):
        self.processor = WebhookProcessor(":memory:")
        self.processor.record_payment(
            reference="ref-1", user_id="u1", provider="sandbox",
            product_id="topup_10", amount_minor=3500, currency="ETB", credits=10,
        )

    def test_late_pending_after_success_is_ignored(self):
        self.processor.apply(provider="sandbox", reference="ref-1", status="succeeded", raw=b"e1")
        late = self.processor.apply(provider="sandbox", reference="ref-1", status="pending", raw=b"e2")
        self.assertFalse(late.applied)
        self.assertEqual(self.processor.get_payment("ref-1")["status"], "succeeded")

    def test_failure_after_success_is_not_allowed(self):
        self.processor.apply(provider="sandbox", reference="ref-1", status="succeeded", raw=b"e1")
        late = self.processor.apply(provider="sandbox", reference="ref-1", status="failed", raw=b"e2")
        self.assertFalse(late.applied)

    def test_refund_after_success_is_allowed(self):
        self.processor.apply(provider="sandbox", reference="ref-1", status="succeeded", raw=b"e1")
        refund = self.processor.apply(provider="sandbox", reference="ref-1", status="refunded", raw=b"e2")
        self.assertTrue(refund.applied)
        self.assertEqual(self.processor.get_payment("ref-1")["status"], "refunded")

    def test_pending_to_failed_is_allowed(self):
        result = self.processor.apply(provider="sandbox", reference="ref-1", status="failed", raw=b"e1")
        self.assertTrue(result.applied)
        self.assertEqual(self.processor.get_payment("ref-1")["status"], "failed")

    def test_cancelled_is_a_terminal_state(self):
        self.processor.apply(provider="sandbox", reference="ref-1", status="cancelled", raw=b"e1")
        later = self.processor.apply(provider="sandbox", reference="ref-1", status="succeeded", raw=b"e2")
        self.assertFalse(later.applied)


class UnknownPaymentTest(unittest.TestCase):
    def test_unknown_reference_is_acknowledged_but_not_applied(self):
        processor = WebhookProcessor(":memory:")
        result = processor.apply(provider="sandbox", reference="nope", status="succeeded", raw=b"e1")
        self.assertTrue(result.accepted)
        self.assertFalse(result.applied)
        self.assertEqual(result.reason, "unknown payment")


class StatusMappingTest(unittest.TestCase):
    def test_provider_strings_are_normalised(self):
        self.assertEqual(status_from_provider("success"), "succeeded")
        self.assertEqual(status_from_provider("SUCCESS"), "succeeded")
        self.assertEqual(status_from_provider("cancelled"), "cancelled")
        self.assertEqual(status_from_provider("canceled"), "cancelled")
        self.assertEqual(status_from_provider("weird"), "failed")


if __name__ == "__main__":
    unittest.main()
