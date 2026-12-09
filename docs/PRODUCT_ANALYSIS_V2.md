# VeloxPass — 2-nji analiz: haýsy ýetmezçilikler bar, haýsy akylly funksiýalar gerek

_2026-12-08 · öňki `ROADMAP_SMART_LAYERS.md` (A–E tapgyrlary) gutarnykly ýagdaýda: 8 iş ýerine ýetirildi._
_Bu resminama **täze** tapyndylary we teklibi beýan edýär. Kod ýazylmady — ilki dizaýn (ARENA düzgüni)._

Düzgün: **core bilet-alma logikasy bozulmaýar.** Her teklip «goşmaça gatlak» ýa-da «öçük flag» görnüşinde.

---

## 0. Daşarky çeşmelerden nämeler öwrendik

| Çeşme | Netije (bize degişli) |
|---|---|
| `railway.gov.tm` FAQ | Bilet **15 gün öň** satylýar; onlaýn yzyna gaýtarmak bar (VIP-de tutulýan möçber bar); çagalar, goş goşlary, kupe/plaskart/SW tapawudy — ähli soraglar bar. Ýagny **«biletden soňky» kömek** ulanyjy üçin hakyky agyry. |
| UzRail Watch (Özbegistan) | Deňizdäki bäsdeş: diňe **duýduryş** berýär, bron/pöket etmeýär. Olar Telegram-da ýaşaýar, poll 8 s → 2 s (tölegli derejelerde). Biziň tapawudymyz: **biz özümem bileti alýarys**. Şonuň üçin olaryň `duýduryş + gyssagly pöket` modelini goşup bileris. |
| IRCTC bot (köp ulanyjy) | 3DS OTP-ni **çat arkaly** soramak işleýär; ulanyjylar muny kabul edýär. Ýöne parol/kart saklamak howply — biz saklamaýarys (dogry). |
| AydosJs/railway-bot (UZ) | «Kompartamentiň doly boş bolanyny saýla», «aşaky polk gerek», «pökgiň hakyky möhleti serwerden» — **oturgyç saýlamak akyllylygy** ulanyjyny çekýär. |
| Reddit (r/awardtravel, r/unitedairlines) | Iň köp nägilelik: **duýduryş işlemeýär ýa giç gelýär**, «meniň ýerime başga aldy», programma web-den yza galýar. Ýagny **ynamlylyk > funksiýa sany**. |
| Android SMS Resmiler API (Google) | Resmi ýol: `startSmsRetriever` + 11 nyşanly hash — **SMS rugsady gerek däl**. Emma bank SMS-niň formatyny biz ýazmaýarys → bize gabat gelmeýär; häzirki `RECEIVE_SMS` + bildiriş diňläji ýol dogry bolup galýar. Diňe **gizlinlik pozisiýasyny** güýçlendirmeli (aşakda). |
| dev.to / SQLCipher | Ýerli maglumat bazasy **şifrlenmeli**; açary Keystore-dan, kodda däl. «Kägitli arhiw» diýen ýaly. |
| HF: KaptchaOCR / PP-OCRv6 mobil | Captcha üçin **4.3 MB** (tiny) → 20 MB (small) ONNX modeller bar; 28 ms/işlem. Biziň el bilen ýazylan modelimiz bar — model çalşyrmak **hökman däl**, ýöne ätiýaçlyk ýol hökmünde peýdaly. |

---

## 1. Häzirki koddan tapylan ýetmezçilikler (tassyklandy)

| # | Tapyndy | Näme howply / näme ýitýär | Çagaň |
|---|---|---|---|
| G1 | `FLAG_SECURE` diňe **Ghost Cloak** açyk bolsa goýulýar | Ekran ýazgysy / `recents`-däki surat bilen **pasport belgisi, kart maglumaty, OTP** çykyp bilýär | A1 |
| G2 | Bilet «pass kartynda» diňe **QR ikonka** bar, hakyky QR bitmap ýok | Ýapyk (offline) ýagdaýda derwezede görkezip bilmeýärsiň — bu **ynamyň iň uly ýitgisi** | A2 |
| G3 | `RECEIVE_SMS` rugsady bar, OTP hiç ýere ýazylmaýar (gowy) — ýöne **argo audit ýok** | Bir gün log/analitika goşulyp, OTP syzyp biler; häzir kepillik ýok | A3 |
| G4 | Ýerli `velox_engine.db` **şifrlenmedik** (passport, at, telefon bar); diňe kartoçkalar `SecureVault`-da | Telefon ýitse / root bolsa — maglumat açyk | A4 |
| G5 | `BookingLocked` pursatynda-da **gykylykly jaň** çalynýar (pul ödenmedik bolsa-da) | Gijeki 03:00 alarm «bilet aldy» diýip duýdurýar → **ýalan ynam** | A5 |
| G6 | Release imzasy ýok bolsa **debug imza** bilen çykýar | Täzeleme goýup bolmaýar, «şol bir app däl» bolup galýar | A6 |
| G7 | Tema diňe garaňky (Cyber) | Gün şöhlesinde okaňňy kyn; ýaşulular üçin | A7 |
| G8 | Pökgiň «haçan açyljakdygy» barada maglumat ýok | Ulanyjy jaňy elde saklap garaşýar | C3 |
| G9 | Biletden soňky ýol ýok: haýsy oturgyç, haçan çykmaly, goş kadalary, yzyna gaýtarmak | Soraglar FAQ-a gidýär — **goldaw ýükü** | C1 |
| G10 | Duýduryş diňe telefonda; telefona baryp bilmeseň **pökgiň habary ýok** | Açar pursatda ýitirilýän pökgi | B1 |

