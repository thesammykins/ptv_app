#!/usr/bin/env bash
# Signs the release APK so that people can install it, and later versions over it.
# usage: tools/sign-android.sh OUTPUT.apk   Build it first with ./gradlew :app:assembleRelease in android/.
# PTV_APP_SIGNING_KEY_B64 is a PKCS#12 key store in base64, and PTV_APP_SIGNING_PASSWORD opens it. Losing the key
# means everyone has to uninstall the app before the next version.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
: "${PTV_APP_SIGNING_KEY_B64:?is not set}" "${PTV_APP_SIGNING_PASSWORD:?is not set}"
sdk="${ANDROID_HOME:-$HOME/Android/Sdk}"
signer=$(find "$sdk/build-tools" -name apksigner | sort -V | tail -1)
key=$(mktemp)
trap 'rm -f "$key"' EXIT
base64 -d <<<"$PTV_APP_SIGNING_KEY_B64" >"$key"
"$signer" sign --ks "$key" --ks-type PKCS12 --ks-key-alias ptv --ks-pass env:PTV_APP_SIGNING_PASSWORD \
  --out "$1" android/app/build/outputs/apk/release/app-release-unsigned.apk
rm -f "$1.idsig"
"$signer" verify --print-certs "$1" | grep 'SHA-256'
