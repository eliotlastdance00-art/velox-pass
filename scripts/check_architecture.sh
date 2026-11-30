#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

FAIL=0

echo "=== Clean Architecture Boundary Guard ==="

# 1. Rust Domain & Application must stay pure (no concrete infra/provider/HTTP/SQL imports)
if grep -rnE "velox_provider_|velox_infra_|reqwest|rusqlite" crates/domain/src crates/application/src; then
  echo "::error::Clean Architecture violation: domain/application depends on infra/provider crate"
  FAIL=1
else
  echo "[PASS] Rust domain & application layers are free of infra/provider imports"
fi

# 2. Providers must never import each other
if grep -rn "provider_railway" crates/provider_aviation/src || grep -rn "provider_aviation" crates/provider_railway/src; then
  echo "::error::Clean Architecture violation: cross-provider dependency detected"
  FAIL=1
else
  echo "[PASS] Transport providers are decoupled"
fi

# 3. Android core/model must stay free of UI, data, security, and uniffi
if grep -rnE "core\.data|core\.security|core\.designsystem|uniffi\." android/core/model/src; then
  echo "::error::Clean Architecture violation: android/core/model imports outer layers"
  FAIL=1
else
  echo "[PASS] Android core/model is pure"
fi

# 4. UniFFI bindings must never leak outside android/core/data (except instrumentation tests)
if grep -rn "import uniffi\." android/feature android/app/src/main android/core/model android/core/designsystem android/core/security; then
  echo "::error::Clean Architecture violation: direct uniffi import outside android/core/data"
  FAIL=1
else
  echo "[PASS] UniFFI FFI bindings are isolated inside android/core/data"
fi

echo ""
echo "=== Clean Code File-Size Audit (>400 lines in src/) ==="
LARGE_FILES=$(find crates android -path "*/src/*" -type f \( -name "*.rs" -o -name "*.kt" \) -exec wc -l {} + \
  | awk '$1 > 400 && $2 != "total" {print $1 "\t" $2}' | sort -nr || true)

if [[ -n "$LARGE_FILES" ]]; then
  echo "$LARGE_FILES"
  while IFS=$'\t' read -r lines file; do
    echo "::warning file=${file}::Clean Code modularization candidate (${lines} lines > 400)"
  done <<< "$LARGE_FILES"
else
  echo "[PASS] All production Rust & Kotlin source files are <= 400 lines"
fi

if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
  {
    echo "## Clean Architecture & Clean Code Guard"
    echo ""
    if [[ "$FAIL" -eq 0 ]]; then
      echo "- **Layer boundaries:** PASS (Rust domain/application isolated, providers decoupled, Android UniFFI isolated)"
    else
      echo "- **Layer boundaries:** FAILED — see error annotations"
    fi
    echo ""
    echo "### Production Files > 400 Lines"
    if [[ -n "$LARGE_FILES" ]]; then
      echo "| Lines | File |"
      echo "|---:|---|"
      while IFS=$'\t' read -r lines file; do
        echo "| ${lines} | \`${file}\` |"
      done <<< "$LARGE_FILES"
    else
      echo "None — all production files <= 400 lines."
    fi
  } >> "$GITHUB_STEP_SUMMARY"
fi

exit "$FAIL"
