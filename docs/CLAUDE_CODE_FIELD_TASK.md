# Claude Code — ýerli barlag tabşyrygy (VeloxPass)

> **Bu faýl nämäniň üçin?** Sen (Claude Code) Türkmenistanda, ýerli internetde
> işleýärsiň. Şol ýerde `turkmenistanairlines.tm` we `railway.gov.tm` açylýar.
> Meniň (bulutdaky agentiň) interneti ol ýerlere ýetmeýär (`SSL_ERROR_SYSCALL`).
> Şonuň üçin hakyky API-iň nähili jogap berýändigini **diňe sen barlap bilersiň**.
>
> **Işiň:** aşakdaky synaglary geçir, hiç zat üýtgetme, netijäni bir `.md`
> faýla ýaz, men oňa görä düzediş ýazaryn.

---

## 0. Iň birinji düzgün

**KODY ÜÝTGETME. COMMIT ETME. PUSH ETME.**

Bu bir **ölçeg işi**, düzediş däl. Sen diňe:
1. API-lere isleg iberip, jogaby ýazyp alýarsyň,
2. haýsy ýerde näme bolýandygyny anyklaýarsyň,
3. netijäni `docs/FIELD_REPORT_YYYY-MM-DD.md` faýlyna ýazýarsyň.

Sebäbi: men hasabatsyz düzediş ýazsam, ýene bir zady döwüp bilerin. Ilki
hakyky maglumat, soňra anyk düzediş.

---

## 1. Berjaý etmeli howpsuzlyk düzgünleri (hökman)

| Düzgün | Sebäbi |
|---|---|
| **Isleg arasy azyndan 3 sekunt** goý | 1.4 s-den has çalt isleg = `429 Too Many Attempts` |
| Bir synagda **20-dan köp isleg iberme** | seniň IP-iň bloklanmagynyň öňüni al |
| **Hiç haçan satyn alma / bron etme** | `CreateBooking` **ÇAGYRMA**. Diňe `GetAirAvailability*` |
| **SMS kody (OTP) iberme / sorama** | `customers/auth/login` diňe **bir gezek**, parol bilen |
| **Hiç hili hakyky adam maglumaty ýazma** | at, pasport, telefon — synaglarda **ýasama** |
| **Açar/paroly hasabata ýazma** | `api_secret` bar bolsa `[REDACTED]` ýaz |
| **Captcha-ny adam çözmeýär, sen hem çözme** | diňe "captcha çykyşyňy" **sana**, çözme |
| Isleglerde **`User-Agent`-y sakla** | faýldaky görnüşi bilen (aşakda) |

Git-de diňe **bir sany `.md`** goşulýar. Başga faýl ýok.

---

## 2. Näme barlamaly — 5 sany sorag

Bular meniň hasabatyndan gelýän gümanlar. Sen olary **hakyky maglumat** bilen
tassykla ýa-da ret et:

| # | Sorag | Näme üçin möhüm |
|---|---|---|
| **S1** | `GetAirAvailability` hakykatdan **captcha** talap edýärmi? Näçe islegden soň? | Programa fonda captcha çözüp bilmeýär → tabşyryk işlemeýär |
| **S2** | `429 Too Many Attempts` nähili tizlikde başlaýar? | Häzir programma 34–43 isleg/min iberýär |
| **S3** | `GetAirAvailabilityForMonth` berýän "0 ýer" dogrumy? Janly `GetAirAvailability` bilen deňeşdir | Ekranda "1 ýer → 0 ýer" ýalňyşlygy bar |
| **S4** | Rail (`/booking` + checkout) bir güne näçe wagt alýar? | 5 gün 100+ isleg = 1.5–3 min |
| **S5** | Rail-e captcha barmy? | Bolsa, 5 günlük barlag has haýal bolar |

---

## 3. Taýýarlyk

