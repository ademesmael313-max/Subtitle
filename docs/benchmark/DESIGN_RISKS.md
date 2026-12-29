# Design risks found during phase 1

Risks that come from the providers' documented behaviour, not from speculation
about accuracy. Each one changes something in the app.

## 1. No punctuation (Addis Scribe)

Addis states that Scribe "does not add punctuation, so captions break at pauses
rather than at the ends of sentences".

* **Smart line breaks** must therefore use pauses and phrase heuristics, not
  sentence punctuation. The phase-3 line-breaking rules need a pause signal.
* **Translation** may need a punctuation pass before it, or the translation
  quality will suffer on run-on text.
* **SRT/VTT export** will look worse than the preview unless punctuation is
  restored.

## 2. No per-word confidence (Addis, ElevenLabs)

Neither vendor documents a per-word confidence score, and Google's chirp_3
value is explicitly "not truly a confidence score".

* The **confidence heatmap** cannot be driven by these providers as designed.
* Options: (a) restrict the heatmap to providers that score, (b) use
  **disagreement between two providers** as a proxy — which doubles cost and
  latency, (c) drop the heatmap for these languages and invest in correction
  speed instead. This is a product decision, not a technical one.

## 3. Timing bias (Addis)

The vendor notes that on long Amharic audio captions tend to start about
**0.15 s late** and end about **0.4 s early**.

* The editor needs **measured padding**, not a constant, and the benchmark's
  median start error is the metric to tune it against.
* A 0.4 s early end will clip the last syllable of a word in karaoke highlight.

## 4. Character-based pricing (Addis)

Addis bills **3.5 ETB per 1,000 output characters**, and Latin-script languages
produce roughly twice as many characters per minute as Amharic.

* Credits cannot be priced as "1 credit = 1 minute" uniformly across languages
  without either per-language pricing or absorbing the gap.
* The harness measures output characters from the run rather than assuming a
  per-minute rate, so the gap is visible before launch.

## 5. Single-vendor dependency for Tigrinya

Addis is the only documented candidate for Tigrinya, and its REST contract is
unverified.

* If Addis fails a gate, there is no fallback provider. The options are a
  fine-tuned open model on our backend (GPU budget) or shipping without
  Tigrinya captions.
* This should be decided before phase 2, because it changes the backend's cost
  model.

## 6. Audio retention is not zero by default

* **Addis**: privacy policy keeps files and transcripts while stored in the
  account or needed for the feature; no zero-retention option is documented;
  no-training and residency are enterprise-agreement items.
* **ElevenLabs**: Zero Retention Mode exists (`enable_logging=false`, covers
  `/v1/speech-to-text/`) but self-serve plans may use data to improve models
  unless the setting is turned off, and ZRM/residency are enterprise features.
  Processing is in the US by default.
* **Google**: sync/streaming processed in memory, audio not stored, async
  transcripts kept ~5 days, data logging opt-in.

The product promise is "video stays on the device; uploaded audio is deleted
after processing". That promise is only true if we **enable zero retention on
every request** and can state the retention period in the privacy policy.

## 7. Hard limits that leave no headroom

* Addis: **25 MiB / 180 seconds** per file. The product cap is 3 minutes, so
  there is zero headroom — compression must be aggressive and measured.
* Google: synchronous ≤ 1 minute, so a 3-minute clip needs **batch + polling**,
  which is a different job shape in the backend.
* Addis: ≤ 10 concurrent file transcriptions per account, HTTP 429 with
  `Retry-After` — the queue must respect it.

## 8. Code-switching is untested by every vendor

English words inside Amharic or Oromo sentences are the product's
mixed-language case, and no vendor's documentation claims to handle it. The
benchmark must include code-switched clips, and the mixed-language feature
(keep Latin script, optional transliteration) cannot be assumed to work.

## 9. Single-speaker optimisation (Addis)

Addis states its model is optimised for single-speaker audio. Interviews and
two-person creator videos are a large share of the target use case, so
multi-speaker clips must be in the benchmark, not an afterthought.

## 10. Vendor benchmarks are not comparable

Addis's 21.1 % Oromo WER and ElevenLabs' "27 % fewer errors than v2 on FLEURS"
are measured on different sets, by the vendors themselves. They cannot be
compared with each other or with our numbers, and must not appear in a product
decision.

## 11. Unverified integration contract (Addis)

The adapter maps the published SDK call onto a REST endpoint that has not been
confirmed. Until the first real call succeeds, Addis is a **documented
candidate**, not an integrated one.
