#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JNI_OUT="${ROOT_DIR}/android/app/src/main/jniLibs"
KT_OUT="${ROOT_DIR}/android/core/data/src/main/java"

mkdir -p "${JNI_OUT}" "${KT_OUT}"

echo "[1/3] Building velox_app_ffi for Android (arm64-v8a + armeabi-v7a)..."
cargo ndk \
  -t arm64-v8a \
  -t armeabi-v7a \
  -o "${JNI_OUT}" \
  build --release -p velox_app_ffi

echo "[2/3] Building host library for UniFFI Kotlin binding extraction..."
cargo build --release -p velox_app_ffi

HOST_LIB=""
for candidate in \
  "${ROOT_DIR}/target/release/libvelox_app_ffi.so" \
  "${ROOT_DIR}/target/release/libvelox_app_ffi.dylib"; do
  if [[ -f "${candidate}" ]]; then
    HOST_LIB="${candidate}"
    break
  fi
done

if [[ -z "${HOST_LIB}" ]]; then
  echo "Error: host libvelox_app_ffi shared library not found" >&2
  exit 1
fi

echo "[3/3] Generating UniFFI Kotlin bindings into ${KT_OUT}..."
cargo run --release -p velox_uniffi_bindgen -- generate \
  --library "${HOST_LIB}" \
  --language kotlin \
  --out-dir "${KT_OUT}"

echo "Done."
