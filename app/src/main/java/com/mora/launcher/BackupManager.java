package com.mora.launcher;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Backup/restore layout + pengaturan (Fase 0.2 langkah 1, v1.40).
 * Dipindah utuh dari MainActivity tanpa mengubah perilaku: format
 * file, whitelist kunci, validasi Java + Rust, restore atomik
 * penuh (bukan merge), dan pesan toast sama persis. Akses ke
 * Activity/prefs/refresh UI lewat interface Host kecil supaya
 * tidak ada referensi melingkar ke state MainActivity.
 */
final class BackupManager {

    interface Host {
        Activity activity();
        SharedPreferences prefs();
        void toast(String s);
        /** Refresh UI setelah restore berhasil commit. */
        void onBackupRestored();
    }

    private final Host host;

    BackupManager(Host host) {
        this.host = host;
    }

    /** Token identitas valid: pkg lama, atau pkg/class[#userId]. */
    static boolean validAppKeyToken(String t) {
        if (t == null || t.isEmpty() || t.length() > 512) return false;
        int slash = t.indexOf('/');
        if (slash < 0) return validPkgToken(t);
        if (!validPkgToken(t.substring(0, slash))) return false;
        String rest = t.substring(slash + 1);
        int hash = rest.indexOf('#');
        if (hash >= 0) {
            String user = rest.substring(hash + 1);
            if (user.isEmpty() || user.length() > 10) return false;
            for (int i = 0; i < user.length(); i++) {
                if (!Character.isDigit(user.charAt(i))) return false;
            }
            rest = rest.substring(0, hash);
        }
        if (rest.startsWith(".")) rest = rest.substring(1);
        if (rest.isEmpty()) return false;
        for (String part : rest.split("\\.", -1)) {
            if (part.isEmpty()) return false;
            for (int i = 0; i < part.length(); i++) {
                char ch = part.charAt(i);
                boolean ascii = (ch >= 'a' && ch <= 'z')
                        || (ch >= 'A' && ch <= 'Z')
                        || (ch >= '0' && ch <= '9');
                if (!ascii && ch != '_' && ch != '$') {
                    return false;
                }
            }
        }
        return true;
    }

    // ---------- Backup/restore: whitelist kunci + tipe + default ----------
    // Satu-satunya kunci yang ditulis backup dan diterima restore.
    // Format per baris: kunci=<b|i|s>:nilai. Restore menolak seluruh
    // file (atomik, tanpa apply sebagian) bila header hilang atau ada
    // baris tidak dikenal / salah tipe / nilai tidak valid, supaya
    // file teks sembarangan tidak bisa merusak prefs (crash-loop
    // ClassCastException saat launch berikutnya).
    private static final String BACKUP_HEADER = "# Mora Launcher backup";
    private static final String[][] BACKUP_KEYS = {
            // {kunci, tipe, default}
            {"pinned", "s", ""}, {"pinned2", "s", ""},
            {"dock", "s", ""}, {"hidden", "s", ""},
            {"homePos", "s", ""}, {"homePos2", "s", ""},
            {"folders", "s", ""}, {"launchCounts", "s", ""},
            {"searchUrl", "s", "https://duckduckgo.com/"},
            {"gestureDoubleTapAction", "s", "sleep"},
            {"iconPackPkg", "s", ""},
            {"gestureSwipeRightAction", "s", "none"},
            {"gestureSwipeLeftAction", "s", "stats"},
            {"gesturePinchInAction", "s", "settings"},
            {"gesturePinchOutAction", "s", "drawer"},
            {"gestureTwoDownAction", "s", "notifications"},
            {"gestureTwoUpAction", "s", "search"},
            {"cols", "i", "5"}, {"iconDp", "i", "56"},
            {"drawerCols", "i", "4"}, {"drawerIconDp", "i", "62"},
            {"dockMax", "i", "4"}, {"longPressMs", "i", "450"},
            {"clockStyle", "i", "0"},
            {"iconShape", "i", "0"}, {"badgeStyle", "i", "0"},
            {"wallpaperBlurMode", "i", "1"},
            {"wallpaperBlurRadius", "i", "40"},
            {"accent", "i", "-41846"}, // Color.rgb(255, 92, 138)
            {"hz120", "b", "true"}, {"drawerAnim", "b", "true"},
            {"batterySaver", "b", "false"}, {"labels", "b", "true"},
            {"dots", "b", "true"}, {"monoIcons", "b", "true"},
            {"freePos", "b", "true"}, {"glanceShow", "b", "true"},
            {"glanceBattery", "b", "true"}, {"glanceStorage", "b", "true"},
            {"dockSearch", "b", "true"}, {"dockAuto", "b", "true"},
            {"dockRing", "b", "true"}, {"dockButton", "b", "false"},
            {"suggestions", "b", "true"}, {"smartSearch", "b", "true"},
            {"webSuggestions", "b", "true"}, {"drawerGrid", "b", "true"},
            {"searchContacts", "b", "true"}, {"searchFiles", "b", "true"},
            {"widgetWeather", "b", "true"},
            {"gestureSwipeUp", "b", "true"}, {"gestureSwipeDown", "b", "true"},
            {"gestureDoubleTap", "b", "true"},
            {"gestureSwipeRight", "b", "true"},
            {"gestureLongPress", "b", "true"},
            {"lockDesktop", "b", "false"},
            {"ambientAccent", "b", "false"},
            {"smartBubbles", "b", "false"},
            {"smartCalc", "b", "true"},
            {"drawerTabs", "b", "true"},
            {"drawerLabels", "b", "false"},
    };

