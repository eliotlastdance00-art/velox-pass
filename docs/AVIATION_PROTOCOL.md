# VeloxPass Aviation Protocol & Reverse-Engineering Reference

> Machine-readable key-value specification: [`docs/aviation_recon_kv.json`](./aviation_recon_kv.json)  
> **Live-verified 2026-12-10** from a Turkmenistan IP (see §7). Where this file
> and the server disagree, the server wins — §7 lists every correction.
>
> Scope split: **Phase 4 implements Domestic flights (`turkmenistanairlines.tm`, `typeFlight = "1"`)**. International routes (`.tm` external, `.com` DRCT NDC, `.tr` Hakimtur) are tracked in GitHub Issues for a dedicated follow-up phase.

---

## 1. `turkmenistanairlines.tm` Architecture (`v2.2.17` APK Verified)

- **Reachability:** `https://turkmenistanairlines.tm/` (`217.174.227.170`, `openresty`). Returns `HTTP 403` outside Turkmenistan IP space; executes directly on-device inside Turkmenistan.
- **Two-Layer Bearer Auth (`ApiAuthInterceptor`):**
  1. **App API Token (`Authorization: Bearer <api_token>`):** Obtained via `POST /api/v1/auth/login` with `{"login": "android", "password": "<ApiKeyHelper.android>"}` and refreshed via `POST /api/v1/auth/login`. `POST /api/v1/refresh_api_token` is **dead on the live server (HTTP 500 `{"message":"Server Error"}`)** — the client remembers one 5xx and goes straight to `auth/login` from then on (#150). Used for **airport, captcha and bank calls without touching customer phone credentials**.
  2. **Customer Token (`X-Customer-Authorization: Bearer <customer_token>`):** Obtained via `POST /api/v1/customers/auth/login` (`{"phone", "password"}`) and attached when creating bookings / listing customer tickets.
- **Required Client Headers (`ApiUserAgentInterceptor`):**
  - `user-agent`: `Android/<os_release>;<manufacturer>/<model>;v<app_version>;<md5(device_id)>`
  - `X-Language`: `tk` | `ru` | `en`
  - `content-type`: `application/json` (except `GetAirAvailabilityForMonth`, which uses `multipart/form-data`)

---

## 2. Domestic Flight Flow (`typeFlight = "1"`, `resident = "1"`)

1. **Airports:** `GET /api/v1/GetInternalPorts` (optional `?from=<portcode>`) returns `ASB`, `KRW`, `MYP`, `TAZ`, `CRZ`, `KEA` (Kerki), `BKN` (Balkanabat), etc. Kerki is **`KEA`**, not `LBZ` — the code already used `KEA`; only the old docs said `LBZ` (#150).
2. **Monthly Schedule / Calendar:** `POST /api/v1/GetAirAvailabilityForMonth` (`multipart/form-data`, `departMonthDate = MM/dd/yyyy`) returns `data.result.depart.availabledDate` map (`price`, `seat`).
   - ⚠️ **Requires a customer token.** Without it the server answers `HTTP 330 {"success":false,"message":"You must login","data":"bloc"}` (#146). The app token alone is no longer enough.
3. **Live Availability Search:** `POST /api/v1/GetAirAvailability` (`departDate = MM/dd/yyyy`). Also requires the customer token (`330` otherwise, #146).
   - If `data.isCaptcha == true` or the server returns HTTP `402` (`Invalid Captcha`), fetch `GET /api/v1/captcha/finding`, strip the 22-char `data:image/png;base64,` prefix, prompt via `CaptchaPrompt`, and retry with `key` + `captcha_api`. The live body is `{"sensitive": <bool>, "key": "...", "img": "..."}` — `sensitive` is new and currently informational only (#150).
   - Parses `data.searchKey` and `data.result.depart.selectedDate[]` (`searchId`, `connectedFlight[]`, `BookingClassList[]` with `bookingClassId`, `cabin`, `seat`, `pricingInfo`, `fareBaggageAllowance`).
4. **Booking Hold (`CreateBooking`):** `POST /api/v1/CreateBooking` with flat **1-based** passenger keys:
   - `${type}gender${i}` (`male`/`female`), `${type}name${i}`, `${type}surname${i}`, `${type}dob${i}` (`MM/dd/yyyy`), `${type}citizenid${i}`, `${type}docser${i}`, `${type}expdt${i}` (`MM/dd/yyyy`), where `type` is `adult` (`>=12`), `child` (`5..12`), or `infant` (`<5`).
   - Plus `contactName`, `contactSurname`, `contactEmail`, `subscriberNumber`, `paymentType` (`halkbank`, etc.).
   - Returns `data.checkoutUrl`, which flows into `PaymentGateway::submit_card_payment`.
5. **Rate Limits & Release Window:**
   - HTTP `429` / `450` (`RequestLimitException`: `"Ticket search limit exceeded per minute"`).
   - Domestic inventory typically releases **30 days** ahead (`AIR_RELEASE_ADVANCE_DAYS = 30`).

---

## 3. Deferred International Sources (Tracked in GitHub Issues)

- **`turkmenistanairlines.tm` External:** `GetExternalPorts`, `typeFlight = "2"`, TMT pricing, passport expiry required.
- **`turkmenistanairlines.com` (DRCT NDC):** 13 international airports (`ASB` + 12 hubs), USD/EUR. **Not reachable from Turkmenistan**: `161.35.200.218:443` refuses the connection (~2 s). The old "globally accessible" claim only holds outside TM (#149).
- **`turkmenistanairlinestr.com/tr-TR` (Hakimtur):** ASP.NET MVC behind Cloudflare, USD. **Not reachable from Turkmenistan**: Cloudflare edge `188.114.96.1` times out after ~15 s (#149).

---

## 7. Corrections from the 2026-12-10 live probe (TM IP)

Every row below was observed from a Turkmenistan connection through Claude Code
(`docs/CLAUDE_CODE_FIELD_TASK.md`). Issue references in parentheses.

| What | Old doc said | Live server (2026-12-10) |
|---|---|---|
| `POST /api/v1/refresh_api_token` | works | **HTTP 500 `{"message":"Server Error"}`** (#150) |
| Missing gateway token | — | `403 {"message":"Forbidden","token_type":"client"}` (#147) |
| Expired/wrong gateway token | `401` = captcha | `401 {"message":"Unauthorized","token_type":"client"}` — **token bug, not captcha** (#147) |
| Search/calendar without customer login | app token enough | `330 {"success":false,"message":"You must login","data":"bloc"}` (#146) |
| Kerki port code | `LBZ` | `KEA` (code was already right, docs were not) (#150) |
| `GET /api/v1/captcha/finding` | `key`, `img` | `sensitive` (bool), `key`, `img` (#150) |
| `POST /api/v1/auth/login` | — | `{"token":"<80 chars>"}` (#150) |
| `.com` from TM | globally accessible | connection refused (~2 s), unusable (#149) |
| `.tr` from TM | behind Cloudflare | 15 s timeout, unusable (#149) |
| `customers/info` | not documented | carries `personSearch: {internal:[...], external:[...]}` search quotas (#151) |

Open questions that still need a logged-in probe: the exact CAPTCHA rejection
body, the meaning of the four `personSearch` numbers, and whether `"data":"bloc"`
is a login gate or a partial block (#145, #151).
