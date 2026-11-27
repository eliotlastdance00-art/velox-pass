# VeloxPass — Step-by-Step Migration Roadmap (from `auto-bilet`)

This roadmap guides the incremental, defect-free rebuild from `auto-bilet` into `velox-pass` while adding **Aviation (`turkmenistanairlines.tm`)** alongside **Railway (`railway.gov.tm`)**.

---

## Phase 0 — Workspace & CI Scaffolding
- [x] Initialize root `Cargo.toml` workspace with crates: `domain`, `application` (ready to add `provider_railway`, `provider_aviation`, `payment_gateway`, `infra_http`, `infra_sqlite`, `security`, `app_ffi` per phase).
- [x] Configure strict workspace lints (`unsafe_code = "forbid"`, `clippy::unwrap_used = "deny"`, `clippy::expect_used = "deny"`, `clippy::panic = "deny"`, `rustfmt`).
- [x] Set up GitHub Actions workflows:
  - `Rust CI` (`cargo fmt --check`, `cargo clippy -- -D warnings`, `cargo test --workspace`)
  - [ ] `Build Android APK` (multi-module Gradle + `cargo-ndk` + UniFFI bindgen — Phase 5)
- [ ] Scaffold Android Gradle multi-module skeleton (`:app`, `:core:*`, `:feature:*`) with Hilt & Compose BOM (Phase 5).

## Phase 1 — Pure `crates/domain` + `crates/application`
- [x] Define transport-agnostic models (`TransportMode`, `TripOffer`, `BookingCriteria`, `PassengerInput`, `BookingHold`, `TicketPass`, `SniperTask`).
- [x] Define pure Ports/Traits (`TransportProvider`, `AuthProvider`, `PaymentGateway`, `TaskRepository`, `Clock`, `CheckoutHostBridge`, `TaskEventSink`).
- [x] Migrate pure validation (`validation.rs`: phone, DOB, Rail `<10` / Air `<12` child rules, passport, Luhn PAN) into `domain/policy/validation.rs`.
- [x] Build `application::sniper_runner` (trigger scheduling, `00:00` pre-warm/burst, multi-date rotation, `non_matching_trips` cache, `AuthCoordinator` single-flight relogin, checkout orchestration).
- [x] Write comprehensive unit & scenario tests in `domain` + `application` using `FakeProvider` (Rail & Air) & `FakeClock` (8/8 passing, 0 network calls).

## Phase 2 — Infrastructure (`infra_http`, `infra_sqlite`, `security`, `payment_gateway`)
- [x] Port `infra_http` (HTTP/2 + TLS 1.2+, cookie jar, priority rate governor, connection pre-warm) from `auto-bilet/crates/railway_core/src/client.rs`.
- [x] Port `infra_sqlite` using `parking_lot::Mutex` + versioned migrations (`tasks`, `task_logs`, `app_kv`, adding `transport_mode` column cleanly).
- [x] Port `security` (Ed25519 grant verifier + `license_last_seen_unix` anti-rollback guard).
- [x] Port `payment_gateway` (`TurkmenBankGateway` for `AltynAsyr` + `SenagatBank`, `3DS2` + ACS parser, error classifier) behind `PaymentGateway` trait.

## Phase 3 — `crates/provider_railway` (Clean Port from `auto-bilet`)
- [x] Port `stations.rs` (`stations.json`, `wagon_layouts.json`), `rsc_parser.rs`, `action_resolver.rs`, `schedule.rs`, and `seat_allocator.rs`.
- [x] Wrap railway HTTP calls into `RailwayProvider` implementing `TransportProvider` + `AuthProvider`.
- [x] Verify parity against all existing `auto-bilet` unit tests & HTML/RSC fixtures.

## Phase 4 — `crates/provider_aviation` (Turkmenistan Airlines / Howa Ýollary — Domestic)
- [x] Inspect & document `turkmenistanairlines.tm` search, availability, booking hold, passport/PNR rules, and payment integration endpoints (`docs/AVIATION_PROTOCOL.md`, `docs/aviation_recon_kv.json`).
- [x] Build `Airports` registry (`ASB`, `KRW`, `MYP`, `TAZ`, `CRZ`, `LBZ`, `BKN` + `GetInternalPorts` merge).
- [x] Implement `AviationProvider` (`TransportProvider` + `AuthProvider`), `CaptchaPrompt` port, and `AirCriteria` (flight numbers, cabin class, direct-only, baggage/refund flags, fare cap).
- [x] Add offline JSON parser tests and fake-backend integration tests (`Air` domestic search, captcha prompt, booking hold, customer ticket history).
- [ ] Add International Aviation support (`.tm` external + `.com` DRCT + `.tr` fallback) in follow-up issue.

## Phase 5 — Android Multi-Module UI (`:core:*` + `:feature:*`)
- [ ] Build `:core:designsystem` (V-Pass dark cyber theme, Rail + Air icons, reusable badges/cards).
- [ ] Build `:core:security` (`SecureVault`, Biometrics, SMS/Notification OTP capture).
- [ ] Build `:core:data` (Repositories + `CancellationException`-safe suspend wrappers over `app_ffi`).
- [ ] Build `:feature:schedule` (Rail / Air switcher + 5-day radar + Air fare search).
- [ ] Build `:feature:sniper` (Modular 4-step Task Builder adapting step 2/3 cleanly to `Rail` or `Air` + TasksMonitor).
- [ ] Build `:feature:tickets` (Unified `Next Trip` hero supporting Rail QR codes and Air PNR / Boarding Passes).
- [ ] Build `:feature:checkout`, `:feature:auth`, `:feature:vault`.

## Phase 6 — Cutover & Verification
- [ ] End-to-end verification on real device (Rail dry-run + Air dry-run, `00:00` alarm wake-up, background service, SMS auto-OTP, 1-step checkout).
- [ ] Migrate/update Cloudflare gate worker (`velox-gate` / D1 subscription plan from `#82`/`#83`) when ready to launch publicly.
