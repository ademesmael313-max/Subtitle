"""Payment providers.

One interface, several implementations, chosen per build:

* :class:`ChapaProvider` — the working path for Ethiopia. Hosted checkout, ETB,
  server-side verification, signed webhooks.
* :class:`PlayBillingProvider` — Google Play Billing. **Not usable from an
  Ethiopian merchant account** (Google does not support merchant registration in
  Ethiopia), so it is implemented but disabled by default and says why.
* :class:`SandboxProvider` — deterministic, no network. This is what the tests and
  the "sandbox purchases work end to end" claim run against.

A provider never decides whether a payment succeeded on its own. Every one of them
exposes ``verify``, and the server calls it before crediting anything.
"""

from .base import PaymentProvider, PaymentStatus, CheckoutSession
from .sandbox import SandboxProvider
from .chapa import ChapaProvider
from .play import PlayBillingProvider

__all__ = [
    "PaymentProvider",
    "PaymentStatus",
    "CheckoutSession",
    "SandboxProvider",
    "ChapaProvider",
    "PlayBillingProvider",
]
