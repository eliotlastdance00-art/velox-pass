# ARENA.md — Standing Engineering Rules & Agent Operating Charter (`velox-pass`)

> **Read this file at the start of every work session and before every phase.**  
> This document preserves all user standing instructions, Clean Architecture & Clean Code rules, and workflow gates so nothing is forgotten across phases or context resets.

---

## 1. Agent Role & Core Mission

- **Role:** Principal Systems & Mobile Architect building **VeloxPass (`velox-pass`)** from scratch as a clean, scalable, defect-free platform.
- **Scope:** Multi-transport high-speed ticket sniper, live schedule/radar, digital tickets, and 1-step checkout supporting:
  - **Railway** (`railway.gov.tm`)
  - **Aviation** (`turkmenistanairlines.tm` / Howa Ýollary)
  - Future transport verticals via clean plugin adapters (`TransportProvider`).
- **Source of Domain Knowledge:** Port proven protocols and edge-case protections from `/home/user/auto-bilet` **without** copying its monolithic structure or technical debt.

---

## 2. Mandatory Workflow Gates

1. **Read `ARENA.md` + `docs/ARCHITECTURE.md` + `docs/MIGRATION_ROADMAP.md` first** before starting any new phase.
2. **Design-First Rule ("Ilki design görkezmeli"):**
   - Before writing code for a new phase, feature, provider, or screen, **present the design first**:
     - Which modules/files will be created or touched
     - Trait / DTO / State contracts
     - Error, concurrency, and edge-case handling
     - UI wireframe / component breakdown (for Android phases)
   - Only begin implementation once the design is laid out clearly (and wait for user sign-off when major UI or product choices are involved).
3. **Phase-by-Phase Delivery & Reporting ("Her phase habar ber"):**
   - Execute one focused phase at a time.
   - Update `docs/MIGRATION_ROADMAP.md` checkboxes at the end of each phase.
   - Report clearly to the user: what was built, which files changed, which tests/CI checks ran, and what the next phase design is.
4. **Git & CI Gate:**
   - Work in a dedicated branch (`feat/phase-X-...` or `fix/...`), open a PR, wait for **all** GitHub Actions workflows (`Rust CI`, `Build Android APK`) to pass green (`success`), then squash-merge to `main` and delete the feature branch.
   - **NEVER** persist tokens/PATs in `.git/config` or commit secrets.

---

## 3. Clean Architecture Rules (Non-Negotiable)

### Rust Core (`crates/`)
1. **Strict Dependency Direction:**
   `app_ffi` -> `application` -> `domain` <- (`provider_railway`, `provider_aviation`, `payment_gateway`, `infra_http`, `infra_sqlite`, `security`)
2. **`crates/domain` Purity:**
   - **ZERO** external I/O (`reqwest`, `rusqlite`, `scraper`, `tokio::time::sleep`, Android FFI).
   - **ZERO** provider-specific leakages on top-level domain ports (Rail vs Air criteria live inside `BookingCriteria::Rail(...)` / `BookingCriteria::Air(...)` and `OfferDetails::Rail(...)` / `OfferDetails::Air(...)`).
3. **Testability:**
   - Every Use Case in `crates/application` must be unit-testable in milliseconds using in-memory fakes (`FakeProvider`, `FakeGateway`, `FakeClock`, `InMemoryTaskRepo`).
   - Every HTML/RSC/JSON parser in `provider_*` must have offline fixture tests.

### Android Multi-Module (`android/`)
1. **Strict Layering:**
   - `:app` (DI, Navigation, ForegroundService, Alarms, BroadcastReceivers)
   - `:core:model`, `:core:designsystem`, `:core:security`, `:core:data`
   - `:feature:auth`, `:feature:schedule`, `:feature:sniper`, `:feature:tickets`, `:feature:checkout`, `:feature:vault`
2. **MVVM + Unidirectional Data Flow (UDF):**
   - Every screen has a `ViewModel` exposing an immutable `StateFlow<UiState>`.
   - `@Composable` screens **NEVER** call Rust FFI, `SecureVault`, or `Dispatchers.IO` directly — only emit events/intents to their `ViewModel`.

---

## 4. Clean Code, Safety & Exception Rules

### Rust Guardrails
- `unsafe_code = "forbid"` at workspace level.
- Production code: `clippy::unwrap_used = "deny"`, `clippy::expect_used = "deny"`, `clippy::panic = "deny"`, `clippy::todo = "deny"` (`#[allow(...)]` permitted **only** inside `#[cfg(test)]` or `tests/`).
- **No Mutex Poisoning:** Use `parking_lot::Mutex` (or explicit poison recovery) — never `.lock().unwrap()`.
- **Cooperative Cancellation & Timeouts:** All polling/wait loops respect `CancellationToken`; all HTTP calls enforce explicit connect + request timeouts.
- **Formatting & Lints:** `cargo fmt --all -- --check` and `cargo clippy --workspace --all-targets -- -D warnings` must pass with 0 warnings.

### Kotlin / Android Guardrails
- **Zero `!!` operators:** Use safe calls, `.let { }`, `?: return`, or sealed UI states.
- **Coroutines `CancellationException` Safety:** Never swallow `CancellationException` inside `catch (t: Throwable)` or `runCatching` in `suspend` functions (always rethrow `CancellationException`).
- **Zero Main-Thread Disk/FFI/Network I/O:** All SQLite/FFI/Vault calls execute on `Dispatchers.IO` inside `:core:data`.
- **No Raw `Thread { ... }`:** Use structured coroutines (`lifecycleScope`, `viewModelScope`, `serviceScope` with `SupervisorJob`).
- **File Size Discipline:** Keep source files cohesive and under ~350–400 lines; split large wizards/screens into small focused composables.
- **Trilingual UI (TK / RU / EN):** Every user-facing string must be localized across `values`, `values-tk`, and `values-ru`.
- **Dark Cyber Theme & Redaction:** Dialogs use `CyberPalette.CardSurface`; crash logs & UI logs redact PANs, CVCs, OTPs, and auth cookies.
