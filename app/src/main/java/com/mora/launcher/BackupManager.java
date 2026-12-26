package com.mora.launcher;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;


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
        return CoreLogic.validAppKeyToken(t);
    }

    // ---------- Backup/restore: whitelist kunci + tipe + default ----------
    // Satu-satunya kunci yang ditulis backup dan diterima restore.
    // Format per baris: kunci=<b|i|s>:nilai. Restore menolak seluruh
    // file (atomik, tanpa apply sebagian) bila header hilang atau ada
    // baris tidak dikenal / salah tipe / nilai tidak valid, supaya
    // file teks sembarangan tidak bisa merusak prefs (crash-loop
    // ClassCastException saat launch berikutnya).
    private static final String[][] BACKUP_KEYS = CoreLogic.BACKUP_KEYS;

    private static int clampBackupInt(String key, int v) {
        return CoreLogic.clampBackupInt(key, v);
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
        return CoreLogic.validPkgToken(t);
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
                // v2.3: flush perubahan pending (apply async)
                // sebelum snapshot backup ditulis.
                host.prefs().edit().commit();
                StringBuilder sb = new StringBuilder();
                sb.append("# Mora Launcher backup v3: layout + pengaturan\n");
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
                if (!nativeHandled && backupContent != null) {
                    CoreLogic.BackupParse bp =
                            CoreLogic.parseBackup(backupContent);
                    parsed.putAll(bp.parsed);
                    if (invalid == null) invalid = bp.error;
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
                // Kunci halaman lama (<=v1.53) ikut dibersihkan;
                // isinya sudah dipetakan ke pinned_<n>/pos_<n>.
                editor.remove("pinned").remove("pinned2")
                        .remove("homePos").remove("homePos2");
                for (java.util.Map.Entry<String, Object> e : parsed.entrySet()) {
                    Object v = e.getValue();
                    if (v instanceof Boolean) editor.putBoolean(e.getKey(), (Boolean) v);
                    else if (v instanceof Integer) editor.putInt(e.getKey(), (Integer) v);
                    else editor.putString(e.getKey(), (String) v);
                }
                // pinned_1 kosong eksplisit: backup tanpa pin jangan
                // memicu ensureDefaults() mengisi pin bawaan lagi.
                if (!parsed.containsKey("pinned_1")) {
                    editor.putString("pinned_1", "");
                }
                // v2.3: penanda pending dalam commit yang sama;
                // startup berikutnya menerapkan refresh penuh
                // bila proses mati sebelum UI sempat refresh.
                editor.putBoolean("backupRestorePending", true);
                if (!editor.commit()) {
                    host.toast("Restore gagal: tidak bisa menyimpan pengaturan");
                    return true;
                }
                host.onBackupRestored();
                host.prefs().edit()
                        .remove("backupRestorePending").commit();
            }
        } catch (Exception e) {
            host.toast("Gagal: " + e.getMessage());
        }
        return true;
    }
}
