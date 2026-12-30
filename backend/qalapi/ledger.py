"""The credit ledger.

Money is append-only. A balance is never stored and never set by the app: it is
derived by summing the entries for a user. That single decision is what makes the
whole system auditable — if the balance is wrong, the entries that produced it are
wrong, and they are all still there.

Three credit buckets, because they expire differently and a user is entitled to
know which one is being spent:

* **trial** — granted once, expires 7 days after grant;
* **plan** — included in the monthly plan, expires at the end of the billing period;
* **topup** — bought outright, expires 12 months after purchase.

Spend order is **earliest expiry first**: trial, then plan, then top-up. That
minimises what the user loses, and it is the order shown in the UI.
"""

from __future__ import annotations

import sqlite3
import threading
import time
from dataclasses import dataclass
from enum import Enum

TRIAL = "trial"
PLAN = "plan"
TOPUP = "topup"

# Spend order: earliest expiry first.
SPEND_ORDER = (TRIAL, PLAN, TOPUP)

TRIAL_TTL_S = 7 * 24 * 3600
TOPUP_TTL_S = 365 * 24 * 3600

SCHEMA = """
CREATE TABLE IF NOT EXISTS ledger_entries (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id     TEXT NOT NULL,
    bucket      TEXT NOT NULL,
    kind        TEXT NOT NULL,
    credits     INTEGER NOT NULL,
    job_id      TEXT,
    expires_at  REAL,
    meta        TEXT,
    created_at  REAL NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_ledger_user ON ledger_entries(user_id, created_at);
CREATE INDEX IF NOT EXISTS idx_ledger_job ON ledger_entries(job_id);

CREATE TABLE IF NOT EXISTS holds (
    job_id          TEXT PRIMARY KEY,
    user_id         TEXT NOT NULL,
    credits         INTEGER NOT NULL,
    state           TEXT NOT NULL,
    idempotency_key TEXT,
    created_at      REAL NOT NULL,
    updated_at      REAL NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_holds_user ON holds(user_id, state);

CREATE TABLE IF NOT EXISTS trial_grants (
    user_id      TEXT PRIMARY KEY,
    phone_hash   TEXT,
    credits      INTEGER NOT NULL,
    granted_at   REAL NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_trial_phone ON trial_grants(phone_hash);
"""


class InsufficientCredits(Exception):
    def __init__(self, user_id: str, needed: int, available: int):
        super().__init__(f"insufficient credits: need {needed}, have {available}")
        self.user_id = user_id
        self.needed = needed
        self.available = available


class DuplicateOperation(Exception):
    """The same idempotency key was already used for a different amount."""


@dataclass
class Balance:
    total: int
    available: int
    held: int
    by_bucket: dict[str, int]
    expiring: list[tuple[str, int, float]]  # (bucket, credits, expires_at)

    def as_dict(self) -> dict:
        return {
            "total": self.total,
            "available": self.available,
            "held": self.held,
            "buckets": self.by_bucket,
            "expiring": [
                {"bucket": b, "credits": c, "expires_at": e} for b, c, e in self.expiring
            ],
        }


