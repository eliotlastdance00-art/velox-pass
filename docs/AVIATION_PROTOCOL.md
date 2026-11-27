# VeloxPass Aviation Protocol & Reverse-Engineering Reference

> Machine-readable key-value specification: [`docs/aviation_recon_kv.json`](./aviation_recon_kv.json)  
> Scope split: **Phase 4 implements Domestic flights (`turkmenistanairlines.tm`, `typeFlight = "1"`)**. International routes (`.tm` external, `.com` DRCT NDC, `.tr` Hakimtur) are tracked in GitHub Issues for a dedicated follow-up phase.

---

## 1. `turkmenistanairlines.tm` Architecture (`v2.2.17` APK Verified)

- **Reachability:** `https://turkmenistanairlines.tm/` (`217.174.227.170`, `openresty`). Returns `HTTP 403` outside Turkmenistan IP space; executes directly on-device inside Turkmenistan.
- **Two-Layer Bearer Auth (`ApiAuthInterceptor`):**
  1. **App API Token (`Authorization: Bearer <api_token>`):** Obtained via `POST /api/v1/auth/login` with `{"login": "android", "password": "<ApiKeyHelper.android>"}` and refreshed via `POST /api/v1/refresh_api_token`. Used for **all search, calendar, airport, captcha, and bank calls without touching customer phone credentials**.
  2. **Customer Token (`X-Customer-Authorization: Bearer <customer_token>`):** Obtained via `POST /api/v1/customers/auth/login` (`{"phone", "password"}`) and attached when creating bookings / listing customer tickets.
- **Required Client Headers (`ApiUserAgentInterceptor`):**
  - `user-agent`: `Android/<os_release>;<manufacturer>/<model>;v<app_version>;<md5(device_id)>`
  - `X-Language`: `tk` | `ru` | `en`
  - `content-type`: `application/json` (except `GetAirAvailabilityForMonth`, which uses `multipart/form-data`)

---

## 2. Domestic Flight Flow (`typeFlight = "1"`, `resident = "1"`)

1. **Airports:** `GET /api/v1/GetInternalPorts` (optional `?from=<portcode>`) returns `ASB`, `KRW`, `MYP`, `TAZ`, `CRZ`, `LBZ`, etc.
2. **Monthly Schedule / Calendar:** `POST /api/v1/GetAirAvailabilityForMonth` (`multipart/form-data`, `departMonthDate = MM/dd/yyyy`) returns `data.result.depart.availabledDate` map (`price`, `seat`).
3. **Live Availability Search:** `POST /api/v1/GetAirAvailability` (`departDate = MM/dd/yyyy`).
   - If `data.isCaptcha == true` or server returns HTTP `401`/`402` (`Invalid Captcha`), fetch `GET /api/v1/captcha/finding`, strip the 22-char `data:image/png;base64,` prefix, prompt via `CaptchaPrompt`, and retry with `key` + `captcha_api`.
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
- **`turkmenistanairlines.com` (DRCT NDC):** Globally accessible JSON API (no WAF/Captcha), 13 international airports (`ASB` + 12 hubs), USD/EUR.
- **`turkmenistanairlinestr.com/tr-TR` (Hakimtur):** ASP.NET MVC behind Cloudflare, USD.
