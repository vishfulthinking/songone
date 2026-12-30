"""Turn song.wav (from 40 s) into what a phone's microphone would hear."""
import os, subprocess
import numpy as np
R = 48000
raw = subprocess.run(['ffmpeg', '-loglevel', 'error', '-ss', os.environ['START'], '-t', '130', '-i', 'song.wav', '-f', 's16le', '-ac', '1'] + (['-af', 'acompressor=threshold=0.05:ratio=6,equalizer=f=900:t=q:w=1:g=-8,asetrate=48144,aresample=48000'] if os.environ['ROOM'] == 'real' else []) + ['-ar', str(R), '-'], capture_output=True, check=True).stdout
x = np.frombuffer(raw, dtype=np.int16).astype(np.float64)
level, snr = {'clean': (0, 0), 'room': (900, 10), 'hard': (250, 3), 'real': (500, 5)}[os.environ['ROOM']]
if level:
    g = np.random.default_rng(1)
    t = np.arange(R // 2) / R
    ir = g.normal(size=len(t)) * np.exp(-t * (9 if os.environ['ROOM'] == 'real' else 14)) * (.25 if os.environ['ROOM'] == 'real' else .06) / (2 ** .5 if os.environ['ROOM'] == 'real' else 1)
    ir[0] = 1
    n = 1 << int(np.ceil(np.log2(len(x) + len(ir))))
    f = np.fft.rfftfreq(n, 1 / R)
    band = 1 / np.sqrt(1 + (250 / np.maximum(f, 1)) ** 4) / np.sqrt(1 + (f / 6000) ** 4)
    x = np.fft.irfft(np.fft.rfft(x, n) * np.fft.rfft(ir, n) * band, n)[:len(x)]
    x *= level / x.std()
    x += g.normal(size=len(x)) * level / 10 ** (snr / 20)
np.clip(np.round(x), -32000, 32000).astype('<i2').tofile('room.raw')
