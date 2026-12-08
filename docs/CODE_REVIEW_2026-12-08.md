# VeloxPass — Deep Repository Analysis & Improvement Backlog

**Date:** 2026-12-08
**Scope:** `main` @ `85dde41` (merged PR #118), branch `arena/b8eb7d06-velox-pass`
**Method:** full source read of all 10 Rust crates (103 `.rs`, ~26.8k LOC) and 11 Android modules (151 `.kt`, ~30k LOC), CI/quality scripts, manifests, Gradle configuration, and the last 15 GitHub Actions runs.

> Sandbox note: this environment has **no Rust/Java/Gradle toolchain**, so nothing was compiled or executed here.
> Findings are static-review based; the "verified" column below comes from the CI evidence (last runs on `main`: **Rust CI, Build Android APK, Clean Code & Architecture Quality, Emulator Smoke — all `success`**).

---

## 1. Executive summary

| Dimension | Grade | Comment |
|---|---|---|
| Architecture (Clean Arch / Hexagonal) | **A−** | Real layering, enforced by grep-guard; `domain` is genuinely I/O-free. |
| Rust engine quality | **A−** | Strict lints, no `unwrap` in prod, cancellation-aware, typed error taxonomy. |
| Payment correctness (**highest risk**) | **C+** | "3DS redirect" is treated as "paid" and there is no post-payment reconciliation. |
| Android MVVM/UDF | **B+** | Clean VMs, but a few 400+ line files and `RunningForegroundService` type gaps. |
| Performance/perf-tuning of the "sniper" | **B** | Global 1.4 s traffic spacing contradicts the 850 ms midnight burst design. |
| Product completeness | **A−** | Rail + Domestic/Intl Air, vault, MRZ, captcha CNN/CRNN, radar, tickets — very broad. |
| Build reproducibility & supply chain | **B−** | No `Cargo.lock`, no Gradle wrapper JAR; release signing falls back to debug. |
| Docs / roadmap accuracy | **B** | Roadmap checkboxes are stale vs. reality (Phase 5 is actually done). |

**Bottom line:** this is an unusually well-structured codebase for its domain. The engineering discipline is real
(the architecture guard script actually catches violations, the domain crate really has zero I/O deps).
The gaps are **not stylistic — they are concentrated in one place: the money path**, plus a handful of
Android lifecycle/i18n details and build reproducibility.

---

## 2. Where the code is genuinely strong (with evidence)

1. **Domain purity is real, not aspirational.**
   `crates/domain/Cargo.toml` depends only on `async-trait, chrono, serde, thiserror` — no `reqwest`, no `rusqlite`,
   no provider types. `scripts/check_architecture.sh` enforces it in CI and fails the build.
2. **Uniform error taxonomy.** `crates/domain/src/error.rs` maps every protocol/HTML/API failure into ~30 typed
   variants with `is_retryable()` / `is_session_expired()`; providers never leak HTTP details upward.
3. **Trigger policy is pure & unit-tested.** `crates/domain/src/policy/trigger.rs` computes the `00:00+05:00`
   Ashgabat release, the `−30 s` pre-warm, and the `−350 ms … +4 s` burst window with zero side effects and
   millisecond tests (`FakeClock`).
4. **Server clock offset with RTT compensation + EWMA.** `infra_http::compute_rtt_compensated_offset_ms`
   handles the 1-second truncation of the HTTP `Date` header — exactly the kind of detail that decides a `00:00` race.
5. **Idempotent payment pre-check.** `application/payment_coordinator.rs` calls `get_session_info(md_order)`
   *before* charging and short-circuits on `is_paid` / `OrderAlreadyPaid`. Crash-recovery resume exists
   (`resume_locked_payment`), and SQLite `recover_stale_tasks()` reconciles `Running/Paying → BookingLocked`.
6. **Two-lane traffic governor.** `infra_http::RateGovernor` separates `High` (checkout/OTP) from `Normal`
   (polling) with shared cooldown atoms — the correct shape for a shared mobile IP.
7. **Search coalescing.** `application/search_coalescer.rs` deduplicates identical in-flight availability
   queries via `watch` channels (JVM-free, no thundering herd between the radar tab and 5 sniper tasks).
8. **Captcha is engineered, not hacked in.** CNN + CRNN + MLP models in assets, per-digit confidence,
   margin, joint confidence, background probability, model consensus and shift stability
   (`CaptchaConfidencePolicy`) — with strict/standard profiles.
9. **Secrets never go to SQLite.** `SecureVault` uses Keystore-backed `EncryptedSharedPreferences`, and on
   failure it **refuses to persist and keeps secrets RAM-only** (`volatileAirPassword`, `volatileRailCookies`) —
   a much better failure mode than plaintext fallback.
10. **Redaction is systemic.** PAN / Bearer / cookie / `mdOrder` / TMPN masking is applied at the service
    event sink before anything reaches UI or logs.
11. **Trilingual parity is actually maintained:** `448` keys in `values`, `values-ru`, `values-tk`
    (designsystem) and `40/40/40` in `:app` — no missing keys.
12. **CI is broad:** rustfmt + `clippy -D warnings` + 121 Rust tests, Detekt, cargo-audit, CodeQL (Rust & Actions),
    KVM emulator smoke, architecture guard.

---

## 3. Risk register (ordered by blast radius)

### P0 — Money path can report a fake "booked & paid"

**3.1 `PaymentOutcome::Redirected` is treated as `Completed`**
`crates/application/src/payment_coordinator.rs:79`

```rust
PaymentOutcome::Completed | PaymentOutcome::Redirected { .. } => {
    repo.mark_completed(task_id).await?;
    sink.on_status_changed(task_id, TaskStatus::Completed);
    return Ok(TaskOutcome::Completed { hold });
}
```

But `Redirected` is produced in three very different situations (`crates/payment_gateway/src/gateway.rs:244,249,332`):
* `session.order_status == Some(2)` → genuine paid, **and** `target_url` may be `""` (`unwrap_or_default()`);
* `session.redirect` present **before** charging → this is "you were sent to the ACS page", not a payment;
* `processform.do` returned `redirect` → same: the browser still must finish 3DS.

`acs_flow.rs:106,218` also emits `Redirected` for "ACS page says done" — which is a *claim by the bank page*,
not a verified `orderStatus`.

**Impact:** a DB row `Completed`, a "Ticket purchased 🎉" alarm + notification
(`SniperForegroundService` fires `TicketAlarmPlayer.startAlarm(isPurchase = true)` on `COMPLETED`),
and the task never reconciles again. If the user abandons the 3DS page, the app confidently says the ticket is bought.

**Fix (small, high value):** split the variant —
`PaymentOutcome::Paid` (verified `orderStatus == 2`, non-empty redirect) vs
`PaymentOutcome::RedirectToAcs { url }` (→ `TaskOutcome::AcsFallbackPending` + status `Paying`).
Then add one reconciliation tick: `get_session_info(md_order)` on app resume / service restart / after
`AcsFallbackWebViewActivity` returns — only `orderStatus == 2` sets `Completed`.

**3.2 The fallback/3DS path has no continuation state**
`TaskOutcome::AcsFallbackPending` (`domain/src/model/task.rs:245`) is emitted, the row stays `Paying`,
and the only consumer is `SniperEventBus.AcsFallback` → `TasksMonitorViewModel.refresh()`
(`android/.../TasksMonitorViewModel.kt:71`). Nothing in the Tasks UI shows the bank URL, and there is no
"resume payment" action for a `Paying` task. After a process kill, the card is safe
(`recover_stale_tasks` → `BookingLocked`), but a live fallback is a dead end for the user.

**Fix:** persist `action_url` with the hold (KV `acs_pending_<taskId>`), show a banner on the task card
("Bankada tassyklanmaly — dowam et"), open `AcsFallbackWebViewActivity`, then reconcile.

### P1 — Sniper performance & safety

**3.3 Global 1.4 s spacing throttles the midnight burst**
`infra_http/src/rate_governor.rs:10-11` — `NORMAL_MIN_GAP_MS = 1400`, jitter `+100..350`.
Meanwhile `policy/trigger.rs` plans an 850 ms burst cadence in `[-350 ms … +4 s]`.
With a single search lane, the planned cadence is unachievable: real spacing ≈ 1.5–1.75 s while the
`−350 ms` early-fire window is consumed by waiting for a slot. Also `MIDNIGHT_BURST_MS = 4000` with
`850 ms` gives ~5 attempts — widening the **seats/classes** dimension or the attempt budget in that
window is the cheapest win available.

**Fix:** a third governor lane `Release` (burst, e.g. 250–400 ms spacing, hard-capped attempts, auto-downgrade
on the first `429`) used only inside `[release − 400 ms, release + 4 s]`; keep `Normal` for everything else.

**3.4 No cancel check between "hold created" and "charge"**
`application/sniper_matcher.rs:335-352` — after `mark_booking_locked` and `on_booking_locked`, the code goes
straight into `finalize_hold_payment` with no `cancel.is_cancelled()` check.
A user pressing Stop exactly while the 3DS prompt appears may still be charged (and the hold is not released).

**Fix:** check the token right before `mark_paying`; on cancel, `provider.cancel_booking(&hold)`, `mark_cancelled`,
and log `"hold released (user cancelled before charge)"`. Never charge after an explicit cancel.

**3.5 `startForeground()` without a service type on Android 14+**
`feature/sniper/.../SniperForegroundService.kt:100,148` call `startForeground(id, notif)`.
Target SDK is 35 and the manifest declares `foregroundServiceType="dataSync"`. On API 34+ the type must be
declared at runtime (`ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_DATA_SYNC)`) or the service
throws `MissingForegroundServiceTypeException`. Also, `dataSync` has a 6-hour/day cap and is a poor fit for a
`23:59:30 → 00:00` sniper — `specialUse` + a documented justification is the more honest type for "user-armed
exact-time task".

**3.6 Success detection is URL-guesswork, not server-verified**
`feature/checkout/.../BankWebViewConfig.kt:19-43` accepts `/finish`, `status=paid`, `payment_status=success`
anywhere in the URL, with no host pinning for the `/finish` branch. It's a *hint*; the source of truth must be
`get_session_info`. Additionally, `resolveSafeHttpsUrl` rewrites **any** relative URL to `https://railway.gov.tm`
(line 13) — wrong origin for Air (`.tm`/`.com`/`.tr`) fallbacks.
And `AcsFallbackWebViewActivity` sets `RESULT_OK` from its "Done" button regardless of success
(lines 90, 142, 161) — the parent currently re-checks the server (fine), but the contract invites misuse.

**Fix:** pass the expected origin into the activity, pin `/finish` to `mpi.gov.tm` + bank hosts, and return
`RESULT_OK` only when `orderStatus == 2` was observed by a reconcile call.

### P2 — Architecture hygiene, build, DX

**3.7 File-size rule is violated but only warned.** 17 files > 400 lines
(`provider_aviation/tm_endpoints.rs` 516, `TaskBuilderViewModel.kt` 502, `TmCaptchaCrnnSolver.kt` 496,
`tm_client.rs` 492, `TmCaptchaCnnSolver.kt` 472, `app_ffi/dto_common.rs` 447, `payment_gateway/gateway.rs` 438 …).
`ARENA.md` says ~350–400 lines and CI emits `::warning` only. Either split them or raise the documented budget
to 500 and make 500 a hard failure — "documented rule that nothing enforces" is the worst option.

**3.8 `VeloxRepository` blocks instead of suspending.** `runTask` / `resumeLockedPayment`
(`core/data/.../VeloxRepository.kt:257,272`) call the async UniFFI functions from `withContext(Dispatchers.IO)`
via the generic `runFfiCatching`, so a long sniper run **occupies an IO thread for hours**.
UniFFI's `async_runtime = "tokio"` returns a real `CompletableFuture` — these two should be `suspend`
bridges (`future.await()`), not `Dispatchers.IO` wrappers.

**3.9 Build reproducibility / supply chain.**
* **No `Cargo.lock`** in git (binary crate → must be committed; CI even runs `cargo generate-lockfile` for audit,
  so the audited graph ≠ the built graph).
* **No `gradlew` / `gradle-wrapper.jar`** — builds rely on `gradle/actions/setup-gradle` (CI) or a local Gradle
  8.13 install; no wrapper checksum pinning, and `docs/RELEASE_CHECKLIST.md` tells the user to run `./gradlew`,
  which does not exist.
* Release builds **silently fall back to debug signing** unless `veloxStrictRelease=true`
  (`app/build.gradle.kts`), and CI's release artifact is therefore debug-signed and uploaded as
  `veloxpass-release-apk`. Rename it or make strict the CI default.
* `AviationConfig::default()` hardcodes `api_login = "android"` / `api_secret = "HayG](bk3%6,rEdA"`
  (`provider_aviation/src/config.rs:8-9`). It's the airline APK's shared key, not a user secret, but it is a
  scraped credential in source — move it behind `option_env!` with a build-time default so it can be rotated
  without a code change.

**3.10 Capture the result of the long-running FFI call.** `runTask` returns `Result<Unit>`; the actual
`FfiTaskOutcome` (`Completed`/`BookingLocked`/`AcsFallbackPending`/`AlertMatched`) is discarded
(`VeloxRepository.kt:261-270`). Forwarding it to the sink would let the monitor show authoritative terminal
state instead of inferring it from a `StatusChanged` event.

**3.11 Roadmap drift.** `docs/MIGRATION_ROADMAP.md` still has all of Phase 5 unchecked and "International
Aviation" unchecked, while `android/feature/*` is fully built and `intl_routing.rs` + `drct_client.rs` +
`tr_client.rs` ship international search. Docs that under-report reality erode the whole "ARENA.md as source of
truth" workflow. Also `README` promises a `backend/` Cloudflare Worker directory that does not exist
(only the remote `LICENSE_ENDPOINT` URL).

**3.12 Testing hole: the money path has 3 Rust tests and 1 Kotlin test.**
`payment_gateway/src` = 1 184 LOC / 3 tests; `infra_sqlite` = 737 LOC / 2 tests.
`payment_coordinator.rs` (the file that decides whether a user has a ticket) has no unit test for the
`Redirected` branch, so 3.1 is invisible to CI. This is the single most valuable place to add tests.

---

## 4. Product ideas (ranked by value ÷ effort)

| # | Idea | Why it fits this codebase | Effort |
|---|---|---|---|
| 1 | **Payment Truth Layer** (§3.1/3.2/3.6/3.12) | turns a scary correctness bug into a trust feature; pure Rust, no UI redesign | **M** |
| 2 | **Release Burst Lane** (§3.3) | the engine's whole selling point is `00:00`; today the governor caps it | **S–M** |
| 3 | **"Hold Rescue" auto-heal** — a `BookingLocked`/`Paying` task older than its hold TTL gets a one-tap "retry payment / release hold" card with countdown | UI shell exists (`CheckoutRescueHelper`, rescue banner); needs a Rust sweeper + monitor chip | **M** |
| 4 | **Offline-first ticket wallet** — cache `TicketPass` + QR PNG + PDF locally, `FLAG_SECURE` viewer, add to Google Wallet / `.pkpass`-style export | tickets module + `TicketsPdfHelper` already there | **M** |
| 5 | **Multi-date fairness scheduler** — instead of rotating dates strictly in order, allocate the burst budget proportionally to *observed* availability per date | `non_matching_trips` cooldown cache already models this | **S** |
| 6 | **Captcha self-improvement loop** — every user-confirmed sample (lab already stores them) feeds a periodic on-device retrain / threshold auto-tuning | `CaptchaDatasetStore` + confidence policy are ready | **L** |
| 7 | **Departure-day companion 2.0** — live "wagon/seat you got" map + platform hint + `.ics` + offline countdown widget | `WagonSeatMapSheet`, `TravelDayCompanion` exist | **M** |
| 8 | **Group booking assistant** — "we need 4 berths in one kupe": seat allocator already computes same-compartment placement, expose it as a first-class criteria ("any 4 in one kupe, else fail") | `seat_allocator.rs` already does the hard part | **S** |
| 9 | **Transparent health/diagnostics panel** — RTT to `railway.gov.tm` / `turkmenistanairlines.tm`, clock offset, session TTL, captcha model accuracy, 429 history | all data already exists (`AirDiagnosticBanner`, `server_clock_offset_ms`) | **S** |
| 10 | **Price-drop radar (read-only)** — background watch that only notifies, never books | `PaymentPolicy::NotifyOnly` + `dry_run` already exist | **S** |
| 11 | **`borderless` release channel** — `Cargo.lock`, ARMv8-only AAB, per-ABI splits (−~35 % APK) | packaging only; two ABIs currently bundled | **S** |
| 12 | **Telemetry that is safe by construction** — counters only (attempts, 429s, captcha rejects, payment outcomes), never PII, opt-in | `RedactionHelper` + typed errors make this trivial | **S–M** |

Things I would **not** add now: iOS/KMP (no leverage yet), a server-side scheduler (the whole product thesis is
on-device determinism), or a generic "plugin marketplace" before a third vertical exists.

---

## 5. Suggested 3-sprint plan

**Sprint 1 — "Payment Truth" (P0 + P1.4).** No new UI surface.
1. Split `Redirected` → `Paid` / `RedirectToAcs`; `Completed` only on verified `orderStatus == 2`.
2. Add `reconcile_payment(task_id)` use-case + FFI method; call on app resume, service restart, and
   `AcsFallbackWebViewActivity` result.
3. Cancel-token check before `mark_paying` (+ release hold on cancel).
4. Tests: 6 new cases in `application/tests/payment_otp_retry_test.rs`
   (`order_status=2` / `redirect-before-charge` / `empty redirect` / `cancel mid-3DS` / `acs says done but not paid` /
   `resume after kill`) + 1 Kotlin test that `RESULT_OK` requires a verify.
*Acceptance:* no code path can reach `TaskStatus::Completed` without a `get_session_info` confirming payment.

**Sprint 2 — "Release lane + Android 14 correctness".**
5. `RequestPriority::Release` burst lane with attempt cap and auto-downgrade on `429`.
6. `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_…)` + switch to `specialUse` with justification.
7. `VeloxRepository.runTask/resumeLockedPayment` → true `suspend` bridges; forward `FfiTaskOutcome` to the sink.
*Acceptance:* emulator smoke on API 34 **and** 35; a unit test proving the burst cadence can be faster than
`NORMAL_MIN_GAP_MS`; no `Dispatchers.IO` thread held for the duration of a task.

**Sprint 3 — "Reproducible & honest".**
8. Commit `Cargo.lock`; add the Gradle wrapper; make CI's release artifact either signable or explicitly
   `-unsigned`; align `RELEASE_CHECKLIST.md`.
9. Split the 4 largest files (`tm_endpoints.rs`, `TaskBuilderViewModel.kt`, both captcha solvers) or raise the
   documented budget to 500 with a hard CI failure at 500.
10. Refresh `MIGRATION_ROADMAP.md` + `README.md` (Phase 5 done, intl Air done, `backend/` note).
*Acceptance:* `git clone && ./gradlew assembleDebug` works on a clean machine from the wrapper; documented
file-size rule is enforced by CI, not just warned.

---

## 6. Decisions I'd like confirmed before writing code

1. **`Redirected` semantics** — is `target_url` from `processform.do` ever a *final* receipt (some bank flows),
   or always an intermediate ACS hop? This decides whether §3.1 is a bug fix or a protocol correction.
2. **`specialUse` vs `dataSync`** — Play Store policy answer needed for the foreground service justification.
3. **Rail charge-after-cancel policy** — should a Stop during 3DS release the hold aggressively (risk: losing a
   seat the user actually wanted) or only warn? I'd default to release + explicit "why" log.
4. **API secret handling** — keep the airline key in source (with a comment) or move to build-time env?

---

## 7. Appendix — measured numbers

| Metric | Value |
|---|---|
| Rust crates / `.rs` files / LOC | 10 / 103 / ~26 780 |
| Rust tests (`#[test]` + `#[tokio::test]`) | 121 |
| Android modules / `.kt` files / LOC | 11 / 151 / ~30 040 |
| Android test classes | 18 |
| Localized strings | designsystem 448×3, app 40×3 (0 missing) |
| Files > 400 lines (prod) | 17 (largest 516) |
| `unwrap()/expect()` in prod Rust | 0 outside `#[cfg(test)]` (verified; `app_ffi` allows only `unsafe_code = "deny"` for JNI) |
| `!!` in prod Kotlin | 0 (2 occurrences are in a test) |
| CI last status (`main`) | Rust CI ✅ · Build APK ✅ · Quality ✅ · Emulator smoke ✅ |
