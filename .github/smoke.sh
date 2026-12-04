#!/usr/bin/env bash
# Cài APK, mở app rồi kiểm tra app còn sống. Có crash thì in log và trả lỗi.
# Usage: bash .github/smoke.sh <apk>
set -u
APK="$1"
PKG=io.github.phantuan1311.claudeusage

adb install -r "$APK" || exit 1
adb logcat -b all -c

check() {
  sleep 6
  if ! adb shell pidof $PKG > /dev/null || adb logcat -d -b crash | grep -q "$PKG"; then
    echo "::error::App bị crash ($1)"
    adb logcat -d -b crash
    exit 1
  fi
  echo "OK: $1"
}

adb shell am start -W -n $PKG/.MainActivity
check "mở app lần đầu"

# Đóng hẳn rồi mở lại, giống khi chạm widget.
adb shell am force-stop $PKG
adb shell am start -W -n $PKG/.MainActivity
check "mở lại app"

# Xoay sang chế độ nền rồi quay lại.
adb shell input keyevent KEYCODE_HOME
adb shell am start -W -n $PKG/.MainActivity
check "quay lại app"
