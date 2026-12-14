#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "$0")"
source ./select-note20.sh
{
  echo "SM-N986N authorized over USB via android-adb"
  adb -s "$device" shell pm list packages --user 0 --show-versioncode local.phoenix.clearcamera | tr -d '\r'
  adb -s "$device" shell pm list packages --user 0 com.samsung.android.app.galaxyraw | tr -d '\r'
} | tee clear-version.txt
