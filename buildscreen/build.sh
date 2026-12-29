#!/bin/bash
# 需要 ANDROID_HOME/ANDROID_SDK_ROOT 与 JDK 11
set -e
cd "$(dirname "$0")/.."
./gradlew :app-mobile:assembleDebug :app-tv:assembleDebug
echo "APK: app-mobile/build/outputs/apk/debug/, app-tv/build/outputs/apk/debug/"
