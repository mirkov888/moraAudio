package com.mora.launcher;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.TrafficStats;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.Locale;

/**
 * Kartu sistem lanjutan halaman Statistik (N2, v1.83): ZRAM,
 * I/O scheduler, TCP congestion, dan kecepatan jaringan.
 * Baca saja, TANPA root, tanpa izin baru, tanpa service/timer:
 * update hanya dipanggil dari statsTick yang sudah ada saat
 * halaman Statistik terbuka, dan class ini hanya dibuat bila
 * toggle "Kartu sistem lanjutan" (statsAdvanced, default mati)
 * menyala. Toggle mati = class tidak pernah dibuat, halaman
 * Statistik identik dengan sebelumnya.
 *
 * Parsing utama di Rust (stat_zram/stat_io/stat_net lewat
 * NativeCore); parser Java di bawah adalah fallback dengan
 * aturan dan format hasil yang sama persis. Node yang tidak
 * bisa dibaca (SELinux/ROM) tampil "tidak tersedia" apa
 * adanya, tidak crash dan tidak meminta root.
 */
final class AdvancedStats {

    interface Host {
        Activity activity();
        int dp(float v);
        TextView text(String s, float sp, int color, boolean bold);
        int accentColor();
        GradientDrawable surfaceBg(int color, float radiusDp,
                int strokeColor);
        FrostedMonet.Palette frostedPalette();
    }

    private final Host host;
    private Card zramCard, ioCard, tcpCard, netCard;
    private String ioDevice = null;
    private long prevRx = -1L, prevTx = -1L, prevNetMs = 0L;
    private int updateCount = 0;

    AdvancedStats(Host host) {
        this.host = host;
    }

    private static class Card {
        TextView value;
        TextView detail;
        View barFill;
        View barSpacer;
    }

    /** Pasang 4 kartu ke isi halaman Statistik (sekali). */
    void attach(LinearLayout parent) {
        if (zramCard != null) return;
        zramCard = makeCard(parent, "ZRAM");
        ioCard = makeCard(parent, "I/O SCHEDULER");
        tcpCard = makeCard(parent, "TCP CONGESTION");
        netCard = makeCard(parent, "KECEPATAN JARINGAN");
    }

    /** Gaya kartu sama persis kartu Statistik yang sudah ada. */
    private Card makeCard(LinearLayout parent, String title) {
        Activity a = host.activity();
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(host.surfaceBg(
                Color.rgb(22, 52, 58), 24,
                Color.argb(45, 255, 255, 255)));
        card.setPadding(host.dp(18), host.dp(16), host.dp(18), host.dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = host.dp(12);
        parent.addView(card, lp);

        FrostedMonet.Palette fp = host.frostedPalette();
        TextView t = host.text(title, 12, fp != null ? fp.accent
                : Color.rgb(143, 216, 232), true);
        t.setShadowLayer(0, 0, 0, 0);
        t.setLetterSpacing(0.12f);
        card.addView(t);

        Card sc = new Card();
        sc.value = host.text("-", 30, fp != null ? fp.text : Color.WHITE, true);
        sc.value.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = host.dp(4);
        card.addView(sc.value, vlp);

        sc.detail = host.text("", 13, fp != null ? fp.subText
                : Color.argb(190, 210, 235, 240), false);
        sc.detail.setShadowLayer(0, 0, 0, 0);
        card.addView(sc.detail);

        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(Color.argb(70, 0, 0, 0));
        barBg.setCornerRadius(host.dp(999));
        bar.setBackground(barBg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(6));
        blp.topMargin = host.dp(12);
        sc.barFill = new View(a);
        GradientDrawable fillBg = new GradientDrawable();
        fillBg.setColor(host.accentColor());
        fillBg.setCornerRadius(host.dp(999));
        sc.barFill.setBackground(fillBg);
        bar.addView(sc.barFill, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 0f));
        sc.barSpacer = new View(a);
        bar.addView(sc.barSpacer, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        card.addView(bar, blp);
        return sc;
    }

    private void setBar(Card sc, float fraction) {
        float f = Math.max(0f, Math.min(1f, fraction));
        LinearLayout.LayoutParams a =
                (LinearLayout.LayoutParams) sc.barFill.getLayoutParams();
        LinearLayout.LayoutParams b =
                (LinearLayout.LayoutParams) sc.barSpacer.getLayoutParams();
        a.weight = f;
        b.weight = 1f - f;
        sc.barFill.setLayoutParams(a);
        sc.barSpacer.setLayoutParams(b);
    }

    /** Baca file kecil utuh; "" bila tidak bisa dibaca. */
    private static String readFile(String path) {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            char[] buf = new char[4096];
            int n;
            while ((n = br.read(buf)) > 0) {
                sb.append(buf, 0, n);
                if (sb.length() > 65536) break;
            }
        } catch (Exception e) {
            return "";
        }
        return sb.toString();
    }

