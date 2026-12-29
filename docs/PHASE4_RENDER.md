# Phase 4 — caption renderer and export

One renderer, eight presets, and an export pipeline that burns captions into an MP4.
Captions still come from the fake generator or from manual entry.

> ## Build status: not compiled, not run, no device
> No JDK, no Gradle, no Android SDK, no network route to Google/Maven, and no
> device or emulator. **Nothing in this phase has been compiled, executed, linted or
> rendered.** In particular:
>
> * the **golden images do not exist** — the harness is written, the PNGs must be
>   generated once on a device;
> * the **60-second 1080p export time is not measured** — I cannot report a number,
>   and will not invent one;
> * the **media3 Transformer frame-processor wiring is the one unverified
>   integration point** (see below).
>
> New dependencies chosen by judgment: Media3 Transformer/Effect 1.5.1,
> WorkManager 2.9.1, Hilt-Work 1.2.0, AndroidX Test 1.2.1/1.6.2.

## One renderer

`:render` is a leaf module with no Compose and no Hilt. Its public surface is:

```kotlin
CaptionRenderer.drawFrame(
    canvas,          // android.graphics.Canvas — from Compose or from the encoder
    frame,           // FrameSpec: width, height, rotation, safe insets
    captions,        // the same List<Caption> the editor holds
    style,           // CaptionStyle: preset, font, colours, placement, animation
    timeMs,          // the timestamp of this frame
    isEthiopic,      // widens line height for Ge'ez
)
```

* **Preview** (`:feature:editor` `CaptionRendererOverlay`) hands it
  `drawContext.canvas.nativeCanvas` and the preview's own pixel size.
* **Export** (`:feature:export` `CaptionFrameProcessor`) hands it the encoder's frame
  canvas and the frame's presentation time.
* **No Compose text layout for captions exists anywhere.** The phase-3 overlay that
  drew `Text` was deleted in this phase.

### Relative geometry

Every size and position is a fraction of the frame: `sizeFraction`, corner radius,
padding, safe insets, shadow radius, outline width. A 720×1280 frame and a
1080×1920 frame therefore produce the same layout in proportion, which the test
`resolution does not change the relative layout` asserts.

### Shaping and line breaking

* Text is measured and broken by `CaptionLayoutEngine` through a `TextMeasurer`
  seam, so layout is pure and testable; production passes a `TextPaint` measurement.
* Breaking is greedy at spaces with `maxLines` enforced and an ellipsis on the last
  visible line — no hyphenation, which Ethiopic wordspace does not need.
* Drawing uses `TextPaint`/`Canvas.drawText` with the platform text stack
  (HarfBuzz). Linear text is never enabled, so Ge'ez shaping and the Ethiopic
  wordspace behave correctly, including on mixed Latin/Ethiopic lines where each
  word is drawn with the Ethiopic typeface when the language is Ethiopic.
* Ethiopic line height is 1.6× the text size (Latin 1.28×), and the style's
  `lineHeightMultiplier` scales both.

## Presets and controls

| Preset | Animation | Background | Placement |
|---|---|---|---|
| Clean | none | no | bottom |
| Bold pop | pop (overshoot) | no | bottom |
| Karaoke | per-word highlight | no | bottom |
| Boxed | fade | yes | bottom |
| Typewriter | progressive reveal | no | bottom |
| News lower-third | pop | yes + accent bar | lower third |
| Bounce | per-word bounce | no | centre |
| Minimal | fade | no | top |

Controls in the Style sheet: preset, font, size, colour, outline width/colour,
shadow, background (colour, corner, padding), placement, animation, alignment, max
lines, line-height multiplier, uppercase, letter spacing, bottom inset. Every value
is a field of `CaptionStyle`, so a control is a `copy()`.

**Animations are pure functions of time.** `popScale(elapsed)`,
`fadeInOut(elapsed, remaining)`, per-word karaoke state and typewriter reveal all
read `timeMs - caption.startMs` and nothing else. Seeking to 4.2 s and playing
through 4.2 s therefore produce the same frame — asserted in
`seeking and playing agree on the same frame`.

**Style changes cross-morph without restarting playback.** Selecting a preset only
replaces `EditorUiState.style`; the player is untouched, and the overlay is redrawn
on the next frame with the new style.

**Brand presets** are saved from the Style sheet into Room (`brand_presets`), stored
as `CaptionStyle.encode()` — a stable `|`-separated string, so a new style field is a
decode default rather than a migration — and re-listed in the sheet.

## Export

