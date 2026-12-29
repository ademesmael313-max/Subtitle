"""Qal speech-to-text benchmark harness.

Phase 1 deliverable: a reproducible, provider-agnostic harness that scores
candidate STT engines on real clips per language (word error rate, timestamp
accuracy, cost per minute) and produces a per-language recommendation.

The package is deliberately dependency-free (standard library only) so it runs
on a cheap CI box or a laptop without a native toolchain.  Android/Kotlin code
lives outside this directory.
"""

__version__ = "0.1.0"
