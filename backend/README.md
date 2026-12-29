# Qal backend (phase 5)

Transcription and translation API. Python 3.11, **standard library only** — no
framework, no ORM, no pip dependencies. That is deliberate: it runs anywhere
Python runs, it is easy to audit, and the whole surface is small enough to read.

Provider keys live only on this server. The app never sees one.

## Run

```bash
cd backend
export QAL_TOKEN_SECRET="$(python3 -c 'import secrets;print(secrets.token_urlsafe(32))')"
export QAL_ROUTING=config/routing.json          # copy routing.example.json first
python3 -m qalapi.server --port 8080
```

Without provider keys the offline `dryrun` providers are used, so the whole
pipeline — create, resumable upload, job, captions, translation, cost ledger,
audio deletion — runs end to end with no network.

## Test

```bash
cd backend
PYTHONPATH=. python3 -m unittest discover -s tests -t .
```

77 tests, all passing, covering: caption building, translation redistribution,
glossary and code-switching, provider routing and fallback, retries and terminal
failures, idempotency (no duplicate jobs), rate limits and quotas, audio retention
and log redaction, and the HTTP API end to end.

## API

| Method | Path | Purpose |
|---|---|---|
| GET | `/health` | liveness, no auth |
| GET | `/v1/config` | redacted configuration, no secrets |
| POST | `/v1/tokens` | issue a session token (`{"user_id": "..."}`) |
| POST | `/v1/jobs` | create a job; `Idempotency-Key` header makes retries safe |
| GET | `/v1/jobs` | list the caller's jobs |
| GET | `/v1/jobs/{id}` | job status |
| PUT | `/v1/jobs/{id}/audio` | upload audio; `Content-Range` resumes an interrupted upload |
| GET | `/v1/jobs/{id}/audio` | how many bytes the server already has |
| DELETE | `/v1/jobs/{id}/audio` | delete the audio early |
| POST | `/v1/jobs/{id}/start` | begin processing |
| POST | `/v1/jobs/{id}/cancel` | cancel |
| GET | `/v1/jobs/{id}/captions` | the finished captions |

## Layout

```
qalapi/
  api.py          HTTP surface (thin; behaviour lives here, not in the handler)
  auth.py         HMAC-signed session tokens
  captions.py     word timestamps -> captions, punctuation-independent
  config.py       settings, all from the environment
  idempotency.py  (user, key) -> job, so a retry is never a second job
  jobs.py         job engine: states, retries, backoff, timeouts, cost
  ratelimit.py    per-user request rate limit and daily audio quota
  retention.py    audio deletion + log redaction
  store.py        SQLite: jobs, captions, cost ledger, idempotency
  translation.py  sentence translation, redistribution, glossary, code-switching
  providers/      base contracts, dryrun, router, cost cards
```

## What is not here

* **No real provider adapters yet.** Only `dryrun` is implemented. Addis,
  Google, ElevenLabs, Azure and DeepL adapters are the next step and each needs
  its credentials verified against live docs before it is trusted.
* **No benchmark results.** `config/routing.example.json` carries the provisional
  documentation-based picks, clearly labelled as unbenchmarked.
* **No payments.** The cost ledger records minutes and money per job; nothing
  charges a user.
* **Single process.** The job queue is an in-process thread pool. Horizontal
  scaling needs an external queue (see the phase-5 doc).
