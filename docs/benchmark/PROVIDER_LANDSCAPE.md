# Provider landscape for the launch languages

**Status: desk research, not a benchmark result.** Everything below is a
documented claim read on 2026-12-29, recorded so the first real run can confirm
or kill it. Nothing here is a recommendation; `qalbench recommend` produces
those, and only from measured clips.

## Documented language coverage

| Provider | Amharic (am) | Afaan Oromo (om) | Tigrinya (ti) | Somali (so) | Word timestamps | Source |
| --- | --- | --- | --- | --- | --- | --- |
| Google Cloud STT v2 | ✅ `am-ET` (chirp, chirp_2) | ✅ `om-ET` (chirp_2) | ❌ not listed | ⚠️ `so-SO` listed in the v2 table | ✅ `enableWordTimeOffsets` | Google Cloud STT supported languages |
| Azure AI Speech | ✅ `am-ET` (fast transcription) | ❌ not listed | ❌ not listed | ✅ `so-SO` (fast transcription) | ✅ `wordLevelTimestamps` | Microsoft Learn language support |
| Deepgram Nova-3 | ✅ `am` (monolingual model added 2026-11-16) | ❌ not listed | ❌ not listed | ❌ not listed | ✅ `words[].start/end` | Deepgram changelog + models overview |
| OpenAI `gpt-transcribe` | ⚠️ ISO-639-1 hint accepted; accuracy unstated | ❌ not in Whisper's list | ❌ not in Whisper's list | ⚠️ `so` in Whisper's list | ❌ no word timestamps | OpenAI file transcription guide |
| OpenAI `whisper-1` (legacy) | ✅ `am` | ❌ | ❌ | ✅ `so` | ✅ `verbose_json` + word granularity | OpenAI API reference |
| AssemblyAI Universal-2 | ⚠️ `am` — vendor's own band: **>50 % WER** | ❌ not listed | ❌ not listed | ⚠️ `so` — vendor's own band: **>50 % WER** | ✅ `words[]` | AssemblyAI supported languages |
| Addis AI Scribe | ✅ `am` | ✅ `om` | ✅ `ti` | ❌ not listed | ✅ word timings, **no punctuation, no confidence** | vendor SDK (`addisai`) — claim, contract unverified |
| ElevenLabs Scribe v2/v3 | ✅ `amh` | ❌ not listed | ❌ not listed | ✅ `som` | ✅ word timings, **no confidence** | ElevenLabs speech-to-text docs |

Legend: ✅ documented, ⚠️ listed but accuracy or feature support unverified,
❌ not documented.

## What each row means for the product

* **Amharic** has the most candidates (Addis, ElevenLabs, Google, Azure,
  Deepgram, OpenAI legacy, AssemblyAI). Expect a real competition; the decision
  will be timing quality and cost, not availability.
* **Afaan Oromo** currently has **one** documented candidate (Google `om-ET`).
  A single candidate cannot be "recommended" in any meaningful sense — the
  harness will report insufficient evidence if Google fails its gates. Plan a
  fallback (English captions + manual entry, or a custom model).
* **Tigrinya** has exactly one documented candidate: **Addis AI Scribe**, whose
  claim comes from its own SDK documentation and has not been measured. If Addis
  fails the gates, the options are (a) a fine-tuned open model (e.g. Whisper
  large-v3 fine-tuned on Common Voice Tigrinya + creator data) hosted by our
  backend, or (b) shipping without Tigrinya captions and saying so.
* **Afaan Oromo** now has two documented candidates: Google `om-ET` and Addis
  `om`. Addis reports 21.1 % WER on live Afaan Oromo in its own test — a
  warning that correction UX, not raw accuracy, is the product.
* **Somali** has ElevenLabs, Google, Azure, OpenAI legacy and AssemblyAI.
  AssemblyAI's own accuracy band (>50 % WER) is a warning, not a
  disqualification — measure it.
* **OpenAI is mid-migration.** `gpt-4o-transcribe` and `whisper-1` are
  deprecated with a shutdown date of 2027-02-26; `gpt-transcribe` is current
  but exposes no word timestamps. That matters: without word timestamps the
  editor's timeline, tap-to-retime and karaoke highlight do not work. The
  harness gates on this.

## Provisional picks vs documented coverage

The product's provisional picks (Addis first for Amharic/Oromo/Tigrinya,
ElevenLabs first for Somali/English) are consistent with the documented
coverage above, with two caveats the run must settle:

1. Addis's Tigrinya and Oromo support is a **vendor claim**; the HTTP contract
   in `providers/addis.py` is marked unverified and must be confirmed before the
   first paid run.
2. ElevenLabs Scribe does **not** document Oromo or Tigrinya, so it cannot be a
   challenger there no matter how good its Amharic and Somali are.

## Product consequences of the two new vendors

These are design inputs, not footnotes — each one changes an editor feature:

| Behaviour | Consequence in the app |
| --- | --- |
| Addis returns no punctuation | Smart line breaks must use pauses and phrase heuristics; translation may need a punctuation pass before it |
| Addis returns no per-word confidence | Confidence heatmap needs another signal (provider disagreement, or restrict the heatmap to providers that score) |
| Addis captions start ~0.15 s late and end ~0.4 s early on long Amharic audio | Add measured padding; test it rather than assuming it |
| Addis bills 3.5 ETB per 1,000 output characters | Latin-script languages cost ~2x per minute vs Amharic; price credits per language or absorb the gap |
| ElevenLabs Scribe returns no per-word confidence | Same heatmap constraint as Addis |

## Things the desk research cannot tell us

1. Whether "supports the language" means usable accuracy on creator footage.
2. Whether word timestamps are true word boundaries or utterance padding.
3. How each provider behaves on code-switching (English inside Amharic/Oromo).
4. Data retention: where audio is processed, how long it is kept, whether it is
   used for training. **Must be checked per provider before launch**, and the
   retention period stated in the product's privacy policy.
5. Real per-minute cost after minimum billing units, add-ons (diarization,
   smart formatting) and regional pricing.

All five are answered by the run, or by a conversation with the vendor.

## Sources

* Google Cloud Speech-to-Text V2 supported languages —
  https://docs.cloud.google.com/speech-to-text/docs/speech-to-text-supported-languages
* Google Chirp 3 model notes (word timestamps, confidence caveat) —
  https://docs.cloud.google.com/speech-to-text/docs/models/chirp-3
* Azure Speech language and voice support —
  https://learn.microsoft.com/azure/ai-services/speech-service/language-support
* Deepgram models and languages overview —
  https://developers.deepgram.com/docs/models-languages-overview
* Deepgram changelog, 2026-11-16 (36 monolingual languages incl. Amharic) —
  https://developers.deepgram.com/changelog/2026/11/16
* OpenAI file transcription guide (gpt-transcribe, deprecations) —
  https://developers.openai.com/api/docs/guides/speech-to-text
* OpenAI create transcription reference (timestamp granularities) —
  https://developers.openai.com/api/reference/resources/audio/subresources/transcriptions/methods/create/
* AssemblyAI supported languages (accuracy bands) —
  https://www.assemblyai.com/docs/pre-recorded-audio/supported-languages
* Common Voice dataset cards (licences, per-language sizes) —
  https://commonvoice.mozilla.org/datasets
* FLEURS dataset card (102 languages, CC BY 4.0) —
  https://huggingface.co/datasets/google/fleurs
* Addis AI npm package (vendor claim, unverified) —
  https://www.npmjs.com/package/addisai
