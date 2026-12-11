#!/bin/bash
# Builds Elena Voice with the Android command line tools only (no Gradle).
#
# Needs:
#   JDK 17
#   Android build-tools 34.0.0 and platform android-34
#   the sherpa-onnx 2.0.4 static-link-onnxruntime AAR, unzipped
#   kotlin-stdlib (the sherpa-onnx API is Kotlin and needs Intrinsics at runtime)
#
# Example:
#   export ANDROID_SDK_ROOT=$HOME/android-sdk
#   export SHERPA_AAR_DIR=$HOME/sherpa-onnx-static-2.0.4
#   export KOTLIN_STDLIB_JAR=$HOME/kotlin-stdlib-1.9.24.jar
#   ./build.sh
set -e
SDK=${ANDROID_SDK_ROOT:?set ANDROID_SDK_ROOT}
SHERPA=${SHERPA_AAR_DIR:?set SHERPA_AAR_DIR to the unzipped AAR}
KOTLIN=${KOTLIN_STDLIB_JAR:?set KOTLIN_STDLIB_JAR}
BT=$SDK/build-tools/34.0.0
AJAR=$SDK/platforms/android-34/android.jar
HERE=$(cd "$(dirname "$0")" && pwd)
APP=$HERE/app
OUT=$HERE/build
KS=${KEYSTORE:-$HERE/keys/elena-release.jks}
KS_PASS=${KEYSTORE_PASS:-elena-voice-2026}
ABI=${ABI:-arm64-v8a}

rm -rf "$OUT"; mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/stage/lib/$ABI"

"$BT/aapt2" compile --dir "$APP/res" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$AJAR" --manifest "$APP/AndroidManifest.xml" \
  --java "$OUT/gen" --min-sdk-version 24 --target-sdk-version 34 \
  --version-code 1 --version-name 1.0 "$OUT/res.zip"

javac -nowarn -source 1.8 -target 1.8 -bootclasspath "$AJAR" \
  -classpath "$AJAR:$SHERPA/classes.jar:$KOTLIN" -d "$OUT/classes" \
  $(find "$OUT/gen" -name '*.java') $(find "$APP/src" -name '*.java')

"$BT/d8" --lib "$AJAR" --min-api 24 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class') "$KOTLIN" "$SHERPA/classes.jar"

cp "$OUT/base.apk" "$OUT/app.apk"
cp "$OUT/dex/classes.dex" "$OUT/stage/classes.dex"
cp "$SHERPA/jni/$ABI/"*.so "$OUT/stage/lib/$ABI/"
(cd "$OUT/stage" && zip -q -r -X "$OUT/app.apk" classes.dex lib)

"$BT/zipalign" -f -p 4 "$OUT/app.apk" "$OUT/app-aligned.apk"

mkdir -p "$(dirname "$KS")"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -alias elena -keyalg RSA -keysize 2048 -validity 10950 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" -dname "CN=Elena Voice, O=Elena Voice, C=EG"
fi

"$BT/apksigner" sign --ks "$KS" --ks-key-alias elena --ks-pass pass:"$KS_PASS" --key-pass pass:"$KS_PASS" \
  --out "$HERE/elena-voice-1.0.apk" "$OUT/app-aligned.apk"
"$BT/apksigner" verify --print-certs "$HERE/elena-voice-1.0.apk"
ls -l "$HERE/elena-voice-1.0.apk"
