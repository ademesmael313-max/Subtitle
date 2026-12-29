# Benchmark data

Real clips are **not** committed to this repository. Audio is large, licensed,
and in the case of creator footage, personal data. This directory holds the
manifest schema and a small example; the audio lives in object storage and is
referenced by relative path.

## Sources (see `docs/benchmark/DATA_PLAN.md` for the full plan)

| Source | Languages | Licence | Use |
| --- | --- | --- | --- |
| Common Voice 27.0 (scripted) | am, om, ti, so, en | CC0-1.0 | Baseline read speech, all five languages |
| FLEURS | am, om, so, en (not ti) | CC BY 4.0 | Second domain, longer utterances |
| Creator set (licensed) | all five | Written consent, per clip | The domain that matters: vertical video, music, noise, code-switching |

## Manifest schema

```json
{
  "version": 1,
  "name": "qal-creator-set-v1",
  "clips": [
    {
      "id": "am-creator-001",
      "path": "audio/am-creator-001.m4a",
      "language": "am",
      "duration_s": 42.5,
      "license": "Written consent 2026-12-01 (creator A)",
      "source": "Creator set v1, phone recording, indoor",
      "split": "dev",
      "speakers": 1,
      "tags": ["music-bed", "code-switching-en"],
      "reference": {
        "kind": "words",
        "text": "…",
        "words": [{"text": "…", "start": 0.0, "end": 0.42, "confidence": 0.9}]
      }
    }
  ]
}
```

`license` and `source` are **required**: a score that cannot be traced to a
licensed clip is not allowed into a decision.

Reference `kind` is either `words` (word-level, enables timestamp metrics) or
`segments` (utterance-level, weaker evidence).

Validate with:

```bash
python3 -m qalbench validate --manifest data/manifest.json
```
