# Phase 7 — audit

Every requirement from the master prompt and phases 1–6, marked **done**, **partial**
or **missing**, with the evidence for each. Nothing here is claimed done without a
file, a test, or a command that produced it.

> ## What this audit can and cannot establish
>
> **Can:** whether code exists, whether it is wired end to end, whether a test
> exists, whether a screen handles a state.
>
> **Cannot:** whether any of it *works*. There is no JDK, no Android SDK, no device
> and no emulator in this environment. **No Kotlin in this repository has ever been
> compiled.** So "done" below means *written and wired*, never *verified on a
> device*. The phase-7 "done means" — acceptance criteria verified on a real device,
> a before-and-after performance table — **cannot be met here**, and I will not
> invent numbers to fill the gap.

## Legend

| Mark | Meaning |
|---|---|
| ✅ done | implemented and wired end to end; tests exist where the logic is pure |
| 🟡 partial | some of it exists; a named piece is missing |
| ❌ missing | no code exists |

---

## Master-prompt requirements

### Core editor

| Requirement | Status | Evidence |
|---|---|---|
| Import video, choose/override spoken and caption language | ✅ | `feature/import` `ImportViewModel`, `feature/transcribe` `TranscriptionScreen` (separate spoken/caption pickers, auto-detect) |
| Transcribe audio only, word timestamps + confidence | 🟡 | `backend/qalapi/captions.py` builds from word timestamps; confidence carried through `Word.confidence`. **No real provider adapter** — only `dryrun` |
| Edit text / timing / style over live preview | ✅ | `feature/editor` `EditorViewModel`, `EditorCommand`, `PreviewSurface` |
| Export burned-in MP4 + optional SRT/VTT | ✅ | `feature/export` `ExportEngine`, `SubtitleExport` |
| Waveform timeline, pinch zoom | ✅ | `WaveformTimeline.kt`, zoom step 1.4, 8–400 px/s |
| Split / merge / delete / insert | ✅ | `EditorCommand` + `EditorCommandTest` |
| Undo / redo | ✅ | `EditorHistory` + `EditorHistoryTest` (limit 60) |
| Autosave / process-death restore | 🟡 | `EditorStateRecord`, `AUTOSAVE_DEBOUNCE_MS`; restore path written but **never exercised** |
| Shared preview/export renderer | ✅ | `render/CaptionRenderer` used by both `CaptionRendererOverlay` and `CaptionFrameProcessor` |
| Safe-zone overlays | ✅ | `SafeZoneGuide.kt`, Reels/TikTok presets |
| Eight caption presets | ✅ | `CaptionPreset` (8 entries) + `CaptionLayoutTest` |
| Bilingual captions | ❌ | **No code.** Translation exists server-side but is never rendered stacked |
| Smart line breaks | ✅ | `CaptionLayoutEngine` greedy break + ellipsis + `maxLines`, tested |
| Confidence heatmap | ❌ | **No code.** Confidence is stored but never visualised |
| Fix-once glossary | 🟡 | Backend `translation.Glossary` applies per job; **no Android UI, no apply-to-all** |
| Tap-to-retime | ✅ | `EditorCommand.RetimeToTap` + test + `EditorViewModel` + `ToggleTapRetime` button + tap gesture in `PreviewSurface` |
| Mixed-language transliteration toggle | ❌ | **No code.** `grep -ri transliterat` returns nothing |
| Face-aware placement | ❌ | **No code.** No face detection, no manual override, no anti-jump logic |
| Brand kit | 🟡 | `brand_presets` table + repo + save field in the Style sheet. **No fonts/logo/position "one tap" kit** |
| Batch language export | ❌ | **No code.** No batch job, no cost/time preview |
| Credits ledger | ✅ | `backend/qalapi/ledger.py` + 126 tests |
| Payments behind interfaces | ✅ | `PaymentProvider`, Chapa + Play + sandbox |
| Offline editing/export | 🟡 | Editing and export are local. **No offline *state* anywhere in the UI** |
| Upload with size + resume | ✅ | `UploadClient` (Content-Range), size shown before upload |
| Accessibility | 🟡 | 15 `contentDescription` across the app; **0 in `feature/transcribe`, 0 in `feature/billing`, 1 in `feature/projects`** |
| English / Amharic UI | ❌ | Only 20 string resources per locale, and most screens use **inline literals** — the Amharic UI is largely not localised |
| Predictive back / deep links | ✅ | `qal://project/{id}`, `qal://transcribe/{id}?sourceUri=`, `qal://export/{id}` |
| 60-second import → captions under 90 s | ❌ | **Never measured.** No device, no provider |

### Motion

| Requirement | Status | Evidence |
|---|---|---|
| Interruptible transitions | 🟡 | Motion tokens exist and are used in export/transcribe; **not audited per screen** |
| 60 fps on mid-range | ❌ | **Never measured** |
| Reduced-motion fades | 🟡 | `reducedMotion` respected in `ExportScreen`, `TranscriptionScreen`, `Theme`. **Not in editor, import, projects or billing** |
| Shared motion tokens only | ✅ | `core/design/Motion.kt` is the single source; no per-screen durations found |

### Phase 1 — benchmark

