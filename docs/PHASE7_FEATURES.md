# Phase 7 — unique features, polish and performance

Phase 7's instruction was to **audit first, fix broken core flows before adding
features**, then build each feature behind its own flag, then polish and measure,
then prepare a release.

This document records what was actually done, what was deliberately left off, and
what cannot be done in this environment. It is written to be read alongside
`docs/PHASE7_AUDIT.md` (the audit) and `docs/RELEASE_CHECKLIST.md` (the release
state).

---

## 1. The audit found broken core flows, not missing features

The audit's most important finding was that several things called done in earlier
phases were not working. Fixing those took priority over new features, as
instructed.

### 1.1 Confidence was being destroyed at the boundary

`TranscriptionWorker` stored `caption.confidence ?: 0f`. When a provider returned
no confidence, this wrote `0f` — which reads as *"the model is certain this is
wrong"* to anything that ranks on confidence.

This would have made the new confidence heatmap useless and actively harmful: on
any backend that returns no confidence, every word would have been painted red.
The fix makes confidence genuinely nullable through the model, the entities, the
mappers and the UI, and `Confidence` omits unscored words from its ranking rather
than scoring them as doubtful.

The database migration repairs the fabricated values in existing rows. Leaving
them would mean a creator who upgrades sees every word in an old project marked
doubtful forever.

### 1.2 Hand edits were not protected, because the flag was silently dropped

`TranscriptionWorker` wrote `"MANUAL_EDIT"` and `"STALE"` into the flags column,
but `CaptionFlag` had no `MANUAL_EDIT` entry and `parseFlags` discarded any token
it did not recognise. So the protection the phase-5 requirement describes — never
overwrite a manual edit — had no mechanism behind it.

`CaptionFlag.MANUAL_EDIT` now exists, the wire token matches the enum name, and
the glossary pass respects it by default.

### 1.3 Shrinking was off, with an empty rule file

`isMinifyEnabled = false` and a two-line `proguard-rules.pro` whose comment claimed
the defaults sufficed. They do not: this app uses Hilt, `@HiltWorker` with
`@AssistedInject`, Room, Media3 Transformer and kotlinx.serialization, all of
which resolve classes by name at runtime.

Rules are now written for the libraries actually present, and shrinking is on.
**This has not been compiled** — no JDK, Gradle or Android SDK exists here — so
the rules are reasoned, not proven. R8 can still break a path a rule misses, and
that failure would appear at runtime on a device, which is exactly where it is
most expensive to find.

### 1.4 The low-credit sheet was never shown

`LowCreditSheet` was written in phase 6 and had no call site anywhere. The
transcribe flow created a job without ever asking what it would cost.

It is now shown when a quote exceeds the balance, with the amount needed and the
amount available. The cost is displayed *before* the Transcribe button, and says
"cost unknown" rather than implying the job is free when the backend cannot be
reached.

### 1.5 A dependency cycle was waiting to happen

Moving `TokenProvider` to `core:model` was necessary, not cosmetic: billing needed
it, and transcription now needs billing, so leaving it in `feature:transcribe`
would have produced a module cycle the moment this phase's credit check landed.

### 1.6 Accessibility

The "Detect automatically" switch was a `Switch` next to a `Text`, so TalkBack
announced only "on/off" with no indication of what it controlled. It is now a
single merged, labelled, toggleable node.

---

## 2. Features, and why most are off

Each feature is behind a flag in `FeatureFlags`, and **all seven default to
disabled**. The flags carry a `blockedBy` reason, because a flag that is off
without saying why is just an unfinished feature with extra steps.

| Feature | Status | Why it is off |
|---|---|---|
| Glossary (fix once, fix all) | logic written and tested | no Android UI yet; needs a device to verify |
| Confidence heatmap + "Next doubt" | logic written and tested | no provider returns confidence yet (dry-run only) |
| Transliteration toggle | logic written and tested | **needs native-speaker validation of the Fidel table** |
| Bilingual captions | not built | — |
| Face-aware placement | not built | — |
| Full brand kit | not built (phase 4 has a style-only preset) | — |
| Batch export | not built | — |

Bilingual captions, face-aware placement, the full brand kit and batch export are
**not implemented**. They were not started, and saying so plainly is more useful
than describing them as "in progress".

### Why transliteration refuses to guess

The Ge'ez syllabary encodes consonant and vowel as one character, and the mapping
from a Latin cluster to a syllable is not one-to-one — "sh" can be two different
syllables depending on the vowel, and the labiovelar series has no Latin
equivalent at all.

So `Transliteration` is deliberately narrow: a curated table of whole loanwords,
a curated table of unambiguous syllable pairs, and **anything else returned
unchanged**. `transliterateWord` returns `null` rather than half-converting a
word, because a wrong Fidel syllable is worse than a Latin word — the reader
cannot tell it is wrong, they just see nonsense and blame the app.

The test suite asserts this as loudly as it asserts success, including a test that
no output ever contains U+FFFD.

### The glossary's four rules

"Fix once, fix all" is dangerous in four specific ways, and each is handled
explicitly rather than hoped for:

1. It must not overwrite a word the user fixed by hand → `MANUAL_EDIT` is skipped
   by default, and the skip is reported.
2. It must not touch text inside a translation → the glossary applies to spoken
   text only.
3. It must be reversible as one step → it returns a new `EditorDocument`, so one
   undo restores everything.
4. It must report what it changed → the result carries the changes, the skipped
   captions, and the entries that matched nothing at all.

Matching is Unicode-aware. This matters specifically here: Java's `\b` is
ASCII-only, so on Ge'ez text it treats the whole string as one "word" and would
replace inside a longer word. The boundary test uses `Character.isLetter`.

---

## 3. Data deletion

Play requires in-app data deletion, and the privacy policy has to describe a
mechanism that exists. `DELETE /v1/me/data` removes the user's jobs, captions,
audio files and cost rows, and returns the counts so the UI can say what was
actually removed.

The credit ledger is deliberately retained — it is the record of purchases, holds
no transcripts and no media, and deleting it would make a paid balance
unreconstructable. That exception is stated in the privacy policy rather than
left for a user to discover.

Six tests cover it, including cross-user isolation and idempotency. The Me screen
reaches it through a confirmation dialog, because an irreversible action behind a
single tap is a bug.

---

## 4. What cannot be done here

These are not omissions to be tidied up later; they are blocked by the
environment, and every one of them is recorded in the release checklist:

* **No JDK, Gradle or Android SDK.** No Kotlin has ever compiled in this project.
  The new tests are pure JVM logic and should run, but "should" is not "did".
* **No device or emulator.** Cold start, dropped frames, memory, export time,
  battery, the TalkBack pass, the large-font pass, both themes, and the
  90-second acceptance criterion cannot be produced.
* **No native speaker.** The Amharic store listing and the transliteration tables
  are unreviewed.
* **No provider credentials.** No STT or translation provider has been benchmarked
  on real audio in any launch language, so the privacy policy's provider list
  cannot be written truthfully yet.

The performance table is empty for the same reason. `docs/PERFORMANCE.md`
explains exactly how to fill it in.

---

## 5. Verification status

* Backend: **132 tests pass** (126 from phase 6, 6 new for data deletion).
* Android: **not compiled, not run.** No device.
* Benchmark harness: never run; `benchmark/results/` does not exist.