```bash
cd /path/to/velox-pass

# 1) API açar/paroly koddan al (hasabata ýazma!)
grep -n "DEFAULT_API_LOGIN\|DEFAULT_API_SECRET" crates/provider_aviation/src/config.rs

# 2) User-Agent görnüşi (koddan)
grep -n "fn user_agent" -A6 crates/provider_aviation/src/config.rs

# 3) Kömekçi skript döret (git-e goşma!)
mkdir -p /tmp/vx && cat > /tmp/vx/hit.sh <<'SH'
#!/usr/bin/env bash
# Bir isleg: status, wagt, ululyk we ilkinji 300 nyşan
# ulanyş: hit.sh <at> <method> <url> [json-body]
set -uo pipefail
NAME="$1"; METHOD="$2"; URL="$3"; BODY="${4:-}"
UA="Android/14;SM-A155F;1.0.0;$(printf '%s' 'local-probe' | md5sum | cut -c1-32)"
H=(-H "User-Agent: $UA" -H "Accept: application/json" -H "X-Language: tk" -H "Accept-Language: tk")
[ -n "${TOKEN:-}" ] && H+=(-H "Authorization: Bearer $TOKEN")
if [ -n "$BODY" ]; then
  H+=(-H "Content-Type: application/json")
  OUT=$(curl -sS -m 40 -w '\n__META__%{http_code} %{time_total} %{size_download}' \
        -X "$METHOD" "${H[@]}" --data "$BODY" "$URL" 2>&1)
else
  OUT=$(curl -sS -m 40 -w '\n__META__%{http_code} %{time_total} %{size_download}' \
        -X "$METHOD" "${H[@]}" "$URL" 2>&1)
fi
META=$(printf '%s' "$OUT" | grep -o '__META__.*' | sed 's/__META__//')
BODYOUT=$(printf '%s' "$OUT" | sed '/__META__/d' | head -c 300)
printf '%s\t%s\t%s\n' "$NAME" "$META" "$(printf '%s' "$BODYOUT" | tr '\n' ' ')"
SH
chmod +x /tmp/vx/hit.sh
```

Netijäni bir faýla ýygna:

```bash
LOG=/tmp/vx/results.tsv
: > "$LOG"
printf 'synag\tstatus\tsenekunde\tbaýt\tjogap(300)\n' >> "$LOG"
```

---

## 4. Synaglar

### T1 — API token (bir gezek)

```bash
BASE=https://turkmenistanairlines.tm
TOKEN=$(curl -sS -m 30 -X POST "$BASE/api/v1/auth/login" \
  -H 'Content-Type: application/json' -H 'Accept: application/json' \
  -H 'X-Language: tk' -H "User-Agent: Android/14;SM-A155F;1.0.0;$(printf 'local-probe'|md5sum|cut -c1-32)" \
  --data "{\"login\":\"<config-den>\",\"password\":\"<config-den>\"}" \
  | grep -o '"token":"[^"]*"' | cut -d'"' -f4)
echo "token uzynlygy: ${#TOKEN}"   # hasabata diňe uzynlygy ýaz
```

> `token` tapylmasa — jogabyň **gurluşyny** ýaz (`keys: [...]`), açar görkezme.

### T2 — Captcha diwary (S1) ⬅ iň möhüm

Küçük bir gözleg iber we **mundan soň 6 gezek** gaýtala (her gezek ≥3 s):

```bash
export TOKEN
for i in 1 2 3 4 5 6; do
  /tmp/vx/hit.sh "T2-$i" POST "$BASE/api/v1/GetAirAvailability" \
   '{"from":"ASB","to":"CRZ","date":"2026-12-15","adult":1,"child":0,"infant":0,"key":"","captcha_api":""}' \
   | tee -a "$LOG"
  sleep 3
done
```

**Ýazmaly:**
- haýsy islegde `402` ýa-da `"isCaptcha":true` çykyş etdi (1-nji? 3-nji?)
- `429` haýsy islegde başlady
- `402` jogabyň içinde `isCaptcha` barmy, `key` barmy

### T3 — Çalt režim (S2): çäk nireden başlaýar

Bir gezek **5 isleg, aralyk 1.4 s** (programmanyň hakyky tizligi):

```bash
for i in 1 2 3 4 5; do
  /tmp/vx/hit.sh "T3-fast-$i" POST "$BASE/api/v1/GetAirAvailability" "$BODY" | tee -a "$LOG"
  sleep 1.4
done
```

Soň **5 isleg, aralyk 5 s**:

```bash
for i in 1 2 3 4 5; do
  /tmp/vx/hit.sh "T3-slow-$i" POST "$BASE/api/v1/GetAirAvailability" "$BODY" | tee -a "$LOG"
  sleep 5
done
```

**Ýazmaly:** haýsy aralykda 429 **ýok**, haýsynda **bar**.

### T4 — "0 ýer" dogrumy? (S3) ⬅ iň möhüm

