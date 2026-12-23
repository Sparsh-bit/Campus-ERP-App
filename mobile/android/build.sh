#!/usr/bin/env bash
# Minimal SDK build. The production app only loads the canonical HTTPS site.
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}"
: "${JAVA_HOME:?Set JAVA_HOME to a JDK 17 installation}"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/build-tools/36.0.0:$PATH"
export COPYFILE_DISABLE=1
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -XX:ActiveProcessorCount=1 -Xmx384m"
case "${1:-}" in
  --emulator) ;;
  --bundle|"")
    : "${CAMPUS_KEYSTORE:?Provide the company release keystore}"
    : "${CAMPUS_PASS_FILE:?Provide a protected password file}"
    : "${CAMPUS_ALIAS:?Provide the release key alias}"
    [[ "$CAMPUS_ALIAS" != campus-test && "$CAMPUS_KEYSTORE" != *-test.p12 ]] || exit 1
    ;;
  *) exit 2 ;;
esac
jar="$ANDROID_HOME/platforms/android-36/android.jar"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/res/drawable-nodpi" "$work/res/drawable" "$work/assets" "$work/classes" build
cp ../../frontend/public/campus/{icon-*.png,index.html,app.webmanifest} "$work/assets/"
cp "$work/assets/icon-192.png" "$work/res/drawable-nodpi/campus.png"
cp res/drawable/message.xml "$work/res/drawable/"
cp AndroidManifest.xml "$work/"
cp src/solutions/concilio/campus/{CampusActivity,Messages}.java "$work/"
name=Concilio-Campus
if [[ "${1:-}" = --emulator ]]; then
  # Separate application ID and data directory, loopback test server via adb reverse.
  name=Campus-Local
  sed -e 's/solutions.concilio.campus"/solutions.concilio.campus.test"/' \
      -e 's/android:name=".CampusActivity"/android:name="solutions.concilio.campus.CampusActivity"/' \
      -e 's/android:name=".Messages"/android:name="solutions.concilio.campus.Messages"/' \
      -e 's/usesCleartextTraffic="false"/usesCleartextTraffic="true"/' AndroidManifest.xml > "$work/AndroidManifest.xml"
  sed 's|https://campus.concilio.solutions|http://127.0.0.1:3010|' src/solutions/concilio/campus/CampusActivity.java > "$work/CampusActivity.java"
fi
aapt2 compile --dir "$work/res" -o "$work/res.zip"
format=()
if [[ "${1:-}" == --bundle ]]; then
  format=(--proto-format)
  : "${BUNDLETOOL_JAR:?Provide bundletool-all.jar}"
fi
aapt2 link ${format[@]+"${format[@]}"} -I "$jar" -A "$work/assets" --manifest "$work/AndroidManifest.xml" -o "$work/base.apk" "$work/res.zip"
javac -encoding UTF-8 --release 11 -classpath "$jar" -d "$work/classes" "$work/CampusActivity.java" "$work/Messages.java"
d8 --min-api 26 --lib "$jar" --output "$work" "$work"/classes/solutions/concilio/campus/*.class
if [[ "${1:-}" == --bundle ]]; then
  (
    cd "$work"
    mkdir -p base/manifest base/dex
    unzip -q base.apk -d base
    mv base/AndroidManifest.xml base/manifest/
    mv classes.dex base/dex/
    cd base && zip -qr ../base.zip .
  )
  java -jar "$BUNDLETOOL_JAR" build-bundle --modules="$work/base.zip" --output="$work/app.aab"
  jarsigner -keystore "$CAMPUS_KEYSTORE" -storepass:file "$CAMPUS_PASS_FILE" "$work/app.aab" "$CAMPUS_ALIAS"
  jarsigner -verify "$work/app.aab"
  java -jar "$BUNDLETOOL_JAR" validate --bundle="$work/app.aab"
  mv "$work/app.aab" "build/$name.aab"
  exit 0
fi
(cd "$work" && zip -q base.apk classes.dex)
zipalign -f 4 "$work/base.apk" "$work/aligned.apk"
if [[ "${1:-}" == --emulator ]]; then
  CAMPUS_KEYSTORE="$work/local-test.p12"
  CAMPUS_ALIAS=campus-test
  CAMPUS_PASS_FILE="$work/test.pass"
  openssl rand -hex 20 > "$CAMPUS_PASS_FILE"
  keytool -genkeypair -keystore "$CAMPUS_KEYSTORE" -storetype PKCS12 -storepass:file "$CAMPUS_PASS_FILE" -alias campus-test -keyalg RSA -keysize 2048 -validity 30 -dname 'CN=Campus Local Test'
fi
apksigner sign --ks "$CAMPUS_KEYSTORE" --ks-key-alias "$CAMPUS_ALIAS" --ks-pass "file:$CAMPUS_PASS_FILE" --out "build/$name.apk" "$work/aligned.apk"
apksigner verify --verbose "build/$name.apk"
