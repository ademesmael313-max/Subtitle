# Benchmark data plan

The benchmark is only as honest as its clips. This document fixes what we
measure on, why, and what we refuse to do with it.

## 1. Why public corpora are not enough

Public corpora are **read speech**: a person reading a sentence into a decent
microphone. Qal's users upload **creator footage**: a phone in a room with a
fan, music under the voice, a speaker who switches to English mid-sentence, and
a clip that starts mid-word.

A provider can win on FLEURS and fail on the first real Reel. So the benchmark
has two tiers, and a recommendation requires both:

| Tier | Purpose | Minimum per language |
| --- | --- | --- |
| Public baseline (Common Voice, FLEURS) | Cheap, licensed, reproducible comparability | 20 clips / 10 min |
| Creator set (licensed, consented) | The domain that ships | 10 clips / 5 min, ≥ 3 speakers |

## 2. Sources and licences

| Source | Languages available | Licence | Notes |
| --- | --- | --- | --- |
| Common Voice 27.0 scripted | Amharic, Afaan Oromo, Tigrinya, Somali, English | CC0-1.0 | Tigrinya is small: 453 clips, 0.65 h, 75 validated (≈ 6.5 min) |
| FLEURS | Amharic, Oromo, Somali, English — **not Tigrinya** | CC BY 4.0 | 102 languages, Wikipedia-derived sentences, ~12 h/language |
| Creator set | all five | Written consent per clip | Recorded or donated by creators; stored in object storage, not git |

Facts checked on 2026-12-29 against the Common Voice dataset cards and the
FLEURS dataset card. Re-check before the run; corpus sizes move.

**Tigrinya is the gap.** No public corpus gives more than a few minutes, and no
major provider documents it. Phase 1 will therefore report Tigrinya as
*insufficient evidence* unless the creator set supplies it. That is a finding,
not a failure of the harness.

## 3. Clip selection rules

* Duration 3–180 s (the product cap is 3 minutes, configurable).
* One language dominant per clip; code-switching is tagged, not excluded.
* At least one clip per language with: music bed, outdoor noise, two speakers,
  numbers/dates, and a brand or person name (the "fix once, fix all" case).
* Speakers are de-identified. Common Voice's terms forbid attempting to
  identify speakers; we do not.
* No clip from a source whose licence forbids redistribution is committed to
  git. Manifests reference audio by relative path; audio lives in object
  storage with access logs.

## 4. Reference annotation

1. **Transcript** in the source language, written by a native speaker.
   * Numbers and dates written the way a human would say them, per a house
     style sheet per language.
   * English words spoken inside Amharic/Oromo stay in Latin script (this is
     the mixed-language case the product must preserve).
   * Ethiopic wordspace `፡` and punctuation kept as spoken conventions, not as
     scoring signal (normalization handles both).
2. **Word timestamps** from forced alignment (e.g. Montreal Forced Aligner with
   a language acoustic model) followed by human spot-check of 20 % of words and
   every boundary the editor will snap to.
3. **Inter-annotator check** on 10 clips: a second native speaker corrects the
   first; disagreement rate is recorded. If word-level agreement is below 95 %,
   the clip is segment-level only.
4. Reference `confidence` is the annotator's own confidence, used only for
   diagnostics — never as a target the engine is scored against.

## 5. Splits and statistics

* `dev` (≈ 60 %) for tuning normalization, glossary and provider parameters.
* `test` (≈ 40 %) held out; the recommendation is computed on `test` only.
* Minimum gate: 10 clips and 5 minutes per language (see `policy.json`).
* Report both pooled and macro WER; a provider that is excellent on most clips
  and unusable on a few must not look uniform.

## 6. Privacy and retention

* The benchmark downloads **audio only**. Video never leaves the device in the
  product, and the benchmark does not need it.
* Uploaded audio is deleted after processing; the retention period is stated in
  the product privacy policy and in each provider's data-processing terms.
* Provider retention is checked per provider before a decision and recorded in
  `docs/benchmark/PROVIDER_LANDSCAPE.md`.
* Creator footage requires written consent that names the benchmark use,
  storage location, and deletion date.

## 7. What would invalidate a result

* A provider silently falling back to another language or model.
* Word timestamps that are utterance-level padded to word boundaries.
* A clip whose reference was produced by the same engine being scored.
* A language whose clips are all one speaker, one room, one microphone.

The harness cannot detect all of these; the run log and the per-clip records
exist so a human can.
