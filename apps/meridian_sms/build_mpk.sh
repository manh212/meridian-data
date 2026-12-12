#!/usr/bin/env bash
set -euo pipefail

: "${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK directory}"
HOST_STUBS="${1:-meridian-host-stubs.jar}"
VERSION_CODE="${VERSION_CODE:-8}"
VERSION_NAME="${VERSION_NAME:-1.0.7}"

PLATFORM_JAR=$(ls -1 "$ANDROID_HOME"/platforms/android-*/android.jar | sort -V | tail -n 1)
D8_BIN=$(ls -1 "$ANDROID_HOME"/build-tools/*/d8 | sort -V | tail -n 1)

rm -rf build && mkdir -p build/classes build/dex build/mpk
find src/main/java -name '*.java' > build/sources.txt

javac --release 17 -encoding UTF-8 -cp "$PLATFORM_JAR:$HOST_STUBS" \
  -d build/classes @build/sources.txt

jar cf build/meridian-sms-classes.jar -C build/classes .
"$D8_BIN" --min-api 26 --lib "$PLATFORM_JAR" --classpath "$HOST_STUBS" \
  --output build/dex build/meridian-sms-classes.jar

cp build/dex/classes.dex build/mpk/classes.dex
DEX_SHA=$(sha256sum build/mpk/classes.dex | awk '{print $1}')

python3 - "$VERSION_CODE" "$VERSION_NAME" "$DEX_SHA" <<'PY'
import json, sys
vc, vn, sha = int(sys.argv[1]), sys.argv[2], sys.argv[3]
with open("store-meta.json", "r", encoding="utf-8") as f:
    meta = json.load(f)
manifest = {
    "schema": meta.get("schema", 1),
    "id": meta["id"],
    "type": meta["type"],
    "showOnHome": meta["showOnHome"],
    "showInTools": meta["showInTools"],
    "name": meta["name"],
    "versionCode": vc,
    "versionName": vn,
    "minHostApi": meta.get("minHostApi", 20),
    "entryClass": meta["entryClass"],
    "diagnosticsClass": meta.get("diagnosticsClass", ""),
    "dex": "classes.dex",
    "dexSha256": sha,
    "commands": meta.get("commands", []),
    "files": {},
}
with open("build/mpk/manifest.json", "w", encoding="utf-8") as f:
    json.dump(manifest, f, ensure_ascii=False, indent=2)
PY

(cd build/mpk && zip -q ../meridian_sms.mpk manifest.json classes.dex)
mv build/meridian_sms.mpk meridian_sms.mpk
echo "Built meridian_sms.mpk ($(du -h meridian_sms.mpk | awk '{print $1}'))"