    /** Rentang wajar nilai int backup; null = bebas (warna aksen). */
    private static int[] backupIntRange(String key) {
        switch (key) {
            case "cols": case "drawerCols": return new int[]{3, 8};
            case "iconDp": case "drawerIconDp": return new int[]{32, 96};
            case "dockMax": return new int[]{1, 8};
            case "longPressMs": return new int[]{200, 2000};
            case "clockStyle": return new int[]{0, 8};
            case "iconShape": return new int[]{0, 5};
            case "badgeStyle": return new int[]{0, 2};
            case "wallpaperBlurMode": return new int[]{0, 2};
            case "wallpaperBlurRadius": return new int[]{0, 100};
            default: return null;
        }
    }

    private static int clampBackupInt(String key, int v) {
        int[] r = backupIntRange(key);
        return r == null ? v : Math.max(r[0], Math.min(r[1], v));
    }

    /**
     * Buang pref whitelist yang tipenya salah (sisa restore rusak
     * versi lama) dan clamp int di luar rentang, sebelum UI membaca
     * prefs. Tanpa ini satu nilai salah tipe = crash tiap launch.
     */
    void sanitizePrefs() {
        SharedPreferences.Editor editor = null;
        java.util.Map<String, ?> all = host.prefs().getAll();
        for (String[] spec : BACKUP_KEYS) {
            Object v = all.get(spec[0]);
            if (v == null) continue;
            boolean ok = ("b".equals(spec[1]) && v instanceof Boolean)
                    || ("i".equals(spec[1]) && v instanceof Integer)
                    || ("s".equals(spec[1]) && v instanceof String);
            if (!ok) {
                if (editor == null) editor = host.prefs().edit();
                editor.remove(spec[0]);
            } else if (v instanceof Integer) {
                int clamped = clampBackupInt(spec[0], (Integer) v);
                if (clamped != (Integer) v) {
                    if (editor == null) editor = host.prefs().edit();
                    editor.putInt(spec[0], clamped);
                }
            }
        }
        if (editor != null) editor.apply();
    }

    static boolean validPkgToken(String t) {
        return t.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*");
    }