class Ledger:
    """Append-only credit movements with derived balances.

    All mutations run inside ``BEGIN IMMEDIATE`` so two concurrent job starts
    cannot both read the same balance and both reserve against it. That is the
    whole reason this class exists rather than a helper function: the race is the
    bug, and the transaction is the fix.
    """

    def __init__(self, path: str = ":memory:", clock=time.time):
        self.clock = clock
        self._lock = threading.RLock()
        self._conn = sqlite3.connect(path, check_same_thread=False, isolation_level=None)
        self._conn.row_factory = sqlite3.Row
        self._conn.execute("PRAGMA journal_mode=WAL")
        self._conn.executescript(SCHEMA)

    # -- grants -----------------------------------------------------------

    def grant(
        self,
        user_id: str,
        bucket: str,
        credits: int,
        *,
        expires_at: float | None = None,
        idempotency_key: str | None = None,
        meta: str | None = None,
    ) -> bool:
        """Add credits. Returns False when the idempotency key was already used."""
        if credits <= 0:
            raise ValueError("grant must be positive")
        now = self.clock()
        with self._lock, self._transaction() as conn:
            if idempotency_key and _already(conn, user_id, idempotency_key, "grant"):
                return False
            conn.execute(
                """INSERT INTO ledger_entries (user_id, bucket, kind, credits, expires_at, meta, created_at)
                   VALUES (?, ?, 'grant', ?, ?, ?, ?)""",
                (user_id, bucket, credits, expires_at,
                 f"idem:{idempotency_key}" if idempotency_key else meta, now),
            )
            return True

    # -- balance ----------------------------------------------------------

    def balance(self, user_id: str, *, now: float | None = None) -> Balance:
        now = self.clock() if now is None else now
        with self._lock:
            rows = self._conn.execute(
                """SELECT bucket, SUM(credits) AS credits, MIN(expires_at) AS expires_at
                   FROM ledger_entries WHERE user_id = ? GROUP BY bucket""",
                (user_id,),
            ).fetchall()
            by_bucket = {bucket: 0 for bucket in SPEND_ORDER}
            expiring: list[tuple[str, int, float]] = []
            for row in rows:
                amount = int(row["credits"] or 0)
                by_bucket[row["bucket"]] = by_bucket.get(row["bucket"], 0) + amount
                if amount > 0 and row["expires_at"] is not None:
                    expiring.append((row["bucket"], amount, float(row["expires_at"])))
            held = int(
                self._conn.execute(
                    "SELECT COALESCE(SUM(credits), 0) AS held FROM holds WHERE user_id = ? AND state = 'held'",
                    (user_id,),
                ).fetchone()["held"]
            )
            total = sum(by_bucket.values())
            return Balance(
                total=total,
                available=total - held,
                held=held,
                by_bucket=by_bucket,
                expiring=sorted(expiring, key=lambda item: item[2]),
            )

    # -- holds ------------------------------------------------------------

    def reserve(
        self,
        user_id: str,
        job_id: str,
        credits: int,
        *,
        idempotency_key: str | None = None,
        now: float | None = None,
    ) -> int:
        """Hold credits for a job. Returns the number held.

        Idempotent: the same ``job_id`` never reserves twice, whatever key is used.
        A retry after a crash finds the existing hold and returns it.
        """
        now = self.clock() if now is None else now
        with self._lock, self._transaction() as conn:
            existing = conn.execute("SELECT * FROM holds WHERE job_id = ?", (job_id,)).fetchone()
            if existing:
                if existing["user_id"] != user_id or int(existing["credits"]) != credits:
                    raise DuplicateOperation(f"job {job_id} already reserved for a different amount")
                return int(existing["credits"])
            available = _available(conn, user_id, now)
            if available < credits:
                raise InsufficientCredits(user_id, credits, available)
            conn.execute(
                """INSERT INTO holds (job_id, user_id, credits, state, idempotency_key, created_at, updated_at)
                   VALUES (?, ?, ?, 'held', ?, ?, ?)""",
                (job_id, user_id, credits, idempotency_key, now, now),
            )
            return credits

    def charge(self, user_id: str, job_id: str, *, idempotency_key: str | None = None, now: float | None = None) -> int:
        """Settle a hold into a real debit. Idempotent per job."""
        now = self.clock() if now is None else now
        with self._lock, self._transaction() as conn:
            hold = conn.execute("SELECT * FROM holds WHERE job_id = ?", (job_id,)).fetchone()
            if hold is None:
                raise LookupError(f"no hold for job {job_id}")
            if hold["state"] == "charged":
                return int(hold["credits"])
            if hold["state"] != "held":
                raise DuplicateOperation(f"hold for job {job_id} is {hold['state']}")
            if idempotency_key and _already(conn, user_id, idempotency_key, "charge"):
                return int(hold["credits"])
            _spend(conn, user_id, int(hold["credits"]), now)
            conn.execute(
                "UPDATE holds SET state = 'charged', updated_at = ? WHERE job_id = ?",
                (now, job_id),
            )
            return int(hold["credits"])

    def release(self, user_id: str, job_id: str, *, now: float | None = None) -> int:
        """Return a held reservation. Idempotent: releasing twice is a no-op."""
        now = self.clock() if now is None else now
        with self._lock, self._transaction() as conn:
            hold = conn.execute("SELECT * FROM holds WHERE job_id = ?", (job_id,)).fetchone()
            if hold is None:
                return 0
            if hold["state"] != "held":
                return 0
            conn.execute(
                "UPDATE holds SET state = 'released', updated_at = ? WHERE job_id = ?",
                (now, job_id),
            )
            return int(hold["credits"])

    def refund(self, user_id: str, credits: int, *, job_id: str | None = None, idempotency_key: str | None = None, now: float | None = None) -> bool:
        now = self.clock() if now is None else now
        with self._lock, self._transaction() as conn:
            if idempotency_key and _already(conn, user_id, idempotency_key, "refund"):
                return False
            conn.execute(
                """INSERT INTO ledger_entries (user_id, bucket, kind, credits, job_id, meta, created_at)
                   VALUES (?, 'refund', 'refund', ?, ?, ?, ?)""",
                (user_id, credits, job_id, f"idem:{idempotency_key}" if idempotency_key else "refund", now),
            )
            return True

    # -- trial abuse limits ----------------------------------------------

    def grant_trial(
        self,
        user_id: str,
        credits: int,
        phone_hash: str | None,
        *,
        max_credits: int = 3,
        now: float | None = None,
    ) -> bool:
        """Grant trial credits once per user and once per verified phone number.

        The phone hash is the abuse limit: one trial per real phone number, which is
        the cheapest signal that survives a reinstall. It is a hash, never the
        number itself.
        """
        now = self.clock() if now is None else now
        with self._lock, self._transaction() as conn:
            if conn.execute("SELECT 1 FROM trial_grants WHERE user_id = ?", (user_id,)).fetchone():
                return False
            if phone_hash:
                existing = conn.execute(
                    "SELECT 1 FROM trial_grants WHERE phone_hash = ?", (phone_hash,)
                ).fetchone()
                if existing:
                    return False
            conn.execute(
                "INSERT INTO trial_grants (user_id, phone_hash, credits, granted_at) VALUES (?, ?, ?, ?)",
                (user_id, phone_hash, credits, now),
            )
            conn.execute(
                """INSERT INTO ledger_entries (user_id, bucket, kind, credits, expires_at, meta, created_at)
                   VALUES (?, 'trial', 'grant', ?, ?, 'trial', ?)""",
                (user_id, credits, now + TRIAL_TTL_S, now),
            )
            return True

    # -- internals --------------------------------------------------------

    def _transaction(self):
        return _Immediate(self._conn)


