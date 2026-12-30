"""Play song.wav into the emulator's microphone and record what the app plays back."""
import glob, os, subprocess, sys, threading, time
import numpy as np
proto = glob.glob(os.path.join(os.environ['ANDROID_HOME'], 'emulator', '**', 'emulator_controller.proto'), recursive=True)[0]
subprocess.run([sys.executable, '-m', 'grpc_tools.protoc', '-I' + os.path.dirname(proto), '--python_out=.', '--grpc_python_out=.', proto], check=True)
sys.path.insert(0, '.')
import grpc
import emulator_controller_pb2 as pb, emulator_controller_pb2_grpc as rpc
R = 44100
raw = subprocess.run(['ffmpeg', '-loglevel', 'error', '-ss', '40', '-i', 'song.wav', '-f', 's16le', '-ac', '1', '-ar', str(R), '-'], capture_output=True, check=True).stdout
x = np.frombuffer(raw, dtype=np.int16).astype(np.float32)
if os.environ['ROOM'] == 'room':
    g = np.random.default_rng(1)
    t = np.arange(int(.5 * R)) / R
    ir = g.normal(size=len(t)) * np.exp(-t * 14) * .06
    ir[0] = 1
    n = 1 << int(np.ceil(np.log2(len(x) + len(ir))))
    f = np.fft.rfftfreq(n, 1 / R)
    band = 1 / np.sqrt(1 + (250 / np.maximum(f, 1)) ** 4) / np.sqrt(1 + (f / 6000) ** 4)
    x = np.fft.irfft(np.fft.rfft(x, n) * np.fft.rfft(ir, n) * band, n)[:len(x)].astype(np.float32)
    x *= 900 / x.std()
    x += g.normal(size=len(x)) * 280
pcm = np.clip(x, -32000, 32000).astype(np.int16)
stub = rpc.EmulatorControllerStub(grpc.insecure_channel('localhost:8554'))
fmt = pb.AudioFormat(samplingRate=R, channels=pb.AudioFormat.Mono, format=pb.AudioFormat.AUD_FMT_S16)
step = R * 30 // 1000
sent = []
def packets():
    for i in range(0, len(pcm) - step, step):
        sent.append((time.time(), i))
        yield pb.AudioPacket(format=fmt, audio=pcm[i:i + step].tobytes())
heard = []
def listen():
    try:
        for p in stub.streamAudio(pb.AudioFormat(samplingRate=R, channels=pb.AudioFormat.Mono, format=pb.AudioFormat.AUD_FMT_S16)):
            heard.append((time.time(), np.frombuffer(p.audio, dtype=np.int16)))
    except grpc.RpcError as e:
        print('R listen ended', e.code(), flush=True)
def play():
    try:
        stub.injectAudio(packets())
    except grpc.RpcError as e:
        print('R inject ended', e.code(), e.details(), flush=True)
threading.Thread(target=listen, daemon=True).start()
threading.Thread(target=play, daemon=True).start()
while not os.path.exists('stop'):
    time.sleep(.2)
print('R injected', round(len(sent) * .03, 1), 's of mic audio; captured', round(sum(len(a) for _, a in heard) / R, 1), 's of output')
if sent and heard:
    t0 = sent[0][0]; T = int((time.time() - t0 + 2) * R)
    room = np.zeros(T, np.float32); out = np.zeros(T, np.float32)
    for tw, i in sent:
        k = int((tw - t0) * R); m = min(step, T - k); room[k:k + m] = pcm[i:i + m]
    for tw, a in heard:
        k = int((tw - t0) * R) - len(a)
        if k >= 0: m = min(len(a), T - k); out[k:k + m] = a[:m]
    for s in range(0, T // R - 6, 5):
        a, b = room[s * R:(s + 6) * R], out[s * R:(s + 6) * R]
        if b.std() < 30 or a.std() < 30: continue
        n = 1 << 19; c = np.fft.irfft(np.fft.rfft(b, n) * np.conj(np.fft.rfft(a, n)))
        w = 3 * R; c = np.concatenate([c[-w:], c[:w]]); k = int(np.argmax(np.abs(c)))
        print(f'R approx sync t={s}s headphones behind room by {(k - w) / R * 1000:+.0f}ms strength={abs(c[k]) / (np.linalg.norm(a) * np.linalg.norm(b)):.2f}')
