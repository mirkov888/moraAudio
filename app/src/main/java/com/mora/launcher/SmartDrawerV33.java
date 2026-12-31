package com.mora.launcher;

import java.util.Locale;

/**
 * v3.3: logika murni pencarian typo dan geometri badge/folder.
 * Dipisah dari MainActivity; tanpa Android API supaya bisa diuji
 * JUnit lokal. Semua metode murah dan tanpa alokasi besar.
 */
final class SmartDrawerV33 {

    private SmartDrawerV33() { }

    /**
     * Skor typo untuk query terhadap label/paket yang sudah
     * dinormalisasi. -1 bila tidak cukup dekat. Hanya dipanggil
     * bila toggle searchTypo nyala dan skor biasa tidak cocok,
     * jadi perilaku lama identik saat toggle mati.
     */
    static int typoScore(String label, String pkg, String query) {
        String q = compact(query);
        if (q.length() < 4) return -1;
        int best = -1;
        best = Math.max(best, typoScoreText(compact(label), q));
        if (label != null) {
            for (String word : label.split("[^a-z0-9]+")) {
                best = Math.max(best, typoScoreText(word, q));
            }
        }
        // Paket hanya segmen terakhir yang bermakna, misalnya
        // com.whatsapp -> whatsapp; com.google.android.gm -> gm
        // terlalu pendek dan otomatis ditolak panjang query.
        if (pkg != null) {
            int dot = pkg.lastIndexOf('.');
            String tail = dot >= 0 ? pkg.substring(dot + 1) : pkg;
            best = Math.max(best, typoScoreText(compact(tail), q));
        }
        return best;
    }

    private static int typoScoreText(String target, String q) {
        if (target == null || target.length() < 4) return -1;
        int maxDist = q.length() >= 8 ? 2 : 1;
        // Awalan target dengan typo di tengah, misalnya
        // "whatsap" (kurang p) atau "whtasapp" (tertukar).
        int dist = editDistanceAtMost(q, target, maxDist);
        if (dist <= maxDist) return 430 - dist * 45;
        // Query lebih pendek dari target: bandingkan awalan
        // target sepanjang query dan query+1 supaya huruf hilang
        // di awal kata tetap ketemu tanpa memindai semua posisi.
        if (target.length() > q.length()) {
            int d1 = editDistanceAtMost(q,
                    target.substring(0, q.length()), maxDist);
            if (d1 <= maxDist) return 405 - d1 * 45;
            if (target.length() > q.length() + 1) {
                int d2 = editDistanceAtMost(q,
                        target.substring(0, q.length() + 1), maxDist);
                if (d2 <= maxDist) return 395 - d2 * 45;
            }
        }
        return -1;
    }

    /** Damerau sederhana (transposisi tetangga = 1), dibatasi. */
    static int editDistanceAtMost(String a, String b, int max) {
        if (a == null || b == null) return max + 1;
        int la = a.length(), lb = b.length();
        if (Math.abs(la - lb) > max) return max + 1;
        int[] prev2 = null;
        int[] prev = new int[lb + 1];
        int[] cur = new int[lb + 1];
        for (int j = 0; j <= lb; j++) prev[j] = j;
        for (int i = 1; i <= la; i++) {
            cur[0] = i;
            int rowMin = cur[0];
            for (int j = 1; j <= lb; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                int v = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1),
                        prev[j - 1] + cost);
                if (prev2 != null && j > 1
                        && a.charAt(i - 1) == b.charAt(j - 2)
                        && a.charAt(i - 2) == b.charAt(j - 1)) {
                    v = Math.min(v, prev2[j - 2] + 1);
                }
                cur[j] = v;
                rowMin = Math.min(rowMin, v);
            }
            if (rowMin > max) return max + 1;
            prev2 = prev;
            prev = cur;
            cur = new int[lb + 1];
        }
        return prev[lb];
    }

    private static String compact(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** Tinggi badge dp: 0 angka, 1 titik, 2 mati, 3 angka kecil. */
    static int badgeHeightDp(int style) {
        switch (style) {
            case 1: return 12;
            case 3: return 16;
            default: return 18;
        }
    }

    /** Lebar minimum badge dp supaya 1 digit tidak gepeng. */
    static int badgeMinWidthDp(int style) {
        return badgeHeightDp(style);
    }

    static String badgeLabel(int count, int style) {
        if (count <= 0 || style == 2) return "";
        if (style == 1) return "";
        return count > 99 ? "99+" : String.valueOf(count);
    }

    /** Radius sudut preview folder mengikuti bentuk ikon. */
    static float folderCornerFraction(int iconShape) {
        switch (iconShape) {
            case 0: return 0.50f; // bulat
            case 1: return 0.34f; // squircle
            case 2: return 0.22f;
            case 3: return 0.38f; // tetes
            case 4: return 0.18f; // segi enam didekati membulat
            case 5: return 0.07f; // kotak
            case 6: return 0.28f; // squircle lembut
            case 7: return 0.50f; // oval
            default: return 0.30f;
        }
    }
}
