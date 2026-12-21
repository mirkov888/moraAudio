package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** T.2 penanda aplikasi baru + App Bubbles (v1.65). */
public class NewAppBubbleTest {

    private static final long NOW = 1_800_000_000_000L;
    private static final long DAY = 24L * 60L * 60L * 1000L;

    @Test public void newAppWindow() {
        assertTrue(CoreLogic.isNewApp(NOW - DAY, NOW, false, 0));
        assertTrue(CoreLogic.isNewApp(
                NOW - CoreLogic.NEW_APP_WINDOW_MS + 1, NOW, false, 0));
        // Tepat 3 hari: sudah bukan baru.
        assertFalse(CoreLogic.isNewApp(
                NOW - CoreLogic.NEW_APP_WINDOW_MS, NOW, false, 0));
        assertFalse(CoreLogic.isNewApp(NOW - 4 * DAY, NOW, false, 0));
    }

    @Test public void newAppSeenOrLaunched() {
        assertFalse(CoreLogic.isNewApp(NOW - DAY, NOW, true, 0));
        assertFalse(CoreLogic.isNewApp(NOW - DAY, NOW, false, 1));
    }

    @Test public void newAppUnknownOrFuture() {
        assertFalse(CoreLogic.isNewApp(0L, NOW, false, 0));
        assertFalse(CoreLogic.isNewApp(NOW + DAY, NOW, false, 0));
    }

    @Test public void bubbleScriptFreeformVerified() {
        String s = CoreLogic.bubbleLaunchScript(
                "com.whatsapp", "com.whatsapp.Main");
        assertNotNull(s);
        assertTrue(s.contains("enable_freeform_support 1"));
        assertTrue(s.contains("force_resizable_activities 1"));
        assertTrue(s.contains("--windowingMode 5"));
        assertTrue(s.contains("'com.whatsapp/com.whatsapp.Main'"));
        // v1.76 jalur cepat: tanpa polling dumpsys/sleep.
        assertTrue(s.contains("__BUBBLE__=started"));
        assertFalse(s.contains("dumpsys"));
        assertFalse(s.contains("sleep"));
        String fast = CoreLogic.bubbleLaunchScript(
                "com.whatsapp", "com.whatsapp.Main", false);
        assertFalse(fast.contains("settings put"));
    }

    @Test public void bubbleScriptRejectsInjection() {
        assertNull(CoreLogic.bubbleLaunchScript(
                "com.x;reboot", "com.x.Main"));
        assertNull(CoreLogic.bubbleLaunchScript(
                "com.x", "com.x.Main';reboot;'"));
        assertNull(CoreLogic.bubbleLaunchScript(null, "com.x.Main"));
        assertNull(CoreLogic.bubbleLaunchScript("com.x", null));
    }

    @Test public void backupNewKeys() {
        String in = "# Mora Launcher backup\n"
                + "newAppDot=b:false\n"
                + "newAppSeen=s:com.whatsapp,org.telegram.messenger\n"
                + "appBubbles=b:true\n";
        CoreLogic.BackupParse r = CoreLogic.parseBackup(in);
        assertNull(r.error);
        assertEquals(Boolean.FALSE, r.parsed.get("newAppDot"));
        assertEquals("com.whatsapp,org.telegram.messenger",
                r.parsed.get("newAppSeen"));
        assertEquals(Boolean.TRUE, r.parsed.get("appBubbles"));
        // Backup lama tanpa kunci baru tetap restore.
        assertNull(CoreLogic.parseBackup(
                "# Mora Launcher backup\nhiddenLock=b:true\n").error);
        // Tipe/token rusak ditolak.
        assertNotNull(CoreLogic.parseBackup(
                "# Mora Launcher backup\nnewAppDot=i:1\n").error);
        assertNotNull(CoreLogic.parseBackup(
                "# Mora Launcher backup\nnewAppSeen=s:com.x;reboot\n")
                .error);
        assertEquals("freeform", CoreLogic.profileMarker(
                "__BUBBLE__=freeform\n", "BUBBLE"));
    }