---

## 2. Teklipler — 3 topar (her topar aýratyn PR)

### Tapgyr A — «Ynam we gizlinlik» (iň arzan, iň täsirli)

| ID | Funksiýa | Näme üçin | Nähili (öçüg/ýokary dereje) | Ölçeg |
|---|---|---|---|---|
| **A1** | **Ekran goragynyň hemişelik ýagdaýy** | G1 | `SecureScreenEffect(alwaysSecure = true)` esasy ekranlarda (checkout, bilet, sazlamalar, OTP); `setRecentsScreenshotEnabled(false)` (API 33+); sazlamalarda «ekran ýazgysyna rugsat» diňe debug üçin | 0 wizual üýtgeşme |
| **A2** | **Hakyky offline QR** | G2 | `zxing` eýýäm `libs.versions.toml`-da; bilet belgisinden QR bitmap döretmek (keşde saklamak), PDF-e-de goşmak | Derwezede skan bolar |
| **A3** | **OTP gizlinlik kepilligi** | G3 | `RedactionHelper`-e OTP/`kod: \d{4,8}` nusgasyny goşmak; log ýazýan ýerlere **test** («OTP logdan geçmeýär»); `cargo clippy` ýaly statik barlag: `LogLevel` bilen OTP umumy funksiýa **ýok** | Test ýaşyl |
| **A4** | **Ýerli DB-ni şifrlemek (tapgyr 1: meýdan derejesi)** | G4 | SQLCipher çalt däl (Rust `rusqlite` + OpenSSL — agyr). Ilki **passport/telefon meýdanlaryny** `SecureVault` açary bilen şifrlemek, soňra doly SQLCipher ähmiýetli ädim. Her ädimde migrasiýa testi | Köne maglumat okalýar |
| **A5** | **«Diňe satyn alnanda jaň» sazlamasy** | G5 | `isAlarmOnBookingLocked` (default **on**, öňki ýaly), ýöne gijeki (23:00–07:00) **diňe titreme**; `BookingLocked` üçin aýratyn ses | Ulanyjy saýlaýar |
| **A6** | **Release imzasynyň berk Kadasy** | G6 | `strictRelease`-ny CI-da **hemişe** açmak (internal build hem). Imza ýok bolsa **fail**, «debug bilen çykarma» | CI ýaşyl/gyzyl |
| **A7** | **Ýagty/garaňky tema + ýazgy ululygy** | G7 | `CyberTheme`-e `lightColorScheme` goşmak; `fontScale` 1.0–1.3; trilingwal | Vizual test |

### Tapgyr B — «Tizlik» (ölçeg bar, indi ulanmaly)

