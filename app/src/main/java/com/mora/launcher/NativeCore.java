package com.mora.launcher;

/**
 * Jembatan ke native core Rust (libmora_native.so): pencarian pintar,
 * pemetaan glyph ikon mono, statistik /proc + sysfs, dan parsing /
 * validasi backup. UI tetap Java. Bila library gagal dimuat (mis.
 * arsitektur lain), semua pemanggil memakai jalur Java lama, jadi
 * tidak ada fitur yang hilang.
 */
final class NativeCore {

    private NativeCore() { }

    static final boolean AVAILABLE;

    static {
        boolean ok = false;
        try {
            System.loadLibrary("mora_native");
            ok = nativeVersion() != null;
        } catch (Throwable ignored) {
            ok = false;
        }
        AVAILABLE = ok;
    }

    static String version() {
        return AVAILABLE ? nativeVersion() : "Java (fallback)";
    }

    private static native String nativeVersion();

    /** Normalisasi pencarian: huruf kecil, tanpa aksen. Null bila gagal. */
    static String normalize(String s) {
        if (!AVAILABLE) return null;
        try { return normalizeNative(s == null ? "" : s); }
        catch (Throwable t) { return null; }
    }

    private static native String normalizeNative(String input);

    /** Skor pencarian pintar; Integer.MIN_VALUE bila native gagal. */
    static int searchScore(String label, String pkg, String query,
                           int count, boolean pinned, boolean dock) {
        if (!AVAILABLE) return Integer.MIN_VALUE;
        try {
            return searchScoreNative(label, pkg, query, count, pinned, dock);
        } catch (Throwable t) {
            return Integer.MIN_VALUE;
        }
    }

    private static native int searchScoreNative(String label, String pkg,
            String query, int count, boolean pinned, boolean dock);

    /** Kategori glyph ikon mono; -1 bila native gagal, 0 = inisial. */
    static int glyphFor(String pkg, String label) {
        if (!AVAILABLE) return -1;
        try {
            return glyphForNative(pkg == null ? "" : pkg,
                    label == null ? "" : label);
        } catch (Throwable t) {
            return -1;
        }
    }

    private static native int glyphForNative(String pkg, String label);

    /** [total, idle, cores, freqSumKhz, freqMaxKhz] atau null. */
    static long[] statCpu() {
        if (!AVAILABLE) return null;
        try {
            long[] r = statCpuNative();
            return r != null && r.length == 5 ? r : null;
        } catch (Throwable t) { return null; }
    }

    private static native long[] statCpuNative();

    static String cpuGovernor() {
        if (!AVAILABLE) return null;
        try {
            String g = cpuGovernorNative();
            return g == null || g.isEmpty() ? null : g;
        } catch (Throwable t) { return null; }
    }

    private static native String cpuGovernorNative();

    /** [busyPersen, clockHz, maxClockHz] atau null. */
    static long[] statGpu() {
        if (!AVAILABLE) return null;
        try {
            long[] r = statGpuNative();
            return r != null && r.length == 3 ? r : null;
        } catch (Throwable t) { return null; }
    }

    private static native long[] statGpuNative();

    /** [suhuCpu, suhuGpu] Celsius atau null. */
    static float[] statThermal() {
        if (!AVAILABLE) return null;
        try {
            float[] r = statThermalNative();
            return r != null && r.length == 2 ? r : null;
        } catch (Throwable t) { return null; }
    }

    private static native float[] statThermalNative();

    /**
     * Validasi backup di Rust. Hasil "OK\nkunci=t:nilai..." atau
     * "ERR:alasan"; null bila native tidak tersedia/gagal.
     */
    static String validateBackup(String content) {
        if (!AVAILABLE || content == null) return null;
        try { return validateBackupNative(content); }
        catch (Throwable t) { return null; }
    }

    private static native String validateBackupNative(String content);

    /**
     * Kartu sistem lanjutan (N2, v1.83). Isi file node dibaca
     * Java tanpa root, parsing di Rust; null bila native gagal
     * sehingga pemanggil memakai parser fallback Java.
     * Hasil statZram: "disk,used,orig,compr,memUsed,ratioMilli,algo".
     */
    static String statZram(String disksize, String compAlgo,
            String mmStat, String swaps, String meminfo) {
        if (!AVAILABLE) return null;
        try {
            String r = statZramNative(nz(disksize), nz(compAlgo),
                    nz(mmStat), nz(swaps), nz(meminfo));
            return r != null && r.split(",", -1).length == 7 ? r : null;
        } catch (Throwable t) { return null; }
    }

    private static native String statZramNative(String disksize,
            String compAlgo, String mmStat, String swaps, String meminfo);

    /** Hasil: "scheduler|tersedia|tcp|tcpTersedia". */
    static String statIo(String scheduler, String tcp, String tcpAvail) {
        if (!AVAILABLE) return null;
        try {
            String r = statIoNative(nz(scheduler), nz(tcp), nz(tcpAvail));
            return r != null && r.split("\\|", -1).length == 4 ? r : null;
        } catch (Throwable t) { return null; }
    }

    private static native String statIoNative(String scheduler,
            String tcp, String tcpAvail);

    /** [rxBytes, txBytes, jumlahAntarmuka] dari /proc/net/dev. */
    static long[] statNet(String dev) {
        if (!AVAILABLE) return null;
        try {
            long[] r = statNetNative(nz(dev));
            return r != null && r.length == 3 ? r : null;
        } catch (Throwable t) { return null; }
    }

    private static native long[] statNetNative(String dev);

    private static String nz(String s) { return s == null ? "" : s; }
}
