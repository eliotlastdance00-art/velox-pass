# Diagnostika — 2026-12-10 (kod üýtgetmesiz, diňe anyklama)

> Bu resminama **hiç hili kod üýtgetmesiniň öňünde** ýazyldy. Maksat: näme
> döwlenini takyk kesgitlemek, çaklamalary we subut edilen zatlary aýyrmak.
> Her tapyndy `Subut edildi` (kod/komanda bilen barlanan) ýa-da `Çaklama`
> (barlamak üçin telefon gerek) diýlip bellendi.

---

## 0. Ilkinji jogap: A1–A6 işleýiş ýoluny döwmändir

"Öň işläp duran zatlary işlemeýän edipsiň" diýen gümany barladym — `git show --stat`:

| PR | Näme üýtgedi | Sniper/ödeniş/provider?a degdi? |
|---|---|---|
| #136 (A1+A5) | `SecureScreenEffect`, `SettingsStore`, `TicketAlarmPlayer.vibrateOnly()`, ekranlara 2 setir | Ýok |
| #138 (A2) | `TicketQrRenderer`, PDF, bilet ekrany | Ýok |
| #140 (A3) | `RedactionHelper` — logdan SMS kody aýyrmak | Ýok |
| #142 (A6) | `build.gradle.kts`, CI, `RELEASE_CHECKLIST` | Ýok |
| A4 (meňki, şahda) | `infra_sqlite` şifrleme + açary geçirmek | Diňe saklaýyş gatlagy |

`sniper_runner.rs`, `sniper_matcher.rs`, `payment_coordinator`, `provider_air/rail`
— **birinem üýtgedilmedi**. Şonuň üçin "2 hepde öň işleýärdi" meselesiniň sebäbi
A1–A6 däl. Aşakda hakyky sebäpler bar.

**Möhüm bellik:** telefonda gurlan APK (`2db6b45`) **A4-ny hem öz içine alýar**
(A6 merge-den öň gurlan). Şeýle-de bolsa meýilnamalar sanawda görünýär, diýmek
şifrleme zyýan ýetirmedi.

---

## 1. "Tabşyryk döredilýär — hiç zat bolmaýar, logda hiç zat ýok"

### 1.1. Subut edilen gowşaklyk: ýalňyşlyk diňe RAM-a ýazylýar

`SniperForegroundService.kt:124-129`:

```kotlin
res.onFailure { err ->
    SniperEventBus.emit(SniperLiveEvent.LogAdded(taskId, classifyFfiError(err).toUiToken()))
}
```

- `SniperEventBus.events` = `MutableSharedFlow(extraBufferCapacity = 64)` — **replay ýok**
  (`SniperEventBus.kt:27`).
- Ýagny: monitor ekrany **şol pursatda** diňlemeýän bolsa, habar **baky ýitýär**.
- Üstesine, bu ýol **bazada log döretmeýär** (`append_log` çagyrylmaýar).

Netije: eger hyzmat işläp başlamady ýa-da ýalňyşlyk `createTask`-dan soňra,
`runTask`-dan öň ýüze çyksa → **bazada 0 log**, ekranda 0 log. Bu hut siziň
beýanyňyza däl.

### 1.2. Subut edilen gowşaklyk: hyzmat başlamasa, yz galmaýar

`TaskBuilderState.kt:247`:

```kotlin
TriggerChoice.IMMEDIATE -> SniperForegroundService.startTask(context, taskId)
```

`startTask` → `ContextCompat.startForegroundService(...)`. Bu ýerde ýalňyşlyk
**hiç ýerde tutulmaýar**. Android 12+:

- programma fonda bolsa → `ForegroundServiceStartNotAllowedException`
- **Android 15+ `dataSync` görnüşi: 24 sagatda 6 sagat çäk** → çäk dolarsa,
  ýene şol bir kadaly ýalňyşlyk, **hatda programma öňde bolsa-da**
