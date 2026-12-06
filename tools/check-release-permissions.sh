#!/usr/bin/env bash
# Fails unless the APK asks for exactly one permission: android.permission.VIBRATE.
# Usage: tools/check-release-permissions.sh [path/to/app.apk]   (needs ANDROID_HOME)
set -euo pipefail

apk="${1:-app/build/outputs/apk/release/app-release.apk}"
[ -f "$apk" ] || { echo "No APK at $apk" >&2; exit 2; }

# The newest build-tools the SDK has.
aapt2="$(ls "${ANDROID_HOME:?ANDROID_HOME is not set}"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -n 1)"
[ -n "$aapt2" ] || { echo "No aapt2 under $ANDROID_HOME/build-tools" >&2; exit 2; }

dump="$("$aapt2" dump permissions "$apk")"
echo "$dump"

# Every permission the app uses or declares, one name per line.
found="$(printf '%s\n' "$dump" | { grep -E "^(uses-permission[^:]*|permission): name='" || true; } | sed "s/^[^']*'\([^']*\)'.*/\1/" | sort -u)"
if [ "$found" != "android.permission.VIBRATE" ]; then
  shown="${found:-none}"
  echo "Expected only android.permission.VIBRATE, found: ${shown//$'\n'/, }" >&2
  exit 1
fi
echo "OK: the only permission is android.permission.VIBRATE"
