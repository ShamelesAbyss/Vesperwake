#!/usr/bin/env bash
set -euo pipefail
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
[[ $(adb -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r') == 1 || $(adb -s "$serial" shell getprop ro.boot.qemu | tr -d '\r') == 1 ]]
adb -s "$serial" install app/build/outputs/apk/debug/app-debug.apk | grep -Fx Success
adb -s "$serial" install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk | grep -Fx Success
timeout 180s adb -s "$serial" shell am instrument -w -r \
  com.shamelessabyss.vesperwake.eidolithlab.test/com.shamelessabyss.vesperwake.eidolith.EidolithJniLabSmoke |
  tee evidence/android-jni.txt
grep -Fq EIDOLITH_ANDROID_JNI_ROUNDTRIP_PASS evidence/android-jni.txt
grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/android-jni.txt
