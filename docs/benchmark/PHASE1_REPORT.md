# Phase 1 report — STT benchmark and provider recommendation

Date: 2026-12-29. Status: **built, awaiting approval**.

## What works

`benchmark/` is a runnable, dependency-free harness (Python 3.11, standard
library only) with 53 passing tests.

* **Normalization** for all five launch languages: Ethiopic wordspace,
  punctuation and additive digits; Amharic homophone folding confined to a
  separate *relaxed* metric; Tigrinya never folded; Oromo/Somali intraword
  apostrophes preserved; Latin code-switching inside Ge'ez text preserved.
* **Scoring**: pooled and macro WER, CER, boundary F1 at a configurable
  tolerance, start/end MAE and p95, speech-time coverage for segment-level
  references, per-word confidence aggregates, cost per minute and per 1k
  correctly transcribed words.
* **Five provider adapters** (Google Cloud STT v2, Azure Speech, Deepgram,
  OpenAI, AssemblyAI) plus an offline `dryrun` provider. Each declares
  documented language codes; unsupported languages are skipped with a reason.
* **Resumable runs**: one JSON record per (provider, model, clip), written
  before the next request; failures are recorded and do not abort the run.
* **Gated recommendation**: minimum clips, minimum audio minutes, word-level
  timestamps required, known price required, cost and WER ceilings. When
  nothing passes it reports *insufficient evidence* and names the fallback.
* **Offline smoke test**: `python -m qalbench smoke` builds a synthetic
  fixture, runs both dryrun modes, scores, reports and recommends — and asserts
  that echoing the reference scores exactly 0 WER and 0 ms timestamp error.

## What is incomplete or assumed

1. **No live provider calls.** No keys exist in this environment and the
   sandbox has no egress to provider APIs. Adapters are implemented against
   documented request/response shapes and unit-tested, but not executed
   against real accounts. The first real run is the first true validation.
2. **No real creator footage.** Public corpora (Common Voice, FLEURS) are read
   speech; the product's domain is creator video. The manifest schema,
   licence fields and validation exist; the audio does not.
3. **Prices are dated placeholders** read on 2026-12-29 and must be re-checked.
   OpenAI's current `gpt-transcribe` has **no price card on purpose**, so it
   cannot win the recommendation until it is priced.
4. **Tigrinya has no documented major-provider candidate.** Afaan Oromo has
   exactly one (Google `om-ET`). Both are launch risks, not harness bugs.
5. **Translation is not benchmarked.** It needs its own harness (BLEU/COMET
   plus human adequacy review) in phase 5.
6. **Provider retention and training-use policies are not yet checked.** They
   must be, before launch, and the retention period stated in the privacy
   policy.

## Decisions the harness forces

* A provider without word timestamps cannot drive the editor timeline. OpenAI's
  current model is therefore gated out until a timing-capable path exists.
* A provider without a verified price cannot be recommended.
* A language without enough licensed, word-timestamped clips is reported as
  insufficient evidence rather than assigned a default.

## Next step

Approve phase 1, then phase 2: theme, motion tokens and the navigation shell
with sample data. Before phase 2 we also need answers to the open questions in
[../ARCHITECTURE.md](../ARCHITECTURE.md) §8 — most urgently the Tigrinya
strategy, because it changes the backend's model budget.