    /** Dipanggil statsTick (1 detik) hanya saat Statistik terbuka. */
    void update() {
        if (zramCard == null) return;
        updateZram();
        // v1.91: scheduler/TCP statis, cukup 5 detik sekali;
        // ZRAM/jaringan tetap tiap detik.
        if ((updateCount++ % 5) == 0) updateIoTcp();
        updateNet();
    }

    private void updateZram() {
        String disksize = readFile("/sys/block/zram0/disksize");
        String algo = readFile("/sys/block/zram0/comp_algorithm");
        String mmStat = readFile("/sys/block/zram0/mm_stat");
        String swaps = readFile("/proc/swaps");
        String meminfo = readFile("/proc/meminfo");
        String encoded = NativeCore.statZram(
                disksize, algo, mmStat, swaps, meminfo);
        if (encoded == null) {
            encoded = parseZram(disksize, algo, mmStat, swaps, meminfo);
        }
        // disk,used,orig,compr,memUsed,ratioMilli,algo
        String[] p = encoded.split(",", -1);
        long disk = at(p, 0), used = at(p, 1), orig = at(p, 2);
        long compr = at(p, 3), memUsed = at(p, 4), ratioMilli = at(p, 5);
        String algoName = p.length > 6 ? p[6] : "";
        if (disk <= 0 && used < 0 && orig < 0) {
            zramCard.value.setText("-");
            zramCard.detail.setText("Data ZRAM tidak tersedia");
            setBar(zramCard, 0f);
            return;
        }
        if (disk > 0 && used >= 0) {
            int pct = Math.min(100,
                    (int) Math.round(100.0 * used / disk));
            zramCard.value.setText(pct + "%");
            setBar(zramCard, (float) used / disk);
        } else if (used >= 0) {
            zramCard.value.setText(formatBytes(used));
            setBar(zramCard, 0f);
        } else {
            zramCard.value.setText(formatBytes(disk));
            setBar(zramCard, 0f);
        }
        StringBuilder d = new StringBuilder();
        if (used >= 0 && disk > 0) {
            d.append("terpakai ").append(formatBytes(used))
                    .append(" dari ").append(formatBytes(disk));
        } else if (disk > 0) {
            d.append("ukuran ").append(formatBytes(disk));
        }
        if (!algoName.isEmpty()) {
            if (d.length() > 0) d.append(" · ");
            d.append(algoName);
        }
        if (ratioMilli > 0) {
            if (d.length() > 0) d.append(" · ");
            d.append("rasio kompres ").append(String.format(
                    Locale.ROOT, "%.2f×", ratioMilli / 1000.0));
        }
        if (memUsed > 0) {
            if (d.length() > 0) d.append(" · ");
            d.append("RAM untuk ZRAM ").append(formatBytes(memUsed));
        }
        zramCard.detail.setText(d.length() > 0
                ? d.toString() : "Data ZRAM tidak tersedia");
    }

    private static final String[] IO_DEVICES =
            {"sda", "mmcblk0", "sdb", "nvme0n1", "dm-0"};

