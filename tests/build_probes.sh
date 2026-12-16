#!/usr/bin/env bash
# Build only. Probes alter data and must only run on disposable emulators.
set -euo pipefail
cd "$(dirname "$0")/.."
android="${ANDROID_HOME:?Set ANDROID_HOME}/platforms/android-35/android.jar"
tools="$ANDROID_HOME/build-tools/${BUILD_TOOLS_VERSION:-34.0.0}"
key="${ANDROID_USER_HOME:-$HOME/.android}/debug.keystore"
app=app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes
if [[ ! -f "$app/ahnu/timetable/MainActivity.class" || ! -f "$key" ]]; then
    echo "Build the .dev APK with ./gradlew :app:assembleDebug first." >&2
    exit 1
fi
mkdir -p build/probes
out=$(mktemp -d "$PWD/build/probes/pack.XXXXXXXX")
mkdir "$out/classes"
javac --release 17 -parameters -encoding UTF-8 -cp "$android:$app" -d "$out/classes" tests/emulator/*Probe.java
jar cf "$out/probes.jar" -C "$out/classes" .
"$tools/d8" --min-api 28 --lib "$android" --classpath "$app" --output "$out" "$out/probes.jar"
{
    echo '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="ahnu.timetable.probes">'
    echo '<uses-sdk android:minSdkVersion="28" android:targetSdkVersion="35"/>'
    echo '<application android:debuggable="true"/>'
    for file in tests/emulator/*Probe.java; do
        printf '<instrumentation android:name="ahnu.timetable.%s" android:targetPackage="io.github.blizzard311.kexu.mobile.dev"/>\n' "$(basename "$file" .java)"
    done
    echo '</manifest>'
} > "$out/AndroidManifest.xml"
"$tools/aapt" package -f -M "$out/AndroidManifest.xml" -I "$android" -F "$out/raw.apk"
zip -jq "$out/raw.apk" "$out/classes.dex"
"$tools/zipalign" -f 4 "$out/raw.apk" "$out/aligned.apk"
"$tools/apksigner" sign --ks "$key" --ks-pass pass:android --key-pass pass:android \
    --out build/probes/probes.apk "$out/aligned.apk"
echo "Built build/probes/probes.apk for the .dev app"
