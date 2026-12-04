#!/usr/bin/env bash
# Cài APK debug, mở app, rồi in các dòng log crash.
set -x
PKG=io.github.phantuan1311.claudeusage
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
adb logcat -c
adb shell am start -W -n $PKG/.MainActivity
sleep 8
adb shell pidof $PKG && echo "APP ĐANG CHẠY" || echo "APP KHÔNG CHẠY (có thể đã crash)"
adb logcat -d -b crash
adb logcat -d | grep -E "AndroidRuntime|FATAL|$PKG" | head -200
adb shell screencap -p /sdcard/s.png
true
