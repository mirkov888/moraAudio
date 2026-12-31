package com.mora.launcher;

import java.io.BufferedReader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Logika murni tanpa Android (Fase 0.3, v1.46): validasi/parse
 * backup, kategori drawer, label aksi gestur, Smart Search,
 * skor pencarian fallback Java, dan pemilihan dock otomatis.
 * Dipindah apa adanya dari BackupManager/DrawerController/
 * GestureController/MainActivity supaya bisa diuji unit test
 * lokal (app/src/test) tanpa emulator. Perilaku tidak berubah;
 * jalur native Rust tetap didahulukan pemanggil seperti semula.
 */
final class CoreLogic {

    private CoreLogic() { }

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

    /** Sesi autentikasi aplikasi tersembunyi (Fase 3.2, v1.62):
     *  sah 30 detik sejak autentikasi berhasil; jam yang mundur
     *  (now < authAt) tidak sah. */
    static final long HIDDEN_LOCK_SESSION_MS = 30_000L;

    static boolean hiddenLockSessionValid(long authAtMs, long nowMs) {
        return authAtMs > 0L && nowMs >= authAtMs
                && nowMs - authAtMs < HIDDEN_LOCK_SESSION_MS;
    }

    /** Tile profil sekali ketuk Ekosistem Mora (T.1, v1.63).
     *  Pemetaan tetap/whitelist: tidak ada input bebas yang masuk
     *  shell. Optimize diganti persis urutan WebUI/Action-nya
     *  (base_profile, profile, hapus .auto_state, apply.sh);
     *  Network hanya baris preset=/auto_mode= di config.conf
     *  diubah (isi lain utuh), lalu apply.sh. Modul hilang/
     *  nonaktif/akan dihapus dilewati dan dilaporkan apa adanya
     *  lewat penanda __OPT__/__NET__, hasil diverifikasi dengan
     *  membaca ulang file sesudah apply. */
    static final String[] PROFILE_TILE_NAMES =
            {"Hemat", "Seimbang", "Performa"};
    static final String[] PROFILE_TILE_OPT =
            {"hemat", "balanced", "performance"};
    static final String[] PROFILE_TILE_NET =
            {"balanced", "balanced", "game"};

    static boolean validProfileTile(int tile) {
        return tile >= 0 && tile < PROFILE_TILE_NAMES.length;
    }

    /** Tile yang cocok dengan pilihan dasar/manual sekarang,
     *  atau -1. Mode Auto Pintar Network menyala berarti preset
     *  manual bukan yang efektif, jadi tidak ada tile terpilih. */
    static int selectedProfileTile(String optBase, String netPreset,
                                   String netAuto) {
        if ("1".equals(netAuto)) return -1;
        for (int i = 0; i < PROFILE_TILE_NAMES.length; i++) {
            if (PROFILE_TILE_OPT[i].equals(optBase)
                    && PROFILE_TILE_NET[i].equals(netPreset)) return i;
        }
        return -1;
    }

    static String profileReadScript() {
        return "opt=/data/adb/modules/mora_optimize; "
                + "net=/data/adb/modules/mora_network; "
                + "if [ ! -d \"$opt\" ] || ! grep -qx 'id=mora_optimize' "
                + "\"$opt/module.prop\" 2>/dev/null; then echo __OPT_STATE__=missing; "
                + "elif [ -e \"$opt/disable\" ] || [ -e \"$opt/remove\" ]; then "
                + "echo __OPT_STATE__=disabled; else echo __OPT_STATE__=active; fi; "
                + "echo \"__OPT_BASE__=$(cat \"$opt/base_profile\" 2>/dev/null | head -n 1)\"; "
                + "echo \"__OPT_EFF__=$(cat \"$opt/profile\" 2>/dev/null | head -n 1)\"; "
                + "if [ ! -d \"$net\" ] || ! grep -qx 'id=mora_network' "
                + "\"$net/module.prop\" 2>/dev/null; then echo __NET_STATE__=missing; "
                + "elif [ -e \"$net/disable\" ] || [ -e \"$net/remove\" ]; then "
                + "echo __NET_STATE__=disabled; else echo __NET_STATE__=active; fi; "
                + "echo \"__NET_PRESET__=$(grep -m1 '^preset=' \"$net/config.conf\" "
                + "2>/dev/null | cut -d= -f2-)\"; "
                + "echo \"__NET_AUTO__=$(grep -m1 '^auto_mode=' \"$net/config.conf\" "
                + "2>/dev/null | cut -d= -f2-)\"; "
                + "echo \"__NET_EFF__=$(cat \"$net/preset_state\" 2>/dev/null | head -n 1)\"";
    }

    static String profileApplyScript(int tile) {
        if (!validProfileTile(tile)) return null;
        String opt = PROFILE_TILE_OPT[tile];
        String net = PROFILE_TILE_NET[tile];
        return "opt=/data/adb/modules/mora_optimize; "
                + "net=/data/adb/modules/mora_network; "
                // --- Mora Optimize ---
                + "if [ ! -d \"$opt\" ] || ! grep -qx 'id=mora_optimize' "
                + "\"$opt/module.prop\" 2>/dev/null; then echo __OPT__=missing; "
                + "elif [ -e \"$opt/disable\" ] || [ -e \"$opt/remove\" ]; then "
                + "echo __OPT__=disabled; "
                + "elif [ ! -f \"$opt/apply.sh\" ]; then echo __OPT__=fail; "
                + "elif printf '%s\\n' '" + opt + "' > \"$opt/base_profile\" "
                + "&& printf '%s\\n' '" + opt + "' > \"$opt/profile\" "
                + "&& rm -f \"$opt/.auto_state\" "
                + "&& (cd \"$opt\" && sh apply.sh >/dev/null 2>&1); then "
                + "if [ \"$(cat \"$opt/base_profile\" 2>/dev/null | head -n 1)\" = '"
                + opt + "' ]; then echo __OPT__=ok; else echo __OPT__=verifyfail; fi; "
                + "else echo __OPT__=fail; fi; "
                + "echo \"__OPT_BASE__=$(cat \"$opt/base_profile\" 2>/dev/null | head -n 1)\"; "
                + "echo \"__OPT_EFF__=$(cat \"$opt/profile\" 2>/dev/null | head -n 1)\"; "
                // --- Mora Network Boost ---
                + "if [ ! -d \"$net\" ] || ! grep -qx 'id=mora_network' "
                + "\"$net/module.prop\" 2>/dev/null; then echo __NET__=missing; "
                + "elif [ -e \"$net/disable\" ] || [ -e \"$net/remove\" ]; then "
                + "echo __NET__=disabled; "
                + "elif [ ! -f \"$net/apply.sh\" ] || [ ! -f \"$net/config.conf\" ]; then "
                + "echo __NET__=fail; "
                + "elif awk -v p='" + net + "' '"
                + "/^preset=/{print \"preset=\" p; seenp=1; next} "
                + "/^auto_mode=/{print \"auto_mode=0\"; seena=1; next} "
                + "{print} END{if(!seenp) print \"preset=\" p; "
                + "if(!seena) print \"auto_mode=0\"}' "
                + "\"$net/config.conf\" > \"$net/.config.mora.tmp\" "
                + "&& cat \"$net/.config.mora.tmp\" > \"$net/config.conf\" "
                + "&& rm -f \"$net/.config.mora.tmp\" "
                + "&& (cd \"$net\" && sh apply.sh >/dev/null 2>&1); then "
                + "if [ \"$(grep -m1 '^preset=' \"$net/config.conf\" | cut -d= -f2-)\" = '"
                + net + "' ] && [ \"$(grep -m1 '^auto_mode=' \"$net/config.conf\" "
                + "| cut -d= -f2-)\" = '0' ]; then echo __NET__=ok; "
                + "else echo __NET__=verifyfail; fi; "
                + "else rm -f \"$net/.config.mora.tmp\"; echo __NET__=fail; fi; "
                + "echo \"__NET_PRESET__=$(grep -m1 '^preset=' \"$net/config.conf\" "
                + "2>/dev/null | cut -d= -f2-)\"; "
                + "echo \"__NET_AUTO__=$(grep -m1 '^auto_mode=' \"$net/config.conf\" "
                + "2>/dev/null | cut -d= -f2-)\"; "
                + "echo \"__NET_EFF__=$(cat \"$net/preset_state\" 2>/dev/null | head -n 1)\"";
    }

    /** Ambil nilai penanda __KUNCI__=nilai dari output root. */
    static String profileMarker(String out, String key) {
        if (out == null) return "";
        String prefix = "__" + key + "__=";
        for (String line : out.split("\n")) {
            String t = line.trim();
            if (t.startsWith(prefix)) {
                return t.substring(prefix.length()).trim();
            }
        }
        return "";
    }

    /** Penanda aplikasi baru (T.2, v1.65): dipasang < 3 hari
     *  lalu dan belum pernah dibuka lewat launcher ini (daftar
     *  seen + hitungan launch lama sama-sama meniadakan titik).
     *  firstInstallTime 0/tidak diketahui dan jam mundur tidak
     *  pernah ditandai, supaya tidak ada titik palsu. */
    static final long NEW_APP_WINDOW_MS = 3L * 24L * 60L * 60L * 1000L;

    static boolean isNewApp(long firstInstallMs, long nowMs,
                            boolean seen, int launchCount) {
        return firstInstallMs > 0L && nowMs >= firstInstallMs
                && nowMs - firstInstallMs < NEW_APP_WINDOW_MS
                && !seen && launchCount <= 0;
    }

    /** App Bubbles ala Android 17 (v1.65) di LineageOS Android 16:
     *  launcher biasa tidak bisa menjalankan aplikasi lain
     *  melayang, jadi jalur nyatanya freeform windowing sistem
     *  lewat root: nyalakan enable_freeform_support +
     *  force_resizable_activities (diamati WMS, tanpa reboot),
     *  lalu am start --windowingMode 5. Hasil diverifikasi
     *  membaca ulang dumpsys activity activities: task paket
     *  ini harus mode=freeform, bukan sekadar am tidak error.
     *  ROM yang config_freeformWindowManagement-nya mati tetap
     *  bisa menolak; penanda __BUBBLE__=fullscreen melaporkan
     *  itu apa adanya. Paket/kelas whitelist token identitas,
     *  tidak ada input bebas masuk shell. */
    static String bubbleLaunchScript(String pkg, String cls) {
        return bubbleLaunchScript(pkg, cls, true);
    }

