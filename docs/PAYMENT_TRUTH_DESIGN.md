# Payment Truth Layer — Design & Decisions (2026-12-08)

> Companion to `docs/CODE_REVIEW_2026-12-08.md`. This file records **what the re-audit proved**,
> **what was changed**, and the **two product decisions** requested in the follow-up message.

---

## 1. Re-audit: is `Redirected` always an intermediate step?

**Answer: yes — it is an intermediate step in every code path that produces it.** Evidence:

| Producer | Line (before) | What actually happened | Was "Completed" safe? |
|---|---|---|---|
| `gateway.rs` `submit_card_payment` | 244 | `orderStatus == 2` → **already paid**, `target_url = redirect.unwrap_or_default()` → may be `""` | ⚠️ safe state, but returned a possibly empty URL |
| `gateway.rs` `submit_card_payment` | 249 | session `redirect` **before** any charge request → "go to the bank page" | ❌ **no** |
| `gateway.rs` `submit_card_payment` | 332 | `processform.do` returned `redirect` → 3DS/receipt hop | ❌ **no** |
| `acs_flow.rs` `run_acs_challenge` | 106 | `AcsParsedPage::Completed` = **HTML with no `<form>`** — page simply not parseable | ❌ **no** (weakest signal in the system) |
| `acs_flow.rs` `post_acs_otp` | 156 | Left ACS host + no `<form>` → **guessed** success | ❌ **no** |
| `acs_flow.rs` `post_acs_otp` | 218 | same "no form" fallback | ❌ **no** |

So the user's hypothesis was correct — and it exposed a **worse** defect than §3.1 of the review:

> `three_ds.rs::parse_acs_html_with_mode` returns `AcsParsedPage::Completed` when the ACS HTML contains
> **no form at all**. `post_acs_otp` treated that as `PaymentOutcome::Completed`, and
> `payment_coordinator` then called `mark_completed()` → "Ticket purchased" alarm + notification.
> A blank/error/expired ACS page is enough to fake a sale.

Additionally `TurkmenBankGateway::get_session_info` computed:
```rust
is_paid = status.order_status == Some(2) || status.redirect.is_some()
```
i.e. **any redirect URL counted as "paid"** — which also made the crash-recovery pre-check skip the
charge and mark the task `Completed` (the "AlreadyPaid" test passed because the fake returned a real paid flag).

### Verdict
The bug was **not** "Redirected exists"; it was that **three different meanings shared one variant**, and
that the *fallback* enum (`AcsParsedPage::Completed`) shared a name with *success*. Both are fixed.

---

## 2. What changed (implementation)

### Rust — domain
* `PaymentOutcome` now documents the contract and exposes helpers:
  `is_verified_paid()` (only `Completed`), `customer_action_url()`.
* `PaymentSessionInfo` gained `redirect_url: Option<String>`; `is_paid` is now **strictly**
  `orderStatus == 2`.

### Rust — payment_gateway
* `get_session_info`: `is_paid = order_status == Some(2)`; a redirect alone is never "paid".
* `submit_card_payment`: `orderStatus == 2` → `Completed` (idempotent, no second charge);
  pre-charge `redirect` → `Redirected` (customer action).
* `AcsParsedPage::Completed` **renamed** to `NoActionablePage { html }` — the name was the bug.
  It now maps to `AcsFallbackRequired` (customer opens the real bank page), never to success.
* `post_acs_otp`: leaving the ACS host without a form → `Redirected { final_url }` (reconciled later),
  not `Completed`.

### Rust — application (new `payment_reconcile` module)
* `PaymentReconcile { NotPayable, Pending{remaining_secs,resume_url}, Paid, Expired }`
* `classify_session(&PaymentSessionInfo)` — pure, unit-tested decision table.
* `reconcile_payment(gateway, md_order, locale)` — one place that asks the bank.
* `apply_reconcile_result` / `reconcile_task_payment` — idempotent persistence
  (`Paid → Completed`, `Expired|NotPayable → Failed("payment not confirmed…")`, `Pending → stays Paying`).
* `payment_coordinator::finalize_hold_payment`:
  * `Completed` → `TaskOutcome::Completed` (unchanged).
  * `Redirected` / `AcsFallbackRequired` → **`settle_redirect()`**: up to 2 `get_session_info` polls
    (500 ms apart). Only a real confirmation completes; otherwise
    `TaskOutcome::AcsFallbackPending` + a localized warning log ("ticket NOT marked as bought").
  * Expired/non-payable → `DomainError::PaymentExpired` (task ends `Failed`, not `Completed`).
* `sniper_matcher`: cancel-token check **between** `mark_booking_locked` and charging; on cancel the hold is
  released (`provider.cancel_booking`) and the task is cancelled — no money after an explicit Stop.
* New trilingual log lines in `sniper_logs.rs`.

### Rust — FFI
* `FfiPaymentSessionInfo.redirect_url`.
* `FfiPaymentReconcile` enum + `VeloxEngine::reconcile_task_payment(task_id, bank, md_order, locale)`.

### Android
* `PaymentReconcileDomain` (mirrors Rust) + `PaymentSessionInfoDomain.redirectUrl`.
* `VeloxRepository.reconcileTaskPayment(...)`.
* `CheckoutViewModel.refreshPaymentStatus()` → reconcile; new state `awaitingBankConfirmation`
  (+ `paymentHint`). `Redirected`/`AcsFallback` no longer imply success.
* `CheckoutScreen`: hold is attached **synchronously** in composition (prevents a no-op first reconcile),
  plus a neutral "bank has not confirmed" banner with **Continue 3DS** / **Verify**.
