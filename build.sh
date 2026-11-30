#!/usr/bin/env bash
# Builds TizenRemote.apk without Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner (as Free My TV's build.sh).
# Needs a JDK 17 or newer and the Android SDK's build-tools 36.0.0 and platforms/android-34. (build-tools 34's d8
# fails on classes from recent JDK 21 updates, which mark anonymous classes' constructor parameters without a name.)
# ANDROID_HOME (or ANDROID_SDK_ROOT) points at the SDK; on Windows run it from Git Bash.
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[ -n "$SDK" ] || { echo "Set ANDROID_HOME to the Android SDK folder"; exit 1; }
BT="$SDK/build-tools/${BUILD_TOOLS:-36.0.0}"
AJ="$SDK/platforms/android-34/android.jar"
[ -f "$AJ" ] || { echo "Missing $AJ (sdkmanager \"platforms;android-34\")"; exit 1; }
[ -d "$BT" ] || { echo "Missing $BT (sdkmanager \"build-tools;36.0.0\")"; exit 1; }
JAVAC="${JAVA_HOME:+$JAVA_HOME/bin/}javac"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
KEYTOOL="${JAVA_HOME:+$JAVA_HOME/bin/}keytool"

CPSEP=:; BAT=; case "$(uname -s 2>/dev/null)" in MINGW*|MSYS*|CYGWIN*) CPSEP=";"; BAT=.bat ;; esac
d8() { if [ -n "$BAT" ]; then "$JAVA" -Xmx1024M -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 "$@"; else "$BT/d8" "$@"; fi; }
apksigner() { if [ -n "$BAT" ]; then "$JAVA" -jar "$BT/lib/apksigner.jar" "$@"; else "$BT/apksigner" "$@"; fi; }

rm -rf out && mkdir -p out/gen out/classes
"$BT/aapt2" compile --dir app/res -o out/res.zip
"$BT/aapt2" link -o out/base.apk -I "$AJ" --manifest app/AndroidManifest.xml --java out/gen out/res.zip \
  --min-sdk-version 26 --target-sdk-version 34
"$JAVAC" -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$AJ$CPSEP$BT/core-lambda-stubs.jar" -classpath "$AJ" \
  -encoding UTF-8 -d out/classes $(find app/src out/gen -name '*.java')
d8 --release --min-api 26 --lib "$AJ" --output out $(find out/classes -name '*.class')
if command -v zip >/dev/null; then (cd out && zip -qj base.apk classes.dex)
else "${JAVA_HOME:+$JAVA_HOME/bin/}jar" -u -M -f out/base.apk -C out classes.dex; fi
"$BT/zipalign" -f -p 4 out/base.apk out/aligned.apk

# Signed with the app's own key, made once. Updates must be signed with the same key: keep tizenremote.keystore
# (and a backup of it); never share it. Its passwords come from keystore.properties next to this file
# (storePassword=, keyPassword=; git-ignored) or from TR_STORE_PASS and TR_KEY_PASS.
prop() { [ -f keystore.properties ] && sed -n "s/^$1=//p" keystore.properties | tr -d '\r' | head -1; }
STORE_PASS="${TR_STORE_PASS:-$(prop storePassword)}"
KEY_PASS="${TR_KEY_PASS:-$(prop keyPassword)}"
if [ -z "$STORE_PASS" ] || [ -z "$KEY_PASS" ]; then
  echo "No signing password: put storePassword= and keyPassword= in keystore.properties, or set TR_STORE_PASS and TR_KEY_PASS"
  exit 1
fi
export STORE_PASS KEY_PASS
if [ ! -f tizenremote.keystore ]; then
  "$KEYTOOL" -genkeypair -keystore tizenremote.keystore -alias tizenremote -keyalg RSA -keysize 2048 -validity 20000 \
    -storepass "$STORE_PASS" -keypass "$KEY_PASS" -dname "CN=Tizen Remote" >/dev/null 2>&1
fi
# Each build is named by its version (versionName in app/AndroidManifest.xml), so versions can be told apart.
VERSION="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' app/AndroidManifest.xml | head -1)"
APK="TizenRemote-$VERSION.apk"
apksigner sign --v4-signing-enabled false --ks tizenremote.keystore --ks-pass env:STORE_PASS --key-pass env:KEY_PASS --out "$APK" out/aligned.apk
echo "Built $APK ($(du -h "$APK" | cut -f1))"
