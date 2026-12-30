package org.songsync.mobile;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;

import java.io.File;

/** Fetches real songs through the packaged downloader and buffers them from the middle. */
public final class FetchDeviceCheck extends Instrumentation {
    private static final String[][] SONGS = {
        {"Never Gonna Give You Up", "Rick Astley", "https://www.youtube.com/watch?v=dQw4w9WgXcQ"},
        {"Go Your Own Way", "Fleetwood Mac", "https://www.youtube.com/watch?v=6ul-cZyuYq4"},
        {"Shape of You", "Ed Sheeran", "https://www.youtube.com/watch?v=JGwWNGJdvx8"},
        {"Never Gonna Give You Up", "Rick Astley", null},
    };

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        int streamed = 0;
        for (int i = 0; i < SONGS.length; i++) {
            String[] song = SONGS[i];
            StringBuilder line = new StringBuilder(song[0]).append(song[2] == null ? " (search)" : "");
            long begin = System.nanoTime();
            File target = null;
            try {
                target = File.createTempFile("fetch-check-", ".audio", getTargetContext().getCacheDir());
                final boolean[] buffered = {false};
                String video = EmbeddedDownloader.fetch(getTargetContext(),
                    new OnlineService.Track(song[0], song[1], "check" + i, song[2]), target, () -> true,
                    stage -> { }, null, null, false, false, false, false, 0, (link, source) -> {
                        long streamStart = System.nanoTime();
                        AudioInput.Stream stream = new AudioInput.Stream(source, 49_000_000L);
                        try {
                            AudioInput.Decoded audio = stream.awaitBuffer(
                                64_500, System.nanoTime() + 10_000_000_000L, () -> true);
                            buffered[0] = audio != null && audio.bufferedEndMs() >= 64_500;
                            synchronized (line) {
                                line.append(" | at ").append((streamStart - begin) / 1_000_000L).append("ms buffered_to=")
                                    .append(audio == null ? -1 : audio.bufferedEndMs()).append(" of ")
                                    .append(audio == null ? -1 : audio.durationMs()).append(" in ")
                                    .append((System.nanoTime() - streamStart) / 1_000_000L).append("ms");
                            }
                            return buffered[0];
                        } catch (Exception error) {
                            synchronized (line) {
                                line.append(" | stream error ").append(error);
                            }
                            return false;
                        } finally {
                            stream.close();
                        }
                    }, null, false, timings -> {
                        synchronized (line) {
                            line.append(" | ").append(timings);
                        }
                    });
                if (video != null && buffered[0]) streamed++;
            } catch (Throwable error) {
                synchronized (line) {
                    line.append(" | FAILED ").append(error);
                }
            } finally {
                if (target != null) target.delete();
            }
            result.putString("song_" + i, line + " | total " + (System.nanoTime() - begin) / 1_000_000L + "ms");
        }
        result.putString("streamed", streamed + "/" + SONGS.length);
        finish(streamed > 0 ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }
}
