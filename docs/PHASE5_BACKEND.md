# Phase 5 — transcription and translation backend

An authenticated job API, provider adapters behind a routing table, and the caption
and translation algorithms that turn provider output into editable captions.

> ## What ran, and what did not
>
> **Ran, for the first time in this project.** The backend is Python 3.11 standard
> library only, and this sandbox has Python. So:
>
> * `PYTHONPATH=. python3 -m unittest discover -s tests -t .` → **77 tests, all passing**;
> * the server was **started for real** and driven over HTTP with `curl`: health, token,
>   create, idempotent replay (`200` + `Idempotent-Replay`), a two-chunk resumable upload
>   (500 bytes, then resume at byte 500 to 1000), start, poll to `ready`, fetch translated
>   captions, and confirm the audio file was **deleted** and the access log showed
>   `[redacted]` where the audio path would have been.
>
> **Did not run.** No real provider was called — there are no credentials and no network
> route to any provider. The `dryrun` providers stand in for them. No Android code was
> compiled (no JDK/SDK). The 90-second import-to-captions target is **not measured**.

## The two gates before coding

You asked me to confirm the STT choice per language from phase-1 benchmark results, and
to benchmark translation providers with native speakers.

**Gate 1 failed, and I stopped.** `benchmark/results/` and `.qalbench/` do not exist;
`benchmark/clips/` contains only a README. Phase 1 built the harness and never ran it.
The picks in `config/routing.example.json` are therefore labelled **unbenchmarked** —
they are documentation-based, and the file says so in a comment rather than hiding it.

**Gate 2 cannot be done here.** No translation credentials, no native speakers. What I
could do is check current docs, and that produced a finding that changes the design.

### No translation provider covers all five launch languages

| Provider | Amharic | Oromo | Tigrinya | Somali | Glossary | Price |
|---|---|---|---|---|---|---|
| Google Cloud Translation | ⚠️ experimental | ✅ | ✅ | ⚠️ experimental | ❌ not for om/ti | $20/M chars, 500k/mo free |
| Azure Translator | ✅ | ❌ | ✅ | ✅ | Custom Translator (separate) | $10/M chars, 2M/mo free |
| DeepL | ❌ | ✅ | ❌ | ❌ | some pairs only | per char |
| Amazon Translate | ✅ | ❌ | ❌ | ✅ | custom terminology | $15/M chars |

Two consequences, both implemented:

1. **Translation is routed per language exactly like STT** — one interface, a config
   table, a fallback chain. There is no single translation provider to configure.
2. **The glossary is applied by us, not by a vendor.** Google's glossary is explicitly
   unavailable for Oromo and Tigrinya, and DeepL has no Tigrinya. A glossary that
   depends on the vendor silently stops working for the languages this app exists for.
   `qalapi.translation.Glossary` applies it on both sides of the translation call, and
   it is unit-tested.

## Backend

Single process, SQLite, one audio directory. Standard library only.

| Concern | Where | Notes |
|---|---|---|
| Auth | `auth.py` | HMAC-signed opaque tokens; constant-time compare; key from env |
| Create / upload / status / results | `api.py` | JSON in and out; no audio path or key ever returned |
| Idempotency | `idempotency.py` | `(user, key) → job` plus a hash of the body; same key + different body is `409`, not a duplicate |
| Queue | `jobs.py` | In-process thread pool; explicit states; queued → uploading → transcribing → translating → ready/failed/cancelled |
| Retries | `jobs.py` | Exponential backoff with **full jitter**; bounded; terminal errors are not retried |
| Timeouts | `jobs.py` | Per-attempt, passed to the provider |
| Rate limit / quota | `ratelimit.py` | Requests per minute per user; audio seconds per UTC day per user |
| Provider routing | `providers/router.py` | Per-language config, capability-checked, ordered fallback |
| Audio deletion | `retention.py` | Deleted on **every** terminal path, plus a startup sweep for orphans |
| Log redaction | `retention.py` | A logging filter strips audio paths and truncates content |
| Cost ledger | `providers/cost.py`, `store.py` | One row per `(job, stage)`; unique constraint prevents double-counting |

### Retries never create duplicate jobs

Two independent mechanisms, because they protect against different failures:

* the **client** sends an `Idempotency-Key`; the server returns the original job for a
  replay (`200` + `Idempotent-Replay: true`) rather than creating a second one;
* the **server** calls the provider with the same `request_id` on every attempt, so a
  provider that supports replay (Addis, for 24 hours) returns its original settled
  result instead of charging twice.

Tested directly: `test_idempotency.py` asserts that a replay returns the same job id
and that the job count stays at one.

## Caption quality

`captions.py` builds captions from word timestamps using **pauses, length and reading
speed** — never punctuation, because Addis Scribe returns none and a
punctuation-driven implementation would emit one caption for the whole clip. The test
`test_no_punctuation_is_not_required` asserts that adding punctuation does not change
the caption count.

Limits mirror the editor's own warning thresholds (`core/model/.../Warnings.kt`), so a
freshly built caption does not immediately trip the editor's readability warnings:
Latin 17 cps / 32 chars / 2 lines / 600 ms; Ethiopic 12 cps / 22 chars / 2 lines / 700 ms.

