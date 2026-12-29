# Bundled fonts

The product ships **Noto Sans** and **Noto Sans Ethiopic** so that Ge'ez renders
identically on every device and so the caption renderer can use the same metrics
in preview and export.

The font binaries are **not committed** in this repository (they are large OFL
assets and were not available in the environment that generated this code).

Drop these files here, then switch the families on in
`core/design/src/main/java/com/qal/design/theme/Type.kt`:

```
noto_sans_regular.ttf
noto_sans_medium.ttf
noto_sans_semibold.ttf
noto_sans_bold.ttf
noto_sans_ethiopic_regular.ttf
noto_sans_ethiopic_medium.ttf
noto_sans_ethiopic_semibold.ttf
```

Source: https://fonts.google.com/noto (SIL Open Font License 1.1). Keep the
licence file next to the fonts.

Why Ethiopic needs its own family: Ge'ez glyphs are taller and wider than Latin
at the same point size, and the Ethiopic wordspace (U+1361) needs room. The type
scale already gives Ethiopic styles a larger line height and `Trim.None`, so
wrapping and clipping behave once the real font is in place.

Test checklist when the fonts land:

- no clipping of ፡ (wordspace) at the end of a line
- no clipping of descenders in ም/ሠ/ሸ
- line height in the caption timeline matches the editor preview
- mixed Latin/Ge'ez runs (English inside Amharic) do not jump in size
