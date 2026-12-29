# Qal STT benchmark harness (phase 1)

A provider-agnostic harness that answers one question per language: **which
speech-to-text engine should Qal use, and on what evidence?**

It scores candidates on the three axes the product cares about — accuracy,
timestamp accuracy and cost — and records the capabilities each provider can
actually support in the editor (punctuation, per-word confidence, word
timestamps).

## Run it

```bash
cd benchmark
pip install -r requirements.txt          # pytest only; the harness is stdlib
python3 -m qalbench smoke --out .qalbench/smoke    # offline end-to-end, no keys
PYTHONPATH=. python3 -m pytest -q                     # 68 tests
```

Real run:

```bash
export ADDIS_API_KEY=...
export ELEVENLABS_API_KEY=...
export GOOGLE_CLOUD_PROJECT=... GOOGLE_ACCESS_TOKEN=...
export DEEPGRAM_API_KEY=...
export AZURE_SPEECH_KEY=... AZURE_SPEECH_REGION=...
export OPENAI_API_KEY=...
export ASSEMBLYAI_API_KEY=...

# 1. clips live in clips/<language>/<name>.wav + <name>.txt (+ optional .words.json)
python3 -m qalbench manifest-from-clips --clips clips --out data/manifest.json \
    --license "Written consent 2026-12-01" --source "Creator set v1"

# 2. run, score, report, recommend
python3 -m qalbench run --manifest data/manifest.json --out results --candidates phase1
python3 -m qalbench report --manifest data/manifest.json --out results --with-recommendation
python3 -m qalbench recommend --manifest data/manifest.json --out results --fail-on-insufficient
```

`--candidates phase1` is the phase-1 candidate set (**Addis, ElevenLabs, Google
Chirp**). The other adapters stay available as challengers with `--providers`.

Every `score`/`smoke` run also writes `results/per-clip.csv` (one row per clip
attempt) and `results/summary.csv` (one row per language/provider), alongside
`scores.json` and `report.md`.

Delete **`results/cache`** to re-query providers. Each attempt is cached as one
JSON file (`results/cache/<provider>__<model>/<clip>.json`) before the next
request starts, so a run is resumable and auditable.

Use at least **20 clips per language**: quiet and noisy, different speakers,
mixed English, music underneath. See `docs/benchmark/DATA_PLAN.md`.

## Decision rule

`policy.json` ships the rule the product asked for:

* **Lowest WER wins.**
* Within **2 WER points** (`wer_tie_band`), the better **median timing error**
  wins, then the lower **cost**.
* A provider whose **median timing error exceeds 300 ms** is rejected — the
  editor timeline cannot be built on it.
* Hard gates: ≥ 10 clips, ≥ 5 minutes of audio, word-level timestamps, a known
  price, cost ≤ $0.05/min, WER ≤ 0.6.

If nothing passes, the harness reports **insufficient evidence** and names the
fallback. It never silently picks the least-bad option.

## Providers

The phase-1 candidate set is **Addis AI Scribe, ElevenLabs Scribe and Google
Chirp**. The table below also lists the challengers kept in the harness.

| Provider | am | om | ti | so | en | Punctuation | Word confidence | Word timestamps |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Addis AI Scribe | ✅ | ✅ | ✅ | ❌ | ✅ | ❌ | ❌ | ✅ |
| ElevenLabs Scribe | ✅ | ❌ | ❌ | ✅ | ✅ | ✅ | ❌ | ✅ |
| Google Cloud STT v2 | ✅ | ✅ | ❌ | ⚠️ | ✅ | ✅ | ✅ | ✅ |
| Azure Speech | ✅ | ❌ | ❌ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Deepgram Nova-3 | ✅ | ❌ | ❌ | ❌ | ✅ | ✅ | ✅ | ✅ |
| OpenAI `gpt-transcribe` | ✅ | ❌ | ❌ | ✅ | ✅ | ✅ | ❌ | ❌ |
| OpenAI `whisper-1` (legacy) | ✅ | ❌ | ❌ | ✅ | ✅ | ✅ | ❌ | ✅ |
| AssemblyAI Universal-2 | ✅ | ❌ | ❌ | ✅ | ✅ | ✅ | ✅ | ✅ |

