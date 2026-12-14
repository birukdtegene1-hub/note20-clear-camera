#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "$0")"
adb="$HOME/.local/share/android-sdk/platform-tools/adb"
[[ "$("$adb" -d shell getprop ro.product.model | tr -d '\r')" == SM-N986N ]] || exit 1
"$adb" -d shell 'dumpsys media.camera | sed -n "1,180p"' | awk '
/Client Package Name: local.phoenix.clearcamera,/ {print "Current:", $0}
/ (CONNECT|DISCONNECT) device [0-9]+ client for package local.phoenix.clearcamera / {print $0; n++; if ($4=="CONNECT" && $6 !~ /^[012]$/) bad=1}
END{if(!n) print "No Clear Camera events yet"; else if(bad) print "Unexpected camera ID. Stop and report."; else print "Only allowed IDs in recent events."}' | tee clear-camera-events.txt
