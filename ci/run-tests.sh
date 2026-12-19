set -euo pipefail
target="$1"
export MERIDIAN_HOST_STUBS="$PWD/sdk/meridian-host-stubs.jar"
gradle=(bash keyboard-modules/gradlew --console=plain --continue)
if [[ "$target" == apps/* && "$target" != apps/meridian_radio && "$target" != apps/meridian_docbao ]]; then
    sources=host-source/talkback/src/main/java/com/google/android/accessibility/talkback/appstore
    mkdir -p sdk/test-src
    cp "$sources"/{PluginAppHost,PluginServiceHost,PluginCommandHost,PluginToolProvider,PluginActivityDelegate,MeridianReaderGate,MeridianLauncherRuntimeHost,MeridianLauncherHost,MeridianLauncherImportHost,MeridianLauncherRuntime,MeridianSmsHost}.java sdk/test-src/
fi
case "$target" in
  scripts)
    PYTHONPATH=scripts python3 -m unittest discover -v -s scripts/tests
    python3 apps/meridian_sms/tests/test_window_insets_regression.py
    sed -i 's|https://repo.maven.apache.org/maven2|https://maven-central.storage-download.googleapis.com/maven2|g' apps/meridian_lyrics/test-lyrics.sh
    bash apps/meridian_lyrics/test-lyrics.sh
    cd apps/meridian_instrumental
    g++ -std=c++17 -O2 -fno-exceptions -fno-rtti -Isrc/test/cpp src/test/cpp/StudioAudioTest.cpp -o "$RUNNER_TEMP/studio-test"
    "$RUNNER_TEMP/studio-test"
    exit 0
    ;;
  apps/meridian_launcher)
    cp ci/launcher/PluginManager.java sdk/test-src/
    ;;
  apps/meridian_sms)
    cp ci/sms/PluginHostBridge.java sdk/test-src/
    ;;
  keyboards-host)
    bash ci/keyboards.sh
    exit 0
    ;;
  apps/meridian_radio)
    mkdir -p "$target/sdk"
    cp "$MERIDIAN_HOST_STUBS" "$target/sdk/"
    cd "$target"
    sed -i 's|mavenCentral()|maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }\n        mavenCentral()|g' {settings,build}.gradle
    export CHANNEL_GROUP_AUDIT="$RUNNER_TEMP/channels.json"
    python3 ../../ci/radio_groups.py "$CHANNEL_GROUP_AUDIT"
    bash gradlew :app:testDebugUnitTest --console=plain
    cat "$RUNNER_TEMP/group-preview.json"
    exit 0
    ;;
  feature-modules/*)
    sed -i 's|mavenCentral()|maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }\n        mavenCentral()|g' feature-modules/{settings,build}.gradle
    "${gradle[@]}" -p feature-modules -PmeridianFeature="${target##*/}" testReleaseUnitTest
    exit 0
    ;;
  apps/meridian_file_manager)
    mkdir -p sdk/extra
    cp ci/file-manager/*.java sdk/test-src/
    curl -fsSL --retry 3 -o sdk/archive.aar https://jitpack.io/com/github/omicronapps/7-Zip-JBinding-4Android/Release-16.02-2.02/7-Zip-JBinding-4Android-Release-16.02-2.02.aar
    unzip -p sdk/archive.aar classes.jar > sdk/extra/archive.jar
    ;;
  apps/meridian_music)
    mkdir -p sdk/npe-libs sdk/extra
    sed 's|https://repo.maven.apache.org/maven2|https://maven-central.storage-download.googleapis.com/maven2|g' apps/meridian_music/build-extractor.sh > sdk/build-extractor.sh
    bash sdk/build-extractor.sh "$PWD/sdk"
    cp sdk/npe-libs/*.jar sdk/extra/
    curl -fsSL --retry 3 -o sdk/ort.aar https://maven-central.storage-download.googleapis.com/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.29.0/onnxruntime-android-1.29.0.aar
    echo 'e97540ca78fe36f6fe2013f82843414fb843b6c7681fb04644cba5e1406662dd  sdk/ort.aar' | sha256sum -c -
    unzip -p sdk/ort.aar classes.jar > sdk/extra/ort.jar
    ;;
  apps/meridian_recorder)
    android_jar=$(ls -1 "$ANDROID_HOME"/platforms/*/android.jar | sort -V | tail -n 1)
    cd "$target"
    cp src/testContracts/java/com/google/android/libraries/accessibility/utils/log/LogUtils.java ../../sdk/test-src/
    python3 ../../ci/recorder_resources.py > ../../sdk/test-src/R.java
    out="$RUNNER_TEMP/recorder"
    mkdir -p "$out"
    main=src/main/java/vn/ghiam/cuocgoi
    tests=src/test/java/vn/ghiam/cuocgoi
    javac --release 8 -cp "$android_jar" -d "$out" src/testContracts/java/com/google/android/libraries/accessibility/utils/log/LogUtils.java "$main"/{DebugJournal,RecorderLogBuffer,AudioSignalStats}.java "$tests/RecorderDiagnosticsTest.java"
    java -cp "$out:$android_jar" vn.ghiam.cuocgoi.RecorderDiagnosticsTest
    javac --release 8 -d "$out" src/testContracts/java/android/{os/Bundle,view/View,view/accessibility/AccessibilityNodeInfo}.java "$main"/{AccessibleActions,RecorderFileActions}.java "$tests/RecorderFileActionsTest.java"
    java -cp "$out" vn.ghiam.cuocgoi.RecorderFileActionsTest
    cd ../..
    ;;
esac
JAVA_HOME="$JAVA_HOME_17_X64" "${gradle[@]}" -p ci -Ptarget="$target" test