Şol bir gün üçin **iki ýol** bilen soranyňda deňeşdir:

```bash
# a) aýyň jadwaly (radar şuny ulanýar)
/tmp/vx/hit.sh "T4-month" POST "$BASE/api/v1/GetAirAvailabilityForMonth" \
  '{"from":"ASB","to":"CRZ","month":"2026-12","adult":1}' | tee -a "$LOG"
sleep 3

# b) janly barlag (hakyky ýer sany)
/tmp/vx/hit.sh "T4-live" POST "$BASE/api/v1/GetAirAvailability" \
  '{"from":"ASB","to":"CRZ","date":"2026-12-15","adult":1,"child":0,"infant":0,"key":"","captcha_api":""}' \
  | tee -a "$LOG"
```

**Ýazmaly (jogabyň doly görnüşi bilen):**
- aýyň jadwaly şol gün üçin näme diýýär? (`seat` meýdany barmy? 0? null?)
- janly barlag näme diýýär? (offers boşmy? baha bar?my?)
- **Ikisi gabat gelýärmi?**

Eger aýyň jadwaly "0" diýip, janly barlag "3 ýer" diýse → ekrandaky
"0 ýer" **ýalňyş**. Bu tapyndy iň möhüm.

### T5 — Rail: bir günüň wagty (S4)

```bash
RAIL=https://railway.gov.tm
/tmp/vx/hit.sh "T5-rail-search" GET "$RAIL/booking?source=17&destination=4&date=2026-12-15&adult=1&child=0" \
  | tee -a "$LOG"
```

Soň şol jogapdan bir `checkout` salgysyny alyp (**bir sany**), ony hem ölçe:

```bash
# URL-i T5 jogabyndan al, aşakdaky ýere goý:
/tmp/vx/hit.sh "T5-rail-checkout" GET "$RAIL<checkout-path>" | tee -a "$LOG"
```

**Ýazmaly:**
- gözleg näçe sekunt? (10 s? 30 s?)
- checkout näçe sekunt?
- **bir gün = näçe isleg** (checkout sanyny sana)
- captcha çykýarmy? (`T5` jogabynda `captcha`, `robot` sözi barmy)

Şondan soň hasapla: **5 gün ≈ näçe sekunt** = `(gözleg + N×checkout) × 5`

### T6 — 429-dan soň näçe wagt garaşmaly

Bir gezek 429 alanyňdan soň, **45 sekunt** garaş we ýene bir isleg iber:

```bash
sleep 45
/tmp/vx/hit.sh "T6-after-cooldown" POST "$BASE/api/v1/GetAirAvailability" "$BODY" | tee -a "$LOG"
```

**Ýazmaly:** `Retry-After` header barmy? Näçe? 45 s-den soň açyldymy?

> `Retry-After`-y görmek üçin: `curl -sS -D - -o /dev/null ...` ulanyp bilersiň.

### T7 — Captcha suraty näçe gezek çekilýär

Programma captcha gerek bolanda `api/v1/captcha/finding`-den **täze surat**
çekýär. Ölçe:

```bash
/tmp/vx/hit.sh "T7-captcha-img" GET "$BASE/api/v1/captcha/finding" | tee -a "$LOG"
```

**Ýazmaly:** jogap PNG-my? Ululygy näçe? Her gezek täze suratmy (2 gezek sorap
deňeşdir)?

---

## 5. Hasabat faýly — hut şu gurluşda

`docs/FIELD_REPORT_YYYY-MM-DD.md` döret. **Şu bölümleri goý** (boş goýsaň hem
"maglumat ýok" diýip ýaz, bölümi aýyrma):

