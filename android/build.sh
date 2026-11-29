#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
export ANDROID_HOME="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"
tools="${ANDROID_BUILD_TOOLS:-$ANDROID_HOME/build-tools/36.0.0}"
if [[ -z "${JAVA_HOME:-}" && -x /usr/libexec/java_home ]]; then
  export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
fi
mkdir -p build ../dist
echo "81084a7035046fe306f0dbf16ef57a68d08ee5c97004ea867e62b5db46e98afb  vendor/commonmark-0.21.0.jar" | shasum -a 256 -c -
./gradlew --console=plain assembleRelease
if [[ ! -f build/local-signing.p12 ]]; then
  (umask 077 && keytool -genkeypair -keystore build/local-signing.p12 -alias local-review -keyalg RSA -keysize 2048 -dname 'CN=BOOX Review Local' -validity 3650 -storepass localreview -keypass localreview)
fi
"$tools/apksigner" sign --ks build/local-signing.p12 --ks-pass pass:localreview --out ../dist/BOOX-Review.apk build/outputs/apk/release/*-unsigned.apk
"$tools/apksigner" verify ../dist/BOOX-Review.apk
