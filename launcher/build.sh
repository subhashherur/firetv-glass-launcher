#!/bin/bash
# Builds launcher/out/glass.apk with the Android SDK tools alone: no Gradle, no downloads, a few seconds.
set -euo pipefail
cd "$(dirname "$0")"
if [ -z "${JAVA_HOME:-}" ]; then
  JAVA_HOME="$(/usr/libexec/java_home -v 17+ 2>/dev/null || echo "/Applications/Android Studio.app/Contents/jbr/Contents/Home")"; export JAVA_HOME
fi
SDK="${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties 2>/dev/null || true)}"; SDK="${SDK:-$HOME/Library/Android/sdk}"
BT=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1); JAR=$(ls -d "$SDK"/platforms/*/android.jar | sort -V | tail -1)
KS="$HOME/.android/debug.keystore"; SRC=app/src/main
[ -f "$KS" ] || "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KS" -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
rm -rf out; mkdir -p out/classes
sed 's/<manifest /<manifest package="com.ivantrj.glasslauncher" /' $SRC/AndroidManifest.xml > out/AndroidManifest.xml
"$BT/aapt2" compile --dir $SRC/res -o out/res.zip
# --debug-mode lets configure.sh write dock.txt and the wallpaper with run-as
"$BT/aapt2" link --debug-mode -o out/raw.apk -I "$JAR" --manifest out/AndroidManifest.xml -A $SRC/assets --java out/gen --min-sdk-version 30 --target-sdk-version 30 --version-code 2 --version-name 2.0 out/res.zip
"$JAVA_HOME/bin/javac" -nowarn -Xlint:-options --release 17 -classpath "$JAR" -d out/classes $(find $SRC/java out/gen -name '*.java')
"$BT/d8" --release --min-api 30 --lib "$JAR" --output out $(find out/classes -name '*.class')
(cd out && zip -q raw.apk classes.dex)
"$BT/zipalign" -f 4 out/raw.apk out/aligned.apk
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --out out/glass.apk out/aligned.apk
rm -rf out/raw.apk out/aligned.apk out/classes out/classes.dex out/res.zip out/gen out/AndroidManifest.xml out/*.idsig
ls -lh out/glass.apk