```markdown
# Ýerli barlag hasabaty — YYYY-MM-DD

## 0. Şertler
- Ýer: <şäher>, internet: <operators>, Wi-Fi/hüjümli
- Wagt: HH:MM–HH:MM (Aşgabat)
- Enjam: <telefon/notebook>, OS
- Işledilen commit: <git rev-parse --short HEAD>
- Geçirilen isleg sany: <N>

## 1. Jemi netije (3–5 setir)
<Iň möhüm 3 tapyndy. Gysga.>

## 2. S1 — Captcha diwary
- Haýsy islegde çykyş etdi: <...>
- `isCaptcha` meýdany: <bar/ýok>
- Netije: **<tassyklandy / ret edildi / belli däl>**

## 3. S2 — 429 çägi
| Aralyk | Isleg sany | 429 çykyş etdi? |
|---|---|---|
| 1.4 s | 5 | <...> |
| 5 s | 5 | <...> |
- `Retry-After`: <...>
- Netije: **<...>**

## 4. S3 — "0 ýer" dogrumy
| Çeşme | Jogap |
|---|---|
| GetAirAvailabilityForMonth | <...> |
| GetAirAvailability (janly) | <...> |
- Gabat gelýärmi: **<ýa-ha / ýok>**
- Netije: **<...>**

## 5. S4 — Rail wagty
| Ädim | Sekunt | Isleg sany |
|---|---|---|
| Gözleg | <...> | 1 |
| Checkout | <...> | <N> |
| **5 gün (hasaplanan)** | <...> | <...> |
- Captcha: <bar/ýok>
- Netije: **<...>**

## 6. S5 — Goşmaça synaglar (T6, T7)
<...>

## 7. Näme işlände, näme işlänok (göz bilen)
- Programma: <işleýär / işlemeýär>, näme görkezýär
- Bildiriş panelinde hereketli bildiriş: <bar/ýok>
- Tabşyryk döredilende näme bolýar: <...>

## 8. Çaklamalarym (subut edilmedik)
<"meniň pikirimçe..." — aýry bölümde, anyk maglumatdan aýratyn>

## 9. Nämäniň üçin maglumat ýetmedi
<...>

## Goşmaça: çig maglumat
<results.tsv-iň mazmuny (açar/parol/token ýok!)>
```

---

## 6. Näme etmeli däl (anti-nusga)

- ❌ Kody düzedip başlama ("meniň pikirimçe şu ýerde bug bar" — diňe ýaz, düzetme)
- ❌ `CreateBooking`, `customers/auth/login`-yň OTP bölegi, töleg endpoint-lerini çagyrmak
- ❌ Captcha-ny **çözmäge** synanyşmak (diňe barlygyny ýaz)
- ❌ Hakyky adam maglumatlaryny (at, pasport, telefon) ulanmak
- ❌ Açar, token, parol, `api_secret`-y hasabata ýa-da loga ýazmak
- ❌ Islegleri parallel goýbermek (governor hem yzygiderli işleýär)
- ❌ `--insecure` / TLS barlagyny öçürmek — ýalňyş netije berer

---

## 7. Iş gutaranda

1. `docs/FIELD_REPORT_YYYY-MM-DD.md` ýaz.
2. Diňe şol faýly commit et:
   ```bash
   git add docs/FIELD_REPORT_YYYY-MM-DD.md
   git commit -m "docs: local field report (API behaviour, no code changes)"
   git push
   ```
3. Maňa gysgaça aýt: **haýsy 5 sorag tassyklandy, haýsy ret edildi**.

Şondan soň men anyk düzediş ýazaryn — çaklama bilen däl, seniň maglumatyň bilen.

---

## Goşmaça: kodyň niresinde näme bar (salgy)

Bular seniň barlaglaryňy kodyň bilen deňeşdirmek üçin:

| Zat | Faýl | Setir |
|---|---|---|
| Howa API bazasy | `crates/provider_aviation/src/config.rs` | 5–7 |
| API açar/parol | şol faýl | `DEFAULT_API_LOGIN/SECRET` |
| User-Agent gurluşy | şol faýl | 73–79 |
| Isleg atlary (endpoints) | `crates/provider_aviation/src/tm_endpoints.rs` | 297, 354 |
| Captcha çözüş sikli | şol faýl | 351–400 |
| 429 → garaşmak | `crates/provider_aviation/src/tm_client.rs` | 336–350 |
| Isleg aralygy (1.4 s) | `crates/infra_http/src/rate_governor.rs` | 14–15 |
| Rail bazasy | `crates/provider_railway/src/client.rs` | 16 |
| Rail: 12 barlag çägi | `crates/provider_railway/src/live_availability.rs` | 13, 59 |
| Radar "1 ýer" ýalňyşlygy | `android/feature/schedule/.../AirRadarScanner.kt` | 206 |
| Log ýitirilýän ýer | `android/feature/sniper/.../SniperForegroundService.kt` | 124 |

**Iň soňky maslahat:** haýsy synag nätanyş bolsa, şol biriniň **jogabynyň doly
görnüşini** ýaz (boş setir hem maglumat). "Işledi/işlemedi" ýazmak ýeterlik däl —
men gurluşy görmeli.
