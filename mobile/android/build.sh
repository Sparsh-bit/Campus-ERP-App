#!/usr/bin/env bash
# Minimal SDK build. The production app only loads the canonical HTTPS site.
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}"
: "${JAVA_HOME:?Set JAVA_HOME to a JDK 17 installation}"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/build-tools/35.0.0:$PATH"
export COPYFILE_DISABLE=1
jar="$ANDROID_HOME/platforms/android-35/android.jar"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/res/drawable-nodpi" "$work/assets" "$work/classes" build
cp ../../frontend/public/campus/{icon-*.png,index.html,app.webmanifest} "$work/assets/"
cp "$work/assets/icon-192.png" "$work/res/drawable-nodpi/campus.png"
cp AndroidManifest.xml "$work/"
cp src/solutions/concilio/campus/CampusActivity.java "$work/"
name=Concilio-Campus
if [[ "${1:-}" = --emulator ]]; then
  # Separate application ID and data directory, loopback test server via adb reverse.
  name=Campus-Local
  sed -e 's/solutions.concilio.campus"/solutions.concilio.campus.test"/' \
      -e 's/android:name=".CampusActivity"/android:name="solutions.concilio.campus.CampusActivity"/' \
      -e 's/usesCleartextTraffic="false"/usesCleartextTraffic="true"/' AndroidManifest.xml > "$work/AndroidManifest.xml"
  sed 's|https://campus.concilio.solutions|http://127.0.0.1:3010|' src/solutions/concilio/campus/CampusActivity.java > "$work/CampusActivity.java"
fi
aapt2 compile --dir "$work/res" -o "$work/res.zip"
aapt2 link -I "$jar" -A "$work/assets" --manifest "$work/AndroidManifest.xml" -o "$work/base.apk" "$work/res.zip"
javac -encoding UTF-8 --release 11 -classpath "$jar" -d "$work/classes" "$work/CampusActivity.java"
d8 --min-api 26 --lib "$jar" --output "$work" "$work"/classes/solutions/concilio/campus/*.class
(cd "$work" && zip -q base.apk classes.dex)
zipalign -f 4 "$work/base.apk" "$work/aligned.apk"
if [[ -z "${CAMPUS_KEYSTORE:-}" ]]; then
  mkdir -p "$HOME/.android"
  CAMPUS_KEYSTORE="$HOME/.android/concilio-campus-test.p12"
  export CAMPUS_STORE_PASS=android
  if [[ ! -f "$CAMPUS_KEYSTORE" ]]; then
    (umask 077; keytool -genkeypair -keystore "$CAMPUS_KEYSTORE" -storetype PKCS12 -storepass:env CAMPUS_STORE_PASS -alias campus-test -keyalg RSA -keysize 3072 -validity 3650 -dname 'CN=Campus Local Test')
  fi
fi
apksigner sign --ks "$CAMPUS_KEYSTORE" --ks-pass env:CAMPUS_STORE_PASS --out "build/$name.apk" "$work/aligned.apk"
apksigner verify --verbose "build/$name.apk"
