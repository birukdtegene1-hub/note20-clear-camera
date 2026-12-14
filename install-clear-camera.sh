#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "$0")"
sdk="$HOME/.local/share/android-sdk"
adb="$sdk/platform-tools/adb"
profile=0
pkg=local.phoenix.clearcamera
apk=ClearCamera.apk
sha256sum --check ClearCamera.sha256
"$sdk/build-tools/35.0.0/apksigner" verify "$apk"
[[ "$("$sdk/build-tools/35.0.0/aapt2" dump packagename "$apk")" = "$pkg" ]] || { echo "Wrong APK, stopped"; exit 1; }
[[ "$("$adb" -d shell getprop ro.product.model | tr -d '\r')" == SM-N986N ]] || { echo 'Connect only the authorized SM-N986N.'; exit 1; }
# Samsung may restrict other Android profiles, even to the ADB shell.
if ! existing=$("$adb" -d shell pm list packages --user "$profile" -u "$pkg" | tr -d '\r'); then
  echo "Could not check installed apps for user $profile. Installation stopped." >&2
  exit 1
fi
if grep -Fxq "package:$pkg" <<< "$existing"; then
  echo 'Clear Camera already exists. No installation attempted.'
  exit 1
fi
echo 'Install Clear Camera alongside Samsung Camera on SM-N986N?'
echo 'The new app asks for camera access on launch. Audio is optional.'
echo 'No app will be removed or replaced. No permissions will be auto-granted.'
read -r -p 'Type INSTALL to confirm, or press Enter to cancel: ' answer
[[ "$answer" == INSTALL ]] || { echo 'Cancelled.'; exit 0; }
"$adb" -d install -R --user "$profile" "$apk"
"$adb" -d shell pm path --user "$profile" "$pkg"
echo 'Open Clear Camera on the phone. Allow Camera while in use.'