`translation.py` translates **by sentence** for context, then redistributes onto the
original timed captions by each caption's share of the sentence's characters. It holds
English-looking tokens out of the request and reinserts them, so code-switched English
stays as spoken. Translated captions are marked `stale` when the source changes, and a
manual edit is never overwritten silently — the flag travels with the caption into the
editor.

Confidence is only ever populated when **every** word in a caption has one; a partial
set yields `null`, so the app never shows a confidence the provider did not give.

## App side

`feature/transcribe`:

* `AudioExtractor` — decodes the video's audio track and re-encodes to mono 16 kHz
  64 kbps AAC. A 60-second clip is about 1.4 MB instead of tens of megabytes of video.
* `UploadClient` — resumable `PUT` with `Content-Range`; asks the server for its offset
  first, so an interrupted upload continues rather than restarting.
* `TranscriptionWorker` — `@HiltWorker`, expedited, foreground notification with real
  copy ("Uploading 1.2 MB", "Transcribing"); returns `Result.retry()` when offline so
  WorkManager keeps it queued.
* `TranscriptionScheduler` — `enqueueUniqueWork` per record, so tapping twice cannot
  create two uploads.
* `TranscriptionScreen` — separate spoken and caption language, auto-detect, the
  estimated upload size before anything is sent, and a waveform sweep that collapses
  to a static bar under reduced motion.
* Room gains `transcriptions` (migration 2→3) so a process death mid-upload is
  recoverable.

## Deployment

```bash
# 1. Python 3.11+, no dependencies to install.
cd backend

# 2. Routing: copy the example and set the real providers.
cp config/routing.example.json config/routing.json

# 3. Secrets — provider keys and the token signing key, environment only.
export QAL_TOKEN_SECRET="$(python3 -c 'import secrets;print(secrets.token_urlsafe(32))')"
export ADDIS_API_KEY=...        # only the ones you configure
export GOOGLE_API_KEY=...
export ELEVENLABS_API_KEY=...
export AZURE_TRANSLATOR_KEY=...
export AZURE_TRANSLATOR_REGION=...

# 4. Run behind a TLS-terminating reverse proxy.
python3 -m qalapi.server --host 127.0.0.1 --port 8080
```

**Before production, in this order:**

1. Run the phase-1 benchmark and replace the provisional routing picks with measured
   ones. The routing table is data, so this is a config edit, not a deploy.
2. Implement and verify one real STT adapter per provider in the routing table. Each
   needs its request shape, error codes and retryable classification checked against
   live docs — the `dryrun` adapter proves the pipeline, not the integration.
3. Move the job queue out of the in-process thread pool before running more than one
   process. Today the pool is the queue, and two processes would each think they own
   the whole workload.
4. Replace `DevTokenProvider` with real account authentication.

## Estimated cost per audio minute

From the phase-1 price cards. **These are estimates from published rates, not
invoices**, and the Addis per-minute figure is derived from a per-character price
using an assumed character count.

| Language | Provider | Basis | Estimated cost |
|---|---|---|---|
| Amharic | Addis | 3.5 ETB / 1,000 chars | **~ETB 1.40/min** |
| Oromo | Addis | ~2× Amharic (Latin script) | **~ETB 2.80/min** |
| Tigrinya | Addis | same script as Amharic | **~ETB 1.40/min** |
| Somali | ElevenLabs Scribe v2 | $0.22 / audio hour | **~$0.0037/min** |
| English | ElevenLabs Scribe v2 | $0.22 / audio hour | **~$0.0037/min** |
| any | Google STT | $0.016/min with logging | **$0.016/min** |

Translation is not a cost driver: a 60-second clip is roughly 900–1,200 characters, so
at $20/M (Google) or $10/M (Azure) it is about **$0.00002 per clip** — three orders of
magnitude below the STT cost.

## Incomplete / assumed

| Item | Status |
|---|---|
| **No real provider adapter** | only `dryrun`; Addis/Google/ElevenLabs/Azure/DeepL adapters are the next step |
| **STT choice unbenchmarked** | phase-1 harness never ran; picks are documentation-based and labelled so |
| **Translation quality unrated** | no credentials, no native speakers; docs checked, quality not measured |
| **90-second target** | not measured; no device, no provider |
| **Captions on real output** | not verified against a real transcript |
| Android code | written, **not compiled** (no JDK/SDK) |
| Job queue | in-process thread pool; not horizontally scalable |
| Auth | `DevTokenProvider` mints a per-install token; no accounts |
| Payments | not started; the cost ledger only records |
| Glossary | server-side string replacement; not yet inflected-form aware |
| Sentence grouping | pause- and punctuation-driven; no syntactic model |
| Retry classification | per-provider error mapping is not implemented yet (only `dryrun`) |

## Verify

```bash
cd backend
PYTHONPATH=. python3 -m unittest discover -s tests -t .     # 77 tests
python3 -m qalapi.server --port 8080                        # then curl /health
```
