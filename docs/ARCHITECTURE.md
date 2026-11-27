# VeloxPass — Clean Architecture & Engineering Blueprint

## 1. Language & Stack Decision

### Why Rust Core + Kotlin/Compose Android?

When evaluating pure Kotlin (KMP), Flutter/Dart, Go, and **Rust + Kotlin**, the decisive bottleneck in a ticket sniper is **deterministic microsecond latency at `00:00:00` TMT**:

1. **Zero Garbage-Collection Stutter (Rust):** At `00:00` ticket drops, JVM/Dart GC pauses of even 80–250ms can lose seats. Rust's `tokio` async runtime + `reqwest` HTTP/2 connection pooling executes pre-warmed bursts with deterministic latency and tiny RAM usage.
2. **Protocol Reuse:** The hardest reverse-engineered logic from `auto-bilet` — Next.js RSC flight stream parser, dynamic `createServerReference` action hash resolver, Turkmen railway seat/compartment allocator, MPI/3DS payment state machine (`Altyn Asyr` & `Senagat Bank`), and Ed25519 anti-rollback license grants — is already written and battle-tested in Rust.
3. **Native Android Reliability (Kotlin + Jetpack Compose):** `ForegroundService`, `AlarmManager.setExactAndAllowWhileIdle`, `BroadcastReceiver`, `BiometricPrompt`, `EncryptedSharedPreferences`, and `SmsBroadcastReceiver` work best directly in native Kotlin without cross-platform bridge overhead.

**The problem with `auto-bilet` was NOT Rust + Kotlin — it was missing architectural boundaries.**  
VeloxPass fixes this by splitting both Rust and Android into strict Clean Architecture layers.

---

## 2. The Golden Dependency Rule

```
+-------------------------------------------------------------------+
|                        PRESENTATION / UI                          |
|   Android Multi-Module (:feature:*, :app)  <--->  crates/app_ffi  |
+-------------------------------------------------------------------+
                                | depends on
                                v
+-------------------------------------------------------------------+
|                      APPLICATION / USE CASES                      |
|   crates/application (SniperEngine, SearchUseCase, CheckoutFlow)  |
+-------------------------------------------------------------------+
                                | depends ONLY on traits in
                                v
+-------------------------------------------------------------------+
|                       PURE DOMAIN LAYER                           |
|   crates/domain  (Entities, Value Objects, Ports/Traits, Errors)  |
|   * ZERO reqwest, ZERO rusqlite, ZERO Android, ZERO std::time! *  |
+-------------------------------------------------------------------+
                                ^ implemented by
                                |
+-------------------------------------------------------------------+
|                   ADAPTERS & INFRASTRUCTURE                       |
|  provider_railway | provider_aviation | payment_gateway | sqlite  |
+-------------------------------------------------------------------+
```

**Hard Rule:** `crates/domain` NEVER imports `reqwest`, `rusqlite`, `scraper`, `tokio::time::sleep`, or any provider-specific struct (`WagonType`, `Berth`, `BaggageTier`). Providers depend on `domain` — `domain` NEVER depends on providers.

---

## 3. Rust Cargo Workspace Layout

Instead of a single `railway_core` crate with 2,500-line files, VeloxPass uses a strict Cargo Workspace:

