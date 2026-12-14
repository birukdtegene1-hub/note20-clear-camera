#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "$0")"
adb="$HOME/.local/share/android-sdk/platform-tools/adb"
model=$("$adb" -d shell getprop ro.product.model | tr -d '\r')
if [[ "$model" != "SM-N986N" ]]; then echo 'Connect the authorized SM-N986N only.' >&2; exit 1; fi
path=$("$adb" -d shell pm path com.sec.android.app.camera | tr -d '\r' | sed -n '1s/^package://p')
case "$path" in /system/priv-app/SamsungCamera/*.apk|/data/app/*com.sec.android.app.camera*/base.apk) ;; *) echo 'Unexpected Camera path, stopping.' >&2; exit 1;; esac
"$adb" -d pull "$path" ./Camera.readonly.apk.part
unzip -tqq ./Camera.readonly.apk.part
mv -n ./Camera.readonly.apk.part ./Camera.readonly.apk
echo 'Camera app copy ready. No phone data or settings changed.'
