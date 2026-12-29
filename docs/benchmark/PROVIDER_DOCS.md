# Provider documentation check — Addis AI Scribe, ElevenLabs Scribe, Google Chirp

Checked **2026-12-29** against each vendor's own documentation. Everything below
is a documented claim, not a measurement. Anything that could not be confirmed
from an official page is marked **UNVERIFIED** rather than guessed.

Legend: ✅ documented · ⚠️ documented with a caveat · ❌ not documented ·
**UNVERIFIED** = could not confirm from official docs in this session.

## Addis AI Scribe

Sources: `docs.addisassistant.com/docs/capabilities/speech-to-text`,
`docs.addisassistant.com/docs/platform/pricing`, `addisassistant.com/privacy`,
`addisassistant.com` (product page).

| Question | Answer | Status |
| --- | --- | --- |
| Languages | Amharic, Afaan Oromo, Tigrinya, Swahili, Hausa, Sidama, Wolaytta, plus English and French | ✅ |
| Word timestamps | Yes, for completed file uploads. Not available with `stream=true` or live WebSocket sessions (returns HTTP 422) | ✅ |
| Confidence scores | Not documented | **UNVERIFIED** (assume absent) |
| Punctuation | **None.** "Scribe does not add punctuation, so captions break at pauses rather than at the ends of sentences" | ✅ |
| File limits | 25 MiB and 180 seconds per upload; ≤ 10 concurrent file transcriptions and ≤ 3 live sessions; HTTP 429 with `Retry-After` when at capacity | ✅ |
| Idempotency | `request_id` required; replaying a completed request returns the original result **without another charge**; results recoverable for 24 hours | ✅ |
| Price | **3.5 ETB per 1,000 transcribed characters** (UTF-16 code units); only the final transcript is billable; ≈ ETB 1.40/min for Amharic, roughly 2× for Latin-script languages (≈ ETB 2.8/min) | ✅ |
| Audio retention | Privacy policy: files and transcripts are kept as long as they are stored in the account or needed to provide the feature; deletion on request; backups and provider systems may retain temporarily. **No zero-retention option is documented**; no-training and data residency are enterprise-agreement items | ⚠️ |
| Speaker handling | "The model is optimized for single-speaker audio" | ✅ |
| REST contract | The adapter maps the published SDK call (`scribe.transcribe({audio, language, requestId})`) onto REST with a configurable `ADDIS_BASE_URL` | **UNVERIFIED** |

## ElevenLabs Scribe

Sources: `elevenlabs.io/docs/overview/capabilities/speech-to-text`,
`elevenlabs.io/blog/scribe-v3`, ElevenLabs Zero Retention Mode documentation.

| Question | Answer | Status |
| --- | --- | --- |
| Models | `scribe_v2`, `scribe_v3` (GA 10 Nov 2026), `scribe_v3_live` | ✅ |
| Languages | 90+ languages including **Amharic (`amh`)** and **Somali (`som`)**. Afaan Oromo and Tigrinya are **not** in the documented list | ✅ |
| Word timestamps | Yes, with `timestamps_granularity=word` | ✅ |
| Confidence scores | Not documented | **UNVERIFIED** (assume absent) |
| Punctuation | Yes | ✅ |
| Limits | Product guide: up to 3 GB and 10 hours per file. API-specific request limits not confirmed | ⚠️ |
| Price | Not confirmed from the official pricing page in this session | **UNVERIFIED** — must be added to `cost.py` before a decision |
| Audio retention | **Zero Retention Mode** deletes audio and text as soon as a request completes, enabled per request with `enable_logging=false`, and covers `/v1/speech-to-text/`. On self-serve plans, data may be used to improve models unless "Improve the models for everyone" is turned off; Zero Retention Mode and data residency are enterprise features. Processing is in the US by default (EU/India/Singapore for enterprise) | ⚠️ |
| Accuracy claims | Vendor reports Scribe v3 makes 27 % fewer word errors than v2 across 102 languages on FLEURS. Vendor benchmark, not independently verified | ⚠️ |

## Google Chirp (Cloud Speech-to-Text v2)

Sources: `docs.cloud.google.com/speech-to-text/docs/speech-to-text-supported-languages`,
`docs.cloud.google.com/speech-to-text/docs/models/chirp-3`,
`docs.cloud.google.com/speech-to-text/docs/v1/data-usage-faq`,
`cloud.google.com/speech-to-text/pricing`.

| Question | Answer | Status |
| --- | --- | --- |
| Models | `chirp_2`, `chirp_3` (GA 13 Oct 2025) in Speech-to-Text v2 | ✅ |
| Languages | `am-ET` (chirp, chirp_2), `om-ET` (chirp_2). `so-SO` appears in the v2 language table (read via a third-party summary of the docs page). `ti-ET` is not listed | ⚠️ for Somali |
| Word timestamps | GA for chirp_3 in `Recognize` and `BatchRecognize`; word time offsets for chirp_2 | ✅ |
| Confidence scores | Chirp 3 returns a value, but Google states it "isn't truly a confidence score". Chirp 2 exposes word-level confidence (preview) | ⚠️ |
| Punctuation | Automatic punctuation supported | ✅ |
| Limits | Synchronous ≤ 1 minute; batch up to 480 minutes (chirp_3 batch with word timestamps ≤ 20 minutes); inline content 10 MB; 900 requests/60 s, 480 hours/day | ✅ |
| Price | Standard from $0.016/min (with data logging) or $0.024/min (without) for the V1 standard models; V2 standard from $0.016/min, dynamic batch $0.003/min; first 60 minutes/month free. Exact chirp_3 tier not confirmed | ⚠️ |
| Audio retention | Synchronous and streaming requests are processed in memory and customer data is not stored; asynchronous transcripts are stored ~5 days for retrieval; **input audio is not stored**; data logging is opt-in | ✅ |

## Cross-provider summary

| | Addis Scribe | ElevenLabs Scribe | Google Chirp |
| --- | --- | --- | --- |
| Amharic | ✅ | ✅ | ✅ |
| Afaan Oromo | ✅ | ❌ | ✅ |
| Tigrinya | ✅ | ❌ | ❌ |
| Somali | ❌ | ✅ | ⚠️ |
| English | ✅ | ✅ | ✅ |
| Word timestamps | ✅ (files only) | ✅ | ✅ |
| Punctuation | ❌ | ✅ | ✅ |
| Per-word confidence | ❌ (undocumented) | ❌ (undocumented) | ⚠️ (not a true score in chirp_3) |
| Price unit | per 1,000 output characters | per minute (**UNVERIFIED**) | per audio minute |
| Zero retention by default | ❌ | ❌ (per-request opt-in, enterprise) | ✅ for sync/streaming |

## What could not be verified

1. Addis: whether any confidence signal exists; the exact REST endpoint and field
   names; how long transcripts are retained; English and French quality.
2. ElevenLabs: the per-minute price; API request limits; whether Scribe v3
   improves Amharic and Somali specifically; Zero Retention Mode availability on
   the plan we would buy.
3. Google: whether `so-SO` is available on the chirp models; what the chirp_3
   "confidence" value actually means; the exact chirp_3 price tier.

These are the questions to put to each vendor before a purchase decision, and
the ones the benchmark cannot answer from documentation alone.