    /**
     * Validasi satu nilai string backup. Mengembalikan nilai yang
     * boleh disimpan (homePos di-clamp 0..1000), atau null bila
     * tidak valid sehingga seluruh file ditolak.
     */
    private static String validateBackupString(String key, String value) {
        if (value.length() > 65536) return null;
        switch (key) {
            case "pinned": case "pinned2": case "dock": case "hidden": {
                if (value.isEmpty()) return value;
                for (String t : value.split(",", -1)) {
                    if (!validAppKeyToken(t)) return null;
                }
                return value;
            }
            case "homePos": case "homePos2": {
                if (value.isEmpty()) return value;
                StringBuilder out = new StringBuilder();
                for (String part : value.split(";", -1)) {
                    int eq = part.lastIndexOf('=');
                    if (eq <= 0 || !validAppKeyToken(part.substring(0, eq))) return null;
                    String[] xy = part.substring(eq + 1).split(":", -1);
                    if (xy.length != 2) return null;
                    try {
                        float x = Float.parseFloat(xy[0]);
                        float y = Float.parseFloat(xy[1]);
                        if (Float.isNaN(x) || Float.isNaN(y)
                                || Float.isInfinite(x) || Float.isInfinite(y)) return null;
                        x = Math.max(0f, Math.min(1000f, x));
                        y = Math.max(0f, Math.min(1000f, y));
                        if (out.length() > 0) out.append(';');
                        out.append(part, 0, eq + 1)
                                .append(String.format(Locale.US, "%.1f:%.1f", x, y));
                    } catch (NumberFormatException e) { return null; }
                }
                return out.toString();
            }
            case "folders": {
                if (value.isEmpty()) return value;
                String[] records = value.split(";", -1);
                if (records.length > 64) return null;
                Set<String> ids = new HashSet<>();
                for (String rec : records) {
                    String[] f = rec.split("~", -1);
                    if (f.length != 4) return null;
                    if (!f[0].matches("[A-Za-z0-9_]{1,32}")
                            || !ids.add(f[0])) return null;
                    if (!"0".equals(f[1]) && !"1".equals(f[1])) return null;
                    if (f[2].isEmpty() || f[2].length() > 40
                            || f[2].contains("=")) return null;
                    for (int i = 0; i < f[2].length(); i++) {
                        if (Character.isISOControl(f[2].charAt(i))) {
                            return null;
                        }
                    }
                    if (!f[3].isEmpty()) {
                        String[] pkgs = f[3].split(",", -1);
                        if (pkgs.length > 256) return null;
                        for (String t : pkgs) {
                            if (!validAppKeyToken(t)) return null;
                        }
                    }
                }
                return value;
            }
            case "launchCounts": {
                if (value.isEmpty()) return value;
                for (String part : value.split(",", -1)) {
                    int eq = part.lastIndexOf('=');
                    if (eq <= 0 || !validAppKeyToken(part.substring(0, eq))) return null;
                    try {
                        int n = Integer.parseInt(part.substring(eq + 1));
                        if (n < 0 || n > 1000000) return null;
                    } catch (NumberFormatException e) { return null; }
                }
                return value;
            }
            case "iconPackPkg":
                return value.isEmpty() || validPkgToken(value)
                        ? value : null;
            case "searchUrl":
                return (value.startsWith("https://") || value.startsWith("http://"))
                        && value.length() <= 512 ? value : null;
            case "gestureDoubleTapAction":
            case "gestureSwipeRightAction":
            case "gestureSwipeLeftAction":
            case "gesturePinchInAction":
            case "gesturePinchOutAction":
            case "gestureTwoDownAction":
            case "gestureTwoUpAction":
                switch (value) {
                    case "none": case "sleep": case "drawer": case "search":
                    case "notifications": case "settings": case "stats":
                    case "hidden":
                        return value;
                    default: return null;
                }
            default:
                return null;
        }
    }

