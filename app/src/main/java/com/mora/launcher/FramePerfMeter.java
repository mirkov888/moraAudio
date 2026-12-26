package com.mora.launcher;

import android.view.Choreographer;

/**
 * v1.97: alat ukur frame time lokal (toggle "Ukur performa
 * frame", default mati). Hanya hidup saat toggle menyala dan
 * launcher terlihat: MainActivity start/stop dari onResume/
 * onPause dan toggle Settings. Mati = callback Choreographer
 * tidak terdaftar sama sekali, perilaku identik v1.96.
 *
 * Histogram tetap 0..100ms per 1ms + overflow, memori tetap
 * berapa pun lama mengukur. Data hanya di RAM, tidak dilog,
 * tidak ikut backup; tombol reset/hapus mengosongkan.
 */
final class FramePerfMeter implements Choreographer.FrameCallback {
    static final int MAX_MS = 100;

    private final int[] buckets = new int[MAX_MS + 2];
    private long frames = 0;
    private long jank8 = 0;
    private long jank16 = 0;
    private long jank32 = 0;
    private long lastFrameNs = 0;
    private boolean running = false;

    void start() {
        if (running) return;
        running = true;
        lastFrameNs = 0;
        Choreographer.getInstance().postFrameCallback(this);
    }

    void stop() {
        if (!running) return;
        running = false;
        Choreographer.getInstance().removeFrameCallback(this);
    }

    boolean isRunning() { return running; }

    @Override public void doFrame(long frameTimeNs) {
        if (!running) return;
        if (lastFrameNs != 0) {
            recordNs(frameTimeNs - lastFrameNs);
        }
        lastFrameNs = frameTimeNs;
        Choreographer.getInstance().postFrameCallback(this);
    }

    /** Sampel presisi ns: target 120fps = 8,33ms/frame. */
    void recordNs(long ns) {
        if (ns < 0) return;
        if (ns > 8_333_333L) jank8++;
        recordMs(ns / 1_000_000L);
    }

    /** Satu sampel frame time ms; dipisah supaya bisa diuji. */
    void recordMs(long ms) {
        if (ms < 0) return;
        frames++;
        if (ms > 16) jank16++;
        if (ms > 32) jank32++;
        int b = ms > MAX_MS ? MAX_MS + 1 : (int) ms;
        buckets[b]++;
    }

    void reset() {
        java.util.Arrays.fill(buckets, 0);
        frames = 0;
        jank8 = 0;
        jank16 = 0;
        jank32 = 0;
        lastFrameNs = 0;
    }

    long frames() { return frames; }
    long jank8() { return jank8; }
    long jank16() { return jank16; }
    long jank32() { return jank32; }

    /** Persentil dari histogram; -1 bila belum ada sampel. */
    int percentile(int pct) {
        if (frames == 0) return -1;
        long target = Math.max(1,
                (frames * pct + 99) / 100);
        long seen = 0;
        for (int i = 0; i < buckets.length; i++) {
            seen += buckets[i];
            if (seen >= target) return i;
        }
        return MAX_MS + 1;
    }

    String summary() {
        if (frames == 0) {
            return "Belum ada frame terukur. Nyalakan toggle, "
                    + "kembali ke beranda, scroll drawer 20 detik, "
                    + "lalu buka Statistik lagi.";
        }
        long within120 = frames - jank8;
        int p95 = percentile(95);
        return "Frame: " + frames
                + " · <=8,3ms (target 120fps): " + within120
                + " (" + pctText(within120) + ")"
                + " · >8,3ms: " + jank8
                + " (" + pctText(jank8) + ")"
                + " · p95 target <=8,3ms: "
                + (p95 <= 8 ? "tercapai" : "belum")
                + " · jank >16ms: " + jank16
                + " (" + pctText(jank16) + ")"
                + " · >32ms: " + jank32
                + " (" + pctText(jank32) + ")"
                + " · p50 " + percentile(50) + "ms"
                + " · p95 " + p95 + "ms"
                + " · p99 " + percentile(99) + "ms";
    }

    private String pctText(long n) {
        if (frames == 0) return "0%";
        return String.format(java.util.Locale.US,
                "%.1f%%", n * 100.0 / frames);
    }
}
