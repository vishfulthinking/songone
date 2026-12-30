package org.songsync.mobile;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;

/** Runs Identify and sync against whatever the microphone hears, then times the file checks. */
public final class RehearsalCheck extends Instrumentation {
    private static void say(String text) { Log.i("REHEARSAL", text); }

    private boolean bench;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        bench = arguments != null && "true".equals(arguments.getString("bench"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            if (bench) bench(); else rehearse();
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            say("ERROR " + Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private static Field field(String name) throws Exception {
        Field f = MainActivity.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private void rehearse() throws Exception {
        Intent launch = new Intent(Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        launch.setComponent(new ComponentName(getTargetContext().getPackageName(), MainActivity.class.getName()));
        final Activity app = startActivitySync(launch);
        Thread.sleep(4000);
        final Method identify = MainActivity.class.getDeclaredMethod("startOnlineLookup");
        identify.setAccessible(true);
        final TextView status = (TextView) field("status").get(app);
        final long begin = System.nanoTime();
        runOnMainSync(() -> {
            try { identify.invoke(app); } catch (Exception error) { say("ERROR " + error); }
        });
        String last = "";
        long playingAt = 0L;
        long nextGap = 0L;
        Method position = null;
        while (System.nanoTime() - begin < 100_000_000_000L) {
            String now = String.valueOf(status.getText());
            long ms = (System.nanoTime() - begin) / 1_000_000L;
            if (!now.equals(last)) { say("+" + ms + "ms STATUS " + now); last = now; }
            Object player = field("pcmPlayer").get(app);
            if (player != null && playingAt == 0L) { playingAt = System.nanoTime(); say("+" + ms + "ms PLAYING"); }
            if (player == null && playingAt != 0L) { say("+" + ms + "ms STOPPED"); playingAt = 0L; }
            if (player != null && System.nanoTime() >= nextGap) {
                if (position == null) { position = player.getClass().getDeclaredMethod("positionMs"); position.setAccessible(true); }
                int at = (Integer) position.invoke(player);
                long room = 40_000L + (System.nanoTime() - RoomMic.epochNs) / 1_000_000L;
                say("+" + ms + "ms GAP headphones_at=" + at + " room_at=" + room + " ahead_ms=" + (at - room));
                nextGap = System.nanoTime() + 2_000_000_000L;
            }
            if (playingAt != 0L && System.nanoTime() - playingAt > 25_000_000_000L) break;
            if (field("session").get(app) == null && ms > 2000) { Thread.sleep(500); if (field("session").get(app) == null) break; }
            Thread.sleep(50);
        }
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        ((SyncLog) field("syncLog").get(app)).export(log);
        for (String line : log.toString("UTF-8").split("\n")) {
            if (line.contains("stream_") || line.contains("candidate_") || line.contains("fetch_timings")
                || line.contains("download_") || line.contains("STREAM_") || line.contains("CANDIDATE_")) {
                say("LOG " + line.substring(0, Math.min(700, line.length())));
            }
        }
    }

    private void bench() throws Exception {
        File file = File.createTempFile("bench-", ".audio", getTargetContext().getCacheDir());
        String video = EmbeddedDownloader.fetch(getTargetContext(), new OnlineService.Track("Never Gonna Give You Up",
            "Rick Astley", "bench", "https://www.youtube.com/watch?v=dQw4w9WgXcQ"), file, () -> true, stage -> { });
        say("BENCH file " + video + " bytes=" + file.length());
        for (int round = 0; round < 2; round++) {
            long t0 = System.nanoTime();
            AudioInput.Decoded audio = AudioInput.decodeAudio(getTargetContext(), android.net.Uri.fromFile(file), () -> true);
            long t1 = System.nanoTime();
            AudioInput.detectAnomalousRepeat(audio.matching);
            long t2 = System.nanoTime();
            Matcher matcher = new Matcher(audio.matching);
            float[] good = Arrays.copyOfRange(audio.matching, 60 * Matcher.RATE, 68 * Matcher.RATE);
            Matcher.VersionVerdict match = matcher.verifyCandidateAudio(good, 60.0, "unknown");
            long t3 = System.nanoTime();
            float[] wrong = new float[good.length];
            for (int i = 0; i < wrong.length; i++) wrong[i] = good[wrong.length - 1 - i];
            Matcher.VersionVerdict miss = new Matcher(audio.matching).verifyCandidateAudio(wrong, 60.0, "unknown");
            long t4 = System.nanoTime();
            say("BENCH round=" + round + " decode=" + (t1 - t0) / 1_000_000 + "ms repeat=" + (t2 - t1) / 1_000_000
                + "ms match=" + (t3 - t2) / 1_000_000 + "ms(" + match.status + ") mismatch=" + (t4 - t3) / 1_000_000
                + "ms(" + miss.status + ")");
        }
        file.delete();
    }
}
