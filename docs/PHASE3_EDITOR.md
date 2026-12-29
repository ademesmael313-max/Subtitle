# Phase 3 — import, preview and timeline editor

Phase 3 turns the phase-2 shell into something that can actually edit a clip:
import a video, watch it with live captions, and change caption text and timing on
a zoomable waveform. **No transcription, translation, styled export or payments.**

> ## Build status: not compiled, not run
> Same constraint as phase 2, and it now covers more moving parts: this environment
> has no JDK, no Gradle and no Android SDK, and no network route to
> `dl.google.com` or `repo.maven.apache.org`. The Kotlin, the Gradle files and the
> unit tests were written but **never compiled, never executed, never linted**.
>
> New dependencies whose versions are chosen by judgment, not verified:
> Room 2.6.1, Media3 1.5.1, Hilt 2.52, KSP 2.0.21-1.0.28, DataStore 1.1.1,
> coroutines 1.9.0. KSP must match the Kotlin version exactly; if the build fails,
> that pairing is the first thing to check.
>
> The phase-1 Python suite still passes (`70 passed`) because phase 3 does not
> touch it. The new Kotlin tests in `:core:model` are the deliverable's logic
> tests, and they are **unrun**.

## Module map after phase 3

```
:app                     MainActivity, Hilt app, nav host, bottom bar, Me, Export
:core:model              pure Kotlin: project, caption, word, document, commands,
                         history, snapping, warnings, waveform maths, import rules
:core:design             tokens + theme (unchanged, plus two caption text styles)
:core:data               Room (projects, captions, words, editor_state), DataStore
                         settings, ProjectRepository, Hilt bindings
:core:media              MediaProbe, WaveformExtractor + cache, PlayerController
:feature:import          Photo Picker, share intake, validation, copy to app storage
:feature:projects        Projects grid (Room-backed)
:feature:editor          preview surface, waveform timeline, handles, tool sheets
```

## Import

| Concern | Implementation |
|---|---|
| Picker | `ActivityResultContracts.PickVisualMedia` with `VideoOnly` — no storage permission, works on API 26+ via the backported picker |
| Share sheet | `ACTION_SEND` / `ACTION_SEND_MULTIPLE` intent filter; `ShareIntake` takes the first video and reports extras; `ShareInbox` hands it to the import ViewModel |
| Duration | `ImportLimits.maxDurationMs`, default 180 000 ms, stored in DataStore and editable in Settings |
| Format | MIME allow-list (mp4, quicktime, webm, matroska, 3gpp, mpeg) |
| Audio track | `MediaExtractor` track scan for an `audio/*` MIME |
| Free storage | `StatFs(filesDir).availableBytes` against a 300 MB floor, checked *before* the copy |
| Lasting access | The clip is copied to `filesDir/projects/<id>/source.mp4`; a picker URI is not durable, so playback never depends on it |
| Project at once | The project row is inserted with `status = IMPORTING` before validation, then updated to `READY` or `FAILED` with a human-readable reason |
| Failure messages | One message per `ImportFailureReason`, shown on the import screen and kept on the project row |

Validation rules live in `:core:model` (`validateImport`) so they are pure and
unit-tested; `:core:media` only fills in the metadata.

## Preview

* `PlayerController` owns one ExoPlayer: audio focus (`USAGE_MEDIA`), becoming-noisy
  handling, `WAKE_MODE_LOCAL`, position polled at 16 ms into a `StateFlow`.
* Play / pause / scrub, plus **frame-accurate seek**: pause, `SeekParameters.EXACT`,
  seek, resume — exposed as `−1f` / `+1f` buttons.
* **Loop one caption** is a position rule inside the controller, so it survives
  scrubbing and seeking instead of fighting a looping media source.
* Rotation and aspect ratio come from the probe (`displayWidth`/`displayHeight`
  after the camera rotation) and from `onVideoSizeChanged`; `PlayerView` uses
  `RESIZE_MODE_FIT`.
* Caption overlay is drawn in Compose from the playhead, using the same
  `ethiopicCaption` / `captionLarge` tokens the phase-4 renderer will use.
* Safe-zone guide (Reels/TikTok bands) is a preview aid, toggleable from the top bar.
* Backgrounding pauses playback; the player is released in `onCleared`, never by a
  composable leaving composition.

## Timeline editor

* Waveform decoded off the main thread (`Dispatchers.Default`) into peak buckets,
  cached on disk keyed by URI + duration + size, resampled for the current zoom.
* Pinch to zoom (`pixelsPerSecond`, clamped 8–400); the viewport auto-scrolls to
  keep the active card centred **without touching playback**.
* Drag handles with magnetic snap to word boundaries (120 ms threshold) and a light
  haptic (`CLOCK_TICK` on API 27+, `LONG_PRESS` below) that fires once per boundary.