- netije: hyzmat işlemeýär, `activeTaskStore`-a ýazylmaýar, log ýok, tabşyryk
  `pending` bolup galýar

**Barlag üçin anyk synag (telefonda, 5 sekunt):**
1. Täze tabşyryk dörediň (IMMEDIATE).
2. Ýokardan aşak süýräp, **bildirişler panelini** açyň.
3. "Sniper işleýär" / hereketli bildiriş **barmy?**
   - **Ýok** → hyzmat başlamady → 1.1 + 1.2 sebäp.
   - **Bar, ýöne log ýok** → hyzmat işleýär, ýöne ýalňyşlyk ýazylmaýar → 1.1.

### 1.3. Subut edilen gowşaklyk: fonda captcha çözüp bolmaýar

`DynamicCaptchaBridge.kt:44-47` + `:119-127`:

```kotlin
fun shouldEscalateToManual(...) = !autoSolveEnabled || attempt >= MANUAL_FALLBACK_ATTEMPT
  // ýöne ilki: isManualFallbackAllowed(...) = interactivePermitDepth > 0
```

- `withInteractivePermit` **diňe** `VeloxRepository.searchAvailability` (227) we
  `searchSchedules` (178) — ýagny **ekranda açylan gözleg** bilen goşulýar.
- Sniper hyzmatyndaky `runTask` → göni provider → **permit 0**.
- CRNN modeli ynamly däl bolsa (`CaptchaConfidencePolicy`, STRICT: 0.72/0.35/0.45)
  → `InvalidCaptcha` → tabşyryk ýalňyşlyk bilen gutarýar.

Şeýle hem: her synanyşyk **täze captcha suratyny** çekýär (`solve_captcha_prompt`),
soň 3 gezek `GetAirAvailability`. Şeýlelikde bir siklde 5-6 isleg.

### 1.4. Çaklama (barlamaly): 429 çägi

`rate_governor.rs:14-15`:

```
NORMAL_MIN_GAP_MS = 1400  (+100..350 jitter)  → ~34–43 isleg/min
HIGH_MIN_GAP_MS   = 600
```

Türkmenistan howa ýollarynyň API-si bu tizlige çydamaýar → `Too Many Attempts.`
(siziň ekranyňyzda hut şol ýazgy bar). 429 alansoň, governor **goşmaça
haýyş edýär**, ýöne radar/scan eýýäm öz isleglerini goýberipdir.

---

## 2. "Ilki 1 ýer görkezýär, soň 0 ýer"

### 2.1. Subut edilen ýalan maglumat: `?: 1`

`AirRadarScanner.kt:203-212`:

```kotlin
val seeded = SeatRadarDay(
    hasSeats = (est.seats ?: 1) > 0,   // <= HIII hili maglumat ýok bolsa "1"!
    totalSeats = est.seats,            // null
    ...
)
```

`est.seats` **null** bolsa (aýyň jadwalynda `"3 seats"` ýaly ýazgy ýok — meselem
`"T5"`), programma **"Ýer bar"** diýip görkezýär. Soňra hakyky barlag gelip
`0` goýýar. Şuňa meňzeş ýagdaý siziň "1 → 0" beýanyňyza däl.

**Näme üçin bu erbet:** ulanyjy "ýer bar" diýip tabşyryk döredýär, soň
ýok bolýar. Ynam döwülýär. Bu **hakyky ýalňyşlyk**, düzedilmeli.

### 2.2. Subut edilen: "0 ýer" hakyky 0 däl bolmagy mümkin

`seedAirMatrixDays` (188-215) — aýyň jadwaly "authoritative" hasaplanýar we
`entry == null` bolsa, göni **`totalSeats = 0`** ýazylýar, hakyky barlag
edilmeýär. Şeýle hem `hasSeats=false` → gyzyl "0 ýer".

