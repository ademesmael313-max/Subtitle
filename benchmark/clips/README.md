# Clips

Real audio is **not** committed. Put your licensed clips here:

```
clips/
  am/market.wav
  am/market.txt          # reference transcript (required)
  am/market.words.json   # optional word-level timings
  om/...
  ti/...
  so/...
  en/...
```

`<name>.words.json` is either a bare list or `{"words": [...]}`:

```json
{"words": [{"text": "ሰላም", "start": 0.0, "end": 0.42}]}
```

Without it the clip is segment-level, and the recommendation gate treats that
as weaker evidence (it cannot pass the word-timestamp requirement).

Build the manifest:

```bash
python3 -m qalbench manifest-from-clips --clips clips --out data/manifest.json \
    --license "Written consent 2026-12-01" --source "Creator set v1"
```

Target at least **20 clips per language**: quiet and noisy, different speakers,
mixed English, music underneath. See `docs/benchmark/DATA_PLAN.md` for the
selection rules and the licence requirements.