| Requirement | Status | Evidence |
|---|---|---|
| Harness built | ✅ | `benchmark/`, 70 tests passing |
| **Benchmark actually run** | ❌ | `benchmark/results/` and `.qalbench/` do not exist. **The harness has never produced a measurement** |
| Provider recommendation per language | 🟡 | `docs/benchmark/RECOMMENDATION.md` is documentation-based, explicitly labelled unbenchmarked |

### Phase 2 — shell

| Requirement | Status | Evidence |
|---|---|---|
| Design tokens, navigation shell | ✅ | `core/design`, `app` |
| Fonts committed | ❌ | `render/src/main/assets/fonts/` has only a README; no TTFs |

### Phase 3 — editor

| Requirement | Status | Evidence |
|---|---|---|
| Import, preview, timeline, fake captions | ✅ | merged as PR #5 |

### Phase 4 — renderer and export

| Requirement | Status | Evidence |
|---|---|---|
| One renderer, 8 presets, Media3 export | ✅ | merged as PR #6 |
| Golden images | ❌ | `GoldenImageTest` written; **no PNGs exist** — never run on a device |
| Export time / audio sync | ❌ | **Never measured** |

### Phase 5 — backend

| Requirement | Status | Evidence |
|---|---|---|
| Job API, idempotency, retries, quotas, retention | ✅ | 126 tests, live HTTP walkthrough |
| Real provider adapters | ❌ | Only `dryrun` |
| STT choice confirmed by benchmark | ❌ | Gate failed in phase 5; still unbenchmarked |
| Translation quality rated by native speakers | ❌ | Never done |

### Phase 6 — payments

| Requirement | Status | Evidence |
|---|---|---|
| Ledger, reserve/charge/release, idempotency | ✅ | `ledger.py`, concurrency tests |
| Server-defined products, server-side verification | ✅ | `catalog.py`, `api.py` |
| Webhooks: pending/failed/duplicate/refunded/cancelled, late, repeated | ✅ | `webhooks.py` + tests |
| Restore, history | ✅ | tested |
| **Google Play Billing** | ❌ | **Impossible for an Ethiopian merchant** — Google lists Ethiopia as ✘ for merchant registration |
| Real Chapa payment | ❌ | No merchant account, no keys |
| Telebirr | ❌ | Not integrated; onboarding is manual and out-of-band |

### Phase 7 — this phase

| Requirement | Status | Evidence |
|---|---|---|
| Feature flags | ❌ | No flags existed before this phase |
| Confidence heatmap + "Next doubt", hidden when absent | ❌ | No code |
| Transliteration toggle | ❌ | No code |
| Bilingual stacked captions, styled separately | ❌ | No code |
| Face-aware placement, no frame-to-frame jumping | ❌ | No code |
| Full brand kit (fonts, colours, logo, position) in one tap | ❌ | No code |
| Batch export with cost + time preview | ❌ | No code |
| Empty / loading / offline / error / low-credit / low-storage states | 🟡 | Empty + loading on Projects; idle/failed/error on Import/Export/Transcribe. **No offline, low-credit or low-storage state anywhere** |
| Amharic UI checked by a native speaker | ❌ | **Cannot be done here** — no native speaker available |
| Both themes, small screens, large font, TalkBack | ❌ | **Cannot be verified** — no device |
| Performance: cold start, editor open, dropped frames, memory, export time, battery, app size | ❌ | **Cannot be measured** — no device |
| Baseline profiles | ❌ | No baseline profile module |
| Crash reporting with no transcripts or media | ❌ | No crash reporting |
| Signed release build with shrinking | ❌ | `isMinifyEnabled = false`; `proguard-rules.pro` is two comment lines |
| Privacy policy | ❌ | No file |
| Data deletion | ❌ | No mechanism |
| Store listing text (EN + AM) | ❌ | No file |
| Closed-beta checklist | ❌ | No file |

---

## Broken core flows found

These are the things the audit actually caught — defects, not gaps:

1. **`isMinifyEnabled = false` with an empty `proguard-rules.pro`.** The release build
   ships unshrunk and untested, which is the opposite of the requirement.
2. **Reduced motion is not respected outside three files.** The editor, import,
   projects and billing screens animate regardless of the system setting.
3. **The Amharic UI is mostly not localised.** Most screens use inline string
   literals, so switching to Amharic changes almost nothing. This directly
   contradicts "English/Amharic UI".
4. **No offline, low-credit or low-storage state exists on any screen.** The
   low-credit sheet is written in `feature/billing` but is never shown by any
   screen.
5. **`feature/transcribe` and `feature/billing` have zero `contentDescription`.**
   TalkBack users get unlabelled controls on the two newest screens.

## What this phase can honestly deliver

Given that nothing compiles here, the defensible deliverables are:

* **this audit**;
* **feature flags**, so each remaining feature can ship dark;
* **pure-logic implementations** of transliteration, confidence ranking and
  glossary apply-all — logic that belongs in `core/model` and would be JVM-testable
  on a machine with a JDK;
* **release artifacts that are text and configuration**: privacy policy, data
  deletion, store listing in English and Amharic, proguard rules, shrinking enabled;
* **a performance measurement harness** that produces the before/after table when
  run on a device, with the table left empty rather than filled with invented
  numbers;
* **a known-issues list**.

It cannot deliver device verification, a native-speaker review, measured
performance, or a signed build.