| ID | Funksiýa | Näme üçin | Nähili | Ölçeg |
|---|---|---|---|---|
| **B1** | **Burst penjiresini awtomatik arma etmek** | B1 (öňki PR #132) diňe gural; heniz hiç kim penjire açmaýar | Meýilnamanyň `release_at` (15 gün / 00:00) töwereginde **±20 s** penjire; `prewarm_session` gutarandan soň; `High` degmeýär | `burst_status` log |
| **B2** | **Adaptiw poll tizligi** (meýilnamada bar) | D3 sanlary boş ýatyr | 429 köpelse **ýuwaşat**, üýtgewsiz jogap gelende **ýalt** (çäk: burst-dan çalt däl); her karar üçin 1 log setiri | D3 median |
| **B3** | **«Möhlet nämä çenli» duýduryşy** | Ulanyjy jaňy elde saklaýar (G8) | Pökgiň `15 gün öň 00:00` gutarýan wagtyny bilet kartoçkasynda görkezmek + «jaň 23:58-de goýuldy» ýazgysy | – |
| **B4** | **Tor öňünden taýýarlygy** | Sessyýa/TLS öňünden gyzdyrylýar, ýöne diňe bir gezek | Pökgi açylmazyndan **60 s öň** ikinji gezek gyzdyrmak; DNS/TLS-iň kesilmegini barlamak | D3 median peselýär |

### Tapgyr C — «Özüne çekiji» (uly, ýöne 3‑4 hepde)

| ID | Funksiýa | Näme üçin (bazar subutnamasy) | Risk / çäk |
|---|---|---|---|
| **C1** | **Biletden soňky ýol ýazgysy** («Ädimme-ädim»): haýsy oturgyç, haçan stansiýa, haýsy resminama, goş kadalary, yzyna gaýtarmak kalkulýatory | Railway FAQ-iň iň köp soralýan soraglary; UzRail/Reddit: ulanyjy «bilet aldym, indi näme?» diýip ýitirýär | Diňe **ýerli** maglumat, täze tor ýoly ýok |
| **C2** | **Oturgyç haýyşy** (aşaky polk, penjire, kompartement doly) | AydosJs bot: «top-polka kim isleýär?» — takyk tapawut | Sazlamada 3 sanysaýlaw; bilet saýlawda ulanylýar; bank tarapy üýtgemeýär |
| **C3** | **«Haçan açylýar» çaklamasy (diňe maglumat)** | B3 meýilnamada: soňky 30 günüň taryhyndan «köplenç 23:40-da açylýar» | **Hiç karar** kabul etmeýär — diňe ýazgy |
| **C4** | **Telegram / Webhook duýduryşy (öçük)** | UzRail Watch, IRCTC botlar: ulanyjylar telefondan başga ýerde-de habar isleýär; maşgala agzalarynyň pökgi synlamagy | **Diňe reýs/sene/status** iberilýär — **pasport, at, karta, OTP asla iberilmeýär**. `webhook_url` ulanyjynyň özünde; flag default off |
| **C5** | **Pökgiň «jemleme kartasy»** (widget + Quick Settings kafel) | Reddit: «app-i açman görmek» islegi | Android 12+ widget; maglumat ýerli |
| **C6** | **Maşgala profilleri** (E5-dan öň) | Bir gezekde 3-4 adam üçin bilet — häzir her gezek el bilen | Diňe saklanan profiller; pasport şifrlenen (A4) |

---

## 3. Näme **etmeýäris** (anti-features)

* **Analitika SDK-lary / Firebase** — pasport maglumaty bolan app üçin töwekgelçilik; telemetriýa diňe ýerli, ulanyjy eksport edýär.
* **Hasap (login) we bulut sinhronizasiýasy** — ilki bilen howpsuzlyk, soň funksiýa.
* **Awto-OK (captcha/OTP-niň töwereginden geçmek)** — bu «akylly» däl, bu döwük; bank pökgüni we şertleri bozýar.
* **Gaty köp poll (2 s-den çalt)** — IP-ni ýakýar; 429 merdiveni bar (barlanan).

---

## 4. Barlag meýilnamasy (her PR üçin)

1. Rust: `cargo clippy --all-targets -D warnings --locked` + `cargo test --locked`.
2. Android: `./gradlew testDebugUnitTest` + detekt.
3. Her funksiýa üçin **1 negatiw test** («ýalňyş ýagdaýda işlemeýär»).
4. Core kepilligi: `sniper_runner`/`payment_coordinator` diff-de **dälde** bolsa — aýratyn PR islesin.
5. TK/RU/EN setir deňligi (`scripts/check_architecture.sh` + täze barlag).

---

## 5. Täklip edilýän tertip (issue → PR)

| Sira | Toplum | Näme | Näme üçin ilki | Ölçeg |
|---|---|---|---|---|
| 1 | A1+A5 | Ekran goragy + jaň sazlamasy | 1–2 sagatlyk iş, howpsuzlyk + ýalan jaň ýok | S |
| 2 | A2 | Hakyky offline QR | Derwezede işleýär — iň görnükli ýeňiş | S |
| 3 | A3 | OTP log kepilligi + test | Howpsuzlyk kadasy | S |
| 4 | A6 | Release imza berkligi | Täzeleme ýoly | S |
| 5 | B1 | Burst penjiresi awtomatik | Bar guraly işledýäris | M |
| 6 | A4 | DB meýdan şifrlemesi | Gizlinlik | M |
| 7 | C1 | Biletden soňky ýol ýazgysy | Goldaw ýüküni peseldýär, «master app» duýgusy | M |
| 8 | B2 | Adaptiw pacing (flag) | D3 maglumatyna daýanýar | M |
| 9 | C2 | Oturgyç haýyşy | Bäsdeşden tapawut | S/M |
| 10 | C4 | Telegram/webhook (öçük) | Uzakdan duýduryş | M |
| 11 | C5/C6 | Widget + profiller | Gündelik ulanyş | M |

---

## 6. Ilkinji ädim (tassyklaň)

**Tapgyr A (1–6)** — bäş ownuk PR: howpsuzlyk, QR, OTP kepilligi, imza, jaň.
Hiç biri bilet-alma logikasyna degmeýär; hersiniň öz testi we öz PR-y bar.

Soňra **B1** (tizlik) we **C1** (biletden soňky ýol).

> Islendik üýtgeşme diňe sen tassyklandan soň koda geçýär.
