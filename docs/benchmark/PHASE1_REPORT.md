# Phase 1 report — STT benchmark and provider recommendation

Date: 2026-12-29. Status: **built, awaiting approval**.

## What works

`benchmark/` is a runnable harness (Python 3.11, standard library only) with
**68 passing tests** and an offline end-to-end smoke test.

* **Normalization** for all five launch languages: Ethiopic wordspace,
  punctuation and additive digits; Amharic homophone folding confined to a
  separate *relaxed* metric; Tigrinya never folded; Oromo/Somali intraword
  apostrophes preserved; Latin code-switching inside Ge'ez text preserved.
* **Scoring**: pooled and macro WER, CER, boundary F1 at a configurable
  tolerance, start/end MAE, p95, **median start error**, speech-time coverage for
  segment-level references, per-word confidence aggregates, cost per minute and
  per 1k correctly transcribed words, and character-priced cost for Addis.
* **Eight providers**: Addis AI Scribe, ElevenLabs Scribe, Google Cloud STT v2,
  Azure Speech, Deepgram, OpenAI (`gpt-transcribe` and legacy `whisper-1`),
  AssemblyAI, plus an offline `dryrun`. Each declares documented language codes;
  unsupported languages are skipped with a reason.
* **Capabilities recorded per provider** (punctuation, per-word confidence, word
  timestamps) because those decide which editor features a provider can drive.
* **`clips/<language>/<name>.{wav,txt,words.json}` → manifest**, with licence and
  source required on every clip.
* **Resumable runs**: one JSON record per (provider, model, clip) under
  `results/cache`; failures are recorded and do not abort the run.
* **Decision rule from the product spec**: lowest WER wins; within 2 WER points,
  better median timing then lower cost; a provider with median timing error
  above 300 ms is rejected. Hard gates on clip count, audio minutes, word-level
  timestamps, known price, cost and WER.
* **Offline smoke test** asserting that echoing the reference scores exactly
  0 WER and 0 ms timestamp error.

## What is incomplete or assumed

1. **No live provider calls.** No keys exist in this environment and the sandbox
   has no egress to provider APIs. Adapters match documented request/response
   shapes and are unit-tested, but the first real run is the first true
   validation.
2. **The Addis HTTP contract is unverified.** The vendor publishes an SDK
   (`scribe.transcribe({audio, language, requestId})`); the adapter maps that
   onto a REST call with a configurable `ADDIS_BASE_URL` and says so in code.
   Confirm the endpoint and field names before the first paid run.
3. **No real clips.** Public corpora are read speech; the product's domain is
   creator video. The manifest builder, licence fields and validation exist; the
   audio does not.
4. **Prices are dated placeholders** (2026-12-29). Addis is priced from its
   published 3.5 ETB per 1,000 output characters with a **placeholder FX rate**.
   ElevenLabs Scribe has **no price card**, so it is blocked by the price gate
   until its per-minute rate is added.
5. **Translation is not benchmarked.** It needs its own harness (BLEU/COMET plus
   human adequacy review) in phase 5.
6. **Provider retention and training-use policies are not yet checked.** They
   must be before launch, and the retention period stated in the privacy policy.

## Decisions the harness forces

* A provider without word timestamps cannot drive the editor timeline. OpenAI's
  current `gpt-transcribe` is therefore gated out until a timing-capable path
  exists.
* A provider without a verified price cannot be recommended.
* A provider with median timing error above 300 ms is rejected, however good its
  WER.
* A language without enough licensed, word-timestamped clips is reported as
  insufficient evidence rather than assigned a default.

## Companion documents

* [PROVIDER_DOCS.md](PROVIDER_DOCS.md) — documentation check for the three
  candidates (languages, timestamps, confidence, punctuation, limits, price,
  retention), with unverifiable items marked.
* [RECOMMENDATION.md](RECOMMENDATION.md) — provisional pick per language,
  explicitly labelled provisional.
* [DESIGN_RISKS.md](DESIGN_RISKS.md) — design risks from documented behaviour.

## Product consequences recorded for the editor

| Behaviour | Consequence |
| --- | --- |
| Addis returns no punctuation | Smart line breaks must use pauses; translation may need a punctuation pass first |
| Addis returns no per-word confidence | Confidence heatmap needs another signal (provider disagreement, or restrict to scoring providers) |
| Addis captions start ~0.15 s late / end ~0.4 s early on long Amharic audio | Add measured padding; test it |
| Addis bills per output character | Latin-script languages cost ~2x per minute vs Amharic; price credits per language or absorb the gap |
| ElevenLabs Scribe returns no per-word confidence | Same heatmap constraint |

## Next step

Approve phase 1, then phase 2: theme, motion tokens and the navigation shell
with sample data. Before phase 2 we also need answers to the open questions in
[../ARCHITECTURE.md](../ARCHITECTURE.md) §8 — most urgently the Tigrinya
strategy, because Addis is the only documented candidate and its contract is
unverified.
