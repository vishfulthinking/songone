#!/usr/bin/env bash
# Runs the packaged app on a connected device. Fails when no real song could be streamed.
set -u
P=org.songsync.mobile.streaming
adb install -r apks/song-sync-streaming-preview.apk && adb install -r apks/check.apk || exit 1
adb logcat -c
adb shell am start -W -n $P/org.songsync.mobile.MainActivity; sleep 6
if adb shell pidof $P > /dev/null; then echo "CHECK launch: ok"; else echo "CHECK launch: CRASHED"; adb logcat -d -b crash; exit 1; fi
adb shell am force-stop $P
echo "CHECK decoder and playback"; adb shell am instrument -w $P.check/org.songsync.mobile.StreamingDeviceCheck | tee stream.txt
echo "CHECK real songs"; adb shell am instrument -w $P.check/org.songsync.mobile.FetchDeviceCheck | tee fetch.txt
adb logcat -d -b crash | head -40
grep -q 'INSTRUMENTATION_CODE: -1' fetch.txt || exit 1
# This check reports success as a plain matched_ms line, without a result code.
grep -q '^matched_ms=' stream.txt || exit 1
