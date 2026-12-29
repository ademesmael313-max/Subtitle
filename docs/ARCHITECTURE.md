# Qal — architecture proposal

Status: **proposal for approval**, not yet built. Phase 1 (the STT benchmark) is
implemented; the Android app starts at phase 2.

## 1. Shape

A single-activity Android app (min SDK 26) with a small cloud API. Everything
that must work offline — import, edit, style, export — runs on the phone.
Everything that needs a secret, a GPU model or a ledger — transcription,
translation, accounts, credits, payments — lives behind our API.

```
 phone (offline-first)                     cloud API (Ktor + Postgres)
 ─────────────────────                     ──────────────────────────
 Gallery/share intent ─► Project (Room)     POST /v1/transcriptions  (audio only)
        │                        │          POST /v1/translations
 Media3 ExoPlayer preview       │          GET  /v1/jobs/{id}
 Media3 Transformer export      │          POST /v1/credits/reserve|charge|refund
 Caption renderer (shared)      │          POST /v1/billing/verify
 WorkManager: uploads, renders  │          GET  /v1/config (safe zones, languages, prices)
        └──── WorkManager ──────┴────────► providers: STT + translation behind interfaces
```

The phone never talks to a transcription vendor directly: no API keys ship, and
provider choice stays a server-side configuration change.

## 2. Module structure (Gradle multi-module)

Dependency rule: `feature → core/data/media`, never `feature → feature`, never
`data → feature`.

```
:app                     single activity, Hilt graph, Navigation host, deep links
:core:model              pure Kotlin domain: Project, Caption, Word, Style, Job, Ledger
:core:common             Result types, dispatchers, clock, id generation
:core:designsystem       custom Material 3 theme, Noto Sans + Noto Sans Ethiopic,
                         motion tokens (one file), reduced-motion policy
:core:testing            fakes, turbine helpers, screenshot-test harness
:data:database           Room: projects, captions, words, styles, jobs, outbox
:data:preferences        DataStore: settings, left-handed mode, glossary, brand kit
:data:repository         ProjectRepository, CaptionRepository, JobRepository (offline-first)
:data:network            Retrofit/Ktor client, auth, idempotency keys, config fetch
:data:payments           BillingProvider interface + PlayBillingProvider (Play build)
:media:player            ExoPlayer wrapper, segment looping, tap-to-retime capture
:media:transformer       Media3 Transformer export, resolution/audio-sync policy
:media:captions          ★ the single caption renderer (see §3)
:media:audio             extraction, compression to <= 1 MB, waveform, VAD
:media:faces             ML Kit face detection for caption placement
:speech:api              SttProvider, TranslationProvider interfaces + models
:speech:client           calls our API, maps responses, handles job polling
:work:uploads            WorkManager: resumable audio upload, queue when offline
:work:renders            WorkManager: export jobs, progress, cancellation
:feature:projects        project grid, import entry points, empty/error states
:feature:create          import sheet, language pickers, transcribe flow
:feature:editor          full-screen editor shell, tool dock, sheets
:feature:editor:timeline waveform, zoom, split/merge/insert/delete, retime
:feature:editor:style    8 presets + controls, safe-zone overlay
:feature:editor:translate source/translation side-by-side, staleness rules
:feature:editor:export   render progress, MP4 + SRT/VTT, batch languages
:feature:me              credits, plan, brand kit, settings, glossary
:feature:auth            phone/Google sign-in, guest mode
:backend                 Ktor service (separate deployable, same repo)
```

## 3. The decision that makes preview and export match

One **layout engine**, two renderers.

```
CaptionLayoutEngine (pure Kotlin, JVM-testable)
   input : words + timings + CaptionStyle + safe zones + face boxes + viewport
   output: List<CaptionOp>   (text runs, boxes, transforms, opacity keyframes)

Renderer A (preview) : Compose Canvas draws CaptionOp at video surface size
Renderer B (export)  : same CaptionOp list rasterised into a GL texture and
                       composited by Media3 Transformer
```

Because both consume the same op list produced by the same engine, position,
font, outline, wrapping and animation cannot drift between preview and MP4.
The engine is where line breaking, Ethiopic shaping, safe-zone clamping and
face avoidance live, and it is unit-tested without an emulator.