* Split (at a word boundary or the playhead), merge with next, delete, insert at the
  playhead, inline text editing, tap-to-retime.
* Warnings: overlap, reading speed, over-long line — limits per script
  (`ScriptLimits.ETHIOPIC` is stricter than `LATIN`) and configurable.
* Undo/redo over document snapshots, with coalescing so a burst of typing is one
  step, bounded to 60 steps.

## Motion

| Transition | Spec | Notes |
|---|---|---|
| New caption block (split / merge / insert) | 160 ms `standard` | grows from its own centre: a split reads as a tear, a merge as two cards flowing together |
| Active card | 240 ms `standard` scroll | viewport scroll only; the player is never touched |
| Bottom sheet | 240 ms, half ⇄ full | unchanged from phase 2 |
| Tool switch | 160 ms | unchanged from phase 2 |
| Split/merge list rows | 160 ms | same token, same rule |

Reduced motion: every spec above comes from `QalTheme.motion`, so
`ANIMATOR_DURATION_SCALE == 0` collapses them to the 120 ms fade. No new
non-token animation was added, and no animation restarts playback.

## Accessibility

* Every drag has a button twin: start ±100 ms, end ±100 ms, zoom in/out, split,
  merge, delete, insert, undo, redo — all 48 dp targets with TalkBack labels.
* Handles are 48 dp touch targets over a 4 dp visual, with `contentDescription`.
* Caption blocks expose "Caption from X to Y seconds: text".
* Ge'ez line height: `ethiopicCaption` / `ethiopicBody` use a 1.6–1.75 line height
  with `LineHeightStyle.Trim.None`, so descenders and the Ethiopic wordspace are
  not clipped.
* Left-handed mode mirrors the timeline and the dock.

## Data

* Room: `projects`, `captions`, `words`, `editor_state`. All times are `Long`
  milliseconds.
* Captions and words are replaced in one `@Transaction`, so a half-saved edit is
  impossible.
* Autosave: every change is debounced 300 ms into Room, and `onCleared` flushes
  synchronously (`runBlocking`) because `viewModelScope` is already cancelled then.
* Process death: `editor_state` stores active caption, zoom, playhead, loop,
  safe-zone and left-handed per project, and is restored on open.

## Tests written (not executed)

`:core:model/src/test/java/com/qal/model/` — JUnit 4, pure JVM, no Android:

| File | Covers |
|---|---|
| `EditorCommandTest` | split by word index and by time, split refusal, merge, delete, insert clamping, tap-to-retime, timing clamping, no-ops, sort order |
| `EditorHistoryTest` | undo/redo, coalescing, redo invalidation, no-op commands, bound, reset |
| `SnappingTest` | threshold, nearest, clamping, empty grid, duplicate boundaries, handle inversion |
| `WarningsTest` | overlap, tolerance, reading speed, length, Ethiopic vs Latin limits, flag mapping |
| `FakeTranscriberTest` | word timestamps inside captions, tiling without gaps, determinism, chunking |
| `WaveformTest` | peak downsampling, upsampling, slice, clamping |
| `ImportValidationTest` | every failure reason, configurable limit, rotation |

## Incomplete / assumed

| Item | Status | Phase |
|---|---|---|
| **Build, lint, tests, runtime** | **not run — no toolchain here** | first build on a real machine |
| Room migrations | `fallbackToDestructiveMigration(false)`; no migration objects yet because v1 is the first schema | when the schema changes |
| String extraction for the new screens | import/editor text is hardcoded English; phase-2 strings stay EN/AM | 8 (localisation pass) |
| Waveform for clips without audio | shows a flat line and a message; no silent-clip handling beyond that | 3 polish |
| Tap-to-retime accuracy | uses the current playhead; no per-frame quantisation of the tap | 4 |
| Frame step rate | assumes 30 fps for `±1f` | 4 (read from the format) |
| Caption list inside the editor | still the phase-2 vertical list; the waveform is the primary surface | 4 |
| Presets, brand kit, bilingual captions | not started | 4 / 7 |
| Real transcription provider | `FakeTranscriber` behind a Hilt binding | 5 |
| Translation, payments, ledger | not started | 5 / 6 |
| Instrumented tests (Room, player) | none; only JVM unit tests | 8 |
| Performance measurement on a mid-range device | not measured | 8 |

## How to verify

```bash
gradle wrapper --gradle-version 8.9
./gradlew :core:model:testDebugUnitTest     # the phase-3 logic tests
./gradlew :app:assembleDebug                # first real compile
./gradlew :app:installDebug
```

Manual pass on a device: import a 3-minute vertical clip → captions appear →
scrub, loop, split, drag a handle (snap + haptic), kill the app, reopen → the same
caption is active, the same zoom and playhead are restored, and the last edit is
still there.
