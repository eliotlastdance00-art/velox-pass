#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JNI_OUT="${ROOT_DIR}/android/app/src/main/jniLibs"
KT_OUT="${ROOT_DIR}/android/core/data/src/main/java"

mkdir -p "${JNI_OUT}" "${KT_OUT}"

ABIS_CSV="${VELOX_ANDROID_ABIS:-arm64-v8a,armeabi-v7a}"
IFS=',' read -r -a ABI_LIST <<< "${ABIS_CSV}"
CARGO_NDK_ARGS=()
for abi in "${ABI_LIST[@]}"; do
  abi_trimmed="$(echo "${abi}" | xargs)"
  if [[ -n "${abi_trimmed}" ]]; then
    CARGO_NDK_ARGS+=(-t "${abi_trimmed}")
  fi
done

if [[ "${#CARGO_NDK_ARGS[@]}" -eq 0 ]]; then
  echo "Error: VELOX_ANDROID_ABIS resolved to no targets" >&2
  exit 1
fi

echo "[1/3] Building velox_app_ffi for Android (${ABIS_CSV})..."
cargo ndk \
  "${CARGO_NDK_ARGS[@]}" \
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
  --config "${ROOT_DIR}/crates/app_ffi/uniffi.toml" \
  --language kotlin \
  --out-dir "${KT_OUT}"

echo "Done."