    private void updateIoTcp() {
        String scheduler = "";
        if (ioDevice != null) {
            scheduler = readFile("/sys/block/" + ioDevice
                    + "/queue/scheduler");
            if (scheduler.trim().isEmpty()) ioDevice = null;
        }
        if (ioDevice == null) {
            for (String dev : IO_DEVICES) {
                String s = readFile("/sys/block/" + dev
                        + "/queue/scheduler");
                if (!s.trim().isEmpty()) {
                    ioDevice = dev;
                    scheduler = s;
                    break;
                }
            }
        }
        String tcp = readFile("/proc/sys/net/ipv4/tcp_congestion_control");
        String tcpAvail = readFile(
                "/proc/sys/net/ipv4/tcp_available_congestion_control");
        String encoded = NativeCore.statIo(scheduler, tcp, tcpAvail);
        if (encoded == null) encoded = parseIo(scheduler, tcp, tcpAvail);
        // scheduler|tersedia|tcp|tcpTersedia
        String[] p = encoded.split("\\|", -1);
        String sched = p.length > 0 ? p[0] : "";
        String schedAvail = p.length > 1 ? p[1] : "";
        String tcpName = p.length > 2 ? p[2] : "";
        String tcpAvailList = p.length > 3 ? p[3] : "";

        if (sched.isEmpty()) {
            ioCard.value.setText("-");
            ioCard.detail.setText("Data I/O scheduler tidak tersedia");
        } else {
            ioCard.value.setText(sched);
            StringBuilder d = new StringBuilder();
            if (ioDevice != null) d.append(ioDevice);
            if (!schedAvail.isEmpty()) {
                if (d.length() > 0) d.append(" · ");
                d.append("tersedia: ").append(schedAvail);
            }
            ioCard.detail.setText(d.toString());
        }
        setBar(ioCard, 0f);

        if (tcpName.isEmpty()) {
            tcpCard.value.setText("-");
            tcpCard.detail.setText(
                    "Data TCP congestion tidak tersedia");
        } else {
            tcpCard.value.setText(tcpName);
            tcpCard.detail.setText(tcpAvailList.isEmpty()
                    ? "algoritma congestion control aktif"
                    : "tersedia: " + tcpAvailList);
        }
        setBar(tcpCard, 0f);
    }

    private void updateNet() {
        long rx = -1L, tx = -1L;
        long ifaces = 0L;
        String dev = readFile("/proc/net/dev");
        long[] nativeNet = NativeCore.statNet(dev);
        long[] totals = nativeNet != null ? nativeNet : parseNet(dev);
        if (totals != null && totals.length == 3 && totals[0] >= 0) {
            rx = totals[0];
            tx = totals[1];
            ifaces = totals[2];
        }
        if (rx < 0) {
            // Fallback API publik tanpa izin; -1 = tidak didukung.
            try {
                rx = TrafficStats.getTotalRxBytes();
                tx = TrafficStats.getTotalTxBytes();
            } catch (Exception ignored) {
                rx = -1L;
                tx = -1L;
            }
            ifaces = 0L;
        }
        if (rx < 0 || tx < 0) {
            netCard.value.setText("-");
            netCard.detail.setText(
                    "Data kecepatan jaringan tidak tersedia");
            setBar(netCard, 0f);
            prevRx = -1L;
            prevTx = -1L;
            prevNetMs = 0L;
            return;
        }
        long now = System.currentTimeMillis();
        long dt = now - prevNetMs;
        // Sampel pertama, halaman baru dibuka lagi, atau counter
        // reset: jadikan baseline, jangan tampilkan lonjakan palsu.
        if (prevRx < 0 || dt <= 0 || dt > 2500
                || rx < prevRx || tx < prevTx) {
            netCard.value.setText("…");
            netCard.detail.setText("mengukur unduh/unggah…");
            setBar(netCard, 0f);
        } else {
            long downBps = (rx - prevRx) * 1000L / dt;
            long upBps = (tx - prevTx) * 1000L / dt;
            netCard.value.setText("↓ " + formatSpeed(downBps));
            StringBuilder d = new StringBuilder();
            d.append("unggah ↑ ").append(formatSpeed(upBps));
            if (ifaces > 0) {
                d.append(" · total ").append(ifaces)
                        .append(" antarmuka");
            }
            netCard.detail.setText(d.toString());
            // Bar relatif logaritmik kasar: 10 MB/s = penuh.
            double frac = Math.log10(1.0 + downBps + upBps) / 7.0;
            setBar(netCard, (float) frac);
        }
        prevRx = rx;
        prevTx = tx;
        prevNetMs = now;
    }

    private static long at(String[] p, int i) {
        if (i >= p.length) return -1L;
        try {
            return Long.parseLong(p[i].trim());
        } catch (Exception e) {
            return -1L;
        }
    }

