package com.mora.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Process;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * N4 (v1.90): prediksi aplikasi sesuai jam + insight pemakaian.
 *
 * Dua toggle default mati (Settings -> App drawer):
 *  - "Saran sesuai jam" (predictByHour): baris saran drawer diurut
 *    skor blok waktu (6 blok/hari, hari kerja vs akhir pekan
 *    dibedakan) + peluruhan recency. Data hitungan buka per blok
 *    dicatat lokal di predictData HANYA saat toggle menyala;
 *    toggle mati = tidak ada pencatatan/kerja tambahan dan saran
 *    identik perilaku lama (tersering).
 *  - "Insight pemakaian" (usageInsight): dialog waktu layar 7 hari
 *    + 10 aplikasi teratas dari UsageStatsManager. Izin Usage
 *    Access hanya diminta saat toggle ini dinyalakan; tanpa izin
 *    fitur prediksi tetap jalan dari hitungan lokal, dan dialog
 *    jujur menampilkan "izin belum diberikan".
 *
 * Data prediksi lokal saja, tidak ikut backup (kunci data ditolak
 * validator backup), tidak dicatat ke log, ada tombol hapus.
 * Aplikasi tersembunyi tidak ikut saran maupun insight.
 * Tanpa service/timer: query UsageStats di background saat dialog
 * dibuka / saran diperbarui, hasil di-cache 10 menit.
 */
final class UsagePredictor {

    static final String KEY_PREDICT = "predictByHour";
    static final String KEY_INSIGHT = "usageInsight";
    static final String KEY_DATA = "predictData";
    private static final int BLOCKS_PER_DAY = 6; // blok 4 jam
    private static final int MAX_ENTRIES = 400;
    private static final long CACHE_MS = 10L * 60L * 1000L;
    private static final long DAY_MS = 24L * 60L * 60L * 1000L;

    private UsagePredictor() { }

    // ---------- Blok waktu ----------

    /** Blok 0..11: 0..5 hari kerja, 6..11 akhir pekan. */
    static int blockFor(Calendar cal) {
        int dow = cal.get(Calendar.DAY_OF_WEEK);
        boolean weekend = dow == Calendar.SATURDAY
                || dow == Calendar.SUNDAY;
        int block = cal.get(Calendar.HOUR_OF_DAY) / 4;
        if (block < 0) block = 0;
        if (block >= BLOCKS_PER_DAY) block = BLOCKS_PER_DAY - 1;
        return weekend ? block + BLOCKS_PER_DAY : block;
    }

