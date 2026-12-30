# Closed-beta and release checklist

Status as of 29 December 2026. Items are marked **[x]** only where the work exists
in this repository *and* has been verified. Everything else is unchecked on
purpose — this list is the honest record of what is not ready.

Legend: **[x]** done and evidenced · **[ ]** not done · **[!]** blocked, cannot be
done in this environment.

---

## 1. Build

- [x] Release build type enables shrinking and resource shrinking (`isMinifyEnabled`, `isShrinkResources`)
- [x] ProGuard rules written for the libraries actually used (Hilt, `@HiltWorker`, Room, Media3 Transformer, kotlinx.serialization)
- [ ] Signed release AAB built and uploaded to Play Console
- [!] **Shrunk release build has never been compiled or run.** No JDK, Gradle or Android SDK is available here, so the keep rules are reasoned from the libraries in use but unproven. R8 can still break a reflection path that a rule misses — this must be tested on a device before the beta.
- [ ] Release keystore created, backed up, and **not** committed to the repository
- [ ] `versionCode` / `versionName` bumped for the beta (`0.3.0-phase3` is stale and does not reflect phases 4–7)

## 2. Tests

- [x] Backend suite passes: **132 tests** (126 from phase 6 plus 6 new data-deletion tests)
- [x] Phase-7 pure-logic tests written for glossary, confidence ranking and transliteration
- [!] **Android tests have never been compiled or run.** The new tests target only pure logic with no Android dependencies, so they should run, but "should" is not "did".

## 3. Privacy and compliance

- [x] Privacy policy written against the code's actual behaviour (`docs/PRIVACY_POLICY.md`)
- [x] In-app data deletion implemented: `DELETE /v1/me/data`, with tests covering removal, cross-user isolation and idempotency
- [x] Audio deletion enforced on every terminal job path, plus a startup sweeper for orphans
- [x] Log redaction strips paths and long text; pipeline logs only lengths and hashes
- [ ] Privacy policy hosted at a public URL and linked in Play Console
- [ ] Data-safety form completed in Play Console (depends on the provider list being finalised)
- [ ] Crash reporting integrated **and its payload inspected** to confirm no transcripts or media are included
- [ ] Support address in the privacy policy is a placeholder (`support@qal.example`) and must be replaced

## 4. Payments

- [x] Credit ledger with idempotency keys; duplicate charges tested
- [x] Play Billing and Chapa behind provider interfaces; webhook signature verification
- [x] Play provider refuses with the Ethiopia reason (no merchant registration available)
- [ ] Chapa webhook secret provisioned in the production environment
- [ ] **Chapa live-mode purchase tested end to end** (only the sandbox provider has been exercised)
- [!] **Google Play Billing cannot be used from Ethiopia.** Merchant registration is unavailable for Ethiopia, so IAP cannot be enabled while the developer account is registered there. This is a business decision, not a code problem.

## 5. Performance

- [ ] Cold start measured on a low or mid-range phone, before and after
- [ ] Editor open time measured
- [ ] Dropped frames measured
- [ ] Memory measured
- [ ] Export time measured
- [ ] Battery impact measured
- [ ] APK/AAB size measured
- [ ] Baseline profile generated and shipped
- [!] **Every measurement above is blocked.** They require a physical device and a built app. Inventing numbers for this table would be worse than leaving it empty, so it is empty.
- [ ] The phase-1 benchmark harness has never been run (`benchmark/results/` does not exist)

## 6. Languages and content

- [x] Launch languages present in the model: Amharic, Afaan Oromo, Tigrinya, Somali, English
- [x] Server-side per-language routing with fallback
- [!] **No provider has been benchmarked on real audio for any launch language.** The routing table currently points at a dry-run provider. Provider recommendations cannot be made without this.
- [ ] Amharic UI strings reviewed by a native speaker
- [!] **The Amharic store listing is unreviewed**, as stated in `docs/STORE_LISTING.md`
- [ ] Afaan Oromo, Tigrinya and Somali store listings (none written)
- [ ] Transliteration tables validated by a native speaker — this is why `TRANSLITERATION` ships disabled

## 7. Accessibility

- [x] Every screen has a defined empty, loading, error and offline state
- [x] Reduced motion respected in motion tokens and the screens that animate
- [x] Accessibility labels added to the controls that had none; the auto-detect switch is now a single labelled node
- [!] **TalkBack pass not performed** — requires a device
- [!] **Large font scale not checked** — requires a device
- [!] **Both themes not checked on a device**
- [ ] Contrast checked against WCAG AA for both themes

## 8. Acceptance criterion

- [!] **The 90-second import-to-captions criterion cannot be verified.** It needs a device, a real provider and real audio. This is the single most important open item and it is entirely blocked by the environment.

---

## What would unblock the most

1. **A device or emulator** — unblocks sections 5, 7, 8 and the R8 validation in 1.
2. **A JDK, Gradle and the Android SDK** — unblocks compiling anything at all, including the new tests.
3. **Provider credentials for one launch language** — unblocks section 6 and the 90-second criterion, and would let the privacy policy's provider list be written truthfully.
