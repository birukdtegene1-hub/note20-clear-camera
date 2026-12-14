#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
umask 077
adb="$HOME/.local/share/android-sdk/platform-tools/adb"
[[ "$("$adb" -d shell getprop ro.product.model | tr -d '\r')" = SM-N986N ]] || exit 1
{
"$adb" -d shell 'dumpsys media.camera | sed -n "1,200p"' | grep -E ' (DIS)?CONNECT device .+ for package com.sec.android.app.camera |REMOVE device (0|52),' || true
"$adb" -d logcat -b main -b system -b crash -v threadtime -d | awk '$1=="12-14" && $2>="14:17:29" && $2<"14:17:47" && /CameraSettings: setShootingMode|CommonEngine: changeShootingMode|[sS]hootingModeId|CamDeviceImpl-.*onOpened|CameraService.*com.sec.android.app.camera|CSLAcquireDeviceHW|SensorNode::AcquireDevice|CameraDeviceClient.*(connect|device)|[Cc]amera.*activity_name|[Cc]amera.*launchMode|[Cc]amera.*CAMERA_ERROR|[Cc]amera.*[Rr]emove[Pp]rovider|[Cc]amera.*[Pp]rovider.*died/ {print substr($0,1,300)}'
} | tee pro-details.txt
