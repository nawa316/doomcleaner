#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
APK="$PROJECT_DIR/DoomCleaner.apk"

if [ ! -f "$APK" ]; then
    "$PROJECT_DIR/build.sh"
fi

echo "Memeriksa perangkat ADB..."
adb devices -l

echo "Menginstall DoomCleaner.apk..."
adb install -r "$APK"

echo "Membuka DoomCleaner..."
adb shell am start -n com.doomcleaner.app/.MainActivity
