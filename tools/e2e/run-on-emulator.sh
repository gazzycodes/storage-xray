#!/usr/bin/env bash
# Runs the emulator tests and keeps the app's log, so a failure can be read afterwards.
set -u
adb wait-for-device
adb logcat -c || true
./gradlew --no-daemon connectedDebugAndroidTest
code=$?
adb logcat -d > e2e-logcat.txt || true
# On the newest Android, print the visual tour's screenshots into the log so they can be looked at
# without downloading artifacts.
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = "35" ]; then
  mkdir -p shots && adb pull /sdcard/xray-shots shots >/dev/null 2>&1 || true
  for f in $(find shots -name '*.png' | sort); do
    echo "SHOT-BEGIN $(basename "$f")"; base64 -w 0 "$f"; echo; echo "SHOT-END"
  done
fi
exit $code
