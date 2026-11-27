# VeloxPass (`velox-pass`)

> **Multi-Transport High-Speed Ticket Sniper & Booking Platform**  
> Built from the ground up with **Clean Architecture**, **Hexagonal (Ports & Adapters) Domain Isolation**, and **Zero-GC Sniper Execution** for both **Railway (`railway.gov.tm`)** and **Aviation (`turkmenistanairlines.tm`)**.

## Why VeloxPass?

The legacy `auto-bilet` codebase proved the protocol, payment gateway, and `00:00` sniper mechanics in production, but coupled railway-specific rules directly into the core task engine and Android Compose screens.

**VeloxPass** rebuilds the platform cleanly from scratch so that:
- Adding a new transport vertical (**Airlines**, **Intercity Bus**, etc.) requires **zero changes** to the core sniper engine, database schema, payment gateways, or Android shell.
- The **Domain Layer** has **zero I/O dependencies** and runs deterministic unit tests in milliseconds.
- The **Android App** uses strict **MVVM + Clean Modules** (`ViewModel`, `StateFlow`, `Hilt`, `:feature:*`, `:core:*`) with no giant "God files" or business logic inside `@Composable` functions.

## Stack Overview

| Layer | Technology | Why |
|---|---|---|
| **Core Engine & Sniper** | **Rust** (Modular Cargo Workspace, `tokio`, `reqwest` HTTP/2, UniFFI) | Zero GC pauses at `00:00:00.000` release bursts, minimal battery/RAM in Android foreground services, memory-safe protocol parsing. |
| **Android Client** | **Kotlin + Jetpack Compose + Material 3 + Hilt** (Multi-Module) | Native Android background reliability (`AlarmManager`, `ForegroundService`, SMS/Notification OTP, Biometrics, Encrypted Vault). |
| **Access & Gate Backend** | **Cloudflare Workers + D1 + KV + Telegram Admin Bot** | Global edge low-latency licensing, Ed25519 signed grants, and instant admin operations. |

## Documentation

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — Complete Clean Architecture, Dependency Rules, Rust Cargo Workspace & Domain Traits, Android Multi-Module Blueprint, and Error/Concurrency Guardrails.
- [`docs/MIGRATION_ROADMAP.md`](docs/MIGRATION_ROADMAP.md) — Step-by-step migration plan from `auto-bilet` to `velox-pass` (Phases 0–6).