class _Immediate:
    """A ``BEGIN IMMEDIATE`` transaction that always commits or rolls back."""

    def __init__(self, conn: sqlite3.Connection):
        self._conn = conn

    def __enter__(self) -> sqlite3.Connection:
        self._conn.execute("BEGIN IMMEDIATE")
        return self._conn

    def __exit__(self, exc_type, exc, tb) -> None:
        if exc_type is None:
            self._conn.execute("COMMIT")
        else:
            self._conn.execute("ROLLBACK")


def _available(conn: sqlite3.Connection, user_id: str, now: float) -> int:
    total = int(
        conn.execute(
            "SELECT COALESCE(SUM(credits), 0) AS total FROM ledger_entries WHERE user_id = ?", (user_id,)
        ).fetchone()["total"]
    )
    held = int(
        conn.execute(
            "SELECT COALESCE(SUM(credits), 0) AS held FROM holds WHERE user_id = ? AND state = 'held'",
            (user_id,),
        ).fetchone()["held"]
    )
    return total - held


def _spend(conn: sqlite3.Connection, user_id: str, credits: int, now: float) -> None:
    """Debit credits bucket by bucket, earliest expiry first.

    Each bucket is debited by writing a negative entry against it, so the bucket
    totals in ``balance()`` stay correct without a separate accounting table.
    """
    remaining = credits
    for bucket in SPEND_ORDER:
        if remaining <= 0:
            break
        row = conn.execute(
            """SELECT COALESCE(SUM(credits), 0) AS total, MIN(expires_at) AS expires_at
               FROM ledger_entries WHERE user_id = ? AND bucket = ?""",
            (user_id, bucket),
        ).fetchone()
        available = int(row["total"] or 0)
        if available <= 0:
            continue
        take = min(available, remaining)
        conn.execute(
            """INSERT INTO ledger_entries (user_id, bucket, kind, credits, expires_at, meta, created_at)
               VALUES (?, ?, 'charge', ?, ?, 'job charge', ?)""",
            (user_id, bucket, -take, row["expires_at"], now),
        )
        remaining -= take


def _already(conn: sqlite3.Connection, user_id: str, key: str, kind: str) -> bool:
    row = conn.execute(
        "SELECT 1 FROM ledger_entries WHERE user_id = ? AND kind = ? AND meta = ? LIMIT 1",
        (user_id, kind, f"idem:{key}"),
    ).fetchone()
    return row is not None
