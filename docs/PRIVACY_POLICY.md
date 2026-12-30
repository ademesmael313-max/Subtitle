# Privacy Policy — Qal

**Last updated:** 29 December 2026
**Applies to:** the Qal Android app (package `com.qal.app`), versions 0.7 and later.

This policy describes what Qal does with your data as the software actually
behaves. Every statement here corresponds to code in this repository; where a
behaviour is not yet implemented, this document says so instead of claiming it.

---

## 1. Summary

* **Your video never leaves your device.**
* Only extracted, compressed audio is uploaded, and only when you press
  Transcribe.
* That audio is deleted from our server as soon as the transcript is ready.
* Transcripts are deleted after **30 days**.
* Your captions, edits and exports are stored on your device.
* We do not sell your data, and we do not use your media to train models.

## 2. What stays on your device

The following never leave your phone:

* The video you import, and any exported MP4 you produce.
* Captions you type or edit, caption styling, brand presets, and project settings.
* Your glossary entries.
* Cached transcripts and captions, once transcription has completed.

Editing, styling and re-exporting are always free and always work offline,
precisely because they never need the server.

## 3. What is uploaded, and when

**Only when you press Transcribe.** Nothing is uploaded at import time, while you
edit, or while you export.

What is uploaded:

* **Compressed audio only** — mono, 16 kHz, AAC, roughly 64 kbps. The app shows
  you the size before it starts, and refuses to upload more than 25 MB in one
  job.
* **The languages you chose** (spoken and caption language), plus the audio's
  duration, so the server can quote a price and route the work.

What is **not** uploaded:

* The video file, its frames, or any still image from it.
* Your name, phone number, contacts, or location.
* Your device's advertising identifier.

## 4. How long we keep it

| Data | Where | Retention |
|---|---|---|
| Compressed audio you uploaded | Our server | **Deleted immediately** when the transcript is complete — on success, on failure, and on cancellation |
| Audio from a job that was interrupted | Our server | Removed by a cleanup pass within 24 hours |
| Transcripts and captions | Our server | **30 days**, then deleted |
| Your projects, edits and exports | Your device | Until you delete them |
| Credit and payment records | Our server | Kept as required for financial records; contains no transcripts and no media |

Deletion is enforced in code, not left to a manual process. The audio file is
removed on every terminal path of a job, and a sweeper runs at server start to
clear anything orphaned by a crash.

## 5. Processors we share data with

Audio and text are processed by third-party speech-to-text and translation
providers so the app can work. They receive only what is needed for that job:
the audio, or the text of your captions.

Provider selection is per language and is configured on the server, never in the
app, so we can change providers without shipping a new version. Your provider
keys are held only on the server and are never present in the app.

**We require, contractually, that providers do not retain your content and do not
use it to train their models.** Before launch we will publish the current list of
providers per language here. This list is not yet finalised: see "Not yet
verified" below.

## 6. What we never log

Operational logs must never become a copy of your work. The server strips
anything resembling a file path or long text from every log record before it is
written, and the pipeline logs only lengths and hashes — never transcript text
and never audio.

## 7. Crash reports

Crash reporting collects the technical state of the app at the moment it failed:
the exception type and stack trace, the app version, the Android version, and
device model.

**Crash reports never include your transcripts, your captions, or your media.**

## 8. Deleting your data

You can delete your data at any time from **Me → Delete my data**, which removes
your jobs, captions, uploaded audio and cost records from our servers immediately.

One thing is deliberately retained: the **credit ledger**, which records what you
purchased and consumed. It contains no transcripts and no media, and keeping it
is what allows a paid credit balance to be reconstructed. If you want it removed
as well, contact us and we will do so, understanding that any unused credits will
then be unrecoverable.

Deleting the app also removes everything stored on your device.

## 9. Payments

Qal is free to download. Credits are purchased for transcription and translation;
editing, styling and exporting are always free.

Payments are handled by Google Play Billing where available, and by Chapa in
regions where Play Billing is unavailable. Qal does not receive or store your card
number. The payment provider handles the transaction and confirms it to us by
signed webhook.

## 10. Children

Qal is not directed at children under 13, and we do not knowingly collect their
data. If you believe a child has used Qal, contact us and we will delete the
associated data.

## 11. Changes to this policy

If this policy changes in a way that affects your data, the app will show the
updated policy before it takes effect. The date at the top of this page always
shows the current version.

## 12. Contact

<!-- TODO(launch): replace with the real support address before publishing. -->
support@qal.example

---

## Not yet verified

This section exists because the requirements for this phase say nothing may be
called done without evidence. The following are **not** established at the time of
writing, and this policy should not be published until they are:

* **The provider list in section 5 is not finalised.** No speech-to-text or
  translation provider has actually been called against launch-language audio in
  this build; the routing table currently points at a dry-run provider. Provider
  names and their data-handling terms must be confirmed before this document is
  published.
* **"Do not use it to train their models" is a contractual claim, not a verified
  one.** It must be checked against each provider's actual terms, and any provider
  whose terms do not support it must be removed from routing rather than
  described loosely here.
* **The 30-day transcript retention is enforced by the retention sweeper**, which
  is exercised in tests but has not been observed running against a live database
  over a 30-day window.
* **Crash reporting is not yet integrated.** Section 7 describes what will be
  collected; until the SDK is wired in and its payload inspected on a device,
  treat it as a design statement rather than a current behaviour.
* **The support address is a placeholder.**