* **Pipeline**: `ExportEngine` → Media3 `Transformer` (H.264 video, AAC audio,
  `MimeTypes.VIDEO_H264`/`AUDIO_AAC`), input up to 1080×1920 (the frame spec comes
  from the project's probed dimensions).
* **Rotation and timing**: the source is decoded by the platform with its rotation
  metadata applied, the frame spec carries `rotationDegrees`, and each frame's own
  presentation time drives the caption animation — so frame timing and audio sync
  come from the container, not from a wall clock.
* **HDR**: documented, not silent. HDR (BT.2020 PQ/HLG) is tone-mapped to SDR BT.709
  by the platform decoder before encoding; the export is a correctly-exposed SDR
  MP4 that plays everywhere, and the original file is untouched
  (`HdrPolicy.SUMMARY`).
* **Foreground job with progress, cancel and recovery**: `ExportWorker`
  (`CoroutineWorker` + `@HiltWorker`) calls `setForeground` with a progress
  notification and `setProgress` on every tick. WorkManager persists the request, so
  an app death restarts the job. **Recovery is a restart, not a resume** — a partial
  MP4 has no usable `moov` atom — and the UI says so.
* **Storage**: free space is checked against 1.4× the source size plus a 64 MB floor
  *before* encoding; every failure path deletes the partial file.
* **Gallery, share, SRT/VTT**: `GallerySaver` inserts into MediaStore with
  `IS_PENDING = 1` and clears it only after the bytes are copied, so no truncated
  video is ever indexed. Sharing uses `ACTION_SEND` with a read grant. SRT/VTT are
  written from the same captions by `SubtitleExport` (pure, unit-tested).

### The one unverified integration point

`CaptionFrameProcessor` is the only file that touches the Transformer
frame-processing API. It is written against the 1.5.x shape
(`VideoFrameProcessor.queueInputFrame` / `getPendingOutputFrames`, frames carrying a
`Bitmap` and a presentation time) and is marked `VERIFY ON FIRST BUILD`. If the
signatures differ, **only that file changes** — the renderer, the layout, the
storage handling and the job lifecycle are independent of it.

## Motion

| Transition | Spec | Notes |
|---|---|---|
| Progress ring | 240 ms `standard` on the progress value | ring wraps the thumbnail; reduced motion collapses to the 120 ms fade |
| Thumbnail → result card | same card, crossfade of its contents | the card never moves, so it reads as "the thumbnail finished" |
| Style change in preview | next frame, no transition | playback is never interrupted |

## Deep link

`qal://export/<projectId>` opens the export screen for that project
(`RouteExport(projectId)`), declared with `autoVerify` in the manifest.

## Tests

**JVM unit tests (`:render/src/test`) — written, not executed:**

| File | Covers |
|---|---|
| `CaptionLayoutTest` | every preset × Amharic/Oromo/mixed inside the safe area; determinism; seek == play; karaoke progression; typewriter progression; bounce; Ethiopic vs Latin line height; truncation; empty frame; boxed background; lower-third bar; alpha ranges; resolution independence |
| `SubtitleExportTest` | SRT/VTT numbering, ordering, timestamps, hours, clamping, Ethiopic round-trip, CRLF |
| `StyleTest` | preset → animation mapping, backgrounds, line-height maths, safe insets, frame validation, typewriter progress |

**Instrumented golden-image tests (`:render/src/androidTest`) — written, not run:**
`GoldenImageTest` renders every preset in all three languages to a bitmap and
compares it against a PNG written on first run, with a per-channel tolerance of 2.
It also asserts that two independent layout passes at the same timestamp are equal
(the preview/export equivalence).

## Incomplete / assumed

| Item | Status | Phase |
|---|---|---|
| **Everything above is uncompiled and unrun** | no toolchain, no device | first build |
| **Golden images** | harness only; PNGs must be generated on a device and committed | first device run |
| **Export time on a mid-range phone** | not measured; no number is claimed | first device run |
| **Audio sync to the end of a 3-minute clip** | not verified | first device run |
| Transformer frame-processor API | written against 1.5.x shape, marked VERIFY | first build |
| Fonts | `assets/fonts/` has a README; Noto Sans files not committed (no network) | 4 follow-up |
| Bold weight for Bold pop | falls back to regular until `NotoSans-Bold.ttf` exists | 4 follow-up |
| Platform-specific safe areas on export | preview guide draws Reels/TikTok; export uses zero insets by default | 4 follow-up |
| Preset thumbnails in the Style sheet | text chips only | 7 |
| Animation easing beyond the three curves | pop/fade/bounce only | 7 |
| Bilingual captions, transliteration, face-aware placement | not started | 5 / 7 |
| Real transcription/translation | `FakeTranscriber` | 5 |
| Payments, ledger, credits | not started | 6 |

## How to verify

```bash
gradle wrapper --gradle-version 8.9
./gradlew :render:testDebugUnitTest          # layout + subtitle + style tests
./gradlew :app:assembleDebug
./gradlew :render:connectedAndroidTest       # generates the goldens on first run
```

Manual pass on a device: open a project → Style sheet → pick each of the eight
presets and confirm the preview updates without playback restarting → Export →
watch the ring → open the result → scrub to 10 s in both the preview and the
exported file and confirm the caption is in the same place.
