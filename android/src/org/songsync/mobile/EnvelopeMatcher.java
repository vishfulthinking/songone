package org.songsync.mobile;

import java.util.Arrays;

/**
 * Finds a microphone clip in a recording by when notes and beats start in each frequency band.
 * Waveform correlation needs the same master, speed and phase; onsets survive speakers, echo and other uploads.
 */
final class EnvelopeMatcher {
    static final int HOP = 60;
    private static final int WIN = 256;
    private static final int BANDS = 16;
    private static final float[] HANN = new float[WIN];
    private static final int[] EDGES = new int[BANDS + 1];

    static {
        for (int i = 0; i < WIN; i++) HANN[i] = (float) (0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / WIN));
        double low = 230.0;
        double high = 2500.0;
        for (int b = 0; b <= BANDS; b++) {
            int bin = (int) Math.round(low * Math.pow(high / low, b / (double) BANDS) * WIN / Matcher.RATE);
            EDGES[b] = b == 0 ? bin : Math.max(EDGES[b - 1] + 1, bin);
        }
    }

    static final class Match {
        final int start;
        final double score;
        /** Best score divided by the best score anywhere else in the searched range. */
        final double lead;

        Match(int start, double score, double lead) {
            this.start = start;
            this.score = score;
            this.lead = lead;
        }
    }

    private final int frames;
    private final float[] onsets;
    private final double[] sum;
    private final double[] squares;

    EnvelopeMatcher(float[] reference) {
        onsets = onsets(reference);
        frames = onsets.length / BANDS;
        sum = new double[(frames + 1) * BANDS];
        squares = new double[(frames + 1) * BANDS];
        for (int i = 0; i < onsets.length; i++) {
            sum[i + BANDS] = sum[i] + onsets[i];
            squares[i + BANDS] = squares[i] + (double) onsets[i] * onsets[i];
        }
    }

    private static float[] onsets(float[] samples) {
        int count = samples.length < WIN ? 0 : (samples.length - WIN) / HOP + 1;
        float[] level = new float[count * BANDS];
        float[] re = new float[WIN];
        float[] im = new float[WIN];
        double[] mean = new double[BANDS];
        for (int f = 0; f < count; f++) {
            for (int i = 0; i < WIN; i++) re[i] = samples[f * HOP + i] * HANN[i];
            Arrays.fill(im, 0f);
            Matcher.fft(re, im, false);
            for (int b = 0; b < BANDS; b++) {
                double power = 0.0;
                for (int k = EDGES[b]; k < EDGES[b + 1]; k++) power += (double) re[k] * re[k] + (double) im[k] * im[k];
                level[f * BANDS + b] = (float) power;
                mean[b] += power / count;
            }
        }
        for (int i = 0; i < level.length; i++) {
            double floor = mean[i % BANDS] * 0.05 + 1e-12;
            level[i] = (float) Math.log((level[i] + floor) / floor);
        }
        float[] rise = new float[level.length];
        for (int f = 3; f < count; f++) {
            for (int b = 0; b < BANDS; b++) {
                rise[f * BANDS + b] = Math.max(0f, level[f * BANDS + b] - level[(f - 3) * BANDS + b]);
            }
        }
        return rise;
    }

    /** Searches expected +/- radius samples, or the whole recording when radius is negative. */
    Match find(float[] query, int expected, int radius) {
        float[] q = onsets(query);
        int n = q.length / BANDS;
        int last = frames - n;
        if (n < 200 || last < 0) return null;
        int from = radius < 0 ? 0 : Math.max(0, (expected - radius) / HOP);
        int to = radius < 0 ? last : Math.min(last, (expected + radius) / HOP);
        if (from > to) return null;
        // Give every band the same say, whatever its loudness.
        for (int b = 0; b < BANDS; b++) {
            double m = 0.0;
            double s = 0.0;
            for (int f = 0; f < n; f++) m += q[f * BANDS + b];
            m /= n;
            for (int f = 0; f < n; f++) s += (q[f * BANDS + b] - m) * (q[f * BANDS + b] - m);
            float scale = s < 1e-6 ? 0f : (float) (1.0 / Math.sqrt(s));
            for (int f = 0; f < n; f++) q[f * BANDS + b] = (float) (q[f * BANDS + b] - m) * scale;
        }
        double[] scores = new double[to - from + 1];
        Arrays.fill(scores, -1.0);
        int best = -1;
        for (int at = from; at <= to; at += 2) {
            scores[at - from] = scoreAt(q, n, at, 2);
            if (best < 0 || scores[at - from] > scores[best - from]) best = at;
        }
        double rival = 0.0;
        for (int at = from; at <= to; at += 2) {
            if (Math.abs(at - best) > 40) rival = Math.max(rival, scores[at - from]);
        }
        double lead = scores[best - from] / Math.max(0.02, rival);
        int fine = best;
        double fineScore = -1.0;
        for (int at = Math.max(from, best - 3); at <= Math.min(to, best + 3); at++) {
            double s = scoreAt(q, n, at, 1);
            if (s > fineScore) {
                fineScore = s;
                fine = at;
            }
        }
        double shift = 0.0;
        if (fine > from && fine < to) {
            double a = scoreAt(q, n, fine - 1, 1);
            double c = scoreAt(q, n, fine + 1, 1);
            double curve = a - 2.0 * fineScore + c;
            if (curve < -1e-9) shift = Math.max(-0.5, Math.min(0.5, 0.5 * (a - c) / curve));
        }
        return new Match((int) Math.round((fine + shift) * HOP), fineScore, lead);
    }

    private double scoreAt(float[] q, int n, int at, int step) {
        double total = 0.0;
        for (int b = 0; b < BANDS; b++) {
            double dot = 0.0;
            for (int f = 0, i = b, r = at * BANDS + b; f < n; f += step, i += step * BANDS, r += step * BANDS) {
                dot += q[i] * onsets[r];
            }
            int lo = at * BANDS + b;
            int hi = (at + n) * BANDS + b;
            double s = sum[hi] - sum[lo];
            double energy = squares[hi] - squares[lo] - s * s / n;
            if (energy > 1e-6) total += dot * step / Math.sqrt(energy);
        }
        return total / BANDS;
    }
}
