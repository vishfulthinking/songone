#!/usr/bin/env bash
set -u
P=org.songsync.mobile.streaming
adb install -r apks/debug.apk && adb install -r apks/check.apk || exit 1
adb shell pm grant $P android.permission.RECORD_AUDIO; adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb logcat -c
echo "R CASE room=$ROOM video=$VIDEO"
python3 android/test-device/room.py & ROOMPID=$!
sleep 3
adb shell am instrument -w $P.check/org.songsync.mobile.RehearsalCheck
touch stop; wait $ROOMPID
adb logcat -d -s REHEARSAL:I | grep -v 'LOG ' | sed 's/^.*REHEARSAL: /R /'
adb shell run-as $P cat files/sync-log.jsonl | cut -c1-520 | sed 's/^/R J /'
adb logcat -d -b crash | head -20 | sed 's/^/R CRASH /'