    static int blockForMs(long ms) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(ms);
        return blockFor(cal);
    }

    // ---------- Data hitungan per blok (lokal) ----------
    // Format: key|blok|jumlah|terakhirMs;key|blok|...  (key =
    // kunci komponen pkg/Class#user, tidak mengandung | atau ;)

    static final class Entry {
        final String key;
        final int block;
        int count;
        long lastMs;
        Entry(String key, int block, int count, long lastMs) {
            this.key = key; this.block = block;
            this.count = count; this.lastMs = lastMs;
        }
    }

    static List<Entry> parse(String raw) {
        List<Entry> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String part : raw.split(";")) {
            String[] f = part.split("\\|", -1);
            if (f.length != 4 || f[0].isEmpty()) continue;
            try {
                int block = Integer.parseInt(f[1]);
                int count = Integer.parseInt(f[2]);
                long last = Long.parseLong(f[3]);
                if (block < 0 || block >= BLOCKS_PER_DAY * 2
                        || count <= 0) continue;
                out.add(new Entry(f[0], block, count, last));
            } catch (Exception ignored) { }
        }
        return out;
    }

    static String encode(List<Entry> entries) {
        StringBuilder sb = new StringBuilder();
        for (Entry e : entries) {
            if (sb.length() > 0) sb.append(';');
            sb.append(e.key).append('|').append(e.block)
                    .append('|').append(e.count)
                    .append('|').append(e.lastMs);
        }
        return sb.toString();
    }

    /** Catat satu pembukaan; hanya dipanggil saat toggle menyala. */
    static void record(SharedPreferences prefs, String key, long nowMs) {
        if (key == null || key.isEmpty()
                || key.indexOf('|') >= 0 || key.indexOf(';') >= 0) return;
        int block = blockForMs(nowMs);
        List<Entry> entries = parse(prefs.getString(KEY_DATA, ""));
        boolean found = false;
        for (Entry e : entries) {
            if (e.key.equals(key) && e.block == block) {
                e.count++;
                e.lastMs = nowMs;
                found = true;
                break;
            }
        }
        if (!found) entries.add(new Entry(key, block, 1, nowMs));
        if (entries.size() > MAX_ENTRIES) {
            // Buang entri paling lama tidak dipakai.
            Collections.sort(entries,
                    (a, b) -> Long.compare(b.lastMs, a.lastMs));
            entries = new ArrayList<>(
                    entries.subList(0, MAX_ENTRIES));
        }
        prefs.edit().putString(KEY_DATA, encode(entries)).apply();
    }

    static void clearData(SharedPreferences prefs) {
        prefs.edit().remove(KEY_DATA).apply();
        synchronized (UsagePredictor.class) {
            usageCacheAt = 0L;
            usagePkgOpens = null;
        }
    }

    // ---------- Skor prediksi ----------

    /**
     * Skor satu kunci: frekuensi blok saat ini berbobot terbesar,
     * blok tetangga dan tipe hari lain lebih kecil, ditambah
     * peluruhan recency (paruh ~7 hari) dan total buka kecil.
     */
    static double score(List<Entry> entries, String key, int curBlock,
            long nowMs, int totalLaunches, int usageOpens) {
        double s = 0;
        long last = 0;
        int curDayBlock = curBlock % BLOCKS_PER_DAY;
        boolean curWeekend = curBlock >= BLOCKS_PER_DAY;
        for (Entry e : entries) {
            if (!e.key.equals(key)) continue;
            int dayBlock = e.block % BLOCKS_PER_DAY;
            boolean weekend = e.block >= BLOCKS_PER_DAY;
            int dist = Math.abs(dayBlock - curDayBlock);
            dist = Math.min(dist, BLOCKS_PER_DAY - dist);
            double w = dist == 0 ? 3.0 : dist == 1 ? 1.0 : 0.25;
            if (weekend != curWeekend) w *= 0.4;
            s += e.count * w;
            if (e.lastMs > last) last = e.lastMs;
        }
        if (last > 0 && nowMs >= last) {
            double ageDays = (nowMs - last) / (double) DAY_MS;
            s += 2.0 * Math.exp(-ageDays / 7.0);
        }
        s += Math.min(totalLaunches, 50) * 0.05;
        // Pengayaan UsageStats (bila izin diberikan): jumlah buka
        // 7 hari per paket, bobot kecil supaya data blok lokal
        // tetap dominan.
        s += Math.min(usageOpens, 50) * 0.1;
        return s;
    }

    /**
     * Kunci teratas menurut skor sesuai jam. Hanya kunci yang
     * punya data blok atau usageOpens > 0 yang dinilai; sisanya
     * tetap diisi jalur lama (tersering/pin/dock) oleh pemanggil.
     */
    static List<String> rankedKeys(SharedPreferences prefs,
            Map<String, Integer> launchCounts, Set<String> hidden,
            long nowMs, int limit) {
        List<Entry> entries = parse(prefs.getString(KEY_DATA, ""));
        Map<String, Integer> usage = cachedUsageOpens();
        if (entries.isEmpty() && (usage == null || usage.isEmpty())) {
            return Collections.emptyList();
        }
        int curBlock = blockForMs(nowMs);
        Map<String, Double> scores = new HashMap<>();
        for (Entry e : entries) {
            if (hidden.contains(e.key) || scores.containsKey(e.key)) {
                continue;
            }
            int total = launchCounts == null ? 0
                    : launchCounts.getOrDefault(e.key, 0);
            scores.put(e.key, score(entries, e.key, curBlock, nowMs,
                    total, usageOpensFor(usage, e.key)));
        }
        List<Map.Entry<String, Double>> list =
                new ArrayList<>(scores.entrySet());
        Collections.sort(list, (a, b) -> {
            int c = Double.compare(b.getValue(), a.getValue());
            return c != 0 ? c : a.getKey().compareTo(b.getKey());
        });
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Double> e : list) {
            if (e.getValue() <= 0) break;
            out.add(e.getKey());
            if (out.size() >= limit) break;
        }
        return out;
    }

    private static int usageOpensFor(Map<String, Integer> usage,
            String key) {
        if (usage == null) return 0;
        int slash = key.indexOf('/');
        String pkg = slash > 0 ? key.substring(0, slash) : key;
        Integer v = usage.get(pkg);
        return v == null ? 0 : v;
    }

    // ---------- Usage Access ----------

    static boolean hasUsageAccess(Context ctx) {
        try {
            AppOpsManager ops = (AppOpsManager) ctx.getSystemService(
                    Context.APP_OPS_SERVICE);
            if (ops == null) return false;
            int mode = ops.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(), ctx.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    /** Penjelasan singkat lalu buka pengaturan Usage Access. */
    static void requestUsageAccess(Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle("Insight pemakaian")
                .setMessage("Untuk menampilkan waktu layar dan "
                        + "memperkaya saran sesuai jam, Mora butuh "
                        + "izin Usage Access dari sistem. Data hanya "
                        + "dibaca di perangkat ini, tidak dikirim "
                        + "ke mana pun dan tidak dicatat ke log.")
                .setPositiveButton("Buka pengaturan", (d, w) -> {
                    try {
                        activity.startActivity(new Intent(
                                Settings.ACTION_USAGE_ACCESS_SETTINGS));
                    } catch (Exception e) {
                        try {
                            activity.startActivity(new Intent(
                                    Settings.ACTION_SETTINGS));
                        } catch (Exception ignored) { }
                    }
                })
                .setNegativeButton("Nanti", null)
                .show();
    }

    // ---------- Cache UsageStats (10 menit, background) ----------

    private static final ExecutorService EXEC =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "mora-usage");
                t.setDaemon(true);
                return t;
            });
    private static long usageCacheAt = 0L;
    private static Map<String, Integer> usagePkgOpens = null;
    private static InsightData insightCache = null;
    private static boolean fetching = false;
    private static final java.util.List<Runnable> pendingReady =
            new java.util.ArrayList<>();

    static final class AppUsage {
        final String pkg;
        long foregroundMs;
        int opens;
        AppUsage(String pkg) { this.pkg = pkg; }
    }

    static final class InsightData {
        final List<AppUsage> top = new ArrayList<>();
        final long[] perDayMs = new long[7]; // 6 hari lalu .. hari ini
        long totalMs = 0;
    }

    private static synchronized Map<String, Integer> cachedUsageOpens() {
        if (System.currentTimeMillis() - usageCacheAt > CACHE_MS) {
            return null;
        }
        return usagePkgOpens;
    }

    /**
     * Muat data UsageStats di background bila cache basi dan izin
     * ada; callback di thread pemanggil lewat handler activity.
     * Tanpa izin: tidak melakukan apa-apa (prediksi lokal jalan).
     */
    static void ensureUsageCache(Activity activity,
            Set<String> hiddenPkgs, Runnable onReady) {
        if (!hasUsageAccess(activity)) return;
        synchronized (UsagePredictor.class) {
            if (fetching) {
                // v1.91: dialog insight tidak loading selamanya
                // bila fetch latar sedang jalan.
                if (onReady != null) {
                    pendingReady.add(() ->
                            activity.runOnUiThread(onReady));
                }
                return;
            }
            if (System.currentTimeMillis() - usageCacheAt <= CACHE_MS
                    && insightCache != null) {
                if (onReady != null) onReady.run();
                return;
            }
            fetching = true;
        }
        Context app = activity.getApplicationContext();
        EXEC.execute(() -> {
            InsightData data = queryInsight(app, hiddenPkgs);
            synchronized (UsagePredictor.class) {
                insightCache = data;
                usageCacheAt = System.currentTimeMillis();
                Map<String, Integer> opens = new HashMap<>();
                for (AppUsage u : data.top) opens.put(u.pkg, u.opens);
                usagePkgOpens = opens;
                fetching = false;
            }
            if (onReady != null) activity.runOnUiThread(onReady);
            java.util.List<Runnable> ready;
            synchronized (UsagePredictor.class) {
                ready = new java.util.ArrayList<>(pendingReady);
                pendingReady.clear();
            }
            for (Runnable r : ready) r.run();
        });
    }

    /** Query 7 hari: waktu foreground + jumlah buka per paket. */
    static InsightData queryInsight(Context ctx,
            Set<String> hiddenPkgs) {
        InsightData data = new InsightData();
        try {
            UsageStatsManager usm = (UsageStatsManager)
                    ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return data;
            long now = System.currentTimeMillis();
            long begin = startOfDay(now) - 6L * DAY_MS;
            Map<String, AppUsage> byPkg = new HashMap<>();
            List<UsageStats> stats = usm.queryUsageStats(
                    UsageStatsManager.INTERVAL_DAILY, begin, now);
            if (stats != null) {
                for (UsageStats s : stats) {
                    String pkg = s.getPackageName();
                    if (pkg == null || pkg.equals(ctx.getPackageName())
                            || hiddenPkgs.contains(pkg)) continue;
                    long fg = s.getTotalTimeInForeground();
                    if (fg <= 0) continue;
                    AppUsage u = byPkg.get(pkg);
                    if (u == null) {
                        u = new AppUsage(pkg);
                        byPkg.put(pkg, u);
                    }
                    u.foregroundMs += fg;
                    int dayIdx = (int) ((startOfDay(
                            s.getFirstTimeStamp()) - begin) / DAY_MS);
                    if (dayIdx >= 0 && dayIdx < 7) {
                        data.perDayMs[dayIdx] += fg;
                    }
                }
            }
            // Jumlah buka: event pindah ke foreground 7 hari.
            UsageEvents events = usm.queryEvents(begin, now);
            if (events != null) {
                UsageEvents.Event ev = new UsageEvents.Event();
                while (events.hasNextEvent()) {
                    events.getNextEvent(ev);
                    if (ev.getEventType()
                            != UsageEvents.Event.MOVE_TO_FOREGROUND) {
                        continue;
                    }
                    String pkg = ev.getPackageName();
                    if (pkg == null || pkg.equals(ctx.getPackageName())
                            || hiddenPkgs.contains(pkg)) continue;
                    AppUsage u = byPkg.get(pkg);
                    if (u == null) {
                        u = new AppUsage(pkg);
                        byPkg.put(pkg, u);
                    }
                    u.opens++;
                }
            }
            List<AppUsage> all = new ArrayList<>(byPkg.values());
            Collections.sort(all, (a, b) -> {
                int c = Long.compare(b.foregroundMs, a.foregroundMs);
                return c != 0 ? c : b.opens - a.opens;
            });
            for (AppUsage u : all) {
                data.totalMs += u.foregroundMs;
                if (data.top.size() < 10) data.top.add(u);
            }
        } catch (Exception ignored) {
            // ROM menolak / izin dicabut: hasil kosong, jujur di UI.
        }
        return data;
    }

    static long startOfDay(long ms) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(ms);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    static String formatDuration(long ms) {
        long min = ms / 60000L;
        if (min < 1) return "<1 mnt";
        if (min < 60) return min + " mnt";
        return String.format(Locale.US, "%d j %02d mnt",
                min / 60, min % 60);
    }

    // ---------- Dialog insight ----------

    interface LabelResolver { String labelFor(String pkg); }

    static void showInsightDialog(Activity activity,
            Set<String> hiddenPkgs, LabelResolver labels) {
        if (!hasUsageAccess(activity)) {
            new AlertDialog.Builder(activity)
                    .setTitle("Insight pemakaian")
                    .setMessage("Izin Usage Access belum diberikan, "
                            + "jadi waktu layar belum bisa dibaca. "
                            + "Saran sesuai jam tetap jalan dari "
                            + "hitungan lokal launcher.")
                    .setPositiveButton("Beri izin",
                            (d, w) -> requestUsageAccess(activity))
                    .setNegativeButton("Tutup", null)
                    .show();
            return;
        }
        AlertDialog loading = new AlertDialog.Builder(activity)
                .setTitle("Insight pemakaian")
                .setMessage("Memuat data 7 hari terakhir…")
                .setNegativeButton("Tutup", null)
                .show();
        ensureUsageCache(activity, hiddenPkgs, () -> {
            InsightData data;
            synchronized (UsagePredictor.class) { data = insightCache; }
            if (activity.isFinishing() || activity.isDestroyed()) return;
            loading.dismiss();
            if (data == null || data.top.isEmpty()) {
                new AlertDialog.Builder(activity)
                        .setTitle("Insight pemakaian")
                        .setMessage("Belum ada data pemakaian "
                                + "7 hari terakhir yang bisa dibaca.")
                        .setPositiveButton("Tutup", null)
                        .show();
                return;
            }
            StringBuilder sb = new StringBuilder();
            sb.append("Total waktu layar 7 hari: ")
                    .append(formatDuration(data.totalMs)).append("\n\n");
            String[] dayNames = {"6 hari lalu", "5 hari lalu",
                    "4 hari lalu", "3 hari lalu", "2 hari lalu",
                    "Kemarin", "Hari ini"};
            for (int i = 0; i < 7; i++) {
                sb.append(dayNames[i]).append(": ")
                        .append(formatDuration(data.perDayMs[i]))
                        .append('\n');
            }
            sb.append("\nAplikasi teratas:\n");
            int rank = 1;
            for (AppUsage u : data.top) {
                sb.append(rank++).append(". ")
                        .append(labels.labelFor(u.pkg))
                        .append(" · ").append(formatDuration(u.foregroundMs))
                        .append(" · dibuka ").append(u.opens)
                        .append("x\n");
            }
            new AlertDialog.Builder(activity)
                    .setTitle("Insight pemakaian")
                    .setMessage(sb.toString().trim())
                    .setPositiveButton("Tutup", null)
                    .show();
        });
    }
}
