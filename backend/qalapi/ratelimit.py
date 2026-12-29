"""Per-user rate limits and quotas.

Two independent controls, because they answer different questions:

* a **rate limit** (requests per minute) stops a client from hammering the API;
* a **quota** (audio minutes per day) stops one account from spending the whole
  provider budget.

Both are per user. The quota counts audio *seconds already processed*, so a job
that is queued or failed does not consume quota — only audio the provider actually
saw. That is the number the provider bills, and it is the number we must not exceed.
"""

from __future__ import annotations

import threading
import time
from collections import defaultdict, deque
from dataclasses import dataclass


class RateLimitExceeded(Exception):
    def __init__(self, retry_after_s: float):
        super().__init__(f"rate limit exceeded, retry after {retry_after_s:.0f}s")
        self.retry_after_s = retry_after_s


class QuotaExceeded(Exception):
    def __init__(self, used_seconds: float, limit_seconds: float):
        super().__init__(f"daily quota exceeded: {used_seconds / 60:.1f} of {limit_seconds / 60:.1f} minutes used")
        self.used_seconds = used_seconds
        self.limit_seconds = limit_seconds


@dataclass(frozen=True)
class Limits:
    requests_per_minute: int = 60
    # 60 audio minutes per user per day; the free-tier numbers in the provider
    # docs are per month, so a daily cap is the binding constraint.
    audio_seconds_per_day: float = 60 * 60


class SlidingWindowRateLimiter:
    """Fixed-window counter with a deque of timestamps; monotonic clock."""

    def __init__(self, limit: int, window_s: float = 60.0):
        self.limit = limit
        self.window_s = window_s
        self._events: dict[str, deque[float]] = defaultdict(deque)
        self._lock = threading.Lock()

    def check(self, key: str, now: float | None = None) -> None:
        now = time.monotonic() if now is None else now
        with self._lock:
            events = self._events[key]
            cutoff = now - self.window_s
            while events and events[0] < cutoff:
                events.popleft()
            if len(events) >= self.limit:
                raise RateLimitExceeded(self.window_s - (now - events[0]))
            events.append(now)

    def remaining(self, key: str, now: float | None = None) -> int:
        now = time.monotonic() if now is None else now
        with self._lock:
            events = self._events[key]
            cutoff = now - self.window_s
            while events and events[0] < cutoff:
                events.popleft()
            return max(0, self.limit - len(events))


class DailyQuota:
    """Audio-minute quota per user per UTC day."""

    def __init__(self, limit_seconds: float):
        self.limit_seconds = limit_seconds

    def check(self, used_seconds: float) -> None:
        if used_seconds >= self.limit_seconds:
            raise QuotaExceeded(used_seconds, self.limit_seconds)

    def reserve(self, used_seconds: float, requested_seconds: float) -> None:
        if used_seconds + requested_seconds > self.limit_seconds:
            raise QuotaExceeded(used_seconds, self.limit_seconds)


def day_start(now: float | None = None) -> float:
    """UTC midnight, so a quota resets predictably for every user."""
    now = time.time() if now is None else now
    return now - (now % 86_400)
