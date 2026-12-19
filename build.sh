#!/bin/bash
# Builds dist/SubFloor-<ver>.apk with the bare SDK tools (no Gradle), after the DSP tests pass.
# Key: ~/.config/subfloor-release/release.jks (made on the first run). Install: adb install -r dist/SubFloor-<ver>.apk
set -euo pipefail
cd "$(dirname "$0")"
BT=~/Android/sdk/build-tools/36.1.0 JAR=~/Android/sdk/platforms/android-36/android.jar
export PATH=~/Android/jdk/bin:$PATH
VER=$(grep -o 'versionName="[^"]*"' AndroidManifest.xml | cut -d'"' -f2)
KS=~/.config/subfloor-release/release.jks
rm -rf build && mkdir -p build/classes build/test dist

# DSP + scoring tests on the PC (those two classes have no Android imports)
javac -d build/test src/tech/subfloor/Dsp.java src/tech/subfloor/Score.java test/DspTest.java
java -ea -cp build/test DspTest
if command -v node >/dev/null; then node --check assets/app.js; fi

if [ ! -f "$KS" ]; then
  mkdir -p "$(dirname "$KS")" && chmod 700 "$(dirname "$KS")"
  head -c 24 /dev/urandom | base64 > "$(dirname "$KS")/pass" && chmod 600 "$(dirname "$KS")/pass"
  keytool -genkeypair -keystore "$KS" -alias subfloor -keyalg RSA -keysize 4096 -validity 10000 \
    -dname CN=SubFloor -storepass:file "$(dirname "$KS")/pass" -keypass:file "$(dirname "$KS")/pass"
fi
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/base.apk -I "$JAR" --manifest AndroidManifest.xml -A assets build/res.zip
javac -source 11 -target 11 -classpath "$JAR" -d build/classes src/tech/subfloor/*.java src/android/print/*.java
"$BT/d8" --lib "$JAR" --min-api 26 --output build build/classes/tech/subfloor/*.class build/classes/android/print/*.class
(cd build && zip -q base.apk classes.dex)
"$BT/zipalign" -f -p 4 build/base.apk build/aligned.apk
"$BT/apksigner" sign --ks "$KS" --ks-pass file:"$(dirname "$KS")/pass" --out "dist/SubFloor-$VER.apk" build/aligned.apk
"$BT/apksigner" verify "dist/SubFloor-$VER.apk"
(cd dist && sha256sum "SubFloor-$VER.apk" > SHA256SUMS && cat SHA256SUMS)
