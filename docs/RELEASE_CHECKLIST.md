# VeloxPass Pre-Release Checklist

Follow these steps before distributing any public release APK/AAB:

## 1. Release Signing Keystore
Never ship a debug-signed release binary. Configure release signing via **either**:

- `android/keystore.properties` (gitignored):
  ```properties
  storeFile=/path/to/velox-release.jks
  storePassword=...
  keyAlias=...
  keyPassword=...
  ```
- **Or** CI/environment variables:
  - `VELOX_KEYSTORE_PATH`
  - `VELOX_KEYSTORE_PASSWORD`
  - `VELOX_KEY_ALIAS`
  - `VELOX_KEY_PASSWORD`

## 2. Enable Device License Enforcement & Strict Release Guard
Build with **strict release** mode enabled so Gradle and Rust both enforce production gates:

```bash
export VELOX_STRICT_RELEASE=true
export VELOX_ENFORCE_LICENSE=true
./scripts/build_android_rust.sh
cd android && ./gradlew assembleRelease -PveloxStrictRelease=true -PveloxEnforceLicense=true
```

What this enforces automatically:
- **Gradle (`android/app/build.gradle.kts`)**: Fails the build (`GradleException`) if release signing credentials or the `.jks` file are missing, and sets `BuildConfig.LICENSE_GATE_ENABLED = true`, which `VeloxAppModule.provideAppFeatureConfig()` injects via Hilt DI as `AppFeatureConfig(licenseGateEnabled = ...)`.
- **Rust (`crates/app_ffi/src/license_ops.rs`)**: Compiles `LICENSE_ENFORCEMENT_ENABLED = true` so `LicenseGuard::ensure_licensed()` rejects unregistered/expired devices.

### 2b. Version bump (mandatory before distribution)

`versionCode` must increase for every distributed build, or Android refuses the update.

```bash
cd android && ./gradlew assembleRelease \
  -PveloxVersionCode=42 -PveloxVersionName=1.2.0 \
  -PveloxStrictRelease=true -PveloxEnforceLicense=true
```

`VELOX_VERSION_CODE` / `VELOX_VERSION_NAME` env vars work too (CI friendly).

### 2c. Hard guard: no debug-signed release

Since #142 a release build **fails** when no release keystore is configured, instead of silently
falling back to the debug key:

```
Refusing to build a debug-signed release APK. Configure release signing
(android/keystore.properties or VELOX_KEYSTORE_*), or pass
-PveloxAllowDebugSigning=true for a throwaway test build.
```

`-PveloxAllowDebugSigning=true` exists **only** for the rolling `apk-test` prerelease used by manual
testers. Never pass it for a build that reaches a user's phone as an update.

## 3. Security & Runtime Verification
- [ ] Verify APK signature with `apksigner verify --print-certs android/app/build/outputs/apk/release/app-release.apk` (must NOT be `Android Debug`).
- [ ] Confirm `SecureVault.isEncryptedStorageActive == true` on target Android device (cards & tokens stored only in Keystore-backed `EncryptedSharedPreferences`, zero secrets in SQLite `app_kv`).
- [ ] Confirm ProGuard/R8 mapping file (`android/app/build/outputs/mapping/release/mapping.txt`) is archived privately for crash symbolication.
- [ ] Run KVM emulator / device smoke test (`adb install` + launch + exact alarm + foreground service test).
