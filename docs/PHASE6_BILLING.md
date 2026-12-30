# Phase 6 — credits, subscription and payments

An append-only credit ledger, server-defined products, and one payment interface
with two implementations: Chapa (works for Ethiopia) and Google Play Billing
(implemented, and **not usable** by an Ethiopian merchant).

> ## What ran
>
> * `PYTHONPATH=. python3 -m unittest discover -s tests -t .` → **126 tests, all passing** (77 from phase 5, 49 new).
> * A **live sandbox purchase over HTTP**: catalogue → checkout → verify → credited once → replay credited nothing → balance 0 → 10 → 8 after a job → payment history.
> * Play Billing was asked for a checkout and **refused**, with the Ethiopia reason.
>
> ## What did not run
>
> * **No real Chapa payment.** No merchant account, no keys, no network route to `api.chapa.global`. The `SandboxProvider` stands in for it.
> * **No Telebirr payment at all** — the adapter is not written (see below).
> * **No Google Play purchase** — impossible for this merchant, by policy, not by effort.
> * No Android code compiled (no JDK/SDK).

## Before coding: what each build may use

### Google Play — blocked for an Ethiopian merchant

Fetched from Google's own table today
([Supported locations for developer and merchant registration](https://support.google.com/googleplay/android-developer/answer/9306917)):

| | Ethiopia |
|---|---|
| Supports Google Play **developer** registration | ✔ |
| Supports **merchant** registration | **✘** |
| Developer default currency | **☆** (location does not support merchants) |

Ethiopia is also **absent from Google's wire-transfer payout list**
([Wire transfer payouts](https://support.google.com/googleplay/android-developer/answer/2700656)).

Consequences, stated plainly:

* A Play build published from an **Ethiopian** payments profile **cannot sell in-app products or subscriptions** through Play Billing, and **cannot be paid** for them.
* Google's **alternative billing** programme (Payments policy §8) does not help: it is limited to eligible countries — the EEA, India, Indonesia, Japan, Brazil and South Africa. Ethiopia is not among them.
* Developer registration is unaffected: the app can be **published free** from Ethiopia.

So `PlayBillingBridge` and `PlayBillingProvider` exist and are complete enough to switch on, but report `available = false` with that reason, and the UI offers Chapa instead. **Offering a purchase that cannot be fulfilled is worse than not offering it.**

### Chapa — the working path

From Chapa's own docs ([API v2 quick start](https://docs.chapa.global/docs/v2/getting-started), [webhook overview](https://docs.chapa.global/docs/v2/integrations/webhooks)):

| | |
|---|---|
| Merchant registration | Self-service at `dashboard.chapa.global`; test and live keys are separate |
| Currency | ETB (also USD, UGX, DJF) |
| Flow | Hosted checkout: `POST /v2/payments/hosted` → `checkout_url` |
| Amounts | **Integer cents**, minimum 100 |
| Reference | `merchant_reference`, **max 20 characters** |
| Idempotency | `Idempotency-Key` header **required** on payment operations |
| Verification | `GET /v2/payments/{reference}/verify` — a redirect or webhook is **not** proof |
| Webhook auth | `x-chapa-signature` = `HMAC-SHA256(webhook_secret, raw_body)`, lowercase hex, **constant-time**, checked against the exact bytes **before parsing** |
| Duplicates | Chapa may deliver the same event more than once — dedupe required |
| Fees | 1.5% per transaction, **minimum 5 ETB** |
| Settlement | T+1 advertised, T+2 in practice; minimum payout 500 ETB |
| Refunds | Full and partial, programmatic |
| **Subscriptions** | **Not supported.** Chapa has no saved-payment-method or scheduled-charge API |

That last row is a real constraint on the monthly plan: **the plan cannot auto-renew through Chapa.** It has to be implemented as a recurring manual purchase (the user buys "next month" each period) or through a provider that supports it. This is implemented as a manual renewal and stated in the UI.

### Telebirr — documented, not integrated

From Ethio Telecom and community documentation:

| | |
|---|---|
| Onboarding | **Manual.** Register at `developer.ethiotelecom.et`, then visit the Telebirr office with an integration proposal; approval adds you to a support group |
| Credentials | Merchant short code → **public key issued out of band**, not in the portal |
| Auth | OAuth 2.0 client credentials; tokens expire in 3600 s (v3.2) / 60 min (fabric) |
| Signing | RSA-PSS for order creation; HMAC-SHA256 on webhooks |
| Test environment | Separate testbed credentials; test MSISDN `251911000000` |
| Constraints | Notify URL must be HTTPS and **IP-whitelisted**; order IDs alphanumeric only |
| Fees | **Not published** — could not verify |

### What I could not verify

* **Telebirr's official API v3.2 reference** — the portal requires an approved merchant account to read it; everything above comes from third-party and community sources.
* **Telebirr fees and settlement terms** — not published anywhere I could reach.
* **Chapa's subscription support** — the official docs list no subscriptions or recurring-billing API, and a third-party integration guide states explicitly that Chapa has none. I am treating "no subscriptions" as confirmed by absence of documentation, which is weaker than a positive statement.
* **Whether an Ethiopian business may register a Play merchant profile in a supported country** — that needs a legitimate presence there, which is a legal question, not a technical one.
* **Google's policy as it will be at launch** — the table is current as of today and Google expands it periodically.

## Accounts and ledger

**Sign-in.** Phone or Google sign-in; a sample project works without signing in. The ledger keys on a `user_id`, so a signed-out user gets a device-local id and their credits stay on that device until they sign in. (Account linking is the one piece here that is a stub — see Incomplete.)

**Append-only ledger.** `ledger_entries` is insert-only. **The balance is derived by summing it and is never stored.** The app never sets a balance; it asks for one. That single decision is what makes the system auditable: if a balance is wrong, the entries that produced it are wrong and they are all still there.

**Buckets and spend order.** Three buckets, because they expire differently:

| Bucket | Expiry | Spent |
|---|---|---|
| `trial` | 7 days after grant | **first** |
| `plan` | end of the billing period | second |
| `topup` | 12 months after purchase | last |

Spend order is **earliest expiry first**, which minimises what the user loses. The order is shown in the balance card, not hidden.

**One credit = one started minute of transcription.** "Started" is deliberate: a 5-second clip costs a credit, because the provider is called and bills for it. Rounding up is the only rule that cannot be gamed by splitting a clip into many tiny jobs.

**Reserve → charge → release**, each idempotent:

| Moment | Operation | Effect |
|---|---|---|
| job start | `reserve` | credits **held**, not spent; job fails with `insufficient_credits` if it cannot pay, **before any provider is called** |
| job success | `charge` | the hold becomes a debit, once, keyed on the job id |
| job failure / cancel | `release` | the hold is returned |

**Free trial credits with abuse limits.** One grant per user **and** one per verified phone number (stored as a hash, never the number). A reinstall does not earn a second trial.

## Selling

* **Top-up packs and a monthly plan**, with prices and products served by the server (`/v1/catalog`). A hardcoded price in the app is a price that drifts from what the server charges.
* **One payment interface**, two implementations. `PaymentProvider` has `create_checkout`, `verify` and `verify_webhook`; Chapa and Play Billing both satisfy it, and a sandbox provider makes the whole flow testable offline.
* **Every purchase is verified on the server.** The client's success screen is ignored. The server calls the provider's verify endpoint before crediting anything.
* **Webhooks are a signal, never proof.** Authenticated on raw bytes, deduplicated by event hash, and applied through a **forward-only state machine**: a late `pending` after `succeeded` is a no-op; `refunded` after `succeeded` is the one transition that moves money backwards and is handled explicitly.
* **Restore** re-verifies the references the client remembers and credits nothing twice.
* **Transaction history** is a readable list from the server.

## Experience

* Balance on **Me** and before each job, with the bucket breakdown and what expires.
* A **low-credit sheet** that keeps the user's work: it offers a top-up and a way back to editing, because editing, restyling and re-exporting are free even at zero balance.
* A **receipt for every outcome** — succeeded, pending, refunded, failed — in English and Amharic.

## Setup

```bash
cd backend
export QAL_TOKEN_SECRET="..."              # existing
export CHAPA_SECRET_KEY="CHASECK_TEST-..."  # test key first
export CHAPA_WEBHOOK_SECRET="..."           # the secret hash you set in the dashboard
# Optional, only with a merchant profile in a supported country:
export QAL_PLAY_BILLING=1
export QAL_PLAY_SERVICE_ACCOUNT=/path/to/service-account.json
export QAL_PLAY_PACKAGE=com.qal.app

python3 -m qalapi.server --port 8080
```

In the Chapa dashboard: **Settings → API Keys** for the keys, **Settings → Webhooks** for the URL (`https://<host>/v1/webhooks/chapa`) and the secret hash. Test mode moves no money.

**Before production:**

1. Complete Chapa merchant KYC and switch to live keys. The minimum 5 ETB fee makes small packs expensive — see the margin table.
2. Decide how the monthly plan renews. Chapa cannot do it automatically.
3. Replace `DevTokenProvider` with real phone/Google sign-in and link device-local credits.
4. Move the job queue out of the in-process thread pool before running more than one process.

## Margin table

Cost per started minute, against the two prices currently in the catalogue.
**Provider costs are phase-1 price cards, not invoices.** The ETB/USD conversion is
an assumption at **125 ETB per USD** and is the largest single source of error here.
Server cost is storage and bandwidth for a ~1.4 MB upload, estimated at 0.01 ETB/min.

Prices: top-up pack **3.50 ETB** per credit; monthly plan **2.50 ETB** per credit.

| Language | Provider | Cost/min | Top-up price | Margin | Margin % | Plan price | Margin | Margin % |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| Amharic | Addis | 1.41 | 3.50 | +2.09 | 60% | 2.50 | +1.09 | 44% |
| Tigrinya | Addis | 1.41 | 3.50 | +2.09 | 60% | 2.50 | +1.09 | 44% |
| **Oromo** | Addis | **2.81** | 3.50 | +0.69 | **20%** | 2.50 | **−0.31** | **−12%** |
| Somali | ElevenLabs | 0.47 | 3.50 | +3.03 | 87% | 2.50 | +2.03 | 81% |
| English | ElevenLabs | 0.47 | 3.50 | +3.03 | 87% | 2.50 | +2.03 | 81% |
| any (fallback) | Google | 2.01 | 3.50 | +1.49 | 43% | 2.50 | +0.49 | 20% |

**Two findings worth acting on:**

1. **Oromo loses money on the monthly plan.** Addis charges roughly twice as much for Latin-script output, so Oromo costs 2.81 ETB/min against a 2.50 ETB plan price. Either the plan price rises, or Oromo is priced per language.
2. **Chapa's 5 ETB minimum fee is 14.3% of a 35 ETB top-up.** Small packs are expensive to sell: the fee is 0.50 ETB per credit on `topup_10` but 0.04 ETB per credit on the monthly plan. The smallest pack should probably go.

## Incomplete / assumed

| Item | Status |
|---|---|
| **No real Chapa payment** | no merchant account, no keys, no network route |
| **No Telebirr adapter** | onboarding is manual and out-of-band; cannot be verified without an account |
| **No Play Billing purchase** | impossible for an Ethiopian merchant, by policy |
| **Monthly plan renewal** | manual only — Chapa has no recurring billing |
| Account linking | device-local credits do not merge on sign-in |
| Sign-in | `DevTokenProvider` still mints a per-install token |
| Android code | written, **not compiled** |
| Tax, receipts, invoicing | not implemented; Ethiopian tax treatment not researched |
| Chargebacks / disputes | not modelled |
| FX | fixed at 125 ETB/USD; no rate source |
| Provider costs | phase-1 price cards, not invoices |
| Job queue | in-process thread pool; not horizontally scalable |

## Verify

```bash
cd backend
PYTHONPATH=. python3 -m unittest discover -s tests -t .     # 126 tests
python3 -m qalapi.server --port 8080
```