Export keeps source resolution up to 1080×1920, re-encodes audio only when the
source codec is not MP4-compatible, and muxes with the original PTS so audio
stays in sync.

## 4. Other decisions worth approving

1. **Offline-first Room.** The project is the source of truth; a job is a row
   with a state machine (`queued → uploading → transcribing → ready/failed`).
   Process death loses nothing because the outbox row survives.
2. **Credits are server-side only.** Reserve on job start, charge on success,
   refund on failure, all keyed by an idempotency key generated on the phone.
   The app displays prices from `/v1/config`; it never computes a charge.
3. **Languages are configuration.** `LanguageSpec` (script, homophone folding
   rules, provider codes) is data. Adding a language adds a row, a font check
   and a benchmark run — not a rewrite.
4. **Safe zones are remote config.** Reels/TikTok UI margins change; they are
   fetched and cached, with a bundled default so offline still works.
5. **Motion tokens in one file.** Durations, easings and springs live in
   `:core:designsystem`; every animation references a token, and a single
   reduced-motion switch degrades all of them to fades.
6. **Provider interfaces on both sides.** `SttProvider` / `TranslationProvider`
   in `:speech:api`, implemented by our backend, which in turn implements the
   same shape the Python benchmark uses (`transcribe(clip) -> ProviderResult`).
   A provider that wins the benchmark maps one-to-one onto a shipping adapter.

## 5. Data model (sketch)

```
Project(id, name, videoUri, durationMs, width, height, createdAt, updatedAt, schemaVersion)
Track(id, projectId, kind: SOURCE|TRANSLATION, language, styleId, originJobId)
Caption(id, trackId, startMs, endMs, text, confidence, flags: LOW_CONF|STALE|OVERLAP|TOO_FAST)
Word(id, captionId, text, startMs, endMs, confidence)
Style(id, name, preset, font, sizeSp, color, outline, shadow, background, position, animation)
BrandKit(id, name, font, colors, logoUri, position)
Job(id, projectId, kind, state, idempotencyKey, reservedCredits, chargedCredits, error)
LedgerEntry(id, userId, delta, reason, jobId, createdAt)   -- server only
GlossaryEntry(id, userId, source, replacement, language)
```

## 6. Backend (Ktor + Postgres)

* `POST /v1/transcriptions` — audio upload (resumable, chunked), returns job id.
* `GET /v1/jobs/{id}` — state, words, confidence, billed seconds.
* `POST /v1/translations` — per-language cost quote first, then job.
* `POST /v1/credits/reserve|charge|refund` — idempotent, ledger-backed.
* `GET /v1/config` — languages, safe zones, prices, feature flags.
* `POST /v1/billing/verify` — Play purchase verification.
* Provider adapters implement `SttProvider`/`TranslationProvider`; audio is
  deleted after processing and the retention period is returned with the job.

## 7. Testing strategy

* Unit: timing operations (split/merge/retime/overlap), line breaking
  (including Ge'ez and stranded-word rules), credit ledger, layout engine.
* Golden/screenshot: caption presets over test frames at 1080×1920.
* UI (Compose + Espresso): import → transcribe → edit → export happy path,
  offline path, process-death restore.
* Benchmark: the Python harness in `benchmark/` is the phase-1 gate and stays
  in CI to catch provider regressions.

## 8. Open questions for approval

1. **Tigrinya at launch.** No major provider documents it. Ship without it,
   ship with a vendor claim (Addis AI) pending verification, or host a
   fine-tuned open model? This changes the backend's GPU budget.
2. **Translation engine.** Phase 5 needs its own benchmark (BLEU/COMET plus
   human adequacy). Same provider or a different one per language?
3. **Account model.** Guest mode with device-scoped credits, or sign-in before
   any transcription? Credits are server-side, so a guest needs a device
   identity — that is a privacy decision.
4. **Play policy.** Confirm the current Google Play payments policy for digital
   credits before release; the billing interface is ready for a direct-build
   provider (Telebirr/Chapa) but the Play build must use Play Billing.
