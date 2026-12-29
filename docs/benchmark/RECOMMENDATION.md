# Provisional provider recommendation

> **PROVISIONAL — no clips have been scored.** Nothing here is a measurement.
> These picks come from documented language coverage and feature fit, and they
> are expected to change once `clips/` contains real audio and the harness has
> produced per-clip numbers. The harness's own output (`qalbench recommend`) is
> the only recommendation that counts as a decision, and it reports
> *insufficient evidence* until the gates are met.

## Provisional picks

| Language | Provisional first choice | Challenger | Why (documented, not measured) |
| --- | --- | --- | --- |
| Amharic | **Addis AI Scribe** | Google Chirp, ElevenLabs Scribe | Only vendor with a native Amharic model plus Oromo and Tigrinya in the same stack. Caveat: no punctuation and no confidence, both of which the editor needs |
| Afaan Oromo | **Addis AI Scribe** | Google Chirp (`om-ET`) | Two documented candidates. Addis reports 21.1 % WER on live Oromo in its own test, which is a warning, not a disqualification |
| Tigrinya | **Addis AI Scribe** | none | Single documented candidate. This is a dependency risk, not a preference |
| Somali | **ElevenLabs Scribe** | Google Chirp (`so-SO`, unverified) | ElevenLabs documents Somali; Google's support is listed but unverified |
| English | **ElevenLabs Scribe** | Google Chirp, Addis | All three document English; Scribe is the strongest documented general model and is already in the stack for Somali |

## What would change each pick

* **Amharic** — if Addis's missing punctuation forces a punctuation pass before
  translation, or if its lack of confidence makes the heatmap impossible without
  a second provider, Google Chirp (punctuation + confidence + timestamps) or
  ElevenLabs Scribe (punctuation + timestamps) becomes the better product fit
  even at lower raw accuracy.
* **Afaan Oromo** — if Google `om-ET` beats Addis on WER by more than 2 points,
  the decision rule picks Google; if they are within 2 points, median timing
  decides, then cost. Addis's character pricing makes Oromo roughly twice as
  expensive per minute as Amharic.
* **Tigrinya** — if Addis fails any gate (timing > 300 ms median, no word
  timestamps, unverified contract), there is **no** fallback provider. The
  options become a fine-tuned open model hosted by our backend, or shipping
  without Tigrinya captions.
* **Somali** — if Google `so-SO` is confirmed and scores better, the rule picks
  Google; if Scribe's price is not added to `cost.py`, Scribe is blocked by the
  price gate and cannot win.
* **English** — English is the control language. A provider that loses badly on
  English is unlikely to be trustworthy on the others.

## How to turn this into a decision

```bash
cd benchmark
python3 -m qalbench manifest-from-clips --clips clips --out data/manifest.json \
    --license "Written consent" --source "Creator set v1"
python3 -m qalbench run --manifest data/manifest.json --out results --candidates phase1
python3 -m qalbench report --manifest data/manifest.json --out results --with-recommendation
python3 -m qalbench recommend --manifest data/manifest.json --out results --fail-on-insufficient
```

The output is authoritative; this document is not.