    static String formatBytes(long bytes) {
        if (bytes < 0) return "-";
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0);
        }
        if (bytes < 1024L * 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.0f MB",
                    bytes / 1048576.0);
        }
        return String.format(Locale.ROOT, "%.1f GB",
                bytes / 1073741824.0);
    }

    static String formatSpeed(long bps) {
        return formatBytes(bps) + "/s";
    }

    // ---------- Parser fallback Java (sama persis dengan Rust) ----------

    private static long firstLong(String s) {
        if (s == null) return -1L;
        String t = s.trim();
        if (t.isEmpty()) return -1L;
        try {
            return Long.parseLong(t.split("\\s+")[0]);
        } catch (Exception e) {
            return -1L;
        }
    }

    private static String sanitizeToken(String s) {
        if (s == null) return "";
        String t = s.trim().toLowerCase(Locale.ROOT);
        if (t.isEmpty() || t.length() > 32) return "";
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '-' || c == '.';
            if (!ok) return "";
        }
        return t;
    }

    /** Algoritma aktif dari comp_algorithm: "lzo [lz4] zstd". */
    static String activeToken(String content) {
        if (content == null) return "";
        String t = content.trim();
        if (t.isEmpty()) return "";
        for (String tok : t.split("\\s+")) {
            if (tok.length() > 2 && tok.startsWith("[")
                    && tok.endsWith("]")) {
                return sanitizeToken(tok.substring(1, tok.length() - 1));
            }
        }
        String[] toks = t.split("\\s+");
        return toks.length == 1 ? sanitizeToken(toks[0]) : "";
    }

    /** Daftar token tanpa kurung siku, dipisah " · ". */
    static String tokenList(String content) {
        if (content == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String tok : content.trim().split("\\s+")) {
            String clean = tok;
            if (clean.length() > 2 && clean.startsWith("[")
                    && clean.endsWith("]")) {
                clean = clean.substring(1, clean.length() - 1);
            }
            clean = sanitizeToken(clean);
            if (clean.isEmpty()) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(clean);
        }
        return sb.toString();
    }

    /**
     * Hasil: "disk,used,orig,compr,memUsed,ratioMilli,algo"
     * (byte; -1 = tidak tersedia). Sama dengan stat_zram Rust.
     */
    static String parseZram(String disksize, String compAlgo,
            String mmStat, String swaps, String meminfo) {
        long disk = firstLong(disksize);
        if (disk <= 0) disk = -1L;
        long orig = -1L, compr = -1L, memUsed = -1L;
        if (mmStat != null && !mmStat.trim().isEmpty()) {
            String[] f = mmStat.trim().split("\\s+");
            if (f.length >= 3) {
                orig = firstLong(f[0]);
                compr = firstLong(f[1]);
                memUsed = firstLong(f[2]);
            }
        }
        long used = -1L;
        if (swaps != null) {
            for (String line : swaps.split("\n")) {
                String[] f = line.trim().split("\\s+");
                if (f.length >= 4 && f[0].contains("zram")) {
                    long sizeKiB = firstLong(f[2]);
                    long usedKiB = firstLong(f[3]);
                    if (disk < 0 && sizeKiB > 0) disk = sizeKiB * 1024L;
                    if (usedKiB >= 0) used = usedKiB * 1024L;
                    break;
                }
            }
        }
        if (disk < 0 && meminfo != null) {
            for (String line : meminfo.split("\n")) {
                if (line.startsWith("SwapTotal:")) {
                    long kib = firstLong(
                            line.substring("SwapTotal:".length()));
                    if (kib > 0) disk = kib * 1024L;
                    break;
                }
            }
        }
        long ratioMilli = orig > 0 && compr > 0
                ? orig * 1000L / compr : -1L;
        return disk + "," + used + "," + orig + "," + compr + ","
                + memUsed + "," + ratioMilli + ","
                + activeToken(compAlgo);
    }

    /**
     * Hasil: "scheduler|tersedia|tcp|tcpTersedia".
     * Sama dengan stat_io Rust.
     */
    static String parseIo(String scheduler, String tcp,
            String tcpAvail) {
        return activeToken(scheduler) + "|" + tokenList(scheduler)
                + "|" + activeToken(tcp) + "|" + tokenList(tcpAvail);
    }

    /**
     * Hasil: [rxBytes, txBytes, jumlahAntarmuka] dari
     * /proc/net/dev, loopback dikecualikan; rx -1 bila kosong.
     * Sama dengan stat_net Rust.
     */
    static long[] parseNet(String dev) {
        long rx = 0L, tx = 0L, ifaces = 0L;
        if (dev != null) {
            for (String line : dev.split("\n")) {
                int colon = line.indexOf(':');
                if (colon < 0) continue;
                String name = line.substring(0, colon).trim();
                if (name.isEmpty() || "lo".equals(name)) continue;
                String[] f = line.substring(colon + 1)
                        .trim().split("\\s+");
                if (f.length < 9) continue;
                long r = firstLong(f[0]);
                long t = firstLong(f[8]);
                if (r < 0 || t < 0) continue;
                rx += r;
                tx += t;
                ifaces++;
            }
        }
        if (ifaces == 0) return new long[]{-1L, -1L, 0L};
        return new long[]{rx, tx, ifaces};
    }
}
