#!/usr/bin/env bash
# Runs the emulator tests and keeps the app's log, so a failure can be read afterwards.
set -u
adb wait-for-device
adb logcat -c || true
./gradlew --no-daemon connectedDebugAndroidTest
code=$?
adb logcat -d > e2e-logcat.txt || true
exit $code
