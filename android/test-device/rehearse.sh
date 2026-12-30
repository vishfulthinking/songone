#!/usr/bin/env bash
set -u
P=org.songsync.mobile.streaming
adb install -r apks/$VARIANT.apk && adb install -r apks/check.apk || exit 1
adb shell pm grant $P android.permission.RECORD_AUDIO; adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb emu avd hostmicon; adb logcat -c
echo "VARIANT $VARIANT audio=$QEMU_AUDIO_DRV"
ffmpeg -loglevel error -ss 40 -i song.wav -f s16le -ac 2 -ar 44100 - | pacat --device=room --format=s16le --channels=2 --rate=44100 &
ffmpeg -loglevel error -y -f pulse -i room.monitor -f pulse -i phones.monitor -filter_complex "[0:a]aresample=16000,pan=mono|c0=c0[a];[1:a]aresample=16000,pan=mono|c0=c0[b];[a][b]amerge=inputs=2" -t 150 rec.wav &
REC=$!
sleep 2
adb shell am instrument -w $P.check/org.songsync.mobile.RehearsalCheck
pactl list short source-outputs | sed 's/^/R source-output /'; pactl list short sink-inputs | sed 's/^/R sink-input /'
kill -INT $REC; sleep 1
adb logcat -d -s REHEARSAL:I | sed 's/^.*REHEARSAL: /R /'
adb logcat -d -b crash | head -20
python3 - <<'PY'
import wave, numpy as np
w = wave.open('rec.wav'); d = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).reshape(-1, 2).astype(float); r = 16000
print('R recorded', len(d)/r, 's; room rms', round(d[:,0].std()), 'phones rms', round(d[:,1].std()))
for s in range(0, len(d)//r - 8, 5):
    a, b = d[s*r:(s+6)*r, 0], d[s*r:(s+6)*r, 1]
    if b.std() < 30 or a.std() < 30: continue
    n = 2**18; c = np.fft.irfft(np.fft.rfft(b, n)*np.conj(np.fft.rfft(a, n))); c = np.concatenate([c[-3*r:], c[:3*r]])
    k = int(np.argmax(np.abs(c))); print(f'R sync t={s}s phones behind room by {(k-3*r)/r*1000:+.0f}ms strength={abs(c[k])/(np.linalg.norm(a)*np.linalg.norm(b)):.2f}')
PY