```text
velox-pass/
├── Cargo.toml                        # Workspace root
├── crates/
│   ├── domain/                       # PURE BUSINESS CORE (no I/O!)
│   │   └── src/
│   │       ├── model/
│   │       │   ├── transport.rs      # TransportMode (Rail | Air), LocationId, RouteQuery
│   │       │   ├── offer.rs          # TripOffer, FareOption, RailSeatOffer, AirCabinOffer
│   │       │   ├── passenger.rs      # Passenger, Document, Validation rules
│   │       │   ├── task.rs           # SniperTask, TriggerPolicy, TaskStatus, TaskOutcome
│   │       │   └── ticket.rs         # BookingHold, PaymentIntent, TicketPass
│   │       ├── ports/
│   │       │   ├── provider.rs       # trait TransportProvider (Rail, Air, Bus...)
│   │       │   ├── auth.rs           # trait AuthProvider (OTP, session refresh)
│   │       │   ├── payment.rs        # trait PaymentGateway (Altyn Asyr, Senagat, ...)
│   │       │   ├── repository.rs     # trait TaskRepository, TicketRepository, KvStore
│   │       │   ├── clock.rs          # trait Clock (real Ashgabat clock vs TestClock!)
│   │       │   └── bridge.rs         # trait OtpBridge, CardVaultBridge, EventSink
│   │       ├── error.rs              # DomainError (structured, exhaustively typed)
│   │       └── policy/
│   │           ├── trigger.rs        # Pure trigger/pre-warm timing calculator
│   │           ├── retry.rs          # Pure backoff & rate-limit policy
│   │           └── validation.rs     # Phone, DOB, Passport, Luhn PAN rules
│   │
│   ├── application/                  # ORCHESTRATION & USE CASES
│   │   └── src/
│   │       ├── registry.rs           # ProviderRegistry (maps TransportMode -> Arc<dyn TransportProvider>)
│   │       ├── sniper_runner.rs      # Generic Sniper Loop (works identically for Rail & Air!)
│   │       ├── search_service.rs     # Multi-date & multi-provider search orchestrator
│   │       ├── checkout_service.rs   # Hold -> Card / 3DS OTP -> Ticket confirmation
│   │       └── auth_coordinator.rs   # Thread-safe single-flight auto-relogin guard
│   │
│   ├── provider_railway/             # ADAPTER: railway.gov.tm
│   │   └── src/
│   │       ├── client.rs             # Railway HTTP endpoints + RSC action calls
│   │       ├── rsc_parser.rs         # Next.js RSC stream parser
│   │       ├── action_resolver.rs    # Dynamic Server Action hash discovery
│   │       ├── schedule.rs           # 5-day radar HTML parser
│   │       ├── seat_allocator.rs     # Kupe/Plaskart/VIP, middle comps, same-comp logic
│   │       └── stations.rs           # Embedded stations + wagon_layouts.json
│   │
│   ├── provider_aviation/            # ADAPTER: turkmenistanairlines.tm (NEW!)
│   │   └── src/
│   │       ├── client.rs             # Flight search, availability, booking API client
│   │       ├── parser.rs             # Flight schedule, fare class & baggage parser
│   │       ├── airports.rs           # ASB, KRW, MYP, TAZ, CRZ, LBZ & international hubs
│   │       └── mapper.rs             # Maps airline fares -> Domain TripOffer + BookingHold
│   │
│   ├── payment_gateway/              # ADAPTER: Turkmen Bank MPI / 3DS
│   │   └── src/
│   │       ├── altyn_asyr.rs         # Altyn Asyr gateway adapter
│   │       ├── senagat.rs            # Senagat Bank gateway adapter
│   │       └── three_ds.rs           # ACS HTML challenge parser & OTP submitter
│   │
│   ├── infra_http/                   # SHARED INFRASTRUCTURE
│   │   └── src/
│   │       ├── pool.rs               # HTTP/2 + TLS 1.2+ connection pool + warm-up
│   │       ├── cookie_jar.rs         # Per-provider cookie store + JSON import/export
│   │       └── rate_governor.rs      # Priority semaphore + 429 cooldown tracker
│   │
│   ├── infra_sqlite/                 # PERSISTENCE ADAPTER
│   │   └── src/
│   │       ├── migrations.rs         # Versioned schema migrations (v1..vN)
│   │       ├── task_repo.rs          # Implements TaskRepository (deadlock-free, no .unwrap())
│   │       └── ticket_repo.rs        # Local cached tickets & kv store
│   │
│   ├── security/                     # CRYPTO & LICENSING
│   │   └── src/
│   │       ├── ed25519_grant.rs      # Offline + online grant verification
│   │       └── anti_rollback.rs      # Monotonic clock & server time-offset guard
│   │
│   └── app_ffi/                      # THIN UNIFFI FACADE FOR ANDROID/MOBILE
│       └── src/
│           ├── engine.rs             # Exposes UseCases cleanly via UniFFI
│           └── dto.rs                # FFI DTOs mapped from/to Domain models
│
├── android/                          # Multi-Module Kotlin + Jetpack Compose App
└── backend/                          # Cloudflare Worker (vrail-gate / velox-gate)
```

---

## 4. Polymorphic Domain Design (Rail + Air Unified)

The key to adding **Aviation (`howa ýollary`)** cleanly without breaking **Railway** is separating **shared booking concepts** from **provider-specific criteria**:

### Core `TransportProvider` Port (`crates/domain/src/ports/provider.rs`)

```rust
#[async_trait]
pub trait TransportProvider: Send + Sync {
    fn mode(&self) -> TransportMode; // Rail | Air

    /// Warm connection + validate session without mutating booking state.
    async fn check_session_alive(&self, locale: Locale) -> Result<bool, DomainError>;

    /// Search routes/schedules for radar & manual exploration.
    async fn search_schedules(
        &self,
        query: &RouteQuery,
        locale: Locale,
    ) -> Result<Vec<ScheduleEntry>, DomainError>;

    /// Fetch available trips & candidate inventory options for a given travel date.
    async fn search_availability(
        &self,
        query: &AvailabilityQuery,
        locale: Locale,
    ) -> Result<Vec<TripOffer>, DomainError>;

    /// Create a temporary booking hold (e.g., 3-min Rail lock or Air PNR hold)
    /// returning a payment checkout URL / order ID.
    async fn create_booking_hold(
        &self,
        offer: &TripOffer,
        criteria: &BookingCriteria,
        passengers: &[Passenger],
        contact: &ContactInfo,
        locale: Locale,
    ) -> Result<BookingHold, DomainError>;

    /// Fetch confirmed/paid digital tickets for the user's account.
    async fn list_tickets(&self, locale: Locale) -> Result<Vec<TicketPass>, DomainError>;
}
```

