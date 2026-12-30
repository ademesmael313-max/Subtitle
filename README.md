# Qal

Short-video subtitle and translation app for Amharic, Afaan Oromo, Tigrinya,
Somali and English. Import a vertical clip, get accurate styled captions, fix
them with your thumb, export for Reels or TikTok — with the video never leaving
the phone.

This repository is being built in phases, each approved before the next starts.

## Phase status

| Phase | Scope | Status |
| --- | --- | --- |
| 1 | STT benchmark harness + provider recommendation | **Built, merged** |
| 2 | Theme, motion tokens, navigation shell with sample data | **Merged, not compiled** |
| 3 | Import, preview, timeline editor | **Merged, not compiled** |
| 4 | Caption renderer + export | **Merged, not compiled** |
| 5 | Transcription and translation backend | **Backend runs and is tested (77 tests); Android not compiled** |
| 6 | Credits, subscription and payments | **Backend runs and is tested (126 tests); Android not compiled** |
| 7 | Unique features, polish, performance | **Core flows fixed; glossary/confidence/transliteration logic written and tested; 4 features not built; nothing measured on a device** |

## Phase 1 — what exists

A dependency-free Python harness (`benchmark/`) that scores speech-to-text
candidates per language on word error rate, timestamp accuracy and cost, and
produces a gated per-language recommendation.

```bash
cd benchmark
pip install -r requirements.txt
python3 -m qalbench smoke --out .qalbench/smoke   # offline end-to-end
PYTHONPATH=. python3 -m pytest -q                 # 70 tests
```

What it does:

* **Script-aware normalization** for Ge'ez and Latin scripts: Ethiopic wordspace,
  punctuation and digits; Amharic homophone folding in a *relaxed* metric only;
  Tigrinya never folded; Oromo/Somali apostrophes preserved.
* **One alignment behind every metric**, so WER, CER, confidence and timestamp
  numbers cannot disagree about which word matched which.
* **Timestamp accuracy** that the editor actually needs: boundary F1 at a
  tolerance, start/end MAE and p95, plus speech-time coverage for
  segment-level references (labelled as weaker evidence).
* **Cost per minute and per 1k correctly transcribed words**, from dated price
  cards, with credit math (1 credit = 1 started minute).
* **Provider adapters** for Addis AI Scribe, ElevenLabs Scribe, Google Cloud
  STT v2, Azure Speech, Deepgram, OpenAI and AssemblyAI, plus an offline
  `dryrun` provider. Each adapter declares documented language codes;
  unsupported languages are skipped with a reason instead of being sent a
  guessed locale.
* **The product's decision rule**: lowest WER wins, a 2-point tie band broken by
  median timing then cost, and rejection of any provider whose median timing
  error exceeds 300 ms.
* **Resumable, auditable runs**: one JSON record per (provider, model, clip),
  written before the next request starts.
* **A recommendation that can say no**: gates on clip count, audio minutes,
  word-level timestamps, known price, cost and WER. If nothing passes, the
  output says *insufficient evidence* and names the fallback.

What it does **not** do yet:

* It has not been executed against live provider accounts (no keys in this
  environment, and no egress to provider APIs).
* It contains no real creator footage. See
  [docs/benchmark/DATA_PLAN.md](docs/benchmark/DATA_PLAN.md).
* It does not benchmark translation (phase 5).

Phase-1 deliverables:

* [docs/benchmark/PROVIDER_DOCS.md](docs/benchmark/PROVIDER_DOCS.md) —
  documentation check for Addis Scribe, ElevenLabs Scribe and Google Chirp
  (languages, timestamps, confidence, punctuation, limits, price, retention),
  with unverifiable items marked.
* [docs/benchmark/RECOMMENDATION.md](docs/benchmark/RECOMMENDATION.md) —
  provisional pick per language, labelled provisional until real clips are
  scored.
* [docs/benchmark/DESIGN_RISKS.md](docs/benchmark/DESIGN_RISKS.md) — design
  risks found in the providers' documented behaviour.
* [docs/benchmark/DATA_PLAN.md](docs/benchmark/DATA_PLAN.md) — data sources,
  licences, annotation protocol, privacy.

Key findings:

* **Tigrinya has exactly one documented candidate** — Addis AI Scribe — and its
  HTTP contract is unverified.
* **Afaan Oromo has two** (Google `om-ET`, Addis `om`); Addis reports 21.1 % WER
  on live Oromo in its own test, which makes correction UX the product.
* **Addis returns no punctuation and no per-word confidence**, which changes
  smart line breaks and the confidence heatmap.
* **ElevenLabs Scribe does not document Oromo or Tigrinya.**

These are launch risks to resolve before phase 2, not harness bugs.

## Proposed architecture

[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — module structure, the single
caption renderer that keeps preview and export identical, offline-first data
flow, server-side credit ledger, and the open questions that need a decision.

## Repository layout

```
benchmark/     phase-1 harness (Python, stdlib only) + tests + policy + clips/
docs/          architecture, phase reports, privacy policy, store listing, release checklist
```
