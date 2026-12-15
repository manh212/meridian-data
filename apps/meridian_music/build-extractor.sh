#!/usr/bin/env bash
set -euo pipefail
work="$1"
libs="$work/npe-libs"
curl -fsSL --retry 3 -o "$libs/jsoup.jar" "https://repo.maven.apache.org/maven2/org/jsoup/jsoup/1.24.1/jsoup-1.24.1.jar"
curl -fsSL --retry 3 -o "$libs/jsr305.jar" "https://repo.maven.apache.org/maven2/com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar"
curl -fsSL --retry 3 -o "$libs/protobuf-javalite.jar" "https://repo.maven.apache.org/maven2/com/google/protobuf/protobuf-javalite/4.36.2/protobuf-javalite-4.36.2.jar"
curl -fsSL --retry 3 -o "$libs/rhino.jar" "https://repo.maven.apache.org/maven2/org/mozilla/rhino/1.8.1/rhino-1.8.1.jar"
curl -fsSL --retry 3 -o "$libs/rhino-engine.jar" "https://repo.maven.apache.org/maven2/org/mozilla/rhino-engine/1.8.1/rhino-engine-1.8.1.jar"
src="$work/extractor-src"
nano="$work/nanojson-src"
mkdir -p "$src" "$nano" "$work/generated" "$work/extractor-classes"
fetch_source() {
  local project="$1" revision="$2" directory="$3"
  curl --fail --show-error --location --retry 3 "https://codeload.github.com/TeamNewPipe/$project/tar.gz/$revision" |
    tar -xz --strip-components=1 -C "$directory"
}
fetch_source NewPipeExtractor 6ce85c1af05bbb854bae73f8936fd9f75bb8f9e1 "$src"
fetch_source nanojson e9d656ddb49a412a5a0a5d5ef20ca7ef09549996 "$nano"
curl -fsSL --retry 3 -o "$work/protoc" "https://repo.maven.apache.org/maven2/com/google/protobuf/protoc/4.36.2/protoc-4.36.2-linux-x86_64.exe"
chmod +x "$work/protoc"
proto="$src/extractor/src/main/proto"
"$work/protoc" -I"$proto" --java_out="lite:$work/generated" "$proto"/youtube/*/*.proto
find "$src/extractor/src/main/java" "$src/timeago-parser/src/main/java" "$nano/src/main/java" "$work/generated" -name '*.java' > "$work/extractor-sources"
javac --release 17 -encoding UTF-8 -proc:none -cp "$libs/*" -d "$work/extractor-classes" @"$work/extractor-sources"
jar cf "$libs/NewPipeExtractor.jar" -C "$work/extractor-classes" .
