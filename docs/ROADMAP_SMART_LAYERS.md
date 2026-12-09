# VeloxPass — Smart Layers Roadmap (after Payment Truth)

> **Rule of this document.** The product is one thing: **an automatic ticket-buying system**
> (sniper: watch → lock a hold → pay → ticket). Every smart feature below is an *optional layer on top*
> of that loop. None of them may change the core contract:
>
> 1. a task only becomes `Completed` when the **bank** confirmed the payment;
> 2. the sniper never charges after an explicit Stop;
> 3. nothing is added that makes the app *not* buy a ticket when it should.
>
> If a feature cannot be added without touching those three rules, it is designed as a **separate
> module behind a flag**, never patched into the payment path.

---

<<<<<<< HEAD
## 0. Where we are (status after PR #134)
=======
## 0. Where we are (status after PR #133)
>>>>>>> origin/main

| Area | State |
|---|---|
| Payment truth (bank-confirmed only) | ✅ merged-ready |
| Cancel-before-charge guard | ✅ |
| UI for an unconfirmed (`Paying`) task | ✅ banner + "continue 3DS" + reconcile on resume |
| Android 14 foreground service | ✅ `ServiceCompat` + `DATA_SYNC` |
| Rust CI (fmt, clippy `-D warnings`, tests) | ✅ green |
| APK assemble (debug/release) + Kotlin unit tests | ✅ green |
| Guardian checks (architecture, detekt, cargo-audit, CodeQL) | ✅ |
| A1 payment recovery sweep (10-min ticker + service nudge) | ✅ merged (#121) |
| C1 sanity gate before charging (budget/date/window/seats) | ✅ merged (#122) |
| A2 idempotent task creation (content hash + schema v2) | ✅ merged (#124) |
| A3 hold-lease sweep (expired unpaid holds released) | ✅ merged (#129) |

Everything below is **additive**. Each item is an independent PR (issue → PR → green CI → squash merge),
so a rejected idea never blocks the others.

---

## Guiding principle: "smart" means *knowing when not to act*

For a ticket sniper, the most valuable intelligence is **not** "buy faster at any cost". It is:

* **refusing to book the wrong thing** (wrong date, wrong passenger, bad fare) — money saved;
* **refusing to burn the IP/account** before the seats actually open — capacity preserved;
* **finishing a payment the bank already accepted** — money already spent, ticket saved.

That ordering is the priority of this roadmap: **correctness > recovery > timing > convenience**.

---

## Phase A — Trust & recovery (no new concepts, closes real holes)

### A1. Payment recovery sweep (already 80 % built, needs a scheduler)
**Now:** a `Paying` task reconciles on app resume / service wake / monitor open.
**Smart addition:** a **deterministic recovery sweep** on every service start and every 10 min while the
service runs: list tasks in `Paying`, reconcile oldest-first, stop at the first `RateLimited`.
**Why it matters:** a payment the bank accepted while the phone was asleep is money already gone.
This is the single highest-value "smart" behaviour in the app.
**Guardrails:** reuses `reconcile_task_payment` only — no new payment path; 20 s per-task gap; never
charges, only asks the bank.
**Size:** S (1 file + 2 tests). **Risk:** none (read-only against the bank).

### A2. Idempotent task submission
`TaskBuilderViewModel.submitTask` can double-create a task on a fast double tap.
**Smart addition:** a content hash (`config + dates + passengers`) that the repository rejects for 10 s
with the *existing* task returned instead.
**Size:** S. **Risk:** low (domain-level, no UI change).

### A3. Cancel that never orphans a hold
`engine_async` cancel path can leave a hold alive (inventory blocked, not paid).
**Smart addition:** a **hold-lease registry** — every `BookingHold` gets `expires_at`; a sweep releases
expired holds through `cancel_booking`.
**Size:** M. **Risk:** low; it only *releases* inventory.

### A4. OTP routing by task
`OtpCaptureBus` waits on a global channel with a placeholder id `999_999L`.
**Smart addition:** keyed waiters (`taskId → waiter`), plus "this OTP belongs to task 7" in the
notification text.
**Status:** ✅ shipped in PR #133 — `routeBankOtp` (named task → only waiter → oldest waiter),
`T-<id>` reference in the quick-reply notification, and a no-fallback `deliverForTest` guard.
**Size:** S/M. **Risk:** medium (touches the OTP path → must keep the current single-task behaviour as a
fallback).

---

## Phase B — Timing intelligence (the "sniper" itself)

### B1. **Release burst lane** (highest product value)
**Problem:** `NORMAL_MIN_GAP_MS = 1400` + jitter means the app cannot poll faster than ~1 request/1.5 s.
Railway releases seats at a known moment (00:00 local, or a stated sale window).
**Smart addition:** a **third lane** `RequestPriority::Burst`:
* enabled only inside a window (`release_at ± 20 s`), configured per task;
* spacing 250–400 ms with jitter, **hard-capped** at *N* requests per window (e.g. 20);
* **auto-disarms** on the first `429` (falls back to the existing cooldown ladder), on first success, or
  when the window closes;
* never used for payment calls (`High` lane stays untouched).
**Why it is safe:** it is a *scheduling* change, not a payment change; the governor's 429 ladder is reused
as the safety net.
**Size:** M (governor + tests). **Risk:** medium — must be flag-gated and off by default until measured.
**Acceptance:** a simulation test proves `Burst` never issues more than *N* calls and always yields to a
`429` cooldown.
**Status:** ✅ shipped in PR #132 as `acquire_polling()` + `infra_http::burst_lane`, **flag off by default**;
nothing arms a window yet. Remaining step: arm/disarm from the task's release time. See `docs/ROADMAP_SMART_LAYERS.md`.

### B2. Adaptive poll pacing
Instead of a constant 1.4 s, poll faster right after "sold out" flips and slower after repeated identical
payloads (hash of the response). Cap: never faster than the burst lane allows.
**Size:** M. **Risk:** medium (must be measurable; ship behind a flag with a log line per decision).

### B3. Seat-release predictor (informational only)
From the last 30 days of user-local history, estimate "seats typically free up ~2 days before departure".
**Strictly informational:** a hint line on the task card ("usually reopens ~ 23:40"), never an auto-buy
trigger.
**Size:** S. **Risk:** very low (no decision is taken from it).

---

## Phase C — "Don't buy the wrong thing" guards

### C1. Sanity gate before payment
A small pure function run right before `mark_paying`:
* price ≤ `max_total_dirham` (already present) **and** ≤ last-seen price + 15 % unless the user opted in;
* passenger count and identity fields non-empty (already validated at creation, re-checked from the hold);
* departure date inside the requested `travel_dates`;
* arrival/departure time inside `departure_time_min/max`.
On failure: log a localized reason, **release the hold**, task `Failed(reason)` — never charge.
**Why it is smart:** it converts "bought something" into "bought the right thing".
**Size:** S (one pure function + tests). **Risk:** low; it can only *block*, and every block is explained.

### C2. Fare-class explainer
When the chosen fare is the cheapest but has no baggage / no refund, say so in the hold screen
("cheapest · 0 kg baggage").
**Size:** S. **Risk:** none.

### C3. Duplicate-ticket detector
If a task would buy a ticket for a passenger that already has one on the same route/date (local DB),
require an explicit confirmation.
**Size:** S. **Risk:** low (a confirm dialog, not a silent block).

---

## Phase D — Understanding the rail/air sites better (read-only)

### D1. Availability-diff watch
Hash the availability payload; when only *seats* changed, skip re-evaluating the whole offer list.
**Why:** fewer parse errors, less CPU, less traffic. **Size:** M. **Risk:** low (performance only).

### D2. Structural "page changed" alarm
If the ACS/booking page changes shape (no OTP field, new `<form>` layout), log a *diagnostic* entry and
show a single non-blocking notice. The sniper keeps running through the customer fallback that Payment
Truth already provides.
**Size:** S. **Risk:** none.

### D3. Provider health board
Per-lane counters (requests, successes, 429s, median latency, live cooldown) behind
`RateGovernor::health()` → FFI `provider_health()` → `VeloxRepository.providerHealth()`.
**Status:** ✅ merged in PR #131 (#125). Observation only; the sniper takes no decision from it.
**Size:** S. **Risk:** none — it is the measurement that B1/B2 need to be tuned responsibly.

---

## Phase E — Convenience (only after A–D are stable)

| # | Idea | Value | Risk | Size |
|---|---|---|---|---|
| E1 | Quiet hours (no alarm sound, still buys) | sleep | none | S |
| E2 | Ticket wallet export (PDF/QR + offline) | trust | low | M |
| E3 | "Explain this task" (replay the audit log as a 5-step story) | support | none | S |
| E4 | Widget: next departure + task status | daily use | low | M |
| E5 | Multi-passenger profile presets | speed of setup | none | S |

---

## Explicitly **not** doing (protects the product's soul)

* ❌ Auto-buying **outside** the user's configured tasks (no "we found a cheap ticket, we bought it").
* ❌ Turning the payment path into a heuristic ("if the page looks fine, mark it paid") — that is exactly
  the bug that PR #120 removed.
* ❌ Bypassing the bank's 3DS/OTP. The OTP stays a human step; the app only automates *when* it asks.
* ❌ Screen-scraping tricks that need an emulator, a rooted device, or a modified bank app.
* ❌ Any feature that hides from the user that a payment is unconfirmed.
* ❌ Third-party analytics that upload passenger data.

---

## Order of work (each line = one issue → one PR)

Each row is already filed as an issue, in the order below (start from the top).

| Order | Item | Issue | Why now | Size |
|---|---|---|---|---|
| 1 | **A1** payment recovery sweep | #121 ✅ merged | money already paid, ticket at stake | S |
| 2 | **C1** sanity gate | #122 ✅ merged | prevents the worst outcome (wrong ticket) | S |
| 3 | **A2** idempotent submit | #124 ✅ merged | data integrity before new features | S |
| 3b | **A3** hold-lease sweep | #129 ✅ merged | stranded inventory | M |
| 4 | **D3** provider health board | #125 ✅ (PR #131) | measurement before tuning | S |
| 5 | **B1** release burst lane (flag-gated) | #123 ✅ (PR #132) | the actual competitive edge | M |
| 6 | **A4** OTP routing by task | #126 ✅ (PR #133) | needed once >1 task runs | S/M |
<<<<<<< HEAD
| 7 | Reproducible builds (lockfile + wrapper) | #127 ✅ (PR #134) | stability of the build itself | S/M |
=======
| 7 | Reproducible builds (lockfile + wrapper) | #127 | stability of the build itself | S/M |
>>>>>>> origin/main
| 8 | **B2** adaptive pacing (uses D3 data) | — | efficiency | M |
| 9 | **D1/D2** site-drift hardening | — | stability | M/S |
| 10 | **B3, C2, C3, E1–E5** | — | polish | S–M |

**Definition of done for every item** (repo rules, unchanged):
phase-by-phase; design note first; `cargo fmt --check` + `clippy -D warnings` + `cargo test --workspace`
+ `scripts/check_architecture.sh` + detekt + APK assemble green; TK/RU/EN strings when user-facing;
files ≤ ~400 lines; no `unwrap`/`expect`/`panic` in production code, no `!!` in Kotlin.

---

## How each idea stays "non-breaking"

1. **Pure additions live in new modules** (`payment_reconcile`, `sanity_gate`, `burst_lane`, …) with their
   own tests; the payment coordinator only *calls* them.
2. **Behavior changes are flag-gated** (a single `SniperFlags` struct passed from the FFI, default off) and
   logged with one line per decision, so a bad flag is one release away from being turned off remotely.
3. **The truth contract is asserted by tests, not by convention**: `payment_reconcile` tests plus the E2E
   mock bank that only reports `orderStatus == 2` after an accepted OTP.
4. **Every block/refusal is explained to the user** in the task log (localized), so "smart" never means
   "silently did nothing".