    /** v1.76 jalur cepat: TANPA polling dumpsys/sleep di
     *  jalur animasi buka (itu sumber lag 0,3-2,4 dtk).
     *  am start saja, marker started; verifikasi freeform/
     *  fullscreen + bounds dilakukan belakangan di
     *  background (queryTask) sesudah animasi jalan.
     *  settings global hanya ditulis sekali (enableSettings)
     *  lalu di-cache pemanggil. */
    static String bubbleLaunchScript(String pkg, String cls,
                                     boolean enableSettings) {
        if (pkg == null || cls == null
                || !validAppKeyToken(pkg + "/" + cls + "#0")) {
            return null;
        }
        String pre = enableSettings
                ? "settings put global enable_freeform_support 1 "
                + ">/dev/null 2>&1; "
                + "settings put global force_resizable_activities 1 "
                + ">/dev/null 2>&1; " : "";
        return pre
                + "out=$(am start -a android.intent.action.MAIN "
                + "-c android.intent.category.LAUNCHER "
                + "-f 0x10200000 -n '" + pkg + "/" + cls + "' "
                + "--windowingMode 5 2>&1); "
                + "case \"$out\" in *Error*|*error*) "
                + "echo __BUBBLE__=fail; echo \"$out\";; "
                + "*) echo __BUBBLE__=started;; esac";
    }


    /** v1.71: query task freeform satu paket untuk toggle
     *  minimize + handle geser panel. Output dibatasi grep:
     *  baris topResumedActivity + blok Task freeform paket ini
     *  (40 baris sesudahnya berisi bounds/visible). */
    static String bubbleTaskScript(String pkg) {
        if (pkg == null || !validAppKeyToken(pkg + "/.Main#0")) {
            return null;
        }
        // v1.76 satu dumpsys saja (sebelumnya dua kali,
        // dumpsys activity itu mahal dan terasa di toggle).
        return "dumpsys activity activities 2>/dev/null "
                + "| grep -A 40 -E 'topResumedActivity"
                + "|Task\\{[^}]*" + pkg
                + "[^}]*mode=freeform' | head -n 90";
    }

    /** Geser panel = resize task freeform ke bounds baru
     *  (am task resize, jalur resmi shell untuk freeform).
     *  Semua angka int dari kode, bukan input bebas. */
    static String bubbleResizeScript(int taskId, int l, int t,
                                     int r, int b) {
        if (taskId <= 0 || r <= l || b <= t) return null;
        return "am task resize " + taskId + " " + l + " " + t
                + " " + r + " " + b + " 2>&1";
    }

    /** Minimize per-task TANPA HOME: HOME ikut menutup
     *  aplikasi foreground lain. Panel task ini saja
     *  digeser keluar layar (am task resize), aplikasi
     *  lain tidak disentuh. v1.78: ROM menjepit bounds
     *  kanan sehingga panel masih terlihat sebagian di
     *  samping (screenshot user), jadi dicoba berurutan
     *  kanan penuh, kiri penuh, lalu titik 1px di luar
     *  tepi kanan/bawah/kiri. Verifikasi ketat: bounds
     *  harus sepenuhnya di luar layar, sliver di dalam
     *  layar TIDAK dianggap tersembunyi. Semua gagal =
     *  pemanggil memulihkan bounds asli + UI, tidak
     *  meninggalkan panel bergeser sebagian. */
    static String bubbleMinimizeAttemptScript(String pkg,
            int taskId, int attempt, int screenW, int screenH,
            int l, int t, int r, int b) {
        String q = bubbleTaskScript(pkg);
        int w = r - l, h = b - t;
        if (q == null || taskId <= 0 || screenW <= 0
                || screenH <= 0 || w <= 0 || h <= 0) return null;
        int top = Math.max(0, t);
        int left = Math.max(0, l);
        // v1.80 metode lain dulu sebelum resize offscreen
        // yang dijepit ROM (panel terlihat di kanan):
        // 0-1 move-to-back per-task (bila ROM mendukung),
        // 2 panel 1px di pojok kanan-bawah (tertutup tepi),
        // 3-7 resize keluar layar seperti v1.78.
        String cmd;
        switch (attempt) {
            case 0: cmd = "cmd activity task move-to-back "
                    + taskId; break;
            case 1: cmd = "am task move-to-back " + taskId; break;
            case 2: cmd = "am task resize " + taskId + " "
                    + (screenW - 1) + " " + (screenH - 1) + " "
                    + screenW + " " + screenH; break;
            case 3: cmd = "am task resize " + taskId + " "
                    + screenW + " " + top + " " + (screenW + w)
                    + " " + (top + h); break;
            case 4: cmd = "am task resize " + taskId + " "
                    + (-w) + " " + top + " 0 " + (top + h); break;
            case 5: cmd = "am task resize " + taskId + " "
                    + screenW + " " + top + " " + (screenW + 1)
                    + " " + (top + 1); break;
            case 6: cmd = "am task resize " + taskId + " "
                    + left + " " + screenH + " " + (left + 1)
                    + " " + (screenH + 1); break;
            case 7: cmd = "am task resize " + taskId
                    + " -1 " + top + " 0 " + (top + 1); break;
            default: return null;
        }
        // sleep singkat: resize async, dumpsys langsung bisa
        // membaca bounds lama dan verifikasi jadi bohong.
        return cmd + " >/dev/null 2>&1; sleep 0.2; " + q;
    }

    /** Offset header drawer kontinu (v1.81): header bergeser
     *  naik persis sejauh scroll grid, dihitung dari baris
     *  pertama yang terlihat + posisi anak pertamanya, bukan
     *  hanya baris pertama. v1.80 header cuma ikut baris
     *  pertama (~100dp) lalu langsung INVISIBLE padahal
     *  tingginya ~186dp, jadi hilang mendadak separuh.
     *  Hasil 0..-headerH, tanpa lompatan antar baris. */
    static float drawerHeaderTranslation(int firstVisible,
            int columns, int firstChildTop, int paddingTop,
            int rowPitch, int headerH) {
        if (headerH <= 0 || columns <= 0 || rowPitch <= 0) {
            return 0f;
        }
        int row = Math.max(0, firstVisible) / columns;
        int scroll = row * rowPitch
                + (paddingTop - firstChildTop);
        if (scroll <= 0) return 0f;
        return -Math.min(headerH, scroll);
    }

    /** Tersembunyi total: bounds sepenuhnya di luar layar. */
    static boolean bubbleBoundsHidden(int[] task, int screenW,
                                      int screenH) {
        if (task == null || task.length < 5
                || task[3] <= task[1] || task[4] <= task[2]) {
            return false;
        }
        if (task.length > 6 && task[6] == 0) return true;
        boolean tinyCorner = task[3] - task[1] <= 1
                && task[4] - task[2] <= 1
                && task[3] >= screenW - 1
                && task[4] >= screenH - 1;
        return tinyCorner || task[3] <= 0 || task[1] >= screenW
                || task[4] <= 0 || task[2] >= screenH;
    }

    /** Parse output bubbleTaskScript. Hasil:
     *  {taskId,left,top,right,bottom,visible} visible 1/0/-1
     *  (tidak diketahui), atau null bila task freeform paket
     *  ini tidak ada dan bukan topResumed. Sentinel taskId=-1
     *  + visible=1 = aplikasi tampil fullscreen (ROM menolak
     *  freeform), toggle minimize tetap lewat HOME. */
    static int[] parseBubbleTask(String out, String pkg) {
        if (out == null || pkg == null) return null;
        boolean topResumed = false;
        boolean topKnown = false;
        int taskId = -1;
        int[] bounds = null;
        int visible = -1;
        int explicitVisible = -1;
        boolean inTask = false;
        int taskIndent = -1;
        for (String line : out.split("\n")) {
            if (line.contains("topResumedActivity")) {
                topKnown = true;
                topResumed = line.contains(pkg);
                continue;
            }
            if (line.contains("Task{")) {
                if (inTask) break;
                if (line.contains(pkg)
                        && line.contains("mode=freeform")) {
                    inTask = true;
                    taskIndent = 0;
                    while (taskIndent < line.length()
                            && line.charAt(taskIndent) == ' ') {
                        taskIndent++;
                    }
                    java.util.regex.Matcher m =
                            java.util.regex.Pattern
                                    .compile("#(\\d+)")
                                    .matcher(line);
                    if (m.find()) {
                        taskId = Integer.parseInt(m.group(1));
                    }
                    int[] bb = parseBoundsLine(line);
                    if (bb != null) bounds = bb;
                }
                continue;
            }
            if (!inTask) continue;
            // v1.81 ketat: hanya field level Task (indentasi
            // task+2, bukan baris ActivityRecord/Hist anak).
            // visible=false milik activity anak dulu dibaca
            // sebagai panel tersembunyi, minimize sukses
            // palsu: panel tetap tampil, bar/handle hilang.
            int indent = 0;
            while (indent < line.length()
                    && line.charAt(indent) == ' ') indent++;
            if (indent > taskIndent + 2
                    || line.contains("ActivityRecord")
                    || line.contains("Hist #")) continue;
            if (bounds == null) {
                int[] bb = parseBoundsLine(line);
                if (bb != null) bounds = bb;
            }
            if (visible < 0) {
                java.util.regex.Matcher vm =
                        java.util.regex.Pattern.compile(
                                "(?:mVisible|isVisible|visible)"
                                        + "=(true|false)")
                                .matcher(line);
                if (vm.find()) {
                    visible = "true".equals(vm.group(1)) ? 1 : 0;
                    explicitVisible = visible;
                }
            }
        }
        if (!inTask) {
            return topResumed
                    ? new int[]{-1, 0, 0, 0, 0, 1} : null;
        }
        // Panel yang sedang topResumed tidak mungkin
        // tersembunyi: visible=false yang terbaca pasti
        // milik anak/basi, abaikan (v1.81).
        if (topResumed && explicitVisible == 0) {
            explicitVisible = -1;
            visible = 1;
        }
        if (visible < 0 && topKnown) visible = topResumed ? 1 : 0;
        int[] r = new int[7];
        r[0] = taskId;
        if (bounds != null) System.arraycopy(bounds, 0, r, 1, 4);
        r[5] = visible;
        r[6] = explicitVisible;
        return r;
    }

