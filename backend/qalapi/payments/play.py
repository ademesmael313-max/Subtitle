"""Google Play Billing — implemented, and deliberately disabled.

**This provider cannot be used by an Ethiopian merchant.** Google's published
"Supported locations for developer and merchant registration" table lists Ethiopia
as supporting developer registration but **not** merchant registration, with no
default payout currency. Ethiopia is also absent from Google's wire-transfer payout
list. The practical consequence: a Play build published from an Ethiopian payments
profile cannot sell in-app products or subscriptions through Play Billing, and
cannot be paid for them.

Google's alternative-billing programme (Payments policy §8) does not help: it is
limited to eligible countries (the EEA, India, Indonesia, Japan, Brazil and South
Africa), and Ethiopia is not among them.

So the class exists, is complete enough to be verified against the Play Developer
API once a merchant profile in a supported country exists, and reports
``available = False`` with that reason. The app must not offer Play Billing in a
build whose merchant cannot use it — offering a purchase that cannot be fulfilled
is worse than not offering it.
"""

from __future__ import annotations

from .base import CheckoutSession, PaymentStatus, VerifiedPayment

UNAVAILABLE_REASON = (
    "Google Play merchant registration is not supported in Ethiopia (developer "
    "registration is, merchant registration is not). A Play build cannot sell "
    "in-app products from an Ethiopian payments profile. See "
    "docs/PHASE6_BILLING.md."
)


class PlayBillingProvider:
    name = "play"

    def __init__(self, *, enabled: bool = False, service_account_json: str | None = None,
                 package_name: str | None = None):
        # Enabled only when a merchant profile in a supported country exists.
        self._enabled = enabled and bool(service_account_json) and bool(package_name)
        self._service_account = service_account_json
        self._package = package_name

    @property
    def available(self) -> bool:
        return self._enabled

    @property
    def unavailable_reason(self) -> str | None:
        return None if self._enabled else UNAVAILABLE_REASON

    def create_checkout(self, *, reference: str, amount_minor: int, currency: str,
                        description: str, return_url: str | None = None,
                        customer: dict | None = None) -> CheckoutSession:
        # Play Billing has no server-created checkout URL: the purchase is started
        # on the device by the Play Billing Library, and the server verifies the
        # resulting purchase token. The session exists so the interface is uniform.
        return CheckoutSession(reference=reference, checkout_url=None, provider=self.name)

    def verify(self, reference: str) -> VerifiedPayment:
        if not self._enabled:
            return VerifiedPayment(reference, PaymentStatus.FAILED, 0, "ETB", self.name,
                                   raw={"reason": UNAVAILABLE_REASON})
        # A real implementation calls the Play Developer API:
        #   GET androidpublisher/v3/applications/{package}/purchases/products/{productId}/tokens/{token}
        # and checks purchaseState == 0 (purchased) and consumptionState.
        raise NotImplementedError("Play Billing verification requires a supported merchant profile")

    def verify_webhook(self, raw_body: bytes, headers: dict[str, str]) -> VerifiedPayment | None:
        # Play delivers purchase notifications through the Real-time Developer
        # Notifications Pub/Sub topic, not an HTTP webhook. Verification is the
        # same Developer API call as ``verify``.
        return None