Siziň ekranyňyzda 5 günüň **hemmesi** "0 ýer" + `402/429` diagnostika:
şol bir wagtyň özünde "0" hem, "ýalňyşlyk" hem bolup bilmez. Diýmek jadwal
gatlagy (schedule) jogap berdi, janly barlag (live availability) bolsa
**captcha diwary sebäpli ýetilmedi** — programma bolsa jadwalyň "0" -yna ynanýar.

### 2.3. Subut edilen: näme üçin "Täzeden synanyş" hem 0 görkezýär

`verifyAirDate` (220-247) şowsuz bolsa:

```kotlin
failed = est.seats == null
totalSeats = est.seats   // ýene jadwaldan
```

Ýagny janly barlag **ýene-de** şowsuz bolýar (captcha), programma ýene
jadwaly görkezýär. Şonuň üçin "täzeden bas" hiç zat üýtgedenok — sebäp
düzedilmedik: captcha çözülmeýär.

---

## 3. "Railway tarapy haýal"

### 3.1. Subut edilen: 5 gün = 5 × (1 gözleg + 12 barlag), hemmesi nobatma-nobat

`live_availability.rs`:

```rust
const MAX_LIVE_AVAILABILITY_PROBES: usize = 12;
```

- her gün üçin: 1 `GET /booking?...` + **12 sany** `fetch_checkout`
- `live_availability.rs:59-60` — ardyn-ardyn (parallel däl)
- her isleg governor bilen 1.4–1.75 s aralykda
- `AirRadarScanner.kt:275` — her güne `withTimeoutOrNull(35_000)`

Hasaplaýyş: 5 × 13 isleg × 1.5 s ≈ **100 sekunt minimal**, timeout-lar goşulsa
**3 minuta çenli**. Şol bir wagtyň özünde **hiç hili "haýal" habary ýok** —
ekranda diňe aýlanýan tegelek.

### 3.2. Subut edilen: radar hiç ýerde "säher wagty" görkezenok

`RadarDayCell` (`ScheduleRadarAndTimetableCards.kt:110-140`) — diňe `…`, "ýalňyş"
ýa-da san. "Haçan barlanyldy" ýok. Ulanyjy 2 minut garaşýarmy ýa-da 20 sekunt —
bilenok.

---

## 4. Daşarky ýurt meselesi — näme üçin men barlap bilenok

Synag edildi (`curl`, bu sandboxdan):

```
DNS:      turkmenistanairlines.tm → 217.174.227.170   ✅ ýüze çykýar
TLS:      ClientHello → "SSL_ERROR_SYSCALL"           ❌ baglanyşyk kesilýär
railway.gov.tm → şol bir netije                        ❌
github.com → 200                                        ✅
```

Ýagny: DNS işleýär, TCP açylýar, **soň serwer/ara gatlak birikmäni kesýär**.
Bu adaty geografik/ASN çäklendirme (TM resurslary daşary IP-leri goýbermeýär).
Sandboxyň daşarky interneti hem diňe belli hostlara rugsat berýär — şonuň üçin
**men hakyky API jogabyny görüp bilemok** we "0 ýer dogrumy?" diýip
subut edip bilemok.

### Çykalga: 4 ýol (haýsy birini saýlasaňyz)

| # | Ýol | Näme berýär | Wagty |
|---|---|---|---|
| 1 | **Telefondan logcat / diagnostika eksporty** | iň takyk; hakyky HTTP ýalňyşlyklary | 5 min |
| 2 | **GitHub self-hosted runner (TM-den)** | CI hakyky API-lere çykyp biler, her PR-da janly barlag | 1 sagat |
| 3 | TM-de ownuk VPS = diňe **synag proksi** | men API jogabyny görerin | 30 min |
| 4 | Ekran suratyndaky `Serwer diagnostikasy` setirini goýbermek | iň arzan; eýýäm bar | 1 min |

**Men häzir haýsy maglumaty isleýärin (1-nji ýoly saýlasaňyz):**

```
adb logcat -d > velox.log     # ýa-da: programma → Profil → eksport
```

