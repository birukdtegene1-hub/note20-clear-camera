#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
umask 077
sdk="${ANDROID_SDK_ROOT:-$HOME/.local/share/android-sdk}"
b="$sdk/build-tools/35.0.0"
api="$sdk/platforms/android-35/android.jar"
out=$(mktemp -d "$PWD/out.XXXXXXXX")
mkdir "$out/classes" "$out/gen"
"$b/aapt2" compile --dir res -o "$out/res.zip"
"$b/aapt2" link -I "$api" --manifest AndroidManifest.xml --java "$out/gen" -o "$out/base.apk" "$out/res.zip"
javac --release 17 -cp "$api" -d "$out/classes" src/*.java "$out/gen/local/phoenix/clearcamera/R.java"
"$b/d8" --min-api 33 --lib "$api" --output "$out" "$out"/classes/local/phoenix/clearcamera/*.class
(cd "$out"; zip -q -0 base.apk classes.dex)
"$b/zipalign" -f 4 "$out/base.apk" "$out/aligned.apk"
# Local app-only signing identity. Never reuse existing phone or user keys.
if [[ ! -f camera-local.p12 ]]; then
  openssl rand -hex 32 > camera-local.pass
  keytool -genkeypair -keystore camera-local.p12 -storetype PKCS12 -alias clearcamera -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Clear Camera local build" -storepass:file camera-local.pass
fi
"$b/apksigner" sign --ks camera-local.p12 --ks-pass file:camera-local.pass --out "$out/ClearCamera.apk" "$out/aligned.apk"
"$b/apksigner" verify --verbose "$out/ClearCamera.apk"
"$b/zipalign" -c 4 "$out/ClearCamera.apk"
cp "$out/ClearCamera.apk" ../ClearCamera-v6.apk
(cd .. && sha256sum ClearCamera-v6.apk > ClearCamera-v6.sha256)
"$b/aapt2" dump permissions ../ClearCamera-v6.apk
