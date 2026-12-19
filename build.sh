#!/usr/bin/env bash
# Compilation de SmartPrinter sans Gradle : aapt2 + javac + d8 + zipalign + apksigner.
# Prérequis : un JDK 17 et le SDK Android (platform 34, build-tools 34).
# Variables surchargeables : JAVA_HOME, ANDROID_JAR, BUILD_TOOLS
set -euo pipefail
cd "$(dirname "$0")"

TOOLS="${TOOLS:-$HOME/workspace/tools/android-build}"
export JAVA_HOME="${JAVA_HOME:-$TOOLS/jdk}"
ANDROID_JAR="${ANDROID_JAR:-$TOOLS/sdk/platforms/android-34/android.jar}"
BUILD_TOOLS="${BUILD_TOOLS:-$TOOLS/sdk/build-tools/android-14}"
export PATH="$JAVA_HOME/bin:$BUILD_TOOLS:$PATH"

OUT=build
rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/res"

echo "1/6 Ressources"
aapt2 compile --dir res -o "$OUT/res.zip"
aapt2 link -o "$OUT/unsigned.apk" -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml --java "$OUT/res" "$OUT/res.zip"

echo "2/6 Java"
find src -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -nowarn \
  -bootclasspath "$ANDROID_JAR" -cp "$ANDROID_JAR" \
  -d "$OUT/classes" @"$OUT/sources.txt"

echo "3/6 Dex"
d8 --lib "$ANDROID_JAR" --min-api 29 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

echo "4/6 Assemblage"
cp "$OUT/unsigned.apk" "$OUT/with-dex.apk"
(cd "$OUT/dex" && zip -q ../with-dex.apk classes.dex)
zipalign -f 4 "$OUT/with-dex.apk" "$OUT/aligned.apk"

echo "5/6 Signature (clé de debug locale)"
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
    -alias smartprinter -keyalg RSA -keysize 2048 -validity 3650 \
    -dname "CN=SmartPrinter, O=Personnel, C=FR" >/dev/null
fi
apksigner sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android \
  --out SmartPrinter.apk "$OUT/aligned.apk"

echo "6/6 Vérification"
apksigner verify --verbose SmartPrinter.apk || true
aapt2 dump badging SmartPrinter.apk || true
ls -lh SmartPrinter.apk