Şonda şu setirler gerek: `VeloxEngine`, `SniperForegroundService`, `Ffi`,
`InvalidCaptcha`, `RateLimited`.

---

## 5. Diňe subut edilen zatlaryň gysga sanawy

| # | Tapyndy | Dereje | Nirede |
|---|---|---|---|
| 1 | Hyzmat ýalňyşlygy **baza ýazylmaýar**, diňe RAM-a (replay ýok) | ✅ subut | `SniperForegroundService.kt:124` |
| 2 | FGS başlamazlygy **tutulmaýar**; Android 15 `dataSync` 6s/24s çägi | ✅ subut (kanun) | `TaskBuilderState.kt:247` |
| 3 | Fonda captcha **çözüp bolmaýar** → her synanyşyk 5-6 isleg → 429 | ✅ subut | `DynamicCaptchaBridge.kt:44` |
| 4 | Radar maglumat ýok bolsa **"Ýer bar"** öýdüp görkezýär (`?: 1`) | ✅ subut | `AirRadarScanner.kt:206` |
| 5 | "0 ýer" hakyky 0 däl, **jadwal çeninden** gelip biler | ✅ subut | `scheduleAirMatrixDays:196` |
| 6 | Rail 5 gün ≈ 100+ isleg, ardyn-ardyn → 1.5–3 min | ✅ subut (hasaplama) | `live_availability.rs:59` |
| 7 | Radar wagty görkezenok ("haçan barlanyldy") | ✅ subut | `ScheduleRadarAndTimetableCards.kt` |
| 8 | 34–43 isleg/min TM-nyň çäginden ýokary | ⚠️ çaklama (janly barlag gerek) | `rate_governor.rs:14` |
| 9 | Konkret haýsy ýerden döwüldi (2 hepde öň) | ❓ barlanylmady (log ýok) | — |

---

## 6. Teklip edilýän düzediş meýilnasy (kod ýazylmady, tassyklaň)

Tertip boýunça — hersi ownuk, aýratyn PR:

**D1 — "Kör uçuş" ýok** (kuwwat: kiçi, gymmaty: ýokary)
- `scheduleTaskAlarms` → `startTask` ýalňyşlygyny tutup, **bazada log** ýaz.
- `startForeground` şowsuz bolsa: tabşyryk `failed` + anyk ýalňyşlyk
  ("hyzmat başlamady: çäk doldu") + "Täzeden synanyş" düwmesi.
- Her tabşyryk döredilende `append_log("Tabşyryk döredildi, gurluşyk taýýar")`.

**D2 — Radar ýalan görkezmesin** (kiçi, ýokary)
- `(est.seats ?: 1) > 0` → `est.seats == null` bolsa göni **"?" / "barlanýar"**.
- `entry == null` + monthKnown → **"barlanmady"**, "0 ýer" däl.
- "0 ýer" diňe **janly** jogapdan soň görkezilsin.

**D3 — Haýal + düşnüksiz radar** (orta, ýokary)
- Her gün barlananda **"barlanýar... 1/5"** + wagty görkez.
- 429/captcha gelende: 5 güniň hemmesini boýama, **"çäk → 45 sekunt"** ýaz.
- Rail: `MAX_LIVE_AVAILABILITY_PROBES` 12 → 4–6 (5 gün üçin).

**D4 — Captcha diwary** (orta, ýokary)
- Fonda captcha çözülmänse: 3 synanyşyk etme, **bir gezek** "captcha gerek"
  habary + bildiriş → ulanyjy bassa, ekranda çözýär.
- Fonda **hiç haçan** täze captcha suratyny çekme (isleg sanyny azaldýar).

**D5 — Barlag infrastruktury** (kiçi, möhüm)
- `docs/`-a "nähili log almaly" görkezme; `adb logcat` bilen.
- (Isleseňiz) TM-de self-hosted runner.

---

_Hiç hili kod üýtgedilmedi. Tassyklaň: D1-den başlalyňmy?_
