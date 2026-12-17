#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
curl -fsSL --retry 3 https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar -o "$work/json.jar"
javac --release 8 -encoding UTF-8 -cp "$work/json.jar" -d "$work" \
  src/main/java/com/loibaihat/{KhoLoi,LyricsAutoCue,LyricsViewMode,ZingMp3,ZingSource}.java \
  src/test/java/com/loibaihat/LyricsTest.java
java -cp "$work:$work/json.jar" com.loibaihat.LyricsTest
