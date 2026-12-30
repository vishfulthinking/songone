#!/usr/bin/env bash
set -u
P=org.songsync.mobile.streaming
adb install -r apks/debug.apk && adb install -r apks/check.apk || exit 1
adb shell pm grant $P android.permission.RECORD_AUDIO; adb shell pm grant $P android.permission.POST_NOTIFICATIONS
for f in room.raw song.m4a song.seconds; do adb push $f /data/local/tmp/$f; adb shell chmod 644 /data/local/tmp/$f; done
adb shell run-as $P mkdir -p files; adb shell run-as $P cp /data/local/tmp/room.raw /data/local/tmp/song.m4a /data/local/tmp/song.seconds files/
adb logcat -c
echo "R CASE room=$ROOM cores=$CORES intro=${INTRO}s start=${START}s"
adb shell am instrument -w $P.check/org.songsync.mobile.RehearsalCheck
adb logcat -d -s REHEARSAL:I | grep -v 'LOG ' | sed 's/^.*REHEARSAL: /R /' | python3 -c "
import os, re, sys
speed = 1.003 if os.environ['ROOM'] == 'real' else 1.0
intro = 0 if os.environ['INTRO'] == 'reverse' else int(os.environ['INTRO'])
for line in sys.stdin:
    m = re.search(r'headphones_at=(\d+) room_at=(\d+)', line)
    if m: line = line.split('GAP')[0] + 'GAP off_by_ms=%d\n' % (int(m[1]) - (int(os.environ['START']) + intro) * 1000 - (int(m[2]) - 40000) * speed)
    sys.stdout.write(line)
"
adb shell run-as $P cat files/sync-log.jsonl > sync.jsonl
python3 - <<'PY'
import json
for line in open('sync.jsonl', encoding='utf-8', errors='replace'):
    try: e = json.loads(line)
    except ValueError: continue
    if e.get('event') == 'dev_check' and (e.get('session_age_ms') or 0) % 3000 > 330: continue
    keep = {k: e[k] for k in ('query_title', 'lrc_title', 'lrc_duration_sec', 'reason', 'details', 'duration_ms', 'error_ms', 'alignment_confidence', 'score') if e.get(k) not in (None, '', 0)}
    print('R J', e.get('session_age_ms'), e.get('event'), e.get('transition') or e.get('event_type'), json.dumps(keep, ensure_ascii=False)[:420])
PY
adb logcat -d -b crash | head -20 | sed 's/^/R CRASH /'
