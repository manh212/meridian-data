#!/usr/bin/env bash
set -euo pipefail

: "${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK directory}"
HOST_STUBS="${1:-meridian-host-stubs.jar}"
VERSION_CODE="${VERSION_CODE:-1}"
VERSION_NAME="${VERSION_NAME:-1.0.0}"

PLATFORM_JAR=$(ls -1 "$ANDROID_HOME"/platforms/android-*/android.jar | sort -V | tail -n 1)
D8_BIN=$(ls -1 "$ANDROID_HOME"/build-tools/*/d8 | sort -V | tail -n 1)

rm -rf build && mkdir -p build/classes build/dex build/mpk
find src/main/java -name '*.java' > build/sources.txt

javac --release 17 -encoding UTF-8 -cp "$PLATFORM_JAR:$HOST_STUBS" \
  -d build/classes @build/sources.txt

jar cf build/launcher-classes.jar -C build/classes .
"$D8_BIN" --min-api 26 --lib "$PLATFORM_JAR" --classpath "$HOST_STUBS" \
  --output build/dex build/launcher-classes.jar

cp build/dex/classes.dex build/mpk/classes.dex
DEX_SHA=$(sha256sum build/mpk/classes.dex | awk '{print $1}')

cat > build/mpk/manifest.json <<JSON
{
  "schema": 1,
  "id": "meridian_launcher",
  "type": "app",
  "name": "Meridian Launcher",
  "versionCode": $VERSION_CODE,
  "versionName": "$VERSION_NAME",
  "minHostApi": 11,
  "entryClass": "com.ngocnhi.meridian.MeridianLauncherPlugin",
  "dex": "classes.dex",
  "dexSha256": "$DEX_SHA",
  "files": {}
}
JSON

(cd build/mpk && zip -q ../meridian_launcher.mpk manifest.json classes.dex)
mv build/meridian_launcher.mpk meridian_launcher.mpk
echo "Built meridian_launcher.mpk ($(du -h meridian_launcher.mpk | awk '{print $1}'))"
