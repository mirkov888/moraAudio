package com.mora.launcher;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * N5 (v1.89): riwayat pencarian lokal drawer. Toggle
 * "searchHistory" default mati; mati = tidak ada pencatatan,
 * tidak ada tampilan, data langsung dihapus saat dimatikan.
 * Data (kunci "searchHistoryData") hanya lokal di prefs,
 * TIDAK ikut backup (tidak ada di BACKUP_KEYS Java/Rust),
 * tidak dicatat ke log. Hanya kueri yang benar-benar dipakai
 * (hasil diketuk) yang disimpan, maks 20, tanpa duplikat,
 * terbaru di atas. Logika murni tanpa Android selain prefs
 * supaya bisa diuji unit test JVM.
 */
final class SearchHistory {
    static final String PREF_TOGGLE = "searchHistory";
    static final String PREF_DATA = "searchHistoryData";
    static final int MAX = 20;
    static final int SHOW = 5;
    private static final int MAX_QUERY = 80;
    private static final char SEP = '\u001f';

    private SearchHistory() { }

    /** Bersihkan kueri: trim, buang karakter kontrol, batasi. */
    static String clean(String q) {
        if (q == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < q.length() && sb.length() < MAX_QUERY; i++) {
            char c = q.charAt(i);
            if (c < 0x20 || c == 0x7f) continue;
            sb.append(c);
        }
        return sb.toString().trim();
    }

    static List<String> parse(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String part : raw.split(String.valueOf(SEP), -1)) {
            String q = clean(part);
            if (q.isEmpty()) continue;
            boolean dup = false;
            for (String e : out) {
                if (e.equalsIgnoreCase(q)) { dup = true; break; }
            }
            if (!dup) out.add(q);
            if (out.size() >= MAX) break;
        }
        return out;
    }

    static String serialize(List<String> items) {
        StringBuilder sb = new StringBuilder();
        int n = Math.min(items.size(), MAX);
        for (int i = 0; i < n; i++) {
            String q = clean(items.get(i));
            if (q.isEmpty()) continue;
            if (sb.length() > 0) sb.append(SEP);
            sb.append(q);
        }
        return sb.toString();
    }

    /** Tambah kueri terpakai ke atas, duplikat lama dibuang. */
    static List<String> add(List<String> items, String query) {
        String q = clean(query);
        List<String> out = new ArrayList<>();
        if (!q.isEmpty()) out.add(q);
        for (String e : items) {
            if (out.size() >= MAX) break;
            if (!e.equalsIgnoreCase(q)) out.add(e);
        }
        return out;
    }

    static List<String> remove(List<String> items, String query) {
        List<String> out = new ArrayList<>();
        for (String e : items) {
            if (!e.equalsIgnoreCase(query)) out.add(e);
        }
        return out;
    }

    static boolean enabled(SharedPreferences prefs) {
        return prefs != null && prefs.getBoolean(PREF_TOGGLE, false);
    }

    static List<String> load(SharedPreferences prefs) {
        if (!enabled(prefs)) return new ArrayList<>();
        return parse(prefs.getString(PREF_DATA, ""));
    }

    /** Catat kueri yang hasilnya diketuk; no-op bila toggle mati. */
    static void record(SharedPreferences prefs, String query) {
        if (!enabled(prefs)) return;
        String q = clean(query);
        if (q.isEmpty()) return;
        prefs.edit().putString(PREF_DATA,
                serialize(add(load(prefs), q))).apply();
    }

    static void removeOne(SharedPreferences prefs, String query) {
        if (prefs == null) return;
        prefs.edit().putString(PREF_DATA,
                serialize(remove(load(prefs), query))).apply();
    }

    /** Hapus semua data riwayat (toggle dimatikan / Hapus semua). */
    static void clear(SharedPreferences prefs) {
        if (prefs == null) return;
        prefs.edit().remove(PREF_DATA).apply();
    }
}
