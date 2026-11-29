#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"
tools="${ANDROID_BUILD_TOOLS:-$sdk/build-tools/36.0.0}"
platform="${ANDROID_PLATFORM:-$sdk/platforms/android-37.0/android.jar}"
jdk="${JAVA_HOME:-$(/usr/libexec/java_home -v 21)}"
mkdir -p build/classes build/dex ../dist
commonmark=vendor/commonmark-0.21.0.jar
echo "81084a7035046fe306f0dbf16ef57a68d08ee5c97004ea867e62b5db46e98afb  $commonmark" | shasum -a 256 -c -
"$jdk/bin/javac" -encoding UTF-8 -source 8 -target 8 -cp "$platform:$commonmark" -d build/classes src/local/boox/review/*.java
"$jdk/bin/jar" cf build/app.jar -C build/classes .
"$tools/d8" --min-api 26 --lib "$platform" --output build/dex build/app.jar "$commonmark"
"$tools/aapt2" link -o build/unsigned.apk -I "$platform" --manifest AndroidManifest.xml
(cd build/dex && zip -q -u ../unsigned.apk classes.dex)
"$tools/zipalign" -f 4 build/unsigned.apk build/aligned.apk
if [[ ! -f build/local-signing.p12 ]]; then
  (umask 077 && "$jdk/bin/keytool" -genkeypair -keystore build/local-signing.p12 -alias local-review -keyalg RSA -keysize 2048 -dname 'CN=BOOX Review Local' -validity 3650 -storepass localreview -keypass localreview)
fi
"$tools/apksigner" sign --ks build/local-signing.p12 --ks-pass pass:localreview --out ../dist/BOOX-Review.apk build/aligned.apk
"$tools/apksigner" verify ../dist/BOOX-Review.apk
