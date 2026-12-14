#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "$0")"
pkg=local.phoenix.clearcamera
apk=ClearCamera-v5.apk
sha256sum -c ClearCamera-v5.sha256
source ./select-note20.sh
export JAVA_OPTS="${JAVA_OPTS:-}"
sdk="$HOME/.local/share/android-sdk/build-tools/35.0.0"
cert() {
  java --enable-native-access=ALL-UNNAMED -jar "$sdk/lib/apksigner.jar" verify --print-certs "$1" |
  sed -n 's/^Signer #1 certificate SHA-256 digest: //p'
}
if [[ -f ClearCamera-v1.apk ]]; then
  old=$(cert ClearCamera-v1.apk)
  new=$(cert "$apk")
  [[ -n "$old" && "$old" == "$new" ]] || { echo 'Signing key mismatch. Stopped.'; exit 1; }
fi
[[ "$("$sdk"/aapt2 dump packagename "$apk")" == "$pkg" ]] || exit 1
version() {
  adb -s "$device" shell pm list packages --user 0 --show-versioncode "$pkg" </dev/null |
  tr -d '\r' | awk -v name="$pkg" '$1=="package:"name {sub(/^versionCode:/,"",$2);print $2}'
}
before=$(version)
case "$before" in
  ""|1|2|3|4)
    echo "Install/Update Clear Camera (${before:-fresh} -> v5) on SM-N986N (primary profile)?"
    echo 'This keeps your photos, data and Samsung Camera. No new permissions.'
    read -r -p 'Type UPDATE to install and launch, or press Enter to cancel: ' answer
    if [[ "$answer" != UPDATE ]]; then echo 'Cancelled. No changes.'; exit 0; fi
    # android-adb app install does not offer --user. Keep this update scoped to owner.
    adb -s "$device" install -r --user 0 "$apk"
    ;;
  5) echo 'Clear Camera v5 is already installed. Checking launch.' ;;
  *) echo 'Expected Clear Camera version 1-5 or fresh install on user 0. No changes.' >&2; exit 1 ;;
esac
[[ "$(version)" == 5 ]] || { echo 'Could not verify version 5.'; exit 1; }
echo 'Version 5 installed.'
android-adb app launch --device "$device" --package "$pkg" --activity .CameraActivity --json |
  python3 -c 'import json,sys; d=json.load(sys.stdin); sys.exit(0 if d["packageName"]=="local.phoenix.clearcamera" else 1)'
sleep 3
if android-adb app current --device "$device" --json | python3 -c 'import sys,json; d=json.load(sys.stdin);sys.exit(0 if d["packageName"]=="local.phoenix.clearcamera" else 1)'; then
  echo 'Clear Camera is in the foreground.'
else
  echo 'Version 3 is installed. Check the phone for a permission prompt or launch issue.'
fi
