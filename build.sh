#!/bin/bash
set -e
export JAVA_HOME=/downloads/elena/sdk/jdk
export PATH=$JAVA_HOME/bin:$PATH
BT=/downloads/elena/sdk/build-tools/34.0.0
AJAR=/downloads/elena/sdk/platforms/android-34/android.jar
APP=/downloads/elena/app
OUT=/downloads/elena/build
AAR=${AAR:-/tmp/stat}
KS=/downloads/elena/keys/elena-release.jks
KS_PASS=elena-voice-2026
rm -rf $OUT; mkdir -p $OUT/gen $OUT/classes $OUT/dex $OUT/stage/lib/arm64-v8a

echo "--- aapt2 compile"
$BT/aapt2 compile --dir $APP/res -o $OUT/res.zip
echo "--- aapt2 link"
$BT/aapt2 link -o $OUT/base.apk -I $AJAR --manifest $APP/AndroidManifest.xml \
  --java $OUT/gen --min-sdk-version 24 --target-sdk-version 34 \
  --version-code 2 --version-name 1.0.1 $OUT/res.zip

echo "--- javac"
javac -nowarn -encoding UTF-8 -source 1.8 -target 1.8 -bootclasspath $AJAR \
  -classpath "$AJAR:$AAR/classes.jar:/downloads/elena/dl/kotlin-stdlib.jar" \
  -d $OUT/classes $(find $OUT/gen -name '*.java') $(find $APP/java -name '*.java') 2>&1 | grep -v 'bootstrap class path' || true
test -f $OUT/classes/com/elena/voice/MainActivity.class

echo "--- d8"
$BT/d8 --lib $AJAR --min-api 24 --output $OUT/dex \
  $(find $OUT/classes -name '*.class') /downloads/elena/dl/kotlin-stdlib.jar $AAR/classes.jar 2>&1 | tail -5
ls -l $OUT/dex

echo "--- package"
cp $OUT/base.apk $OUT/app.apk
cp $OUT/dex/classes.dex $OUT/stage/classes.dex
cp $AAR/jni/arm64-v8a/*.so $OUT/stage/lib/arm64-v8a/
(cd $OUT/stage && zip -q -r -X $OUT/app.apk classes.dex lib)

echo "--- zipalign"
$BT/zipalign -f -p 4 $OUT/app.apk $OUT/app-aligned.apk

echo "--- keystore"
mkdir -p /downloads/elena/keys
if [ ! -f $KS ]; then
  keytool -genkeypair -keystore $KS -alias elena -keyalg RSA -keysize 2048 -validity 10950 \
    -storepass $KS_PASS -keypass $KS_PASS -dname "CN=Elena Voice, O=Elena Voice, C=EG" 2>&1 | tail -2
fi

echo "--- sign"
$BT/apksigner sign --ks $KS --ks-key-alias elena --ks-pass pass:$KS_PASS --key-pass pass:$KS_PASS \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out /downloads/elena/elena-voice-1.0.1.apk $OUT/app-aligned.apk
echo "--- verify"
$BT/apksigner verify --print-certs /downloads/elena/elena-voice-1.0.1.apk | head -6
ls -l /downloads/elena/elena-voice-1.0.1.apk
