"""Rate limits and quotas."""

from __future__ import annotations

import unittest

from qalapi.ratelimit import (
    DailyQuota,
    QuotaExceeded,
    RateLimitExceeded,
    SlidingWindowRateLimiter,
    day_start,
)


class RateLimiterTest(unittest.TestCase):
    def test_allows_up_to_the_limit_then_blocks(self):
        limiter = SlidingWindowRateLimiter(limit=3, window_s=60.0)
        limiter.check("u1", now=0)
        limiter.check("u1", now=1)
        limiter.check("u1", now=2)
        with self.assertRaises(RateLimitExceeded):
            limiter.check("u1", now=3)

    def test_window_slides(self):
        limiter = SlidingWindowRateLimiter(limit=2, window_s=60.0)
        limiter.check("u1", now=0)
        limiter.check("u1", now=1)
        with self.assertRaises(RateLimitExceeded):
            limiter.check("u1", now=2)
        limiter.check("u1", now=61)  # the first two have aged out

    def test_limits_are_per_key(self):
        limiter = SlidingWindowRateLimiter(limit=1, window_s=60.0)
        limiter.check("u1", now=0)
        limiter.check("u2", now=0)
        with self.assertRaises(RateLimitExceeded):
            limiter.check("u1", now=1)

    def test_remaining_counts_down(self):
        limiter = SlidingWindowRateLimiter(limit=5, window_s=60.0)
        self.assertEqual(limiter.remaining("u1", now=0), 5)
        limiter.check("u1", now=0)
        self.assertEqual(limiter.remaining("u1", now=0), 4)


class QuotaTest(unittest.TestCase):
    def test_blocks_when_the_day_is_used_up(self):
        quota = DailyQuota(limit_seconds=600)
        quota.check(0)
        with self.assertRaises(QuotaExceeded):
            quota.check(600)

    def test_reserve_rejects_an_oversized_job(self):
        quota = DailyQuota(limit_seconds=600)
        with self.assertRaises(QuotaExceeded):
            quota.reserve(590, 30)
        quota.reserve(500, 30)  # exactly fits


class DayBoundaryTest(unittest.TestCase):
    def test_day_start_is_utc_midnight(self):
        # 2026-12-29T14:30:00Z
        self.assertEqual(day_start(1_767_000_000), 1_767_000_000 - (1_767_000_000 % 86_400))


if __name__ == "__main__":
    unittest.main()
