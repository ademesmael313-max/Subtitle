# Bundled fonts

The renderer draws captions with the fonts in this directory, loaded by
`FontBook`. They are **not committed yet** — this repository has no network access
to download them, and committing binary font files from an untrusted source would
be worse than leaving a documented gap.

## Files expected

| File | Used for | Licence |
|---|---|---|
| `NotoSans-Regular.ttf` | Latin script (Oromo, Somali, English) | SIL Open Font License 1.1 |
| `NotoSansEthiopic-Regular.ttf` | Ge'ez script (Amharic, Tigrinya) | SIL Open Font License 1.1 |

Optionally also `NotoSans-Bold.ttf` and `NotoSansEthiopic-Bold.ttf` for the Bold
pop preset; `FontBook` falls back to the regular weight until they exist.

## Why they must be bundled

The export renderer and the preview must measure text identically. If one of them
picked up a different system font, line breaks and therefore pixel positions would
drift between preview and export — the exact bug this phase exists to prevent.
Bundling also means an offline creator gets the same output on any device.

## How to add them

1. Download the static TTFs from Google Fonts (Noto Sans, Noto Sans Ethiopic).
2. Keep the OFL licence file next to them (`OFL.txt`) — the licence requires it.
3. Put the files here with exactly the names above.
4. Run `:render:testDebugUnitTest` and the `GoldenImageTest` on a device to
   regenerate the golden images once, then commit both.

Until then `FontBook` returns the platform default typeface, so the app still runs
and the layout maths is unchanged — only the glyph shapes differ.
