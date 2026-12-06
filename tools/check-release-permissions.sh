#!/usr/bin/env bash
# Fails unless the APK asks for exactly one permission: android.permission.VIBRATE.
# Usage: tools/check-release-permissions.sh [path/to/app.apk]   (needs ANDROID_HOME)
set -euo pipefail

apk="${1:-app/build/outputs/apk/release/app-release.apk}"
[ -f "$apk" ] || { echo "No APK at $apk" >&2; exit 2; }

[ -n "${ANDROID_HOME:-}" ] || { echo "ANDROID_HOME is not set" >&2; exit 2; }

# The newest build-tools the SDK has.
# "|| true": with no build-tools the failing ls must reach the message below, not end the script under pipefail.
aapt2="$(ls "$ANDROID_HOME"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -n 1 || true)"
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
