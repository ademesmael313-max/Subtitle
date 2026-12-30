"""The product catalogue.

Prices and products come from the server, never from the client. The app asks for
the catalogue and renders what it is given; a hardcoded price in the app is a price
that drifts from what the server will actually charge.

Amounts are integer minor units (ETB cents) throughout, because floating-point
money is how a ledger ends up a cent out at the end of the month.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any


@dataclass(frozen=True)
class Product:
    id: str
    title: str
    title_am: str
    kind: str  # "topup" | "plan"
    credits: int
    price_minor: int  # ETB cents
    currency: str = "ETB"
    period_days: int | None = None  # only for plans

    def as_dict(self) -> dict[str, Any]:
        return {
            "id": self.id,
            "title": self.title,
            "title_am": self.title_am,
            "kind": self.kind,
            "credits": self.credits,
            "price_minor": self.price_minor,
            "currency": self.currency,
            "period_days": self.period_days,
        }


# Defaults. Production overrides these from configuration; the shape is the point.
DEFAULT_PRODUCTS: dict[str, Product] = {
    "topup_10": Product("topup_10", "10 minutes", "10 ደቂቃ", "topup", 10, 3_500),
    "topup_30": Product("topup_30", "30 minutes", "30 ደቂቃ", "topup", 30, 9_500),
    "topup_100": Product("topup_100", "100 minutes", "100 ደቂቃ", "topup", 100, 28_000),
    "plan_monthly": Product(
        "plan_monthly", "Monthly plan — 300 minutes", "ወርሃዊ ዕቅድ — 300 ደቂቃ", "plan", 300, 75_000,
        period_days=30,
    ),
}


class Catalog:
    def __init__(self, products: dict[str, Product] | None = None):
        self._products = dict(products or DEFAULT_PRODUCTS)

    def get(self, product_id: str) -> Product | None:
        return self._products.get(product_id)

    def list(self) -> list[Product]:
        return list(self._products.values())

    def as_dict(self) -> list[dict[str, Any]]:
        return [p.as_dict() for p in self.list()]
