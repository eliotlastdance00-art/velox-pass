# VeloxPass — Arhitektura auditi (Code Review)

**Awtor:** Alderson · **Sene:** 2026-11-27 · **Commit bazasy:** `c62503b` (feat(phase-3) #5)
**Maksat:** kodyň gurluşyny öwrenmek, ölçemek we kemçilikleri subut bilen görkezmek — kod üýtgetmezden ÖŇ.

---

## 0. Nähili barladym

Diňe okamak bilen çäklenmedim, ölçedim:

| Barlag | Buýruk | Netije |
|---|---|---|
| Kompillyasiýa | `cargo test --workspace` | ✅ **28 test geçdi, 0 ýykylan** |
| Format | `cargo fmt --all -- --check` | ✅ arassa |
| Lint | `cargo clippy --workspace --all-targets -- -D warnings` | ✅ **0 warning** |
| Göwrüm | `wc -l` | 7,658 setir Rust · 7 crate · 580 KB |
| Aslylyk | `git log` | 6 commit, hemmesi `Eliot` tarapyndan |

> `ARENA.md`-daky "CI ýaşyl bolmaly" şerti **hakykatdan berjaý edilýär** — bu gaty gowy nyşan. Repo diňe "görnüşine" däl, hakykatdan işleýär.

---

## 1. Gurluş nähili gurlupdyr (Uly surat)

```
                    ┌─────────────────────────────┐
                    │   app_ffi  ❌ ÝOK (Phase 5)  │
                    └──────────────┬──────────────┘
                                   │
                    ┌──────────────▼──────────────┐
                    │  application  ✅ 736 setir  │  registry · auth_coordinator
                    │  (use-case / orchestrator)  │  search_service · sniper_runner
                    └──────────────┬──────────────┘
                                   │ diňe trait-ler
                    ┌──────────────▼──────────────┐
                    │   domain  ✅ 905 setir      │  ZERO I/O ✅
                    │  model · ports · policy     │  (diňe serde/chrono/thiserror)
                    └──────────────▲──────────────┘
                                   │ implement edýär
     ┌──────────────┬──────────────┼───────────────┬──────────────────┐
     │              │              │               │                  │
 provider_railway  infra_http   infra_sqlite   payment_gateway    security
   ✅ 2,733        ✅ 307        ✅ 630          ✅ 928            ✅ 368
 provider_aviation ❌ ÝOK          android/ ❌ ÝOK    backend/ ❌ ÝOK
```

**Hakyky ýagdaý (ölçenen):** 7 cratedan **5-si bar, 2-si ýok**. `provider_aviation`, `app_ffi`, `android/`, `backend/` — hiç biri ýok. Ýagny **program şu pursatda işledip bolmaýar**: `main.rs` hem, `bin` hem, UniFFI bindgen hem ýok. Bu "kitaphanalar ýygyndysy", "programma" däl.

`Cargo.toml`-lary bir-bir barladym — **baglylyk ugry dogry**:

```
domain        → serde, chrono, thiserror, async-trait   ✅ hiç I/O ýok
application   → domain                                  ✅ provider-i tanamaýar
provider_*    → domain + infra_http                     ✅ ters baglylyk ýok
```

Bu "Golden Rule"-yň berjaý edilendigini **subut edýär** — arhitektura kaýyldaky däl, hakykatdan guralan. Bu 7,658 setiriň iň uly üstünligi.

---

## 2. Güýçli taraplar (hakykatdan gowy edilen)

1. **Dependency Inversion** — `application` hiç bir provider-i import etmeýär; `Arc<dyn TransportProvider>` bilen işleýär. Rail → Air geçmek üçin ýeke setir üýtgedilmeýär. Dogry.
2. **Domain saýlanyşy** — `BookingCriteria::Rail|Air` we `OfferDetails::Rail|Air` bilen provider-spesifik meýdanlar izolýasiýa edilen. Bu köne `auto-bilet`-iň iň uly betsizligini dogry çözýär.
3. **Single-flight relogin** — `AuthCoordinator` (auth_coordinator.rs:29-41) `00:00`-da 10 sany task birbada `SessionExpired` alanda **bir sany OTP** iberýär. Dogry dizaýn.
4. **SQLite atomik "claim"** — `claim_for_execution` (infra_sqlite.rs:399-419) `UPDATE ... WHERE status='pending'` + `rows_affected==1` → iki gezek işletmek mümkin däl. Dogry.
5. **Race recovery** — `recover_stale_tasks` (infra_sqlite.rs:203-227) crash-den soň `Running`-i yzyna `Pending`-e/getirýär. Muny az adam ýazýar.
6. **SSRF goragy** — `download_ticket_pdf` (provider.rs:305-340) diňe `https` + diňe `railway.gov.tm` hostyna rugsat berýär. Dogry.
7. **Ed25519 grant** — nonce + device_id baglanyşygy + antire-rollback `max(now, last_seen)` (security/lib.rs:139-146). Dogry kriptografik dizaýn.
8. **XSS-den gorag** — `extract_json_after_key` (rsc_parser.rs:157-205) string/escape ýagdaýyny yzarlaýar, naive `find('}')` däl. Dogry.
9. **`unsafe_code = "forbid"`** + `[lints] workspace = true` hemme crateda bar — diňe ýazylan däl, işleýär.
10. **Seat allocator** — kompartment kartasy SVG koordinatalaryndan hasaplanýar, "bir kupe" + aşaky ýatak prioriteti + orta kupe bonusy. Bu hakyky domen bilimi; gymmatly.

---

## 3. Kemçilikler

### 🔴 P0 — "00:00 sniper" işlemez ýa-da pul ýitirip biler

#### P0-1 · `RateGovernor` aralygy saklamaýar — **subut edildi**

`infra_http/src/lib.rs:114`:
```rust
pub async fn record_success(&self) {
    st.next_slot = Instant::now();   // ← ätiýaçlanan slot ýok edilýär
```
`acquire()` her sapar `next_slot = slot + 1400ms` diýip ätiýaçlaýar, emma **her üstünlikli sorag ony nolýar**. Netije: aralyk diňe "bir wagtda uçýan soraglaryň" arasynda işleýär, wagt boýunça işlemeýär.

**Ölçeg (meniň probe testiniň netijesi):**
```
GAP between two consecutive NORMAL acquires = 135.024µs
expected ~1400ms spacing → FAILED
```
1200 ms ýerine **0.135 ms** — 10,000 esse çalt. 400 ms kadensiýa bilen 45 sekuntlap urmak = döwlet saýtyna ~110 sorag/sekunt. Bu **429 → IP blok → hasabyň ýapylmagy** howpy. Sniper-iň iň ýaramaz duşmany öz içinde.

**Bejeriş:** `record_success` diňe `consecutive_429 = 0` we `cooldown_until = None` etmeli, `next_slot`-a **degmeli däl**. (3 setir.)

#### P0-2 · Rail tekliplerinde `departure_time` elmydama `""` → wagt filtri hemme zady öçürýär — **subut edildi**

`provider.rs:671` her rail `TripOffer` üçin:
```rust
departure_time: String::new(),   // ← Safariň berýän wagty doldurylmaýar
min_price_dirham: 0,             // ← bahasy hem ýok
available_count: 1,              // ← ýasama
```
`application/src/sniper_runner.rs:576-593` bolsa:
```rust
if offer.departure_time.as_str() < min_t.as_str() { return false; }
```
**Ölçeg:**
```
offer.departure_time = "", departure_time_min = "00:01" → filtered_out = true
```
Ýagny ulanyjy "18:00-den soň gitmek isleýärin" diýip goýsa — **hiç hili reýs tapylmaýar, hiç hili ýalňyşlyk hem ýazylmaýar**. Program ümsüm ýagdaýda hiç zat etmeýär. Iň erbet baglanyşyk: sessiz ýalňyşlyk.

**Bejeriş:** `TripOption`-a `departure_time` goşmaly (checkout sahypasynda `journey.departure_time` bar!), we `min_price_dirham` üçin `Option<u64>` ulanmaly. Wagta-laýyk `null` → filtr goýlanok.

#### P0-3 · Tölegiň yzyny sürmek (reconciliation) ýok — pul iki gezek alynýar

`PaymentGateway::get_session_info` (ports/mod.rs:97) **hiç ýerde çagyrylmaýar**:
```
grep "get_session_info" → diňe definisiýasy, 0 sany ulanylyş
```
Ssenariý: `submit_card_payment` (sniper_runner.rs:508-512) torda `timeout` alýar → `DomainError::Protocol` → `run_task` task-y `Failed` edýär. Emma **bank pulu eýýäm aldymy, ýa ýok** — belli däl. Ulanyjy "Failed" görüp gaýtadan işledýär → **dublikat töleg**.

**Bejeriş:** her `submit_card_payment` irki netijesinde `md_order`-y `app_kv`-da saklamaly; näsazlyk bolsa **ilki `get_session_info(md_order)` bilen `.is_paid` barlamaly**, soňra "Failed" diýip ýazmaly. Idempotentlik = pulyň howpsuzlygy.

#### P0-4 · `00:00`-da 20 kandidat üçin 20 sany yzygiderli HTTP soragy

`sniper_runner.rs:285-330`: her kandidat üçin `evaluate_offer` → `provider.rs:688` dabyl → `fetch_checkout` (täze GET). Kandidatlar **yzygiderli** işlenýär; governor düzedilenden soň her biri ≥1.4 s → 20 kandidat = **28 sekunt**. Bilet sargytlary 3 minutlyk bolsa gowy, emma `MIDNIGHT_BURST_MS = 45_000` penjiresinde iň gowy reýs entek soralmady.

**Bejeriş:** (a) kandidatlary baha/wagon prioriteti boýunça sort etmek; (b) `evaluate_offer`-y `Semaphore(3)` bilen parallel goýbermek; (c) burst penjiresinde "iň gowy 3 kandidat" bilen çäklemek.

---

### 🟠 P1 — logika we ygtybarlylyk

| # | Meselе | Faýl:setir | Netije |
|---|---|---|---|
| P1-1 | `wagon_type_priority` **prioritet däl**, diňe allow-list | provider.rs:698-703 | Ulanyjy "Kupe > Plaskart" saýlasa-da, programma **Plaskarty** birinji alýar. Sortirleme ýok. |
| P1-2 | `checkout_cache` çäksiz ösýär | provider.rs:61, 720 | Uzak sniping-de ýat ýitirýär; ýazgylar diňe hold alnanda pozulýar |
| P1-3 | `mark_paying` / `mark_booking_locked` netijesi barlanmaýar | sniper_runner.rs:516, infra_sqlite.rs:441 | SQL `rows_affected=0` bolsa-da kod tölege geçýär — döwlet maşyny "deşik" |
| P1-4 | Sagat kalibrowkasy `Date` header-den (1 sekunt takyklyk) | infra_http.rs:215-223 | `00:00:00.000` nyşana alýan ulgam üçin ±500 ms ýalňyşlyk. "Mikrosekunt determinizm" arzuwyna laýyk däl |
| P1-5 | `compute_midnight_release_ms` diňe **iň irki** senäni alýar | trigger.rs:12-25 | 3 senäniň 3-siniň hem relizi üçin arma edilmeýär; `window_sec` gutaransoň ähli task `Failed` |
| P1-6 | **Hiç hili log/telemetriýa ýok** | — | `tracing` ýa-da `log` garaşlylygy ýok. `00:00`-da näme bolandygyny öwrenmek üçin diňe SQLite `task_logs`. Produksiýa üçin ýeterliksiz |
| P1-7 | `gateway.rs` 557 setir, **0 test** | payment_gateway/ | Iň töwekgelçilikli kod (pul!) iň az barlanan kod |
| P1-8 | Next-Action hash-lary **hardcode** | action_resolver.rs:39-70 | Saýt täzelenende hemmesi bozulýar. Self-heal bar (2 synanyşyk), emma diňe şol bir sahypanyň chunk-laryny täzeläp bilýär |
| P1-9 | Hold-dan soň baha çäkden geçse → `Err` → **ählе task ýykylýar** | sniper_runner.rs:363-372 | Ownuk goşa çykdajy sebäpli tutuş sniper durýar; "indiki kandidat" diýen ýol ýok |
| P1-10 | `NON_MATCHING_COOLDOWN_MS = 60_000` burst wagtynda hem | sniper_runner.rs:24, 306 | `00:00`-da 60 sekunt "ýatdan çykarylan" reýs → oturgyç geçip gidýär |
| P1-11 | `AuthCoordinator` lock-y 120 sekuntlyk OTP dialogy boýunça tutýar | auth_coordinator.rs:36-41 | Timeout ýok; relogin asylsa **ählе task** garaşýar |
| P1-12 | Side-berth (`tier == 3`) hiç haçan saýlanmaýar | seat_allocator.rs:248 | Plaskartda gapdal ýerler kanuny — bu domen çaklamasy, barlamaly |

---

### 🟡 P2 — arassaçylyk we resminama tapawudy

- **Faýl ölçegi**: öz kadalaryňyz "350–400 setir" diýýär, emma `provider.rs` = **963**, `infra_sqlite/lib.rs` = 630, `gateway.rs` = 557, `seat_allocator.rs` = 487.
- **Test sany**: `ARCHITECTURE.md` "100+ unit & scenario test" diýýär — hakykatda **28**. Roadmap "8/8" diýýär.
- **Resminama-kod tapawudy**:

| Resminamada | Hakykatda |
|---|---|
| `application/checkout_service.rs` | ýok — `finalize_payment` `sniper_runner`-iň içinde |
| `ports/{provider,auth,payment,repository,clock,bridge}.rs` | hemme zat ýeke `ports/mod.rs`-da |
| `policy/retry.rs` | ýok |
| `infra_sqlite/ticket_repo.rs`, `TicketRepository` | ýok — biletler lokal keşlenmeýär |
| `infra_http/{pool,cookie_jar,rate_governor}.rs` | ýeke `lib.rs` |
| `security` crate ulanylýar | **ölü kod** — hiç ýerden import edilmeýär (app_ffi ýoklugy sebäpli) |
| `payment_gateway` proxy `/paygw/*` | **proxy serweriniň özi ýok** — `proxy_origin` nireden gelýär, belli däl |

- **CI**: `cargo audit` / `cargo deny` ýok (pul bilen işleýän taslama üçin `cargo-deny` + `sqlx`-syz-da `rusqlite` CVE barlagy gerek).
- **`Cargo.lock` repoda ýok**: `.gitignore`-da-da ýok, commit-de-de ýok. Bu *programma* (kitaphana däl) — `Cargo.lock` hökmany commit edilmeli, ýogsa her gurluşykda `reqwest`/`rusqlite`/`ed25519-dalek` başga wersiýa düşüp biler we `00:00`-daky özüni alyp barşy üýtgär.
- `interleave_trip_options` — `bucket.remove(0)` O(n²) (ownuk).

---

## 4. Hukuk / ToS (gysga, ýöne aç-açan)

Bu gural `railway.gov.tm`-nyň **hakyky API-sine**, onuň RSC action hash-laryna we bank MPI/3DS akymyna göni çykýarylýar. Şonuň üçin:
- diňe **öz hasabyň, öz biletiň** üçin ulanylmaly (scalping däl);
- captcha/anti-bot goraglarynyň dodagyndan geçmek koda goşulmaly däl;
- `RateGovernor` -yň düzedilmegi "howpsuzlyk" däl, **hökmany** zat — 400 ms-de 45 sekunt urmak blokirleme getirer.

Men şu çäklerde işleýärin; P0-1 we P0-4-nji düzedişler hut şu sebäbe-de iň wajyp.

---

## 5. Indiki ädim — teklip edilýän tertip

| Tapgyr | Iş | Töhmet | Wagty |
|---|---|---|---|
| **FIX-1** | P0-1 governor + P0-2 wagty bahasy + P0-3 töleg reconciliation | Kiçi, izolirlenen | ~1 gün |
| **FIX-2** | P0-4 kandidat sortirlemesi + semaphore + burst çäklendirmesi | Orta | ~1 gün |
| **FIX-3** | P1-1 prioritet sortirlemesi, P1-2 keşiň çäklendirilmegi, P1-3 döwlet maşyny | Orta | ~1 gün |
| **FIX-4** | `tracing` girizilmegi + `gateway.rs` üçin mock-server testleri | Orta | 1–2 gün |
| **Phase 4/5** | `provider_aviation` → `app_ffi` → `android/` | Uly | Phase plany boýunça |

`ARENA.md`-daky "Design-First" kadasyna hormat goýup, **men entek koda degmedim** — diňe şu audit resminamasy. Haýsy tapgyrdan başlaýarys, saýla: men ony "design first" görnüşinde hödürläp, soňra kod ýazaryn.

---

*Bu resminama `docs/`-a goşuldy, `main`-e hiç zat goşulmady. Synlar: `crates/infra_http/tests/probe_governor.rs` we `crates/provider_railway/tests/probe_departure_filter.rs` (geçici, auditor tarapyndan öçürildi).*
