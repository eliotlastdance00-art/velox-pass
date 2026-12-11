# A4 — Ýerli maglumat bazasynda duýgur meýdanlary şifrlemek

_2026-12-08 · `docs/PRODUCT_ANALYSIS_V2.md` A4 · Rust tarapy (kod öňünden dizaýn)_

## 1. Häzirki ýagdaý (barlanan)

| Ýer | Näme saklanýar | Gorag |
|---|---|---|
| `tasks.config_json` | at, familiýa, dogum senesi, **pasport belgisi**, telefon, e-poçta | ❌ açyk |
| `tasks.booking_hold_json` | bron maglumatlary (at, oturgyç, baha) | ❌ açyk |
| `tasks.last_error` / `task_logs.message` | hyzmat salgylary (redaksiýa edilýär) | ⚠️ ulanyjy geçirýär |
| `app_kv` | sazlamalar, keşler | ❌ açyk |
| Android `SecureVault` | kartoçka maglumatlary | ✅ Keystore |
| `velox_engine.db` faýly | ählisi ýokarda | ❌ **bitewi şifrleme ýok** |

Şeýlelik bilen: telefon ýitse ýa-da root arkaly `velox_engine.db` alynsa — **pasport we at açyk**.

## 2. Näme etmeli (3 tapgyr, hersi aýratyn PR)

### Tapgyr 1 — meýdan derejesinde şifrleme (şu PR)
- Täze Rust moduly: `crates/infra_sqlite/src/field_crypto.rs`
  - `SecretKey` — 32 baýt, Android Keystore-dan (FFI) gelýär; Rust ony ýatda saklaýar, ähli meýdanlar üçin bir açar.
  - Format: `v1:<nonce_hex>:<ciphertext_hex>` — wersiýa belgisi goşulýar, goşmaça göçürmek aňsat.
  - AEAD (ChaCha20-Poly1305 nusgasy; `aes-gcm` ýa-da `chacha20poly1305` sandboxda ýok → **täze baglylyk goşulýar**, CI-de barlanýar).
  - `encrypt_if_present` / `decrypt_if_present`: boş we eýýäm `v1:` bilen başlaýan meýdanlar üçin idempotent.
- Näme şifrlenýär: `config_json` (bitewi JSON), `booking_hold_json`, `last_error`.
  - Sebäbi: JSON-yň içinden meýdan saýlamak (at/pasport) döwülmegi aňsat; bitewi şifrlemek **birmeňzeş** we ynamly.
  - `INSERT/SELECT` üçin `encrypt`/`decrypt` diňe şol sütünlerde.
- `tasks.content_hash` **açyk galýar** (ýokarky barlaglar üçin gerek) — dublikat goragyna täsir etmeýär.
- Açar ýok bolsa (köne build): meýdanlar açyk ýazylýar, logda **bir gezek** duýduryş; şifrleme işjeň bolsa `v1:` görnüşi.

### Tapgyr 2 — Android Keystore köprüsü
- Kotlin: `FieldKeyProvider` — `EncryptedSharedPreferences`-da 32 baýtlyk `key` (ýa-da Keystore bilen örtülen DEK).
- FFI: `VeloxEngine::new_with_field_key(db_path, key: ByteArray, ...)`; açar berilmesе — tapgyr 1-iň duýduryş ýoly.
- `EngineRuntimeHolder` açary geçirýär; täze gurnama → täze açar → köne maglumat okalmazlygy üçin **migrasiýa** (tapgyr 3).

### Tapgyr 3 — migrasiýa + doly şifrleme
- `schema_migrations`-e `3` goşulýar: ilkinji açylyşda bar bolan açyk setirler şifrlenýär, soňra `PRAGMA` ýazgysy.
- Iň soňky ädim (aýratyn PR): SQLCipher-e geçiş (`rusqlite` + `bundled-sqlcipher`) — doly faýl şifrlemesi. Bu **uly** üýtgeşme: NDK build, migrasiýa, öndürijilik barlagy.

## 3. Howpsuzlyk düzgünleri

1. **Açar hiç wagt loga ýazylmaýar**; `Debug` implementasiýasy redaktirlenen görnüşde.
2. Açar Rust tarapynda `SecretKey` (zeroize) görnüşinde saklanýar; nusgalary minimal.
3. Şifrleme barlagy şowsuz bolsa → **okamak ret** (`DomainError::Protocol`), sessiz açyk düşürmek ýok.
4. `v1:` prefiksi köne (açyk) maglumat bilen garyşmazlygy kepillendirýär.
5. Açar ýitse — maglumat **okalmaz** (dogry hereket); ulanyjy täze meýilnama döreder.

## 4. Synag meýilnamasy

- `field_crypto`: tegeleme (round-trip), nädogry nonce/ciphertext → ret, `v1:`-syz setir → ret.
- `infra_sqlite`: `create_task` → bazada **açyk pasport ýok** (grep), `get_task` → dogry at.
- Migrasiýa: açyk setir → şifrlenen setir → okalýar.
- Orinji testler: 2 sany meýilnama döredip, biri beýlekä täsir etmeýär.

## 5. Täsir

- Bilet-alma logikasy (`sniper_runner`, `payment_coordinator`) **degrilmeýär**: olar `SniperTaskConfig`-y şeýle-şeýle alýar.
- Öndürijilik: JSON şifrleme ~1 µs — goşmaça 0.01% (ýok hasap).
- Keş/indeksler: `content_hash` açyk; gözleg indeksleri üýtgemeýär.

> Bu resminama diňe **dizaýn**. Kod tapgyr 1-dan başlaýar; her tapgyr aýratyn PR + hasabat.