    @Test public void bubbleTaskParseAndScripts() {
        String dump = "  topResumedActivity=ActivityRecord{abc "
                + "u0 com.whatsapp/.Main t42}\n"
                + "  * Task{def #42 type=standard "
                + "A=1000:com.whatsapp mode=freeform}\n"
                + "    mBounds=Rect(100, 200 - 900, 1600)\n"
                + "    visible=true\n";
        int[] t = CoreLogic.parseBubbleTask(dump, "com.whatsapp");
        assertNotNull(t);
        assertEquals(42, t[0]);
        assertEquals(100, t[1]); assertEquals(200, t[2]);
        assertEquals(900, t[3]); assertEquals(1600, t[4]);
        assertEquals(1, t[5]);
        // Sesudah minimize: task tetap ada, visible=false.
        int[] min = CoreLogic.parseBubbleTask(
                dump.replace("visible=true", "visible=false")
                        .replace("com.whatsapp/.Main",
                                "com.mora.launcher/.MainActivity"),
                "com.whatsapp");
        assertNotNull(min);
        assertEquals(0, min[5]);
        // Fullscreen sentinel + tidak ada task.
        int[] fs = CoreLogic.parseBubbleTask(
                "topResumedActivity=ActivityRecord{x "
                        + "com.whatsapp/.Main}\n", "com.whatsapp");
        assertNotNull(fs);
        assertEquals(-1, fs[0]); assertEquals(1, fs[5]);
        assertNull(CoreLogic.parseBubbleTask("", "com.whatsapp"));
        assertNull(CoreLogic.parseBubbleTask(dump, "com.other"));
        // Script geser + minimize + anti injeksi.
        assertEquals("am task resize 42 10 20 810 1420 2>&1",
                CoreLogic.bubbleResizeScript(42, 10, 20, 810, 1420));
        assertNull(CoreLogic.bubbleResizeScript(0, 0, 0, 10, 10));
        assertNull(CoreLogic.bubbleResizeScript(42, 10, 10, 10, 20));
        // v1.78 minimize per-task TANPA HOME, percobaan
        // berurutan + verifikasi ketat di luar layar.
        String minS = CoreLogic.bubbleMinimizeAttemptScript(
                "com.whatsapp", 42, 0, 1080, 2400,
                100, 200, 900, 1600);
        assertNotNull(minS);
        assertTrue(minS.contains(
                "cmd activity task move-to-back 42"));
        assertFalse(minS.contains("keyevent"));
        assertTrue(CoreLogic.bubbleMinimizeAttemptScript(
                "com.whatsapp", 42, 3, 1080, 2400,
                100, 200, 900, 1600).contains(
                "am task resize 42 1080 200 1880 1600"));
        assertTrue(CoreLogic.bubbleMinimizeAttemptScript(
                "com.whatsapp", 42, 2, 1080, 2400,
                100, 200, 900, 1600).contains(
                "am task resize 42 1079 2399 1080 2400"));
        assertNull(CoreLogic.bubbleMinimizeAttemptScript(
                "com.x;reboot", 42, 0, 1080, 2400,
                0, 0, 800, 1400));
        assertNull(CoreLogic.bubbleMinimizeAttemptScript(
                "com.whatsapp", 42, 8, 1080, 2400,
                0, 0, 800, 1400));
        assertTrue(CoreLogic.bubbleBoundsHidden(
                new int[]{42, 1080, 200, 1880, 1600},
                1080, 2400));
        assertTrue(CoreLogic.bubbleBoundsHidden(
                new int[]{42, -800, 200, 0, 1600},
                1080, 2400));
        // Bergeser ke kanan tapi masih terlihat sebagian:
        // BUKAN tersembunyi (bug screenshot user).
        assertFalse(CoreLogic.bubbleBoundsHidden(
                new int[]{42, 900, 200, 1700, 1600},
                1080, 2400));
        assertFalse(CoreLogic.bubbleBoundsHidden(
                new int[]{42, 1079, 200, 1080, 201},
                1080, 2400));
        assertTrue(CoreLogic.bubbleBoundsHidden(
                new int[]{42, 1079, 2399, 1080, 2400},
                1080, 2400));
        assertTrue(CoreLogic.bubbleBoundsHidden(
                new int[]{42, 100, 200, 900, 1600, 0, 0},
                1080, 2400));
        // Query task satu dumpsys saja.
        String q = CoreLogic.bubbleTaskScript("com.whatsapp");
        assertEquals(q.indexOf("dumpsys"),
                q.lastIndexOf("dumpsys"));
        assertNull(CoreLogic.bubbleTaskScript(null));
    }

    @Test public void drawerHeaderContinuous() {
        // header 500, padding 500, pitch 280, 4 kolom.
        assertEquals(0f, CoreLogic.drawerHeaderTranslation(
                0, 4, 500, 500, 280, 500), 0.01f);
        assertEquals(-100f, CoreLogic.drawerHeaderTranslation(
                0, 4, 400, 500, 280, 500), 0.01f);
        // Baris kedua mulai: kontinu, bukan lompat -500.
        assertEquals(-280f, CoreLogic.drawerHeaderTranslation(
                4, 4, 500, 500, 280, 500), 0.01f);
        assertEquals(-380f, CoreLogic.drawerHeaderTranslation(
                4, 4, 400, 500, 280, 500), 0.01f);
        // Lewat seluruh header: mentok -500.
        assertEquals(-500f, CoreLogic.drawerHeaderTranslation(
                8, 4, 500, 500, 280, 500), 0.01f);
        assertEquals(0f, CoreLogic.drawerHeaderTranslation(
                0, 4, 600, 500, 280, 500), 0.01f);
    }

    @Test public void bubbleChildVisibleNotHidden() {
        // visible=false milik activity anak, panel tampil.
        String dump = "  topResumedActivity=ActivityRecord{x "
                + "u0 com.whatsapp/.Main t42}\n"
                + "  * Task{def #42 A=1000:com.whatsapp "
                + "mode=freeform}\n"
                + "    mBounds=Rect(100, 200 - 900, 1600)\n"
                + "    * Hist #0: ActivityRecord{y "
                + "com.whatsapp/.Main}\n"
                + "      visible=false\n";
        int[] t = CoreLogic.parseBubbleTask(dump, "com.whatsapp");
        assertNotNull(t);
        assertEquals(1, t[5]);
        assertEquals(-1, t[6]);
        assertFalse(CoreLogic.bubbleBoundsHidden(t, 1080, 2400));
        // visible=false level Task + bukan topResumed: sah.
        String min = dump.replace("com.whatsapp/.Main t42",
                "com.mora.launcher/.MainActivity t7")
                .replace("      visible=false",
                        "    visible=false");
        int[] m = CoreLogic.parseBubbleTask(min, "com.whatsapp");
        assertNotNull(m);
        assertEquals(0, m[6]);
        assertTrue(CoreLogic.bubbleBoundsHidden(m, 1080, 2400));
    }
}
