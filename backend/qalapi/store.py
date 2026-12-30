"""SQLite persistence for jobs, captions and the cost ledger.

The database holds transcripts but never audio: audio lives in a per-job temporary
directory and is deleted as soon as the transcript is durable (see
``retention.py``). That split is deliberate — a database backup must not become an
audio archive.

Everything is keyed by job id, and the cost table has a unique constraint on
``(job_id, stage)`` so a retried stage cannot write a second row.
"""

from __future__ import annotations

import json
import sqlite3
import threading
import time
from pathlib import Path

SCHEMA = """
CREATE TABLE IF NOT EXISTS jobs (
    id              TEXT PRIMARY KEY,
    user_id         TEXT NOT NULL,
    idempotency_key TEXT,
    status          TEXT NOT NULL,
    stage           TEXT NOT NULL,
    language        TEXT,
    target_language TEXT,
    audio_bytes     INTEGER NOT NULL DEFAULT 0,
    audio_seconds   REAL NOT NULL DEFAULT 0,
    audio_path      TEXT,
    provider        TEXT,
    model           TEXT,
    attempts        INTEGER NOT NULL DEFAULT 0,
    error_code      TEXT,
    error_message   TEXT,
    created_at      REAL NOT NULL,
    updated_at      REAL NOT NULL,
    completed_at    REAL
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_jobs_idem ON jobs(user_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_jobs_user ON jobs(user_id, created_at);

CREATE TABLE IF NOT EXISTS captions (
    job_id     TEXT NOT NULL,
    position   INTEGER NOT NULL,
    text       TEXT NOT NULL,
    start_ms   INTEGER NOT NULL,
    end_ms     INTEGER NOT NULL,
    confidence REAL,
    source     TEXT NOT NULL,
    stale      INTEGER NOT NULL DEFAULT 0,
    edited     INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (job_id, position)
);

CREATE TABLE IF NOT EXISTS cost_ledger (
    job_id        TEXT NOT NULL,
    stage         TEXT NOT NULL,
    provider      TEXT NOT NULL,
    model         TEXT NOT NULL,
    language      TEXT NOT NULL,
    audio_seconds REAL NOT NULL,
    characters    INTEGER NOT NULL,
    currency      TEXT NOT NULL,
    amount        REAL NOT NULL,
    recorded_at   REAL NOT NULL,
    PRIMARY KEY (job_id, stage)
);

CREATE TABLE IF NOT EXISTS idempotency (
    key         TEXT NOT NULL,
    user_id     TEXT NOT NULL,
    job_id      TEXT NOT NULL,
    request_hash TEXT NOT NULL,
    created_at  REAL NOT NULL,
    PRIMARY KEY (user_id, key)
);
"""