✅ documented, ⚠️ listed but unverified, ❌ not documented (skipped with a
reason, never sent a guessed locale).

**Product consequences of the two new vendors** (recorded in
`docs/benchmark/PROVIDER_LANDSCAPE.md`):

* Addis returns **no punctuation** → smart line breaks must use pauses, and
  translation may need a punctuation pass first.
* Addis returns **no per-word confidence** → the confidence heatmap needs
  another signal (provider disagreement, or a limit to providers that score).
* Addis reports ~**0.15 s late start / 0.4 s early end** on long Amharic audio
  → pad and measure.
* Addis bills **3.5 ETB per 1,000 output characters** → Latin-script languages
  cost roughly twice as much per minute as Amharic; the harness measures output
  characters from the run instead of assuming a rate.

## Layout

```
qalbench/
  languages.py     launch languages + documented provider codes (config, not code)
  normalize.py     script-aware normalization (strict vs relaxed)
  alignment.py     one Levenshtein alignment behind every metric
  metrics.py       WER/CER/timestamp/median-timing/cost scoring + aggregation
  cost.py          dated price cards (per minute or per 1k output chars)
  manifest.py      dataset schema + validation (licence and source required)
  clips.py         clips/<language>/<name>.{wav,txt,words.json} -> manifest
  providers/       addis, elevenlabs, google, azure, deepgram, openai, assemblyai, dryrun
  runner.py        resumable execution + results/cache
  report.py        markdown report with evidence strength and capabilities
  recommend.py     gated per-language recommendation (wer_first or weighted)
  policy.json      rule, tie band, gates
clips/             real audio (not committed)
data/              manifests (audio referenced by relative path)
```

## What is measured, precisely

* **WER** = (substitutions + deletions + insertions) / reference tokens after
  normalization. Pooled across clips for the headline; macro mean also reported
  so a provider that is great on 90 % of clips and broken on the rest cannot
  hide.
* **Strict vs relaxed**: strict folds nothing that could hide a recognition
  difference. Relaxed additionally folds numbers and, for Amharic only,
  homophone glyphs. Tigrinya is never folded.
* **Boundary F1**: a reference word counts only when both its start and end are
  within the tolerance (default 300 ms).
* **Median start error**: the statistic the decision rule gates on, because a
  mean hides a long tail of bad captions.
* **Segment-level references** produce boundary error and speech-time coverage
  instead, labelled as weaker evidence, and cannot pass the gate.

## Honesty rules baked into the code

1. A provider that does not document a language is skipped with a reason.
2. A missing credential is a skip, not a zero score.
3. An unpriced provider cannot win (no price card ⇒ gate failure).
4. A failed request records an error and the run continues.
5. Every price carries the date it was read and its source URL.
6. The synthetic fixture is for pipeline testing only and is labelled as such.

## Related documents

* [`docs/benchmark/PROVIDER_DOCS.md`](../docs/benchmark/PROVIDER_DOCS.md) — the
  documentation check for the three candidates: language support, timestamps,
  confidence, punctuation, limits, price and audio retention, with unverifiable
  items marked.
* [`docs/benchmark/RECOMMENDATION.md`](../docs/benchmark/RECOMMENDATION.md) —
  provisional picks per language, explicitly labelled provisional.
* [`docs/benchmark/DESIGN_RISKS.md`](../docs/benchmark/DESIGN_RISKS.md) — the
  design risks the providers' documented behaviour creates.

## What this phase does **not** do

* It has not been executed against live provider accounts (no keys here, no
  egress to provider APIs). Adapters match documented request/response shapes
  and are unit-tested; the first real run is the first true validation.
* It contains no real clips. See `docs/benchmark/DATA_PLAN.md`.
* Translation is not benchmarked (phase 5).
* The Addis HTTP contract is **unverified** — see the note in
  `providers/addis.py`; set `ADDIS_BASE_URL` if the vendor's endpoint differs.
