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

jar cf build/file-manager-classes.jar -C build/classes .
"$D8_BIN" --min-api 26 --lib "$PLATFORM_JAR" --classpath "$HOST_STUBS" \
  --output build/dex build/file-manager-classes.jar

cp build/dex/classes.dex build/mpk/classes.dex
DEX_SHA=$(sha256sum build/mpk/classes.dex | awk '{print $1}')

cat > build/mpk/manifest.json <<JSON
{
  "schema": 1,
  "id": "meridian_file_manager",
  "type": "app",
  "name": "Quản lý tệp Meridian",
  "versionCode": $VERSION_CODE,
  "versionName": "$VERSION_NAME",
  "minHostApi": 17,
  "entryClass": "com.lephuong.filemanager.FileManagerPlugin",
  "dex": "classes.dex",
  "dexSha256": "$DEX_SHA",
  "commands": [
    {
      "id": "open_file_manager",
      "title": "Quản lý tệp Meridian: Mở trình quản lý tệp",
      "actionClass": "com.lephuong.filemanager.FileManagerQuickCommand"
    },
    {
      "id": "open_recent_files",
      "title": "Quản lý tệp Meridian: Mở tệp gần đây",
      "actionClass": "com.lephuong.filemanager.FileManagerQuickCommand\$OpenRecent"
    },
    {
      "id": "quick_search_files",
      "title": "Quản lý tệp Meridian: Tìm tệp nhanh",
      "actionClass": "com.lephuong.filemanager.FileManagerQuickCommand\$QuickSearch"
    },
    {
      "id": "toggle_wifi_share",
      "title": "Quản lý tệp Meridian: Bật hoặc tắt chép tệp qua Wi-Fi",
      "actionClass": "com.lephuong.filemanager.FileManagerQuickCommand\$ToggleWifiShare"
    },
    {
      "id": "open_downloads",
      "title": "Quản lý tệp Meridian: Mở thư mục Tải xuống",
      "actionClass": "com.lephuong.filemanager.FileManagerQuickCommand\$OpenDownloads"
    },
    {
      "id": "read_storage_space",
      "title": "Quản lý tệp Meridian: Đọc dung lượng bộ nhớ còn trống",
      "actionClass": "com.lephuong.filemanager.FileManagerQuickCommand\$ReadStorage"
    }
  ],
  "files": {}
}
JSON

python3 - <<'PY'
import json
from pathlib import Path
path = Path("build/mpk/manifest.json")
manifest = json.loads(path.read_text(encoding="utf-8"))
meta = json.loads(Path("store-meta.json").read_text(encoding="utf-8"))
for field in ("showOnHome", "showInTools"):
    manifest[field] = meta[field]
path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
PY

(cd build/mpk && zip -q ../meridian_file_manager.mpk manifest.json classes.dex)
mv build/meridian_file_manager.mpk meridian_file_manager.mpk
echo "Built meridian_file_manager.mpk ($(du -h meridian_file_manager.mpk | awk '{print $1}'))"
