#!/usr/bin/env bash
# Build only. Run these APKs exclusively on disposable SDK emulators.
set -euo pipefail
cd "$(dirname "$0")/.."
android="${ANDROID_HOME:?Set ANDROID_HOME}/platforms/android-35/android.jar"
tools="$ANDROID_HOME/build-tools/${BUILD_TOOLS_VERSION:-34.0.0}"
key="${ANDROID_USER_HOME:-$HOME/.android}/debug.keystore"
mkdir -p build/probes
out=$(mktemp -d "$PWD/build/probes/pack.XXXXXXXX")
trap 'rm -rf -- "$out"' EXIT
app=app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes
package=ahnu.timetable.probes
target=io.github.blizzard311.kexu.mobile.dev
sources=(tests/emulator/*Probe.java)
assets=()
apk=build/probes/probes.apk
if [[ "${1:-}" == "--update-lab" ]]; then
    # By default both variants use current sources. Optionally replay the actual prior source tree.
    # Only this test project changes the package name. It never builds the real release variant.
    target=io.github.blizzard311.kexu.mobile.lab
    package=ahnu.timetable.updatelab
    sources=(tests/updater/UpdateFlowProbe.java)
    apk=build/probes/update-lab.apk
    cp build.gradle gradle.properties "$out/"
    sed "s/include ':app'/include ':older', ':newer'/" settings.gradle > "$out/settings.gradle"
    for build in older newer; do
        mkdir -p "$out/$build"
        src="$PWD/app/src"
        if [[ "$build" == older ]]; then
            version=0.6.5; code=13
            if [[ -n "${AHNU_LAB_OLD_SRC:-}" ]]; then src=$(cd "$AHNU_LAB_OLD_SRC" && pwd); fi
        else
            version=0.6.6; code=14
        fi
        test -s "$src/main/AndroidManifest.xml"
        ln -s "$src" "$out/$build/src"
        sed -E -e 's/applicationIdSuffix ".dev"/applicationIdSuffix ".lab"/' \
            -e "s/versionCode [0-9]+/versionCode $code/" \
            -e "s/versionName '.*'/versionName '$version'/" app/build.gradle > "$out/$build/build.gradle"
    done
    ./gradlew -p "$out" :older:assembleDebug :newer:assembleDebug
    for build in older newer; do
        "$tools/aapt" dump badging "$out/$build/build/outputs/apk/debug/$build-debug.apk" > "$out/$build/badging"
        grep -Fq "package: name='$target'" "$out/$build/badging"
    done
    mkdir "$out/assets"
    cp "$out/newer/build/outputs/apk/debug/newer-debug.apk" "$out/assets/candidate.apk"
    cp "$out/older/build/outputs/apk/debug/older-debug.apk" build/probes/update-old.apk
    assets=(-A "$out/assets")
    app="$out/older/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes"
elif [[ $# != 0 ]]; then
    echo "Usage: bash tests/build_probes.sh [--update-lab]" >&2
    exit 1
fi
if [[ ! -f "$app/ahnu/timetable/MainActivity.class" || ! -f "$key" ]]; then
    echo "Build the .dev APK with ./gradlew :app:assembleDebug first." >&2
    exit 1
fi
mkdir "$out/classes"
javac --release 17 -parameters -encoding UTF-8 -cp "$android:$app" -d "$out/classes" "${sources[@]}"
jar cf "$out/probes.jar" -C "$out/classes" .
"$tools/d8" --min-api 28 --lib "$android" --classpath "$app" --output "$out" "$out/probes.jar"
{
    printf '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="%s">\n' "$package"
    echo '<uses-sdk android:minSdkVersion="28" android:targetSdkVersion="35"/>'
    echo '<application android:debuggable="true"/>'
    for file in "${sources[@]}"; do
        printf '<instrumentation android:name="ahnu.timetable.%s" android:targetPackage="%s"/>\n' "$(basename "$file" .java)" "$target"
    done
    echo '</manifest>'
} > "$out/AndroidManifest.xml"
"$tools/aapt" package -f -M "$out/AndroidManifest.xml" -I "$android" "${assets[@]}" -F "$out/raw.apk"
zip -jq "$out/raw.apk" "$out/classes.dex"
"$tools/zipalign" -f 4 "$out/raw.apk" "$out/aligned.apk"
"$tools/apksigner" sign --ks "$key" --ks-pass pass:android --key-pass pass:android \
    --out "$apk" "$out/aligned.apk"
echo "Built $apk for $target"
