#!/usr/bin/env bash
set -u
P=org.songsync.mobile.streaming
adb install -r apks/debug.apk && adb install -r apks/check.apk || exit 1
adb shell pm grant $P android.permission.RECORD_AUDIO; adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb push room.raw /data/local/tmp/room.raw; adb shell chmod 644 /data/local/tmp/room.raw
adb shell run-as $P mkdir -p files; adb shell run-as $P cp /data/local/tmp/room.raw files/room.raw
adb logcat -c
echo "R CASE room=$ROOM cores=$CORES"
adb shell am instrument -w $P.check/org.songsync.mobile.RehearsalCheck
adb logcat -d -s REHEARSAL:I | grep -v 'LOG ' | sed 's/^.*REHEARSAL: /R /'
adb shell run-as $P cat files/sync-log.jsonl > sync.jsonl
python3 - <<'PY'
import json
for line in open('sync.jsonl', encoding='utf-8', errors='replace'):
    try: e = json.loads(line)
    except ValueError: continue
    keep = {k: e[k] for k in ('reason', 'details', 'duration_ms', 'error_ms', 'alignment_confidence', 'score') if e.get(k) not in (None, '', 0)}
    print('R J', e.get('session_age_ms'), e.get('event'), e.get('transition') or e.get('event_type'), json.dumps(keep, ensure_ascii=False)[:420])
PY
adb logcat -d -b crash | head -20 | sed 's/^/R CRASH /'
