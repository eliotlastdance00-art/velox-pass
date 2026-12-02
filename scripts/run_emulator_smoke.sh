#!/usr/bin/env bash
set -euo pipefail

adb wait-for-device
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
adb shell pm grant tm.veloxpass.app android.permission.POST_NOTIFICATIONS || true
adb logcat -c

START_OUTPUT="$(adb shell am start -W -n tm.veloxpass.app/.MainActivity)"
echo "${START_OUTPUT}"
echo "${START_OUTPUT}" | grep -q "Status: ok"

sleep 3
PS_OUT="$(adb shell ps -A | grep 'tm\.veloxpass\.app' || true)"
echo "Running processes:"
echo "${PS_OUT}"
if [[ -z "${PS_OUT}" ]]; then
  echo "=== Error: tm.veloxpass.app process not running ==="
  adb logcat -d -v time AndroidRuntime:E VeloxCrash:E System.err:W *:S | tail -n 120 || true
  exit 1
fi

if adb logcat -d -s AndroidRuntime:E | grep -q "FATAL EXCEPTION"; then
  echo "=== Error: FATAL EXCEPTION in logcat ==="
  adb logcat -d -v time AndroidRuntime:E VeloxCrash:E *:S | tail -n 120 || true
  exit 1
fi

(
  cd android
  gradle :core:security:connectedDebugAndroidTest :app:connectedDebugAndroidTest -PveloxIncludeX86_64=true
)
