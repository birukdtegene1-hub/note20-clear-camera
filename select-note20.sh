#!/usr/bin/env bash
# Source this file to select the single authorized Note20 Ultra.
export PATH="$HOME/.local/bin:$HOME/.local/share/android-sdk/platform-tools:$HOME/.local/share/android-sdk/build-tools/35.0.0:$PATH"
pick_note20() {
  android-adb device list --json | python3 -c '
import json,sys
d=json.load(sys.stdin).get("devices",[])
if len(d)!=1 or d[0]["state"]!="device" or d[0]["model"] not in ["SM_N986N","SM-N986N"]:
    sys.exit("Expected only the authorized SM-N986N. Check USB debugging and retry.")
print(d[0]["id"])'
}
device=$(pick_note20) || exit 1
if [[ "$(adb -d get-serialno | tr -d '\r')" != "$device" ]]; then echo "USB target mismatch" >&2; exit 1; fi