    void exportSettings() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "mora-launcher-layout-backup.txt");
        try { host.activity().startActivityForResult(intent, 41); }
        catch (Exception e) { host.toast("Tidak bisa membuka penyimpanan"); }
    }

    void importSettings() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        try { host.activity().startActivityForResult(intent, 42); }
        catch (Exception e) { host.toast("Tidak bisa membuka file"); }
    }

    /** Tangani hasil picker backup (41 ekspor, 42 impor). */
    boolean handleActivityResult(int requestCode, int resultCode,
            Intent data) {
        if (requestCode != 41 && requestCode != 42) return false;
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return true;
        try {
            if (requestCode == 41) {
                StringBuilder sb = new StringBuilder();
                sb.append("# Mora Launcher backup v2: layout + pengaturan\n");
                sb.append("# Berisi pin beranda, posisi bebas ikon, dock, ")
                        .append("aplikasi tersembunyi, tema, dan gestur.\n");
                // Semua kunci whitelist selalu ditulis (termasuk kosong/
                // default) supaya restore benar-benar memulihkan keadaan
                // saat backup, bukan merge dengan keadaan sekarang.
                for (String[] spec : BACKUP_KEYS) {
                    Object v;
                    try {
                        if ("b".equals(spec[1])) {
                            v = host.prefs().getBoolean(spec[0],
                                    Boolean.parseBoolean(spec[2]));
                        } else if ("i".equals(spec[1])) {
                            v = clampBackupInt(spec[0], host.prefs().getInt(spec[0],
                                    Integer.parseInt(spec[2])));
                        } else {
                            v = host.prefs().getString(spec[0], spec[2]);
                            if (v == null) v = spec[2];
                        }
                    } catch (ClassCastException e) {
                        v = spec[2]; // pref rusak: ekspor default-nya
                    }
                    sb.append(spec[0]).append('=').append(spec[1])
                            .append(':').append(v).append('\n');
                }
                try (java.io.OutputStream out =
                             host.activity().getContentResolver().openOutputStream(data.getData())) {
                    out.write(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                host.toast("Backup layout + pengaturan tersimpan");
            } else if (requestCode == 42) {
                // Parse + validasi SELURUH file dulu; satu baris tidak
                // valid = file ditolak, prefs tidak disentuh sama sekali.
                java.util.Map<String, String[]> specByKey = new java.util.HashMap<>();
                for (String[] spec : BACKUP_KEYS) specByKey.put(spec[0], spec);
                java.util.Map<String, Object> parsed = new java.util.LinkedHashMap<>();
                boolean headerSeen = false;
                String invalid = null;
                // Baca seluruh file (dibatasi), lalu validasi di Rust
                // bila native tersedia; parser Java di bawah tetap jadi
                // fallback dengan aturan yang sama persis.
                String backupContent = null;
                try (java.io.BufferedReader fileReader =
                        new java.io.BufferedReader(
                                new java.io.InputStreamReader(
                                        host.activity().getContentResolver()
                                                .openInputStream(data.getData()),
                                        java.nio.charset.StandardCharsets.UTF_8))) {
                    StringBuilder content = new StringBuilder();
                    char[] buf = new char[8192];
                    int n;
                    while ((n = fileReader.read(buf)) > 0) {
                        content.append(buf, 0, n);
                        if (content.length() > 8_000_000) {
                            invalid = "file terlalu besar";
                            break;
                        }
                    }
                    if (invalid == null) backupContent = content.toString();
                }
                String nativeResult = backupContent == null ? null
                        : NativeCore.validateBackup(backupContent);
                boolean nativeHandled = nativeResult != null;
                if (nativeHandled) {
                    headerSeen = true;
                    if (nativeResult.startsWith("ERR:")) {
                        invalid = nativeResult.substring(4);
                    } else if (nativeResult.startsWith("OK")) {
                        for (String entry : nativeResult.split("\n", -1)) {
                            int eq = entry.indexOf('=');
                            if (eq < 2 || entry.length() < eq + 3) continue;
                            String key = entry.substring(0, eq);
                            String[] spec = specByKey.get(key);
                            if (spec == null) continue;
                            String value = entry.substring(eq + 3);
                            if ("b".equals(spec[1])) {
                                parsed.put(key, Boolean.parseBoolean(value));
                            } else if ("i".equals(spec[1])) {
                                parsed.put(key, clampBackupInt(key,
                                        Integer.parseInt(value.trim())));
                            } else {
                                parsed.put(key, value);
                            }
                        }
                    } else {
                        invalid = "hasil validasi native tidak dikenal";
                    }
                }
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.StringReader(
                                nativeHandled || backupContent == null
                                        ? "" : backupContent))) {
                    String line;
                    int lines = 0;
                    while ((line = reader.readLine()) != null) {
                        if (++lines > 10000) { invalid = "file terlalu besar"; break; }
                        String trimmed = line.trim();
                        if (trimmed.isEmpty()) continue;
                        if (!headerSeen) {
                            if (trimmed.startsWith(BACKUP_HEADER)) {
                                headerSeen = true;
                                continue;
                            }
                            invalid = "header backup Mora Launcher tidak ditemukan";
                            break;
                        }
                        if (trimmed.startsWith("#")) continue;
                        int eq = line.indexOf('=');
                        if (eq < 2 || line.length() < eq + 3
                                || line.charAt(eq + 2) != ':') {
                            invalid = "baris tidak valid: " + trimmed;
                            break;
                        }
                        String key = line.substring(0, eq);
                        String[] spec = specByKey.get(key);
                        if (spec == null) {
                            invalid = "kunci tidak dikenal: " + key;
                            break;
                        }
                        if (parsed.containsKey(key)) {
                            invalid = "kunci dobel: " + key;
                            break;
                        }
                        if (line.charAt(eq + 1) != spec[1].charAt(0)) {
                            invalid = "tipe salah untuk " + key;
                            break;
                        }
                        String value = line.substring(eq + 3);
                        if ("b".equals(spec[1])) {
                            if (!"true".equals(value) && !"false".equals(value)) {
                                invalid = "nilai boolean tidak valid untuk " + key;
                                break;
                            }
                            parsed.put(key, Boolean.parseBoolean(value));
                        } else if ("i".equals(spec[1])) {
                            try {
                                parsed.put(key, clampBackupInt(key,
                                        Integer.parseInt(value.trim())));
                            } catch (NumberFormatException e) {
                                invalid = "nilai angka tidak valid untuk " + key;
                                break;
                            }
                        } else {
                            String checked = validateBackupString(key, value);
                            if (checked == null) {
                                invalid = "nilai tidak valid untuk " + key;
                                break;
                            }
                            parsed.put(key, checked);
                        }
                    }
                }
                if (!headerSeen && invalid == null) {
                    invalid = "header backup Mora Launcher tidak ditemukan";
                }
                if (invalid != null) {
                    host.toast("Restore gagal, file tidak valid: " + invalid);
                    return true;
                }
                // Restore penuh, bukan merge: kunci whitelist yang tidak
                // ada di file kembali ke default (dihapus), bukan
                // mempertahankan nilai sekarang.
                SharedPreferences.Editor editor = host.prefs().edit();
                for (String[] spec : BACKUP_KEYS) editor.remove(spec[0]);
                for (java.util.Map.Entry<String, Object> e : parsed.entrySet()) {
                    Object v = e.getValue();
                    if (v instanceof Boolean) editor.putBoolean(e.getKey(), (Boolean) v);
                    else if (v instanceof Integer) editor.putInt(e.getKey(), (Integer) v);
                    else editor.putString(e.getKey(), (String) v);
                }
                // pinned kosong eksplisit: backup lama tanpa pin jangan
                // memicu ensureDefaults() mengisi pin bawaan lagi.
                if (!parsed.containsKey("pinned")) editor.putString("pinned", "");
                if (!editor.commit()) {
                    host.toast("Restore gagal: tidak bisa menyimpan pengaturan");
                    return true;
                }
                host.onBackupRestored();
            }
        } catch (Exception e) {
            host.toast("Gagal: " + e.getMessage());
        }
        return true;
    }
}
