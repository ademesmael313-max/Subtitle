# Qal STT benchmark harness (phase 1)

A provider-agnostic, dependency-free harness that answers one question per
language: **which speech-to-text engine should Qal use, and on what evidence?**

It scores candidates on three axes that the product actually cares about:

| Axis | Metric | Why the product needs it |
| --- | --- | --- |
| Accuracy | pooled **WER** (strict), relaxed WER, CER | Bad captions are worse than no captions |
| Timing | boundary **F1** @ tolerance, start/end MAE, p95 | The editor timeline, tap-to-retime and karaoke highlight all depend on word boundaries |
| Cost | USD per audio minute, USD per 1k correctly transcribed words | Credits are a product promise; a cheap engine that hallucinates is the expensive one |

Plus the signals the editor's unique features need: per-word confidence
(heatmap), timestamp availability, and latency.

## Quick start

```bash
cd benchmark
python3 -m pip install --user pytest          # test runner only; the harness itself is stdlib
python3 -m qalbench smoke --out .qalbench/smoke   # offline end-to-end, no keys, no audio
PYTHONPATH=. python3 -m pytest -q                 # 53 tests
```

Real run:

```bash
export GOOGLE_CLOUD_PROJECT=... GOOGLE_ACCESS_TOKEN=...
export DEEPGRAM_API_KEY=...
export AZURE_SPEECH_KEY=... AZURE_SPEECH_REGION=...
export OPENAI_API_KEY=...
export ASSEMBLYAI_API_KEY=...

python3 -m qalbench validate --manifest data/manifest.json
python3 -m qalbench run --manifest data/manifest.json --out results \
    --providers google,azure,deepgram,openai,assemblyai --split dev
python3 -m qalbench report --manifest data/manifest.json --out results --markdown results/report.md
python3 -m qalbench recommend --manifest data/manifest.json --out results --fail-on-insufficient
```

`run` writes one JSON file per (provider, model, clip) before starting the next
request, so it is resumable and auditable. `--force` re-runs everything.

## Layout

```
qalbench/
  languages.py     launch languages + documented provider codes (config, not code)
  normalize.py     script-aware normalization (strict vs relaxed)
  alignment.py     one Levenshtein alignment behind every metric
  metrics.py       WER/CER/timestamp/cost scoring + aggregation
  cost.py          dated price cards, credit math
  manifest.py      dataset schema + validation (licence and source are required)
  providers/       google, azure, deepgram, openai, assemblyai, dryrun
  runner.py        resumable execution + caching
  report.py        markdown report with evidence strength
  recommend.py     gated per-language recommendation
  fixtures.py      synthetic offline fixture (never used for decisions)
  policy.json      weights and gates (product decisions, editable)
```

## What is measured, precisely

* **WER** = (substitutions + deletions + insertions) / reference tokens, after
  normalization. Pooled across clips for the headline number; macro mean is
  also reported so a provider that is great on 90 % of clips and broken on the
  rest cannot hide.
* **Strict vs relaxed**: strict folds nothing that could hide a recognition
  difference. Relaxed additionally folds numbers (`2024` → `<num>`) and, for
  **Amharic only**, homophone glyphs (`ሀ/ሐ/ኀ/ኸ/ኹ`, `ሰ/ሠ/ሸ`, `አ/ዐ`, …).
  Tigrinya is never folded: those glyphs are distinct phonemes there.
* **Boundary F1**: a reference word counts as detected only when both its start
  and end fall within the tolerance (default 300 ms) of the hypothesis word.
  Precision penalises spurious hypothesis words; recall penalises reference
  words the engine never produced.
* **Segment-level references** produce boundary error and speech-time
  coverage instead, and are labelled as weaker evidence. They cannot pass the
  recommendation gate.

## Decision policy (editable in `policy.json`)

Gates (all must pass): ≥ 10 clips, ≥ 5 minutes of audio, word-level timestamps,
known price, cost ≤ $0.05/min, WER ≤ 0.6.

Score = 0.5 × accuracy + 0.3 × boundary F1 + 0.2 × cost efficiency.

If nothing passes, the harness says **insufficient evidence** and names the
fallback. It never silently picks the least-bad option.

## Honesty rules baked into the code

1. A provider that does not document a language is **skipped with a reason**,
   never sent a guessed locale.
2. A missing credential is a skip, not a zero score.
3. An unpriced provider cannot win (no price card ⇒ gate failure).
4. A failed request records an error and the run continues.
5. Every price carries the date it was read and its source URL.
6. The synthetic fixture is for pipeline testing only and is labelled as such.

## What this phase does **not** do

* It does not call any provider from this sandbox (no keys, and the sandbox has
  no egress to provider APIs). The adapters are implemented and unit-tested
  against the documented request/response shapes, but have not been executed
  against live accounts.
* It does not yet contain real creator footage. See
  [`../docs/benchmark/DATA_PLAN.md`](../docs/benchmark/DATA_PLAN.md).
* It does not benchmark translation. That is phase 5 and needs a separate
  harness (BLEU/COMET plus human adequacy review for Amharic, Oromo, Tigrinya,
  Somali).
