set -euo pipefail
export MERIDIAN_ASSISTANT_RUNTIME_SOURCES="$PWD/feature-modules/meridian_assistant/src/main/java/com/google/android/accessibility/talkback/plugins/runtime"
host="$PWD/host-source"
mkdir -p "$host/talkback/src/main/assets"
mv "$host/talkback/src/test/java" "$RUNNER_TEMP/host-tests"
mkdir -p "$host/talkback/src/test/java"
if [[ -d "$host/talkback/src/testPhone/java" ]]; then
    mv "$host/talkback/src/testPhone/java" "$RUNNER_TEMP/host-phone-tests"
fi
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
reference_status=0
if python3 -m pip install --disable-pip-version-check 'sentencepiece==0.2.1' &&
        python3 ci/tokenizer_fixture.py "$RUNNER_TEMP/reference"; then
    export VI_SPELL_REFERENCE_FILE="$RUNNER_TEMP/reference/fixture.json"
else
    echo "::error::Could not prepare the pinned tokenizer reference"
    reference_status=1
fi
cd "$host"
bash gradlew :talkback:testPhoneDebugUnitTest --console=plain "${filters[@]}"
exit "$reference_status"