### How Provider-Specific Filters Stay Clean

Instead of polluting `SniperTask` with `wagon_numbers` and `berth_preference` on top-level fields:

```rust
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "mode", rename_all = "snake_case")]
pub enum BookingCriteria {
    Rail(RailCriteria), // allowed_train_numbers, wagon_types, wagon_numbers, berth, middle_compartments
    Air(AirCriteria),   // flight_numbers, cabin_class (Economy/Business), direct_only, fare_tier
}
```

And inside `application::sniper_runner`:
- `sniper_runner` handles **Trigger scheduling (`Immediate`, `ScheduledAt`, `MidnightRelease` with `23:59:30` pre-warm & `00:00` burst)**, **Multi-date rotation**, **`non_matching_trips` cooldown caching**, **Auto-Relogin (`single-flight`)**, **Booking Hold**, and **Auto-Pay (`PaymentGateway`)** **ONCE** for ALL transport modes!
- `provider_railway` implements `TransportProvider` using `RailCriteria`.
- `provider_aviation` implements `TransportProvider` using `AirCriteria`.

### Why Testing Becomes Effortless

Because `application` depends ONLY on `Arc<dyn TransportProvider>`, `Arc<dyn PaymentGateway>`, `Arc<dyn Clock>`, and `Arc<dyn TaskRepository>`:
- **Domain & Application tests** use in-memory `FakeRailProvider`, `FakeAirProvider`, `FakeClock`, and `InMemoryTaskRepo`.
- **100+ unit & scenario tests** (`00:00` burst, session expiry mid-checkout, rate limit backoff, air fare price cap, rail middle-compartment allocation) run in **< 0.5 seconds** with zero network calls!
- **Provider parser tests** run offline against saved HTML/RSC/JSON fixtures from `railway.gov.tm` and `turkmenistanairlines.tm`.

---

## 5. Android Multi-Module Clean Architecture

Instead of monolithic `Composable` screens calling `app.engine` directly:

```text
android/
├── app/                              # Application, Hilt DI, Navigation, ForegroundService, Alarms
├── core/
│   ├── model/                        # Pure Kotlin domain-mirror models (Rail + Air)
│   ├── designsystem/                 # CyberPalette, Typography, CyberIcons, Shared Cards/Badges
│   ├── security/                     # SecureVault, BiometricHelper, OtpCaptureBus, SMS/Notif receivers
│   └── data/                         # Repositories wrapping Rust UniFFI + Dispatchers.IO + Flow
└── feature/
    ├── auth/                         # AuthScreen + AuthViewModel (Phone + OTP + Relogin)
    ├── schedule/                     # ScheduleScreen + ScheduleViewModel (Rail / Air toggle + Radar)
    ├── sniper/                       # TaskBuilder (4 modular steps) + TasksMonitor + ViewModels
    ├── tickets/                      # TicketsScreen + TicketsViewModel (Rail QR + Air E-Ticket/PNR)
    ├── checkout/                     # In-app Checkout + 3DS WebView + CheckoutViewModel
    └── vault/                        # Account, CardVault, Permissions, AlarmSounds + ViewModels
```

### Mandatory Android Clean Code Rules

1. **Unidirectional Data Flow (UDF):** Every screen receives an immutable `UiState` from a `ViewModel` (`StateFlow`) and emits `UiEvent`/`Action` callbacks. Composables NEVER touch `app.engine`, `app.vault`, or `Dispatchers.IO`.
2. **File Size Cap:** Keep files under ~350–400 lines. Split multi-step wizards into `StepRoute.kt`, `StepCriteria.kt`, `StepPassengers.kt`, `StepTriggerPayment.kt`.
3. **Zero `!!` Operator:** Use `.let { }`, `?: return`, or sealed UI states.
4. **Coroutine Cancellation Safety:** Never swallow `CancellationException` in `catch (t: Throwable)` or `runCatching` inside `suspend` functions (`rethrowIfCancellation()` helper).
5. **Zero Main-Thread I/O:** All Rust FFI calls and `SecureVault` reads/writes live in `:core:data` on `Dispatchers.IO`.

---

## 6. Rust Safety & Concurrency Rules

1. **Zero `.unwrap()` / `.expect()` in Production Code:**
   - Replace `std::sync::Mutex::lock().unwrap()` (found 20+ times in legacy `storage.rs`/`ffi.rs`) with `parking_lot::Mutex` (never poisons) or explicit `.map_err(|_| DomainError::Internal("lock poisoned"))`.
   - Statically compiled Regex/JSON only via `LazyLock` with explicit `.expect("static pattern")` or `OnceLock`.
2. **Structured Timeouts & Cancellations:**
   - Every network call carries an explicit timeout and `tokio::select!` against the task's `CancellationToken` (`tokio_util::sync::CancellationToken`).
3. **Single-Flight Auth Refresh:**
   - Concurrent tasks hitting `SessionExpired` share one `AuthCoordinator` mutex so only one OTP request is ever triggered.
