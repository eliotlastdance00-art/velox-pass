# Free Cloud & Emulator Android Testing Guide

This document describes free options to install, launch, and run instrumentation tests against `VeloxPass` APKs without owning a local physical device or paid CI device farm.

---

## 1. Private Self-Hosted KVM Runner (Recommended — Unlimited & Private)

Because `velox-pass` contains proprietary protocol/gateway logic and endpoints, keeping the repository **private** and attaching a **self-hosted Linux KVM runner** (on a free-tier KVM VPS or your own Linux / Windows WSL2 machine) gives unlimited CI/emulator runs at $0 cost:

1. Provision Ubuntu 22.04/24.04 on a KVM-capable host and run:
   ```bash
   ./scripts/setup_kvm_runner.sh
   ```
2. Register the GitHub Actions self-hosted runner via **Repo → Settings → Actions → Runners → New self-hosted runner** and start it (`sudo ./svc.sh install && sudo ./svc.sh start`).
3. Trigger any workflow manually from GitHub **Actions** with `runner = self-hosted`:
   - `Rust CI` (`rust-ci.yml`)
   - `Build Android APK` (`build-apk.yml`)
   - `Android Emulator Smoke Test` (`android-emulator-smoke.yml`, API 34/35)

---

## 2. GitHub Actions KVM Emulator (`workflow_dispatch`)

The workflow `.github/workflows/android-emulator-smoke.yml` uses `reactivecircus/android-emulator-runner@v2` (`x86_64` KVM hardware acceleration, supporting both `self-hosted` and `ubuntu-latest`) and runs **only when triggered manually** (`workflow_dispatch`) so private-repo free minutes are preserved.

What it verifies:
1. Builds `x86_64/libvelox_app_ffi.so` via `VELOX_ANDROID_ABIS=x86_64 ./scripts/build_android_rust.sh` and packages it using `-PveloxIncludeX86_64=true`.
2. Boots an API 34 or API 35 Pixel 6 emulator.
3. Installs `app-debug.apk`, launches `tm.veloxpass.app/.MainActivity`, verifies the process stays alive, and asserts zero `FATAL EXCEPTION` lines in `logcat`.
4. Runs Android instrumentation suites:
   - `:core:security:connectedDebugAndroidTest` (`SecureVaultInstrumentationTest` — verifies real Android Keystore `EncryptedSharedPreferences` card and session secret persistence).
   - `:app:connectedDebugAndroidTest` (`AppSmokeInstrumentationTest` — verifies `VeloxApplication`, Rust UniFFI JNI calls, SQLite `VeloxEngine` init, `ExactTaskAlarmScheduler`, and `SniperForegroundService` intents).

Trigger via GitHub UI (**Actions → Android Emulator Smoke Test → Run workflow**) or CLI:

```bash
gh workflow run android-emulator-smoke.yml -f api-level=34
```

---

## 2. Firebase Test Lab (Spark Plan — Free Daily Quota)

Firebase's **Spark** plan includes **10 virtual device + 5 physical device test runs per day** at zero cost:

```bash
gcloud firebase test android run \
  --type robo \
  --app android/app/build/outputs/apk/debug/app-debug.apk \
  --device model=oriole,version=33,locale=en,orientation=portrait \
  --timeout 3m
```

For instrumentation suites built with `-PveloxIncludeX86_64=false` (ARM physical devices):

```bash
cd android && gradle :app:assembleDebug :app:assembleDebugAndroidTest
gcloud firebase test android run \
  --type instrumentation \
  --app app/build/outputs/apk/debug/app-debug.apk \
  --test app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk \
  --device model=panther,version=34,locale=en,orientation=portrait
```

---

## 3. Samsung Remote Test Lab (Free Real Galaxy Devices)

Samsung Developer **Remote Test Lab** provides real Samsung Galaxy devices (API 33–35) in the browser:

1. Sign in with a Samsung Developer account (2FA required).
2. Reserve a Galaxy device and upload `app-release.apk` or `app-debug.apk`.
3. Verify `SecureVault` Keystore enrollment, biometric prompt behavior, `ExactTaskAlarmScheduler`, and 16 KB page-size compatibility on real Samsung hardware.

---

## 4. Appetize.io (100 Free Browser Minutes / Month)

Useful for quick interactive UI/navigation walkthroughs directly from a browser:
1. Build with `-PveloxIncludeX86_64=true` (or ARM universal) and upload `app-debug.apk` to Appetize.io.
2. Inspect Obsidian Pro screens, locale switching (`tk`/`ru`/`en`), and crash-free launch.

---

## 5. Free-Tier Linux KVM VPS (`docker-android` / `scrcpy`)

On any free-tier x86_64/ARM Linux KVM VPS (e.g., Oracle Cloud Always Free):

```bash
docker run -d -p 6080:6080 --device /dev/kvm \
  -e EMULATOR_DEVICE="Samsung Galaxy S10" \
  -e WEB_VNC=true \
  --name android-container \
  budtmo/docker-android:emulator_14.0
```

Then install via `adb install -r app-debug.apk` and view/debug interactively over VNC or `adb logcat`.