* `TasksMonitorViewModel.reconcilePendingPayments()` on open; `MonitorTaskCard` shows
  **"CONTINUE · FINISH 3DS"** for `PAYING` tasks (previously a dead end).
* `MainViewModel.onAppForegrounded()` + `MainActivity.onResume()` — coming back from the bank page
  reconciles; `SniperForegroundService` reconciles on every `onStartCommand`.
* Anti-storm guard: max one reconcile per task per 20 s.
* **Android 14 fix:** `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_DATA_SYNC)`
  (the old unconditional `startForeground(id, notif)` throws `MissingForegroundServiceTypeException`
  on API 34+ and kills the sniper before `00:00`).
* New strings in **all three** locales (`values`, `values-ru`, `values-tk` — 451 keys each, parity kept).

### Tests
* `crates/application/src/payment_reconcile.rs` — 5 unit tests (redirect ≠ paid, blank URL, expiry, status map).
* `crates/application/tests/payment_otp_retry_test.rs` — 4 scenario tests:
  `acs_fallback_never_marks_task_completed`, `redirect_outcome_is_pending_and_keeps_action_url`,
  `reconcile_marks_completed_only_when_bank_confirms`, `reconcile_leaves_task_paying_when_bank_is_silent`.

---

## 3. Decision — cancel during 3DS (user's question #3)

**Recommendation implemented: warn first, release the hold, never charge after Stop.**

Why not "just warn": if the user pressed Stop, charging anyway creates a *paid ticket the user tried to
cancel* — the worst possible support case (money taken, no consent). Why not "release silently": a silent
release can lose a seat the user actually wanted.

So the sequence is:
1. Stop while the sniper is *polling/evaluating* → task cancelled, nothing held.
2. Stop **after a hold exists but before charging** → `cancel_booking(hold)` (inventory freed),
   log `"Cancelled before charge: hold released, no money taken"`, task `Cancelled`.
3. Stop **while 3DS OTP is awaited** → the OTP wait is aborted via `OtpCaptureBus.cancelTaskWaiter`
   (already existing) and the task ends `Cancelled`; a payment that the bank nevertheless completes
   is caught later by reconcile (`Paying → Completed`), so nothing is lost silently.
4. UI keeps a **"CONTINUE · FINISH 3DS"** action for any `Paying` task, so a cancel is never a trap:
   the user can always come back and finish.

That is: **no charge without intent, no silent loss, always a way back.**

---

## 4. Decision — airline API key in source (user's question #4)

**Recommendation: keep it in source, but make it *rotatable* and *documented* — not "hidden".**

Reasoning:
* `api_login = "android"` / `api_secret = "HayG](bk3%6,rEdA"` are **the airline's own Android client
  credentials** (extracted from their APK), not user secrets and not our infrastructure secret.
  They are shared by every copy of the airline app in the wild.
* Moving them to a build-time environment variable gives **no security**: the value still ships inside
  the APK and is recoverable in minutes. It only adds a way for the build to silently produce a broken app.
* What *does* matter: (a) they must be changeable without touching business code, (b) every place that
  uses them must be visible, (c) if the airline rotates them, the fix must be a one-line change.

So the chosen design:
1. Keep `AviationConfig::default()` as the **single source** (already true) with an explicit
   `const AIRLINE_CLIENT_API_KEY_VERSION` marker and a comment block explaining provenance + rotation.
2. Allow an **optional override** at runtime via `VELOX_AIR_API_SECRET` env/config for power users and
   for the day the airline rotates the key — without a rebuild of the Rust logic.
3. Document the rotation procedure (below). If the airline ever starts signing per-device tokens,
   the same seam is where it plugs in.

> If you later decide you *do* want the key out of Git (e.g. to avoid a takedown request), the safe variant
> is: keep the default in source **and** add a `.env`-style override in the build script — never a
> "secret-only" build, because the APK cannot hide it anyway.

### Rotation procedure when the key stops working
1. Symptom: all Air search calls return `401/403` with `Invalid api_token`.
2. Grab the new `ApiKeyHelper.android` from the current airline APK (`vX.Y.Z`).
3. Update `DEFAULT_API_SECRET` + `app_version` + `AIRLINE_CLIENT_API_KEY_VERSION` in
   `crates/provider_aviation/src/config.rs`.
4. Run `cargo test -p velox-provider-aviation` (offline fixture tests catch shape changes).
5. Ship a hotfix. No DB migration, no UI change.

---

## 5. Verification status (important)

This sandbox has **no Rust/Java/Gradle toolchain and no network access to crates.io**, so the change set is
**not compiled here**. Before merge, run locally/CI:

```bash
cargo fmt --all -- --check
cargo clippy --workspace --all-targets -- -D warnings
cargo test --workspace            # includes the 9 new payment-truth tests
bash scripts/check_architecture.sh
cd android && ./gradlew testDebugUnitTest assembleDebug   # UniFFI bindings must be regenerated
```

Why CI must regenerate bindings: the FFI surface changed (`reconcile_task_payment`, `FfiPaymentReconcile`,
`FfiPaymentSessionInfo.redirect_url`) — `scripts/build_android_rust.sh` does this automatically;
Android compilation fails until it runs.

Known follow-ups (deliberately out of scope for this change):
* `docs/CODE_REVIEW_2026-12-08.md` §3.3 (release burst lane vs. 1.4 s spacing) — performance, separate PR.
* `Cargo.lock` / Gradle wrapper / release signing (§3.9) — build reproducibility, separate PR.
* Files >400 lines (the guard now reports `SniperForegroundService.kt` 452, `provider_aviation/tm_endpoints.rs` 516, …).
