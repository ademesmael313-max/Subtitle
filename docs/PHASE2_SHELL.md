# Phase 2 — design tokens and the navigation shell

Phase 2 adds the app module, the design-token module and the first two features.
It is **shell only**: no repository, no database, no Media3, no Hilt, no network.
Every screen runs on sample data from `core:model`.

> ## Build status: not verified
> This sandbox has no JDK, no Gradle and no Android SDK, and no network route to
> `dl.google.com` or `repo.maven.apache.org`, so the Gradle project was written
> but **not compiled, not linted and not previewed**. The dependency versions in
> `gradle/libs.versions.toml` (AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.12.01)
> were chosen by judgment. Treat the first `./gradlew :app:assembleDebug` run on a
> machine with the Android SDK as the real acceptance test, and expect to fix
> version or API drift there.
> `gradlew` and `gradle/wrapper/gradle-wrapper.jar` are **not** in the repository:
> generate them with `gradle wrapper` (or `gradle 8.9 wrapper`) before the first
> build.

## What is in this phase

| Area | What exists | Where |
|---|---|---|
| Gradle | settings, root build, version catalog, module build files | `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml` |
| Tokens | colour, type, spacing, shapes, sizes, motion | `core/design/src/main/java/com/qal/design/theme/` |
| Theme | `QalTheme` + `QalTheme.colors/type/spacing/shapes/sizes/motion`, light/dark, editor dark, reduced motion | `Theme.kt`, `Motion.kt` |
| Model | project, caption, language tag, export result, sample data | `core/model/src/main/java/com/qal/model/` |
| Projects | 2-column grid of cards with language chips and durations | `feature/projects/.../ProjectsScreen.kt` |
| Create | morph from the floating button into the import sheet | `app/.../CreateMorph.kt` |
| Editor | full-screen video surface, caption timeline, five-tool dock, two-detent sheet | `feature/editor/...` |
| Me | credits, plan, brand kit, settings rows | `app/.../MeScreen.kt` |
| Export | finished-export card reached by deep link | `app/.../ExportScreen.kt` |
| Navigation | type-safe routes, container transform Projects→Editor, morph Create, bottom bar | `app/.../QalNavHost.kt`, `QalBottomBar.kt` |
| Icons | adaptive launcher icon (vector, monochrome layer) | `app/src/main/res/` |
| Strings | English and Amharic string tables | `app/src/main/res/values/`, `values-am/` |

## Motion

One source of truth: `core/design/theme/Motion.kt`. Every duration and easing in
the app comes from there, so the reduced-motion policy can be applied globally.

| Pattern | Spec | Notes |
|---|---|---|
| Project → Editor | 400 ms `cubic(0.2, 0, 0, 1)`, bounds + thumbnail share elements | `sharedBounds` + `sharedElement`, so the card becomes the video |
| Editor → Project | 300 ms `cubic(0.3, 0, 0.2, 1)`, back on the thumbnail | reverse of the open, with a faster exit |
| Create button → sheet | 400 ms emphasised, single progress value | size, radius and colour interpolate; content fades after the shape settles |
| Bottom sheet | 240 ms, `cubic(0.2, 0, 0, 1)`, half ⇄ full | continuous drag is passed straight to the same value |
| Tool switch | 160 ms `cubic(0.2, 0, 0, 1)` | the sheet does not close between tools |
| Tab switch | fade 140 ms | |
| Active caption | 320 ms critically damped spring, ratio 1.0 | lift to 1.03 plus list scroll |

Interruptibility: every transition animates a single `Animatable`/shared-element
progress value, and a new gesture retargets the same value instead of starting a
new animation. Nothing in the shell uses `animateTo` on a value that a gesture
cannot interrupt.

Reduced motion is detected from `Settings.Global.ANIMATOR_DURATION_SCALE == 0`
(and read again on `onResume`). When it is on, durations collapse to a 140 ms
opacity crossfade, springs become linear fades, and the container transform
becomes a fade of the shared bounds. The shell does not animate layout size,
parallax or blur, so there is nothing else to disable.

## Design decisions worth flagging

- **The editor keeps a dark surface in both system themes.** Captions over video
  read best on a neutral dark canvas, and the editor never shows the light theme.
  The theme accessor switches to the editor palette automatically.
- **The caption sheet has exactly two detents** (half, full) and never covers the
  video. This is the opposite of a `ModalBottomSheet`, which is why the shell
  builds its own.
- **No `ModalBottomSheet` dependency on Material3's sheet** means the sheet can be
  dragged by the same pointer events that resize the preview.
- **The bottom bar is floating** (rounded, elevated, 12 dp from the edge) and
  slides away when the editor opens, rather than being replaced.
- **Left-handed mode is a toggle in the editor's top bar** and mirrored in the
  Me settings; it flips the timeline's handle side and the dock's emphasis.
- **Ethiopic type uses a 1.7 line height** (vs 1.5 for Latin) because Ethiopic
  glyphs extend further above and below the baseline. The token is
  `QalType.ethiopicBody` / `ethiopicCaption`; caption presets will consume these
  in phase 4 so preview and export agree.

## Known gaps in this phase

| Gap | Why | Phase |
|---|---|---|
| No ViewModel/Hilt | no data layer to inject | 3 |
| No repository/Room | no persistence yet | 3 |
| No Media3 | no video | 3 |
| No import flow | shell only | 3 |
| No waveform or zoom | needs audio | 3 |
| No caption editing gestures | needs editor core | 4 |
| No renderer or presets | needs the shared renderer | 4 |
| No export or progress | needs the renderer | 5 |
| No payments or ledger | needs backend | 6 |
| No translations, brand kit, accessibility audit | later phases | 6–8 |
| Fonts not committed | `res/font/` has a README instead; Noto Sans files are to be added | 4 |
| Build unverified | no toolchain in this environment | first build on a real machine |

## How to open it

```bash
# once, on a machine with the Android SDK
gradle wrapper --gradle-version 8.9
./gradlew :app:assembleDebug
./gradlew :app:installDebug
```

Previews exist for Projects (light/dark/empty) and the Editor (dark, sheet open,
left-handed), plus the editor's individual sheets.
