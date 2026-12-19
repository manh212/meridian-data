#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
out="$here/../src/main/assets/metrolist"
revision=837bf3e981fe672fa0f6a0a839017936b5235d6e
src=$(mktemp -d "${RUNNER_TEMP:-/tmp}/metrolist.XXXXXXXX")
trap 'rm -rf "$src"' EXIT
mkdir -p "$out"
cd "$src"
git init -q
git fetch --depth=1 --no-tags https://github.com/MetrolistGroup/Metrolist.git "$revision"
git checkout -q --detach FETCH_HEAD
test "$(git rev-parse HEAD)" = "$revision"
git submodule update --init --recursive --depth 1
cp "$here/MeridianEngine.kt" androidApp/src/main/kotlin/com/metrolist/android/playback/
sed -i 's/preferencesDataStore(name = "settings")/preferencesDataStore(name = "meridian_metrolist")/' \
  shared/src/androidMain/kotlin/com/metrolist/shared/settings/PlatformSettings.android.kt
printf '\n-keep class com.metrolist.android.playback.MeridianEngine { *; }\n' >> androidApp/proguard-rules.pro
./gradlew :androidApp:assembleFossRelease -x :androidApp:lintVitalFossRelease \
  --no-daemon --no-configuration-cache --max-workers=3 --console=plain \
  '-Dorg.gradle.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC -Dfile.encoding=UTF-8'
apks=(androidApp/build/outputs/apk/foss/release/*.apk)
test "${#apks[@]}" -eq 1
python3 - "${apks[0]}" "$out" <<'PY'
from pathlib import Path
from sys import argv
from zipfile import ZipFile, ZIP_DEFLATED

output = Path(argv[2])
with ZipFile(argv[1]) as source, ZipFile(output / "runtime.apk", "w") as target:
    for name in source.namelist():
        if name.startswith("lib/arm64-v8a/") and name.endswith(".so"):
            (output / Path(name).name).write_bytes(source.read(name))
        elif not name.startswith("lib/"):
            target.writestr(name, source.read(name), compress_type=ZIP_DEFLATED)
PY
cp LICENSE "$here"/{README.md,build.sh,MeridianEngine.kt} "$out/"
