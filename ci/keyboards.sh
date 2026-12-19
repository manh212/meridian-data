set -euo pipefail
export MERIDIAN_ASSISTANT_RUNTIME_SOURCES="$PWD/feature-modules/meridian_assistant/src/main/java/com/google/android/accessibility/talkback/plugins/runtime"
host="$PWD/host-source"
mkdir -p "$host/talkback/src/main/assets"
filters=()
for keyboard in keyboard-modules/{braille,vietnamese}; do
    cp -R "$keyboard/src/main/java/." "$host/talkback/src/test/java/"
    cp -R "$keyboard/src/test/java/." "$host/talkback/src/test/java/"
    cp -R "$keyboard/src/main/assets/." "$host/talkback/src/main/assets/"
    while read -r source; do
        name=${source#*/src/test/java/}
        name=${name%.*}
        filters+=(--tests "${name//\//.}")
    done < <(find "$keyboard/src/test/java" \( -name '*Test.kt' -o -name '*Test.java' \))
done
cd "$host"
bash gradlew :talkback:testPhoneDebugUnitTest --console=plain "${filters[@]}"