    private static int[] parseBoundsLine(String line) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?:mBounds|bounds)=Rect\\((-?\\d+), "
                        + "(-?\\d+) - (-?\\d+), (-?\\d+)\\)")
                .matcher(line);
        if (!m.find()) {
            m = java.util.regex.Pattern.compile(
                    "bounds=\\[(-?\\d+),(-?\\d+)\\]"
                            + "\\[(-?\\d+),(-?\\d+)\\]")
                    .matcher(line);
            if (!m.find()) return null;
        }
        int l = Integer.parseInt(m.group(1));
        int t = Integer.parseInt(m.group(2));
        int r = Integer.parseInt(m.group(3));
        int b = Integer.parseInt(m.group(4));
        if (r <= l || b <= t) return null;
        return new int[]{l, t, r, b};
    }

    static final String BACKUP_HEADER = "# Mora Launcher backup";
    static final String[][] BACKUP_KEYS = {
            // {kunci, tipe, default}
            // Fase 2.1 (v1.54): halaman dinamis 1..8 (v2.3 halaman
            // kosong terakhir pun bisa dihapus, minimal 1), kunci generik
            // pinned_<n>/pos_<n> (n 1-based). Kunci lama pinned/
            // pinned2/homePos/homePos2 hanya diterima saat restore
            // backup lama lalu dipetakan (parseBackup), tidak ditulis.
            {"homePages", "i", "2"},
            {"pinned_1", "s", ""}, {"pinned_2", "s", ""},
            {"pinned_3", "s", ""}, {"pinned_4", "s", ""},
            {"pinned_5", "s", ""}, {"pinned_6", "s", ""},
            {"pinned_7", "s", ""}, {"pinned_8", "s", ""},
            {"dock", "s", ""}, {"hidden", "s", ""},
            {"pos_1", "s", ""}, {"pos_2", "s", ""},
            {"pos_3", "s", ""}, {"pos_4", "s", ""},
            {"pos_5", "s", ""}, {"pos_6", "s", ""},
            {"pos_7", "s", ""}, {"pos_8", "s", ""},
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
            {"searchSettings", "b", "true"},
            {"searchCalendar", "b", "false"},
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
            {"drawerScrubber", "b", "false"},
            {"drawerScrubberSide", "i", "0"},
            {"appCustom", "s", ""},
            {"pinnedShortcuts", "s", ""},
            {"monoSystem", "b", "true"},
            {"folderStyle", "i", "0"},
            {"iconGestures", "s", ""},
            {"iconGestureDot", "b", "true"},
            {"hiddenLock", "b", "false"},
            {"newAppDot", "b", "true"},
            {"newAppSeen", "s", ""},
            {"appBubbles", "b", "true"},
            // T.4 (v1.67): gestur tepi layar, default mati.
            {"edgeGestures", "b", "false"},
            {"edgeZoneDp", "i", "16"},
            {"edgeLeftTopAction", "s", "notifications"},
            {"edgeLeftMidAction", "s", "search"},
            {"edgeLeftBottomAction", "s", "drawer"},
            {"edgeRightTopAction", "s", "notifications"},
            {"edgeRightMidAction", "s", "stats"},
            {"edgeRightBottomAction", "s", "sleep"},
            // T.5 (v1.68): wallpaper terjadwal dari folder SAF.
            // wallpaperFolder/LastUri adalah URI content://;
            // izin persisten SAF tidak ikut backup, jadi sesudah
            // restore di perangkat/instalasi lain folder mungkin
            // perlu dipilih ulang (gagal jujur, bukan crash).
            {"wallpaperAuto", "b", "false"},
            {"wallpaperFolder", "s", ""},
            {"wallpaperIntervalH", "i", "24"},
            {"wallpaperLastMs", "s", "0"},
            {"wallpaperLastUri", "s", ""},
            // N2 (v1.83): kartu sistem lanjutan Statistik,
            // default mati; backup lama tanpa kunci ini tetap
            // bisa direstore (kembali ke default mati).
            {"statsAdvanced", "b", "false"},
            // N1 (v1.84): kartu media At a Glance, default mati;
            // backup lama tanpa kunci ini tetap bisa direstore
            // (kembali ke default mati).
            {"glanceMedia", "b", "false"},
            // N3 (v1.85): kartu status ekosistem, default mati.
            {"ecosystemStatus", "b", "false"},
            // N5 (v1.89): riwayat pencarian, default mati.
            // Hanya toggle ikut backup; data riwayat
            // (searchHistoryData) lokal, tidak ikut backup.
            {"searchHistory", "b", "false"},
            // N4 (v1.90): prediksi sesuai jam + insight, default
            // mati. Hanya toggle ikut backup; data hitungan blok
            // (predictData) lokal, tidak ikut backup.
            {"predictByHour", "b", "false"},
            {"usageInsight", "b", "false"},
            // v1.97: alat ukur frame, default mati. Hanya
            // toggle ikut backup; data ukur lokal di RAM.
            {"perfMeter", "b", "false"},
            // v2.2: latar app drawer HITAM PEKAT default
            // lagi (koreksi user "balikin ke hitam
            // pekat"); teal lama hanya bila toggle
            // sengaja dimatikan sesudah v2.2. Backup
            // lama tanpa kunci ini = hitam; backup
            // eksplisit false tetap teal.
            {"drawerBlackBg", "b", "true"},
            // v1.99: glass frosted Monet default NYALA
            // (permintaan eksplisit user; kunci hanya
            // ditulis saat toggle disentuh, jadi yang
            // sengaja mematikan tetap dihormati). Backup
            // lama tanpa kunci ini = nyala.
            {"frostedMonet", "b", "true"},
            // v1.99: intensitas frosted 0 Ringan/1 Sedang/
            // 2 Kuat, default Kuat supaya langsung terlihat.
            {"frostedIntensity", "i", "2"},
            // v1.98: latar Statistik hitam pekat, default
            // nyala sesuai permintaan user.
            {"statsBlackBg", "b", "true"},
            // v2.2 gaya font 0 SF Pro user (default) /
            // 1 Sistem / 2 Lama. Backup lama tanpa
            // kunci ini = SF Pro.
            {"fontStyle", "i", "0"},
            // v2.3 adopsi Lawnchair: ikon bertema Monet +
            // tilt ganti halaman, keduanya default mati.
            {"themedMonet", "b", "false"},
            {"tiltPages", "b", "false"},
            {"glassStyle", "i", "3"},
            {"glassStyleV24", "b", "false"},
            // v2.5: penanda pilihan gaya eksplisit sesudah
            // migrasi Material 3 solid; backup lama tanpa
            // kunci ini dimigrasi sekali ke Material 3.
            {"glassStyleV25", "b", "false"},
            {"glassStyleV28", "b", "false"},
            // v2.9: penanda pilihan eksplisit sesudah
            // migrasi Dark biasa; backup lama tanpa
            // kunci ini dimigrasi sekali ke Dark biasa.
            {"glassStyleV29", "b", "false"},
            // v2.7 tema Material 3: 0 Sistem/1 Terang/
            // 2 Gelap (default). Backup lama = Gelap.
            {"materialTheme", "i", "1"},
            // v3.3 pencarian typo drawer, default mati.
            {"searchTypo", "b", "false"},
    };

    /** Rentang wajar nilai int backup; null = bebas (warna aksen). */
    static int[] backupIntRange(String key) {
        switch (key) {
            case "cols": case "drawerCols": return new int[]{3, 8};
            case "iconDp": case "drawerIconDp": return new int[]{32, 96};
            case "dockMax": return new int[]{1, 8};
            case "longPressMs": return new int[]{200, 2000};
            case "clockStyle": return new int[]{0, 8};
            case "iconShape": return new int[]{0, 7};
            case "badgeStyle": return new int[]{0, 3};
            case "wallpaperBlurMode": return new int[]{0, 2};
            case "wallpaperBlurRadius": return new int[]{0, 100};
            case "drawerScrubberSide": return new int[]{0, 1};
            case "frostedIntensity": return new int[]{0, 2};
            case "fontStyle": return new int[]{0, 2};
            case "glassStyle": return new int[]{0, 4};
            case "materialTheme": return new int[]{0, 2};
            case "homePages": return new int[]{1, 8};
            case "folderStyle": return new int[]{0, 1};
            case "edgeZoneDp": return new int[]{8, 32};
            case "wallpaperIntervalH": return new int[]{1, 168};
            default: return null;
        }
    }

    static int clampBackupInt(String key, int v) {
        int[] r = backupIntRange(key);
        return r == null ? v : Math.max(r[0], Math.min(r[1], v));
    }

    static boolean validPkgToken(String t) {
        return t.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*");
    }

    /**
     * Validasi satu nilai string backup. Mengembalikan nilai yang
     * boleh disimpan (homePos di-clamp 0..1000), atau null bila
     * tidak valid sehingga seluruh file ditolak.
     */
    /** Halaman beranda valid 0..7 (maks 8 halaman, Fase 2.1). */
    static int clampPage(int page) {
        return Math.max(0, Math.min(7, page));
    }

    /** v2.3: nomor halaman sesudah halaman kosong dihapus;
     *  halaman sesudahnya geser turun satu, sebelumnya tetap. */
    static int shiftedPageAfterDelete(int page, int deleted) {
        return page > deleted ? page - 1 : page;
    }

    // ---------- Folder di dock + swipe-up (Fase 2.3, v1.57) ----------

    /** Token folder di dock/posisi: folder_<id folder>. */
    static boolean validFolderToken(String t) {
        return t != null && t.matches("folder_[A-Za-z0-9_]{1,32}");
    }

    static boolean isFolderToken(String t) {
        return t != null && t.startsWith("folder_");
    }

    /**
     * Aksi ketuk folder: 0 = buka panel (default lama), 1 =
     * jalankan aplikasi pertama (gaya cover). Folder kosong
     * selalu panel supaya pengguna bisa menambah isi.
     */
    static int folderTapAction(int folderStyle, boolean hasFirstApp) {
        return folderStyle == 1 && hasFirstApp ? 1 : 0;
    }

    /** Swipe-up folder: ambang jarak + dominan vertikal. */
    static boolean isFolderSwipeUp(float dx, float dy, float thresholdPx) {
        return dy < -thresholdPx && Math.abs(dy) > Math.abs(dx) * 1.15f;
    }

    /**
     * Nama folder aman backup: karakter pemisah format dan semua
     * karakter kontrol (termasuk tab hasil paste) jadi spasi,
     * maks 40 char tanpa memotong pasangan surrogate. Tanpa ini
     * backup hasil export sendiri ditolak validator restore.
     */
    static String sanitizeFolderName(String name) {
        if (name == null) return "Folder";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            sb.append(c == '~' || c == ';' || c == '='
                    || Character.isISOControl(c) ? ' ' : c);
        }
        String clean = sb.toString().trim();
        if (clean.isEmpty()) clean = "Folder";
        if (clean.length() > 40) {
            clean = clean.substring(0, 40);
            if (Character.isHighSurrogate(
                    clean.charAt(clean.length() - 1))) {
                clean = clean.substring(0, clean.length() - 1);
            }
            clean = clean.trim();
            if (clean.isEmpty()) clean = "Folder";
        }
        return clean;
    }

    /**
     * Hasil edit isi folder: urutan lama dipertahankan (aplikasi
     * pertama gaya cover tidak berubah jadi alfabetis), anggota
     * lama yang tidak ada di daftar pilihan (tersembunyi / sedang
     * dicopot) tidak dibuang, pilihan baru ditambah di akhir
     * sesuai urutan daftar pilihan.
     */
    static java.util.LinkedHashSet<String> mergeFolderMembers(
            java.util.Collection<String> oldPkgs,
            java.util.Collection<String> entryKeys,
            java.util.Collection<String> checkedKeys) {
        java.util.LinkedHashSet<String> out =
                new java.util.LinkedHashSet<>();
        java.util.Set<String> entries =
                new java.util.HashSet<>(entryKeys);
        java.util.Set<String> checked =
                new java.util.HashSet<>(checkedKeys);
        for (String token : oldPkgs) {
            if (!entries.contains(token) || checked.contains(token)) {
                out.add(token);
            }
        }
        for (String key : entryKeys) {
            if (checked.contains(key)) out.add(key);
        }
        return out;
    }

    // ---------- Resize widget tarik tepi (Fase 2.2, v1.56) ----------

    static final int RESIZE_LEFT = 0;
    static final int RESIZE_TOP = 1;
    static final int RESIZE_RIGHT = 2;
    static final int RESIZE_BOTTOM = 3;

    /** Tepi digeser ke garis grid terdekat (kelipatan step dari 0). */
    static int snapEdgeToGrid(int edgePx, int stepPx) {
        if (stepPx <= 0) return edgePx;
        return Math.round(edgePx / (float) stepPx) * stepPx;
    }

    private static int clampResizeDim(int dim, int minDim,
            int maxDim, int canvasSpace) {
        int upper = Math.max(1, canvasSpace);
        if (maxDim > 0) upper = Math.min(upper, maxDim);
        // Batas atas (canvas/provider) menang atas minimum: widget
        // tidak pernah keluar canvas atau melanggar maxResize,
        // sama seperti preset ukuran lama.
        if (upper < minDim) return upper;
        return Math.max(minDim, Math.min(dim, upper));
    }

    /**
     * Rect widget baru (px, koordinat canvas) saat satu tepi ditarik
     * sejauh deltaPx dari rect awal. Tepi yang ditarik snap ke grid
     * beranda (stepX = lebar kolom, stepY = tinggi baris), tepi
     * seberang tetap, dimensi dijepit min/max provider dan canvas.
     * Hasil ditulis ke out[4] = {left, top, width, height} supaya
     * tidak ada alokasi per event MOVE. Dimensi yang tidak boleh
     * di-resize tidak pernah masuk sini (handle-nya tidak aktif).
     */
    static void resizeWidgetRect(int[] out, int side,
            int left, int top, int width, int height, int deltaPx,
            int stepX, int stepY, int minW, int minH,
            int maxW, int maxH, int canvasW, int canvasH) {
        int l = left, t = top, w = width, h = height;
        switch (side) {
            case RESIZE_RIGHT: {
                int edge = snapEdgeToGrid(left + width + deltaPx, stepX);
                w = clampResizeDim(edge - left, minW, maxW,
                        canvasW - left);
                break;
            }
            case RESIZE_LEFT: {
                int right = left + width;
                int edge = snapEdgeToGrid(left + deltaPx, stepX);
                w = clampResizeDim(right - edge, minW, maxW, right);
                l = right - w;
                break;
            }
            case RESIZE_BOTTOM: {
                int edge = snapEdgeToGrid(top + height + deltaPx, stepY);
                h = clampResizeDim(edge - top, minH, maxH,
                        canvasH - top);
                break;
            }
            case RESIZE_TOP: {
                int bottom = top + height;
                int edge = snapEdgeToGrid(top + deltaPx, stepY);
                h = clampResizeDim(bottom - edge, minH, maxH, bottom);
                t = bottom - h;
                break;
            }
            default:
                break;
        }
        out[0] = l;
        out[1] = t;
        out[2] = Math.max(1, w);
        out[3] = Math.max(1, h);
    }

    static String pinnedKeyForPage(int page) {
        return "pinned_" + (clampPage(page) + 1);
    }

    static String posKeyForPage(int page) {
        return "pos_" + (clampPage(page) + 1);
    }

    /** Kunci backup lama -> kunci generik baru, null bila bukan. */
    static String legacyPageKey(String key) {
        switch (key) {
            case "pinned": return "pinned_1";
            case "pinned2": return "pinned_2";
            case "homePos": return "pos_1";
            case "homePos2": return "pos_2";
            default: return null;
        }
    }

    private static boolean isPageKey(String key, String prefix) {
        return key.length() == prefix.length() + 1
                && key.startsWith(prefix)
                && key.charAt(prefix.length()) >= '1'
                && key.charAt(prefix.length()) <= '8';
    }

    static String validateBackupString(String key, String value) {
        if (value.length() > 65536) return null;
        // Kunci halaman generik + nama lama (restore backup lama).
        if (isPageKey(key, "pinned_")) key = "pinned";
        else if (isPageKey(key, "pos_")) key = "homePos";
        else {
            String legacy = legacyPageKey(key);
            if (legacy != null) {
                key = legacy.startsWith("pinned") ? "pinned" : "homePos";
            }
        }
        switch (key) {
            case "pinned": case "hidden": case "newAppSeen": {
                if (value.isEmpty()) return value;
                for (String t : value.split(",", -1)) {
                    if (!validAppKeyToken(t)) return null;
                }
                return value;
            }
            case "dock": {
                // Fase 2.3 (v1.57): dock boleh berisi token folder
                // folder_<id> di samping kunci aplikasi. Backup lama
                // (hanya aplikasi) tetap valid apa adanya.
                if (value.isEmpty()) return value;
                for (String t : value.split(",", -1)) {
                    // Token berawalan folder_ wajib folder valid,
                    // bukan lolos sebagai nama paket.
                    if (isFolderToken(t) ? !validFolderToken(t)
                            : !validAppKeyToken(t)) {
                        return null;
                    }
                }
                return value;
            }
            case "homePos": {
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
                    try {
                        int fp = Integer.parseInt(f[1]);
                        if (fp < 0 || fp > 7) return null;
                    } catch (NumberFormatException e) { return null; }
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
            case "appCustom":
                return validateAppCustom(value);
            case "pinnedShortcuts":
                return validatePinnedShortcuts(value);
            case "iconGestures":
                return validateIconGestures(value);
            case "iconPackPkg":
                return value.isEmpty() || validPkgToken(value)
                        ? value : null;
            case "searchUrl":
                return (value.startsWith("https://") || value.startsWith("http://"))
                        && value.length() <= 512 ? value : null;
            case "wallpaperFolder": case "wallpaperLastUri":
                return validWallpaperUri(value) ? value : null;
            case "wallpaperLastMs":
                return validWallpaperLastMs(value) ? value : null;
            case "gestureDoubleTapAction":
            case "gestureSwipeRightAction":
            case "gestureSwipeLeftAction":
            case "gesturePinchInAction":
            case "gesturePinchOutAction":
            case "gestureTwoDownAction":
            case "gestureTwoUpAction":
            case "edgeLeftTopAction":
            case "edgeLeftMidAction":
            case "edgeLeftBottomAction":
            case "edgeRightTopAction":
            case "edgeRightMidAction":
            case "edgeRightBottomAction":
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



    /** Kustomisasi per aplikasi (Fase 1.2, v1.51). */
    static final class AppCustom {
        final String key;
        String source; // "", orig, mono, pack, gallery
        String label;  // "" = label asli
        String pack;   // hanya untuk source=pack
        AppCustom(String key, String source, String label, String pack) {
            this.key = key;
            this.source = source == null ? "" : source;
            this.label = label == null ? "" : label;
            this.pack = pack == null ? "" : pack;
        }
        boolean isEmpty() { return source.isEmpty() && label.isEmpty(); }
    }

    /** Label custom aman: satu baris, maks 40 karakter. */
    static String sanitizeCustomLabel(String raw) {
        if (raw == null) return "";
        String clean = raw.replaceAll("\\s+", " ").trim();
        if (clean.length() > 40) {
            clean = clean.substring(0, 40);
            if (Character.isHighSurrogate(clean.charAt(clean.length() - 1))) {
                clean = clean.substring(0, clean.length() - 1);
            }
            clean = clean.trim();
        }
        return clean;
    }

    private static String encodeCustomLabel(String label) {
        return encodeText(label);
    }

    /** Teks bebas -> base64url tanpa padding (aman satu baris). */
    static String encodeText(String text) {
        if (text == null || text.isEmpty()) return "";
        return java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString(text.getBytes(
                        java.nio.charset.StandardCharsets.UTF_8));
    }

    /** Label terdekode, atau null bila base64/UTF-8 tidak valid. */
    static String decodeCustomLabel(String encoded) {
        return decodeText(encoded, 40, 160, true);
    }

    /**
     * Teks base64url terdekode, atau null bila tidak valid.
     * allowEmpty: string kosong sah (label custom kosong).
     */
    static String decodeText(String encoded, int maxChars,
            int maxBytes, boolean allowEmpty) {
        if (encoded == null) return null;
        if (encoded.isEmpty()) return allowEmpty ? "" : null;
        // Batas encoded dari batas byte: 4 char per 3 byte + sisa.
        if (encoded.length() > (maxBytes + 2) / 3 * 4 + 4
                || encoded.length() % 4 == 1) return null;
        for (int i = 0; i < encoded.length(); i++) {
            char c = encoded.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_';
            if (!ok) return null;
        }
        try {
            String padded = encoded;
            while (padded.length() % 4 != 0) padded += "=";
            byte[] bytes = java.util.Base64.getUrlDecoder().decode(padded);
            if (bytes.length > maxBytes) return null;
            String label = new String(bytes,
                    java.nio.charset.StandardCharsets.UTF_8);
            // Tolak UTF-8 rusak (replacement char hasil decode paksa
            // hanya bila memang tidak ter-encode ulang sama).
            if (!encodeText(label).equals(encoded)) return null;
            if (label.isEmpty()
                    || label.codePointCount(0, label.length())
                            > maxChars) return null;
            for (int i = 0; i < label.length(); i++) {
                if (Character.isISOControl(label.charAt(i))) return null;
            }
            return label;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Format appCustom: record dipisah ';', tiap record
     * kunci|source|labelBase64Url|packPkg. Label di-encode supaya
     * nama bebas (spasi, simbol, Unicode) tidak merusak format
     * backup satu baris. Gambar galeri tidak ikut backup: hanya
     * source=gallery yang tersimpan, file-nya di filesDir.
     */
    static String validateAppCustom(String value) {
        if (value == null) return null;
        if (value.isEmpty()) return value;
        String[] records = value.split(";", -1);
        if (records.length > 512) return null;
        Set<String> keys = new HashSet<>();
        for (String rec : records) {
            String[] f = rec.split("\\|", -1);
            if (f.length != 4 || !validAppKeyToken(f[0])
                    || !keys.add(f[0])) return null;
            switch (f[1]) {
                case "": case "orig": case "mono": case "gallery":
                    if (!f[3].isEmpty()) return null;
                    break;
                case "pack":
                    if (!validPkgToken(f[3])) return null;
                    break;
                default:
                    return null;
            }
            if (decodeCustomLabel(f[2]) == null) return null;
            if (f[1].isEmpty() && f[2].isEmpty()) return null;
        }
        return value;
    }

    /** Parse appCustom; record rusak dilewati (prefs lama aman). */
    static Map<String, AppCustom> parseAppCustom(String raw) {
        Map<String, AppCustom> out = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String rec : raw.split(";", -1)) {
            String[] f = rec.split("\\|", -1);
            if (f.length != 4 || !validAppKeyToken(f[0])) continue;
            String label = decodeCustomLabel(f[2]);
            if (label == null) continue;
            switch (f[1]) {
                case "": case "orig": case "mono": case "gallery":
                    if (!f[3].isEmpty()) continue;
                    break;
                case "pack":
                    if (!validPkgToken(f[3])) continue;
                    break;
                default:
                    continue;
            }
            AppCustom custom = new AppCustom(f[0], f[1], label, f[3]);
            if (!custom.isEmpty()) out.put(f[0], custom);
        }
        return out;
    }

    static String encodeAppCustom(Map<String, AppCustom> map) {
        StringBuilder sb = new StringBuilder();
        if (map != null) {
            for (AppCustom c : map.values()) {
                if (c == null || !validAppKeyToken(c.key)) continue;
                String cleanLabel = sanitizeCustomLabel(c.label);
                // Label whitespace dari restore: record kosong
                // jangan ditulis (validator sendiri menolaknya).
                if (c.source.isEmpty() && cleanLabel.isEmpty()) continue;
                if (sb.length() > 0) sb.append(';');
                sb.append(c.key).append('|').append(c.source).append('|')
                        .append(encodeCustomLabel(cleanLabel))
                        .append('|')
                        .append("pack".equals(c.source) ? c.pack : "");
            }
        }
        return sb.toString();
    }

    /** Shortcut terpin di beranda (Fase 1.3, v1.52). */
    static final class PinnedShortcut {
        final String id;         // id lokal sel, mis. s3f9k2
        final String pkg;
        final String shortcutId; // id dari aplikasi asal
        String label;            // label tampil tersimpan (fallback)
        int page;                // 0..7 (Fase 2.1)
        PinnedShortcut(String id, String pkg, String shortcutId,
                String label, int page) {
            this.id = id;
            this.pkg = pkg;
            this.shortcutId = shortcutId;
            this.label = label == null ? "" : label;
            this.page = clampPage(page);
        }
        /** Token posisi di pos_<n>. */
        String posKey() { return "shortcut_" + id; }
    }

    static boolean hasIsoControl(String s) {
        if (s == null) return true;
        for (int i = 0; i < s.length(); i++) {
            if (Character.isISOControl(s.charAt(i))) return true;
        }
        return false;
    }

    /** Label shortcut aman: satu baris, maks 80 karakter. */
    static String sanitizeShortcutLabel(String raw) {
        if (raw == null) return "";
        String clean = raw.replaceAll("\\s+", " ").trim();
        if (clean.length() > 80) {
            clean = clean.substring(0, 80);
            if (Character.isHighSurrogate(clean.charAt(clean.length() - 1))) {
                clean = clean.substring(0, clean.length() - 1);
            }
            clean = clean.trim();
        }
        return clean;
    }

    /**
     * Format pinnedShortcuts: record dipisah ';', tiap record
     * idLokal|pkg|shortcutIdBase64Url|labelBase64Url|halaman.
     * Id shortcut + label di-encode karena bebas (spasi/simbol/
     * Unicode). Posisi bebas memakai pos_<n> dengan
     * token shortcut_<idLokal>, ikut backup yang sudah ada.
     * Satu shortcut (pkg+id) hanya boleh terpin sekali.
     */
    static String validatePinnedShortcuts(String value) {
        if (value == null) return null;
        if (value.isEmpty()) return value;
        String[] records = value.split(";", -1);
        if (records.length > 128) return null;
        Set<String> ids = new HashSet<>();
        Set<String> shortcuts = new HashSet<>();
        for (String rec : records) {
            String[] f = rec.split("\\|", -1);
            if (f.length != 5) return null;
            if (!f[0].matches("[A-Za-z0-9_]{1,32}")
                    || !ids.add(f[0])) return null;
            if (!validPkgToken(f[1])) return null;
            String shortcutId = decodeText(f[2], 256, 1024, false);
            if (shortcutId == null
                    || !shortcuts.add(f[1] + "\0" + shortcutId)) return null;
            if (decodeText(f[3], 80, 320, false) == null) return null;
            try {
                int sp = Integer.parseInt(f[4]);
                if (sp < 0 || sp > 7) return null;
            } catch (NumberFormatException e) { return null; }
        }
        return value;
    }

    /** Parse pinnedShortcuts; record rusak/dobel dilewati. */
    static List<PinnedShortcut> parsePinnedShortcuts(String raw) {
        List<PinnedShortcut> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        Set<String> ids = new HashSet<>();
        Set<String> shortcuts = new HashSet<>();
        for (String rec : raw.split(";", -1)) {
            if (out.size() >= 128) break;
            String[] f = rec.split("\\|", -1);
            if (f.length != 5) continue;
            if (!f[0].matches("[A-Za-z0-9_]{1,32}")
                    || !ids.add(f[0])) continue;
            if (!validPkgToken(f[1])) continue;
            String shortcutId = decodeText(f[2], 256, 1024, false);
            String label = decodeText(f[3], 80, 320, false);
            if (shortcutId == null || label == null
                    || !shortcuts.add(f[1] + "\0" + shortcutId)) continue;
            int sp;
            try { sp = Integer.parseInt(f[4]); }
            catch (NumberFormatException e) { continue; }
            if (sp < 0 || sp > 7) continue;
            out.add(new PinnedShortcut(f[0], f[1], shortcutId,
                    label, sp));
        }
        return out;
    }

    static String encodePinnedShortcuts(List<PinnedShortcut> list) {
        StringBuilder sb = new StringBuilder();
        Set<String> ids = new HashSet<>();
        Set<String> shortcuts = new HashSet<>();
        if (list != null) {
            for (PinnedShortcut pin : list) {
                if (pin == null || pin.id == null
                        || !pin.id.matches("[A-Za-z0-9_]{1,32}")
                        || !ids.add(pin.id)
                        || !validPkgToken(pin.pkg)
                        || pin.shortcutId == null
                        || pin.shortcutId.isEmpty()
                        || pin.shortcutId.length() > 256
                        || hasIsoControl(pin.shortcutId)
                        || !shortcuts.add(pin.pkg + "\0" + pin.shortcutId)) {
                    continue;
                }
                String label = sanitizeShortcutLabel(pin.label);
                if (label.isEmpty()) {
                    label = sanitizeShortcutLabel(pin.shortcutId);
                }
                // Field label kosong ditolak validator backup
                // sendiri; fallback aman supaya backup hasil
                // encode selalu bisa direstore.
                if (label.isEmpty()) label = "Shortcut";
                if (sb.length() > 0) sb.append(';');
                sb.append(pin.id).append('|').append(pin.pkg).append('|')
                        .append(encodeText(pin.shortcutId)).append('|')
                        .append(encodeText(sanitizeShortcutLabel(label)))
                        .append('|').append(clampPage(pin.page));
                if (ids.size() >= 128) break;
            }
        }
        return sb.toString();
    }

    // ---------- Gestur per ikon (Fase 2.4, v1.59) ----------

    /**
     * Gestur geser atas/bawah satu ikon beranda/dock. Kunci ikon
     * adalah kunci komponen aplikasi atau token folder_<id>.
     * Aksi: none, launcher:search|notifications|stats,
     * app:<kunci komponen>, folder:<id folder>, atau
     * shortcut:<pkg>:<idB64>:<labelB64> (shortcut aplikasi ikon
     * itu sendiri; label hanya untuk tampilan dialog).
     */
    static final class IconGesture {
        final String key;
        String up;
        String down;
        IconGesture(String key, String up, String down) {
            this.key = key;
            this.up = up == null ? "none" : up;
            this.down = down == null ? "none" : down;
        }
        boolean isEmpty() {
            return "none".equals(up) && "none".equals(down);
        }
    }

    static boolean validIconGestureKey(String t) {
        // Token berawalan folder_ wajib folder valid, bukan lolos
        // sebagai nama paket (folder_ / folder_<id terlalu panjang
        // adalah record mati), sama seperti token dock.
        if (isFolderToken(t)) return validFolderToken(t);
        return validAppKeyToken(t);
    }

    static boolean validIconGestureAction(String action) {
        if (action == null) return false;
        switch (action) {
            case "none":
            case "launcher:search":
            case "launcher:notifications":
            case "launcher:stats":
                return true;
            default:
                break;
        }
        if (action.startsWith("app:")) {
            String target = action.substring(4);
            return !isFolderToken(target)
                    && validAppKeyToken(target);
        }
        if (action.startsWith("folder:")) {
            return validFolderToken("folder_" + action.substring(7));
        }
        if (action.startsWith("shortcut:")) {
            String[] f = action.substring(9).split(":", -1);
            return f.length == 3 && validPkgToken(f[0])
                    && decodeText(f[1], 256, 1024, false) != null
                    && decodeText(f[2], 80, 320, false) != null;
        }
        return false;
    }

    /**
     * Format iconGestures: record dipisah ';', tiap record
     * kunciIkon|aksiAtas|aksiBawah. Record dua-duanya none
     * ditolak (tidak pernah ditulis encode).
     */
    static String validateIconGestures(String value) {
        if (value == null) return null;
        if (value.isEmpty()) return value;
        String[] records = value.split(";", -1);
        if (records.length > 512) return null;
        Set<String> keys = new HashSet<>();
        for (String rec : records) {
            String[] f = rec.split("\\|", -1);
            if (f.length != 3 || !validIconGestureKey(f[0])
                    || !keys.add(f[0])
                    || !validIconGestureAction(f[1])
                    || !validIconGestureAction(f[2])
                    || ("none".equals(f[1]) && "none".equals(f[2]))) {
                return null;
            }
        }
        return value;
    }

    /** Parse iconGestures; record rusak/dobel dilewati. */
    static Map<String, IconGesture> parseIconGestures(String raw) {
        Map<String, IconGesture> out = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String rec : raw.split(";", -1)) {
            if (out.size() >= 512) break;
            String[] f = rec.split("\\|", -1);
            if (f.length != 3 || !validIconGestureKey(f[0])
                    || out.containsKey(f[0])
                    || !validIconGestureAction(f[1])
                    || !validIconGestureAction(f[2])) continue;
            IconGesture g = new IconGesture(f[0], f[1], f[2]);
            if (!g.isEmpty()) out.put(f[0], g);
        }
        return out;
    }

    static String encodeIconGestures(Map<String, IconGesture> map) {
        StringBuilder sb = new StringBuilder();
        Set<String> keys = new HashSet<>();
        if (map != null) {
            for (IconGesture g : map.values()) {
                if (g == null || !validIconGestureKey(g.key)
                        || !keys.add(g.key)
                        || !validIconGestureAction(g.up)
                        || !validIconGestureAction(g.down)
                        || g.isEmpty()) continue;
                if (sb.length() > 0) sb.append(';');
                sb.append(g.key).append('|').append(g.up)
                        .append('|').append(g.down);
                if (keys.size() >= 512) break;
            }
        }
        return sb.toString();
    }

    /**
     * Arah gestur ikon: -1 atas, 1 bawah, 0 belum. Ambang jarak
     * (36dp di pemanggil) + dominan vertikal 1.15x, sama seperti
     * swipe-up folder, supaya swipe halaman menyamping dan drag
     * tekan lama tidak ikut terpicu.
     */
    static int iconGestureDirection(float dx, float dy,
            float thresholdPx) {
        if (Math.abs(dy) <= thresholdPx
                || Math.abs(dy) <= Math.abs(dx) * 1.15f) return 0;
        return dy < 0 ? -1 : 1;
    }

    /**
     * Lepas kepemilikan sentuh ikon ke gestur lain: gerak
     * menyamping jelas (halaman), atau vertikal ke arah yang
     * tidak punya aksi (drawer/notifikasi seperti biasa).
     */
    static boolean iconGestureRelease(float dx, float dy,
            float releasePx, boolean hasUp, boolean hasDown) {
        if (Math.abs(dx) > releasePx && Math.abs(dx) > Math.abs(dy)) {
            return true;
        }
        if (dy < -releasePx && !hasUp) return true;
        return dy > releasePx && !hasDown;
    }

    /** Hasil parse backup Java: nilai valid atau pesan error. */
    static final class BackupParse {
        final Map<String, Object> parsed = new LinkedHashMap<>();
        String error;
    }

    /**
     * Parse + validasi seluruh file backup (fallback Java, aturan
     * sama persis dengan validator Rust). Satu baris tidak valid =
     * error terisi dan pemanggil menolak seluruh file (atomik).
     */
    static BackupParse parseBackup(String content) {
        BackupParse result = new BackupParse();
        Map<String, String[]> specByKey = new HashMap<>();
        for (String[] spec : BACKUP_KEYS) specByKey.put(spec[0], spec);
        boolean headerSeen = false;
        try (BufferedReader reader = new BufferedReader(
                new StringReader(content == null ? "" : content))) {
            String line;
            int lines = 0;
            while ((line = reader.readLine()) != null) {
                if (++lines > 10000) { result.error = "file terlalu besar"; break; }
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                if (!headerSeen) {
                    if (trimmed.startsWith(BACKUP_HEADER)) {
                        headerSeen = true;
                        continue;
                    }
                    result.error = "header backup Mora Launcher tidak ditemukan";
                    break;
                }
                if (trimmed.startsWith("#")) continue;
                int eq = line.indexOf('=');
                if (eq < 2 || line.length() < eq + 3
                        || line.charAt(eq + 2) != ':') {
                    result.error = "baris tidak valid: " + trimmed;
                    break;
                }
                String rawKey = line.substring(0, eq);
                // Backup lama (<=v1.53): kunci halaman lama dipetakan
                // ke skema generik; dobel dengan kunci baru ditolak.
                String legacy = legacyPageKey(rawKey);
                String key = legacy != null ? legacy : rawKey;
                String[] spec = specByKey.get(key);
                if (spec == null) {
                    result.error = "kunci tidak dikenal: " + rawKey;
                    break;
                }
                if (result.parsed.containsKey(key)) {
                    result.error = "kunci dobel: " + key;
                    break;
                }
                if (line.charAt(eq + 1) != spec[1].charAt(0)) {
                    result.error = "tipe salah untuk " + key;
                    break;
                }
                String value = line.substring(eq + 3);
                if ("b".equals(spec[1])) {
                    if (!"true".equals(value) && !"false".equals(value)) {
                        result.error = "nilai boolean tidak valid untuk " + key;
                        break;
                    }
                    result.parsed.put(key, Boolean.parseBoolean(value));
                } else if ("i".equals(spec[1])) {
                    try {
                        result.parsed.put(key, clampBackupInt(key,
                                Integer.parseInt(value.trim())));
                    } catch (NumberFormatException e) {
                        result.error = "nilai angka tidak valid untuk " + key;
                        break;
                    }
                } else {
                    String checked = validateBackupString(key, value);
                    if (checked == null) {
                        result.error = "nilai tidak valid untuk " + key;
                        break;
                    }
                    result.parsed.put(key, checked);
                }
            }
        } catch (Exception e) {
            result.error = e.getMessage();
        }
        if (!headerSeen && result.error == null) {
            result.error = "header backup Mora Launcher tidak ditemukan";
        }
        return result;
    }

    // ---------- Gestur tepi layar (T.4, v1.67) ----------
    // Zona: 0 kiri-atas, 1 kiri-tengah, 2 kiri-bawah,
    // 3 kanan-atas, 4 kanan-tengah, 5 kanan-bawah; -1 bukan tepi.
    static final String[] EDGE_ACTION_KEYS = {
            "edgeLeftTopAction", "edgeLeftMidAction",
            "edgeLeftBottomAction", "edgeRightTopAction",
            "edgeRightMidAction", "edgeRightBottomAction"};
    static final String[] EDGE_ACTION_DEFAULTS = {
            "notifications", "search", "drawer",
            "notifications", "stats", "sleep"};

    static int edgeZoneIndex(float x, float y, float width,
            float height, float zonePx) {
        if (width <= 0 || height <= 0 || zonePx <= 0) return -1;
        int side;
        if (x >= 0 && x < zonePx) side = 0;
        else if (x > width - zonePx && x <= width) side = 1;
        else return -1;
        if (y < 0 || y > height) return -1;
        int third = y < height / 3f ? 0
                : (y < height * 2f / 3f ? 1 : 2);
        return side * 3 + third;
    }

    /** Swipe ke dalam layar dominan horizontal melewati ambang. */
    static boolean edgeGestureTriggered(int zone, float dx, float dy,
            float thresholdPx) {
        if (zone < 0 || zone > 5) return false;
        float inward = zone < 3 ? dx : -dx;
        return inward >= thresholdPx
                && inward > Math.abs(dy) * 1.2f;
    }

    /** Gerak jelas bukan swipe tepi: lepas ke gestur lain. */
    static boolean edgeGestureRelease(int zone, float dx, float dy,
            float releasePx) {
        if (zone < 0 || zone > 5) return true;
        float inward = zone < 3 ? dx : -dx;
        return inward < -releasePx
                || (Math.abs(dy) > releasePx
                        && Math.abs(dy) > Math.abs(dx) * 1.15f);
    }

    // ---------- Wallpaper terjadwal (T.5, v1.68) ----------

    /** Pilihan interval Settings (jam); 24 = harian. */
    static final int[] WALLPAPER_INTERVALS_H = {1, 3, 6, 12, 24};

    static int clampWallpaperIntervalH(int hours) {
        return Math.max(1, Math.min(168, hours));
    }

    /**
     * Jatuh tempo ganti wallpaper: belum pernah diganti selalu
     * jatuh tempo; jam perangkat mundur tidak memicu ganti
     * berulang. Dicek hanya saat launcher masuk foreground,
     * tanpa timer/service jalan terus.
     */
    static boolean wallpaperDue(long lastMs, long nowMs, int intervalH) {
        if (lastMs <= 0L) return true;
        if (nowMs < lastMs) return false;
        long span = clampWallpaperIntervalH(intervalH) * 3_600_000L;
        return nowMs - lastMs >= span;
    }

    /**
     * Gambar berikutnya sesudah yang terakhir dipakai dari daftar
     * URI yang sudah terurut nama: urut, bukan acak, supaya tidak
     * mengulang gambar yang sama dua kali berturut-turut. URI
     * terakhir yang sudah tidak ada di folder mulai lagi dari
     * gambar pertama. Null bila folder kosong.
     */
    static String pickNextWallpaper(List<String> sortedUris,
            String lastUri) {
        if (sortedUris == null || sortedUris.isEmpty()) return null;
        if (lastUri != null && !lastUri.isEmpty()) {
            int at = sortedUris.indexOf(lastUri);
            if (at >= 0) {
                return sortedUris.get((at + 1) % sortedUris.size());
            }
        }
        return sortedUris.get(0);
    }

    /** URI SAF wallpaper: kosong (belum dipilih) atau content://. */
    static boolean validWallpaperUri(String value) {
        if (value == null) return false;
        if (value.isEmpty()) return true;
        if (!value.startsWith("content://") || value.length() > 1024) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isISOControl(c) || c == ' ') return false;
        }
        return true;
    }

    /** Waktu ganti terakhir tersimpan sebagai string angka ms. */
    static boolean validWallpaperLastMs(String value) {
        if (value == null || value.isEmpty() || value.length() > 19) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) return false;
        }
        try {
            return Long.parseLong(value) >= 0L;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    static long parseWallpaperLastMs(String value) {
        return validWallpaperLastMs(value) ? Long.parseLong(value) : 0L;
    }

    /** Aksi gestur yang dikenal performGestureAction + backup. */
    static boolean validGestureAction(String action) {
        if (action == null) return false;
        switch (action) {
            case "none": case "sleep": case "drawer": case "search":
            case "notifications": case "settings": case "stats":
            case "hidden":
                return true;
            default:
                return false;
        }
    }

    private static boolean hasAny(String hay, String... needles) {
        for (String n : needles) if (hay.contains(n)) return true;
        return false;
    }

    static int computeDrawerCategory(String pkg, String label,
            int category, boolean system) {
        String hay = (pkg + " " + label).toLowerCase(Locale.ROOT);
        if (category == 0 || hasAny(hay, "game", "chess", "pokedaisy",
                "sgame", "tencent.ig", "roblox", "minecraft", "genshin",
                "pubg", "mobilelegends", "freefire", "com.fct.")) return 4;
        if (category == 4 || hasAny(hay, "whatsapp", "telegram",
                "nagram", "instagram", "facebook", "katana", "twitter",
                "discord", "signal", "messenger", "trill", "tiktok",
                "reddit", "snapchat", "wechat", "com.tencent.mm",
                "fedilab", "mastodon", "threads", "line.android")) return 2;
        if (category == 1 || category == 2 || category == 3
                || category == 5 || hasAny(hay, "youtube", "newpipe",
                "spotify", "music", "camera", "aperture", "gallery",
                "photos", "aves", "video", "player", "netflix", "twitch",
                "vlc", "podcast", "audio", "equalizer", "maxmpz")) return 3;
        if (system) return 5;
        return 6;
    }


    static String labelForGestureAction(String action) {
        if (action == null) return "Tidak ada";
        switch (action) {
            case "sleep": return "Tidur";
            case "drawer": return "App drawer";
            case "search": return "Pencarian aplikasi";
            case "notifications": return "Panel notifikasi";
            case "settings": return "Pengaturan launcher";
            case "stats": return "Statistik";
            case "hidden": return "Aplikasi tersembunyi";
            default: return "Tidak ada";
        }
    }

    static String normalizeSearchFallback(String s) {
        String n = java.text.Normalizer.normalize(s == null ? "" : s,
                java.text.Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).trim();
    }

    /**
     * Indeks huruf scrubber drawer (Fase 1.1, v1.49): 0 = '#'
     * (angka/simbol/kosong), 1..26 = A..Z dari huruf pertama label
     * setelah normalisasi aksen, sama seperti pencarian.
     */
    static int scrubberLetterIndex(String label) {
        String n = normalizeSearchFallback(label);
        if (n.isEmpty()) return 0;
        char c = n.charAt(0);
        return c >= 'a' && c <= 'z' ? c - 'a' + 1 : 0;
    }

    /**
     * Indeks aplikasi tujuan scrubber: huruf itu sendiri bila ada,
     * kalau tidak huruf berikutnya yang ada, terakhir huruf
     * sebelumnya. firstIndex[huruf] = indeks pertama di daftar
     * alfabet atau -1. Mengembalikan -1 bila daftar kosong.
     */
    static int scrubberTargetIndex(int[] firstIndex, int letter) {
        if (firstIndex == null) return -1;
        int from = Math.max(0, Math.min(firstIndex.length - 1, letter));
        for (int i = from; i < firstIndex.length; i++) {
            if (firstIndex[i] >= 0) return firstIndex[i];
        }
        for (int i = from - 1; i >= 0; i--) {
            if (firstIndex[i] >= 0) return firstIndex[i];
        }
        return -1;
    }

    static boolean isSubsequence(String q, String target) {
        int i = 0;
        for (int j = 0; j < target.length() && i < q.length(); j++) {
            if (target.charAt(j) == q.charAt(i)) i++;
        }
        return i == q.length();
    }

    /** Skor pencarian fallback Java (tanpa native Rust). */
    static int searchScoreFallback(String labelText, String pkgText,
            String key, String q, Map<String, Integer> counts,
            Set<String> pinned, Set<String> dock) {
        return searchScoreFallback(labelText, pkgText, key, q,
                counts, pinned, dock, false);
    }

    static int searchScoreFallback(String labelText, String pkgText,
            String key, String q, Map<String, Integer> counts,
            Set<String> pinned, Set<String> dock, boolean typo) {
        String label = normalizeSearchFallback(labelText);
        String pkg = normalizeSearchFallback(pkgText);
        String compact = label.replaceAll("[^a-z0-9]", "");
        int score = -1;
        if (label.equals(q)) score = 1000;
        else if (label.startsWith(q)) score = 900;
        else {
            for (String word : label.split("[^a-z0-9]+")) {
                if (word.startsWith(q)) { score = Math.max(score, 800); break; }
            }
            StringBuilder initials = new StringBuilder();
            for (String word : label.split("[^a-z0-9]+")) {
                if (!word.isEmpty()) initials.append(word.charAt(0));
            }
            if (initials.toString().startsWith(q)) score = Math.max(score, 750);
            if (label.contains(q)) score = Math.max(score, 650);
            if (compact.contains(q.replace(" ", ""))) score = Math.max(score, 600);
            if (q.length() >= 2 && isSubsequence(q.replace(" ", ""), compact)) {
                score = Math.max(score, 450);
            }
            if (pkg.contains(q)) score = Math.max(score, 350);
        }
        // Alias yang sering diketik.
        String[][] aliases = {
                {"wa", "whatsapp"}, {"ig", "instagram"}, {"tt", "tiktok"},
                {"yt", "youtube"}, {"fb", "facebook"}, {"tele", "telegram"},
                {"tele", "nagram"}, {"x", "twitter"}, {"browser", "fennec"},
                {"kamera", "camera"}, {"pengaturan", "settings"},
                {"galeri", "gallery"}, {"musik", "music"},
                {"file", "files"}, {"jam", "clock"}, {"kalender", "calendar"}};
        for (String[] a : aliases) {
            if (q.equals(a[0]) && (label.contains(a[1]) || pkg.contains(a[1]))) {
                score = Math.max(score, 850);
            }
        }
        if (score < 0 && typo) {
            score = SmartDrawerV33.typoScore(label, pkg, q);
        }
        if (score < 0) return -1;
        score += Math.min(60, counts.getOrDefault(key, 0) * 4);
        if (pinned.contains(key)) score += 25;
        if (dock.contains(key)) score += 20;
        return score;
    }


    // ---------- Pencarian pengaturan + kalender (Fase 3.1, v1.61) ----------

    /**
     * Katalog pintasan halaman Settings sistem: {id, label,
     * alias Indonesia/Inggris dipisah koma}. Id dipetakan ke
     * Settings.ACTION_* di DrawerController; baris hanya tampil
     * bila intent-nya resolve di ROM (dicek di background).
     */
    static final String[][] SETTINGS_SHORTCUTS = {
            {"bluetooth", "Bluetooth", "bluetooth,blutut"},
            {"wifi", "Wi-Fi", "wifi,wi-fi,wlan"},
            {"network", "Jaringan & internet",
                    "jaringan,network,internet,data seluler,"
                            + "mobile data,sim,kartu sim,hotspot,"
                            + "tethering,nirkabel,wireless"},
            {"datausage", "Penggunaan data",
                    "penggunaan data,data usage,kuota"},
            {"apn", "APN", "apn,access point"},
            {"battery", "Baterai & penghemat baterai",
                    "baterai,battery,penghemat baterai,"
                            + "battery saver,daya"},
            {"display", "Tampilan",
                    "tampilan,display,layar,screen,kecerahan,"
                            + "brightness,tema,theme,mode gelap,"
                            + "dark mode"},
            {"sound", "Suara",
                    "suara,sound,audio,volume,nada dering,"
                            + "ringtone,getar,vibration"},
            {"notifications", "Notifikasi",
                    "notifikasi,notification,notifications"},
            {"dnd", "Jangan ganggu",
                    "jangan ganggu,do not disturb,dnd,mode fokus"},
            {"apps", "Aplikasi",
                    "aplikasi,apps,applications,kelola aplikasi"},
            {"defaultapps", "Aplikasi bawaan",
                    "aplikasi bawaan,default apps,aplikasi default"},
            {"home", "Launcher bawaan",
                    "launcher bawaan,home app,aplikasi beranda"},
            {"storage", "Penyimpanan",
                    "penyimpanan,storage,memori internal,ruang"},
            {"location", "Lokasi", "lokasi,location,gps"},
            {"security", "Keamanan",
                    "keamanan,security,kunci layar,screen lock,"
                            + "pin,sandi,password,sidik jari,"
                            + "fingerprint,biometrik,biometric"},
            {"privacy", "Privasi & izin",
                    "privasi,privacy,izin,permissions,permission"},
            {"accessibility", "Aksesibilitas",
                    "aksesibilitas,accessibility"},
            {"language", "Bahasa", "bahasa,language,locale"},
            {"keyboard", "Keyboard",
                    "keyboard,papan ketik,input method"},
            {"datetime", "Tanggal & waktu",
                    "tanggal,date,tanggal dan waktu,zona waktu,"
                            + "timezone,time zone"},
            {"accounts", "Akun & sinkronisasi",
                    "akun,account,accounts,sinkronisasi,sync"},
            {"vpn", "VPN", "vpn"},
            {"nfc", "NFC", "nfc"},
            {"airplane", "Mode pesawat",
                    "mode pesawat,airplane,flight mode"},
            {"cast", "Cast", "cast,transmisi layar,screencast"},
            {"print", "Cetak", "print,cetak,printer"},
            {"developer", "Opsi pengembang",
                    "pengembang,developer,opsi pengembang,"
                            + "usb debugging,debugging"},
            {"about", "Tentang ponsel",
                    "tentang,about,perangkat,device info,"
                            + "versi android,android version"},
    };

    private static String compactSearch(String s) {
        return normalizeSearchFallback(s).replaceAll("[^a-z0-9]", "");
    }

    /**
     * Pintasan Settings yang cocok dengan query, terbaik dulu,
     * maks limit. Cocok persis/awalan alias menang atas sekadar
     * mengandung; "wi-fi"/"wi fi" sama dengan "wifi".
     */
    static List<String[]> settingsShortcutMatches(String rawQuery,
            int limit) {
        List<String[]> out = new ArrayList<>();
        String q = normalizeSearchFallback(rawQuery);
        String qc = compactSearch(rawQuery);
        if (qc.length() < 2 || limit <= 0) return out;
        List<int[]> scored = new ArrayList<>();
        for (int i = 0; i < SETTINGS_SHORTCUTS.length; i++) {
            String[] item = SETTINGS_SHORTCUTS[i];
            int score = -1;
            String label = normalizeSearchFallback(item[1]);
            if (label.equals(q)) score = 100;
            else if (label.startsWith(q)) score = 85;
            else if (label.contains(q)) score = 60;
            for (String alias : item[2].split(",")) {
                String a = alias.trim();
                String ac = compactSearch(a);
                if (ac.equals(qc)) score = Math.max(score, 100);
                else if (ac.startsWith(qc)) score = Math.max(score, 80);
                else if (qc.length() >= 3 && ac.contains(qc)) {
                    score = Math.max(score, 55);
                }
            }
            if (score >= 0) scored.add(new int[]{score, i});
        }
        scored.sort((a, b) -> a[0] != b[0]
                ? b[0] - a[0] : a[1] - b[1]);
        for (int[] sc : scored) {
            if (out.size() >= limit) break;
            out.add(SETTINGS_SHORTCUTS[sc[1]]);
        }
        return out;
    }

    static String smartSearchResult(String raw) {
        if (raw == null) return null;
        String q = raw.trim().toLowerCase(Locale.ROOT);
        if (q.length() < 3) return null;
        String converted = convertUnits(q);
        if (converted != null) return converted;
        if (!q.matches("[0-9+\\-*/x×÷%^()., ]+")) return null;
        if (!q.matches(".*[0-9].*") || !q.matches(".*[+\\-*/x×÷%^].*")) {
            return null;
        }
        try {
            String expr = q.replace(',', '.').replace('×', '*')
                    .replace('÷', '/').replace('x', '*').replace(" ", "");
            int[] pos = {0};
            double value = parseExpr(expr, pos);
            if (pos[0] != expr.length() || Double.isNaN(value)
                    || Double.isInfinite(value)) return null;
            return formatSmartNumber(value);
        } catch (Exception e) {
            return null;
        }
    }

    static String formatSmartNumber(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9 && Math.abs(v) < 1e15) {
            return String.format(Locale.US, "%,.0f", v).replace(',', '.');
        }
        String out = String.format(Locale.US, "%.6f", v);
        out = out.replaceAll("0+$", "").replaceAll("\\.$", "");
        return out.replace('.', ',');
    }

    private static double parseExpr(String s, int[] pos) {
        double v = parseTerm(s, pos);
        while (pos[0] < s.length()
                && (s.charAt(pos[0]) == '+' || s.charAt(pos[0]) == '-')) {
            char op = s.charAt(pos[0]++);
            double rhs = parseTerm(s, pos);
            v = op == '+' ? v + rhs : v - rhs;
        }
        return v;
    }

    private static double parseTerm(String s, int[] pos) {
        double v = parseFactor(s, pos);
        while (pos[0] < s.length()
                && (s.charAt(pos[0]) == '*' || s.charAt(pos[0]) == '/')) {
            char op = s.charAt(pos[0]++);
            double rhs = parseFactor(s, pos);
            v = op == '*' ? v * rhs : v / rhs;
        }
        return v;
    }

    private static double parseFactor(String s, int[] pos) {
        double v = parsePrimary(s, pos);
        if (pos[0] < s.length() && s.charAt(pos[0]) == '^') {
            pos[0]++;
            v = Math.pow(v, parseFactor(s, pos));
        }
        return v;
    }

    private static double parsePrimary(String s, int[] pos) {
        if (pos[0] >= s.length()) throw new IllegalArgumentException();
        char c = s.charAt(pos[0]);
        double v;
        if (c == '(') {
            pos[0]++;
            v = parseExpr(s, pos);
            if (pos[0] >= s.length() || s.charAt(pos[0]) != ')') {
                throw new IllegalArgumentException();
            }
            pos[0]++;
        } else if (c == '-') {
            pos[0]++;
            v = -parsePrimary(s, pos);
        } else if (c == '+') {
            pos[0]++;
            v = parsePrimary(s, pos);
        } else {
            int start = pos[0];
            while (pos[0] < s.length()
                    && (Character.isDigit(s.charAt(pos[0]))
                            || s.charAt(pos[0]) == '.')) pos[0]++;
            if (start == pos[0]) throw new IllegalArgumentException();
            v = Double.parseDouble(s.substring(start, pos[0]));
        }
        if (pos[0] < s.length() && s.charAt(pos[0]) == '%') {
            pos[0]++;
            v /= 100.0;
        }
        return v;
    }

    static String convertUnits(String q) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "^(-?[0-9]+(?:[.,][0-9]+)?)\\s*([a-z°/]+)\\s*"
                        + "(?:ke|to|->|=)\\s*([a-z°/]+)$").matcher(q);
        if (!m.matches()) return null;
        double value = Double.parseDouble(m.group(1).replace(',', '.'));
        String from = m.group(2), to = m.group(3);
        // Suhu khusus (bukan skala linear sederhana).
        if (isTempUnit(from) && isTempUnit(to)) {
            double celsius = from.startsWith("f") ? (value - 32) * 5.0 / 9.0
                    : from.startsWith("k") ? value - 273.15 : value;
            double out = to.startsWith("f") ? celsius * 9.0 / 5.0 + 32
                    : to.startsWith("k") ? celsius + 273.15 : celsius;
            return formatSmartNumber(out) + " " + to;
        }
        java.util.Map<String, Double> units = new java.util.HashMap<>();
        // Panjang (meter), berat (gram), data (byte), kecepatan (km/jam)
        units.put("mm", 0.001); units.put("cm", 0.01);
        units.put("m", 1.0); units.put("km", 1000.0);
        units.put("inci", 0.0254); units.put("inch", 0.0254);
        units.put("in", 0.0254); units.put("kaki", 0.3048);
        units.put("ft", 0.3048); units.put("yard", 0.9144);
        units.put("mil", 1609.344); units.put("mi", 1609.344);
        units.put("mg", 0.001); units.put("g", 1.0);
        units.put("kg", 1000.0); units.put("ton", 1_000_000.0);
        units.put("pon", 453.592); units.put("lb", 453.592);
        units.put("ons", 100.0);
        units.put("b", 1.0); units.put("kb", 1024.0);
        units.put("mb", 1024.0 * 1024); units.put("gb", 1024.0 * 1024 * 1024);
        units.put("tb", 1024.0 * 1024 * 1024 * 1024);
        units.put("kmh", 1.0); units.put("mph", 1.609344);
        // v3.3: volume, waktu, daya, luas sederhana.
        units.put("ml", 0.001); units.put("l", 1.0);
        units.put("liter", 1.0); units.put("galon", 3.785412);
        units.put("detik", 1.0); units.put("menit", 60.0);
        units.put("jam", 3600.0); units.put("hari", 86400.0);
        units.put("minggu", 604800.0);
        units.put("w", 1.0); units.put("watt", 1.0);
        units.put("kw", 1000.0); units.put("hp", 745.7);
        Double f = units.get(from), t = units.get(to);
        if (f == null || t == null) return null;
        // Hanya konversi dalam jenis yang sama (panjang/berat/
        // data/kecepatan); meter ke kg ditolak, bukan hasil ngawur.
        if (!unitGroup(from).equals(unitGroup(to))) return null;
        return formatSmartNumber(value * f / t) + " " + to;
    }

    private static String unitGroup(String u) {
        switch (u) {
            case "mm": case "cm": case "m": case "km": case "inci":
            case "inch": case "in": case "kaki": case "ft":
            case "yard": case "mil": case "mi":
                return "panjang";
            case "mg": case "g": case "kg": case "ton": case "pon":
            case "lb": case "ons":
                return "berat";
            case "b": case "kb": case "mb": case "gb": case "tb":
                return "data";
            case "kmh": case "mph":
                return "kecepatan";
            case "ml": case "l": case "liter": case "galon":
                return "volume";
            case "detik": case "menit": case "jam": case "hari":
            case "minggu":
                return "waktu";
            case "w": case "watt": case "kw": case "hp":
                return "daya";
            default:
                return "?";
        }
    }

    private static boolean isTempUnit(String u) {
        return u.equals("c") || u.equals("°c") || u.equals("f")
                || u.equals("°f") || u.equals("k");
    }


    /**
     * Target copot massal (T.3, v1.66): paket unik urut pilihan,
     * aplikasi sistem dan paket sendiri dilewati karena tidak
     * bisa/tidak boleh dicopot dari launcher.
     */
    static List<String> bulkUninstallTargets(List<String> pkgs,
            Set<String> systemPkgs, String ownPkg) {
        List<String> out = new ArrayList<>();
        if (pkgs == null) return out;
        for (String pkg : pkgs) {
            if (pkg == null || pkg.isEmpty() || out.contains(pkg)) {
                continue;
            }
            if (systemPkgs != null && systemPkgs.contains(pkg)) {
                continue;
            }
            if (pkg.equals(ownPkg)) continue;
            out.add(pkg);
        }
        return out;
    }

    /**
     * Dock efektif (logika murni dari MainActivity): mulai dari
     * pin manual yang hadir, lalu aplikasi tersering yang belum
     * di dock menggantikan ikon paling jarang dipakai hanya bila
     * hitungannya benar-benar lebih tinggi (tidak churn saat
     * seri). Pin manual tidak ditimpa di prefs, jadi mematikan
     * dock otomatis mengembalikan dock manual persis semula.
     */
    static List<String> effectiveDock(List<String> manual,
            Set<String> present, Set<String> hidden, int dockMax,
            boolean dockAuto, List<String> frequent,
            Map<String, Integer> counts, Set<String> installed) {
        List<String> dock = new ArrayList<>();
        for (String pkg : manual) {
            if (present.contains(pkg) && !hidden.contains(pkg)
                    && !dock.contains(pkg)) dock.add(pkg);
            if (dock.size() >= dockMax) break;
        }
        if (!dockAuto) return dock;
        for (String cand : frequent) {
            if (dock.contains(cand) || hidden.contains(cand)
                    || !installed.contains(cand)) continue;
            int candCount = counts.getOrDefault(cand, 0);
            if (dock.size() < dockMax) {
                dock.add(cand);
                continue;
            }
            int leastIdx = -1;
            int leastCount = Integer.MAX_VALUE;
            for (int i = 0; i < dock.size(); i++) {
                // Folder yang di-pin manual tidak boleh ditimpa
                // dock otomatis (Fase 2.3): hanya slot aplikasi
                // yang boleh digantikan aplikasi tersering.
                if (isFolderToken(dock.get(i))) continue;
                int c = counts.getOrDefault(dock.get(i), 0);
                if (c <= leastCount) {
                    leastCount = c;
                    leastIdx = i;
                }
            }
            if (leastIdx >= 0 && candCount > leastCount) {
                dock.set(leastIdx, cand);
            }
        }
        return dock;
    }
}