class Store:
    """A tiny synchronous store; one connection per thread."""

    def __init__(self, path: str | Path = ":memory:"):
        self.path = str(path)
        self._local = threading.local()
        self._lock = threading.Lock()
        self._init()

    def _connect(self) -> sqlite3.Connection:
        conn = getattr(self._local, "conn", None)
        if conn is None:
            conn = sqlite3.connect(self.path, check_same_thread=False)
            conn.row_factory = sqlite3.Row
            conn.execute("PRAGMA journal_mode=WAL")
            conn.execute("PRAGMA foreign_keys=ON")
            self._local.conn = conn
        return conn

    def _init(self) -> None:
        with self._lock:
            self._connect().executescript(SCHEMA)
            self._connect().commit()

    # -- jobs -------------------------------------------------------------

    def create_job(self, job: dict) -> None:
        with self._lock:
            self._connect().execute(
                """INSERT INTO jobs (id, user_id, idempotency_key, status, stage, language,
                   target_language, audio_bytes, audio_seconds, audio_path, provider, model,
                   attempts, error_code, error_message, created_at, updated_at, completed_at)
                   VALUES (:id, :user_id, :idempotency_key, :status, :stage, :language,
                   :target_language, :audio_bytes, :audio_seconds, :audio_path, :provider,
                   :model, :attempts, :error_code, :error_message, :created_at, :updated_at,
                   :completed_at)""",
                job,
            )
            self._connect().commit()

    def update_job(self, job_id: str, **fields) -> None:
        if not fields:
            return
        assignments = ", ".join(f"{key} = ?" for key in fields)
        with self._lock:
            self._connect().execute(
                f"UPDATE jobs SET {assignments} WHERE id = ?", (*fields.values(), job_id)
            )
            self._connect().commit()

    def get_job(self, job_id: str) -> dict | None:
        row = self._connect().execute("SELECT * FROM jobs WHERE id = ?", (job_id,)).fetchone()
        return dict(row) if row else None

    def find_by_idempotency(self, user_id: str, key: str) -> dict | None:
        row = self._connect().execute(
            "SELECT * FROM idempotency WHERE user_id = ? AND key = ?", (user_id, key)
        ).fetchone()
        return dict(row) if row else None

    def record_idempotency(self, user_id: str, key: str, job_id: str, request_hash: str, created_at: float) -> None:
        with self._lock:
            self._connect().execute(
                """INSERT OR IGNORE INTO idempotency (key, user_id, job_id, request_hash, created_at)
                   VALUES (?, ?, ?, ?, ?)""",
                (key, user_id, job_id, request_hash, created_at),
            )
            self._connect().commit()

    def list_jobs(self, user_id: str, limit: int = 50) -> list[dict]:
        rows = self._connect().execute(
            "SELECT * FROM jobs WHERE user_id = ? ORDER BY created_at DESC LIMIT ?", (user_id, limit)
        ).fetchall()
        return [dict(r) for r in rows]

    def purge_user(self, user_id: str) -> dict:
        """Delete every record belonging to one user, and report what went.

        Google Play requires that an account's data can be deleted, and a
        per-job audio delete is not that. This is the operation the privacy
        policy promises, so it must be complete and it must say what it removed:
        a deletion that quietly leaves captions behind is worse than no button,
        because the user believes the data is gone.

        The credit ledger is deliberately *not* purged here. It is the financial
        record of what was purchased and consumed, and it is kept under the
        retention rules for payment records rather than for user content. The
        ledger holds no transcript text and no media.
        """
        with self._lock:
            conn = self._connect()
            job_ids = [
                r["id"]
                for r in conn.execute("SELECT id FROM jobs WHERE user_id = ?", (user_id,)).fetchall()
            ]
            captions = 0
            if job_ids:
                placeholders = ",".join("?" * len(job_ids))
                captions = conn.execute(
                    f"DELETE FROM captions WHERE job_id IN ({placeholders})", job_ids
                ).rowcount
                conn.execute(
                    f"DELETE FROM cost_ledger WHERE job_id IN ({placeholders})", job_ids
                )
            jobs = conn.execute("DELETE FROM jobs WHERE user_id = ?", (user_id,)).rowcount
            conn.execute("DELETE FROM idempotency WHERE user_id = ?", (user_id,))
            conn.commit()
        return {"jobs": jobs, "captions": captions, "audio": job_ids}

    # -- captions ---------------------------------------------------------

    def replace_captions(self, job_id: str, captions: list[dict]) -> None:
        with self._lock:
            conn = self._connect()
            conn.execute("DELETE FROM captions WHERE job_id = ?", (job_id,))
            conn.executemany(
                """INSERT INTO captions (job_id, position, text, start_ms, end_ms, confidence,
                   source, stale, edited) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                [
                    (
                        job_id,
                        i,
                        c["text"],
                        c["start_ms"],
                        c["end_ms"],
                        c.get("confidence"),
                        c.get("source", "transcript"),
                        1 if c.get("stale") else 0,
                        1 if c.get("edited") else 0,
                    )
                    for i, c in enumerate(captions)
                ],
            )
            conn.commit()

    def get_captions(self, job_id: str) -> list[dict]:
        rows = self._connect().execute(
            "SELECT * FROM captions WHERE job_id = ? ORDER BY position", (job_id,)
        ).fetchall()
        return [
            {**dict(r), "stale": bool(r["stale"]), "edited": bool(r["edited"])}
            for r in rows
        ]

    # -- cost ledger ------------------------------------------------------

    def record_cost(self, row: dict) -> bool:
        """Insert a cost row; returns False when (job_id, stage) already exists."""
        row = {**row, "recorded_at": row.get("recorded_at", time.time())}
        with self._lock:
            conn = self._connect()
            try:
                conn.execute(
                    """INSERT INTO cost_ledger (job_id, stage, provider, model, language,
                       audio_seconds, characters, currency, amount, recorded_at)
                       VALUES (:job_id, :stage, :provider, :model, :language, :audio_seconds,
                       :characters, :currency, :amount, :recorded_at)""",
                    row,
                )
            except sqlite3.IntegrityError:
                return False
            conn.commit()
            return True

    def total_cost(self, job_id: str) -> float:
        row = self._connect().execute(
            "SELECT COALESCE(SUM(amount), 0) AS total FROM cost_ledger WHERE job_id = ?", (job_id,)
        ).fetchone()
        return float(row["total"] if row else 0.0)

    def audio_seconds_used(self, user_id: str, since: float = 0.0) -> float:
        """Audio minutes already processed for a user, for quota accounting."""
        row = self._connect().execute(
            "SELECT COALESCE(SUM(audio_seconds), 0) AS total FROM jobs WHERE user_id = ? AND created_at >= ?",
            (user_id, since),
        ).fetchone()
        return float(row["total"] if row else 0.0)


def dumps(payload) -> str:
    return json.dumps(payload, ensure_ascii=False, separators=(",", ":"))
