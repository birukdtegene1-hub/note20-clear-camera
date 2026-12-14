#!/usr/bin/env bash
# Ask the unmodified stock app for a specific mode, then inspect its current client.
set -euo pipefail
umask 077
cd "$(dirname "$0")"
adb="$HOME/.local/share/android-sdk/platform-tools/adb"
case "${1:-pro}" in
  pro|provideo|food|panorama|livefocus|video) mode=${1:-pro}; lens=back ;;
  selfie) mode=photo; lens=front ;;
  *) echo 'Use pro, provideo, food, panorama, livefocus, video or selfie.' >&2; exit 2 ;;
esac
test "$("$adb" -d shell getprop ro.product.model | tr -d '\r')" = SM-N986N || { echo 'Expected an authorized SM-N986N over USB.'; exit 1; }
pkg=com.sec.android.app.camera
log="test-$mode-$(date +%Y%m%d-%H%M%S).txt"
snapshot() {
  "$adb" -d shell 'dumpsys media.camera | sed -n "1,150p"' | awk '/^\(Camera ID:/ && /Client Package Name: com.sec.android.app.camera,/ {print $0} / : (CONNECT|DISCONNECT) device .* for package com.sec.android.app.camera / || / : REMOVE device (0|52),/ {if (++n <= 10) print $0}'
}
{
  echo "Requesting $mode, facing $lens"
  echo 'Before launch'
  snapshot
  "$adb" -d shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$pkg/.Camera" --es activity_name "$pkg.shootingmode.$mode" --es camerafacing "$lens"
  for delay in 3 5; do
    sleep "$delay"
    echo "Camera snapshot after another $delay seconds"
    snapshot
  done
} | tee "$log"
echo "Done. Please report the visible mode and whether the preview stayed open. Result saved in $log"
