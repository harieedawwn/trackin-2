#!/usr/bin/env bash
# Runs inside the CI emulator: open the app, take pictures, fail on a crash.
P=com.trackin.app; mkdir -p smoke
real=$(command -v adb); adb() { echo "$(date +%T) adb $*" >&2; timeout 40 "$real" "$@" || echo "  -> $?" >&2; } # one stuck call must not eat the run
exec 2> >(tee smoke/steps.txt >&2)
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell pm grant $P android.permission.CAMERA
adb shell settings put global hide_error_dialogs 1; adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null; sleep 20
adb logcat -c
adb shell am start -n $P/.MainActivity; sleep 16
adb exec-out screencap -p > smoke/00_guide.png
adb shell am force-stop $P
adb shell am start -n $P/.MainActivity --ez demo true; sleep 14
for i in $(seq 10 14); do adb exec-out screencap -p > smoke/$i.png; done
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity --ez demo true --ez rift true; sleep 12
for i in $(seq 40 44); do adb exec-out screencap -p > smoke/$i.png; done
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity --ez demo true --ez fire true --es tracker LITE; sleep 12
for i in $(seq 60 71); do adb exec-out screencap -p > smoke/$i.png; done
adb shell input tap 400 1000; sleep 1; adb exec-out screencap -p > smoke/72_tap.png
W=$(adb shell wm size | grep -oE '[0-9]+x' | tr -d x)
adb shell input tap $((W - 100)) 190; sleep 3; adb exec-out screencap -p > smoke/30_settings.png
adb shell input keyevent HOME; sleep 2; adb shell am start -n $P/.MainActivity; sleep 6; adb exec-out screencap -p > smoke/31_resumed.png
adb logcat -d > smoke/log.txt; adb shell dumpsys activity anr > smoke/anr.txt
[ -n "$(adb shell pidof $P)" ] || { echo "app is not running"; grep -A25 -E 'FATAL|Fatal signal' smoke/log.txt | head -60; exit 1; }
! grep -E "FATAL EXCEPTION|Fatal signal|tracker stopped" smoke/log.txt
