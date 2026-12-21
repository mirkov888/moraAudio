package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;

/** Gestur per ikon (Fase 2.4, v1.59). */
public class IconGestureTest {

    @Test public void validasiAksiDanKunci() {
        assertTrue(CoreLogic.validIconGestureAction("none"));
        assertTrue(CoreLogic.validIconGestureAction("launcher:search"));
        assertTrue(CoreLogic.validIconGestureAction(
                "launcher:notifications"));
        assertTrue(CoreLogic.validIconGestureAction("launcher:stats"));
        assertTrue(CoreLogic.validIconGestureAction(
                "app:org.telegram.messenger/"
                        + "org.telegram.messenger.DefaultIcon#0"));
        assertTrue(CoreLogic.validIconGestureAction("folder:f123"));
        assertTrue(CoreLogic.validIconGestureAction(
                "shortcut:com.whatsapp:Y2hhdF8xMjM:Q2hhdCBJYnU"));
        assertFalse(CoreLogic.validIconGestureAction("evil"));
        assertFalse(CoreLogic.validIconGestureAction("launcher:sleep"));
        assertFalse(CoreLogic.validIconGestureAction("app:bad-pkg!"));
        assertFalse(CoreLogic.validIconGestureAction("folder:"));
        assertFalse(CoreLogic.validIconGestureAction(
                "shortcut:com.whatsapp:!!!:Q2hhdA"));
        assertFalse(CoreLogic.validIconGestureAction(null));
        assertTrue(CoreLogic.validIconGestureKey("folder_f1"));
        // Token folder rusak tidak lolos sebagai nama paket.
        assertFalse(CoreLogic.validIconGestureKey("folder_"));
        assertFalse(CoreLogic.validIconGestureKey(
                "folder_123456789012345678901234567890123"));
        assertFalse(CoreLogic.validIconGestureAction(
                "app:folder_f1"));
        assertTrue(CoreLogic.validIconGestureKey(
                "com.whatsapp/com.whatsapp.Main#0"));
        assertFalse(CoreLogic.validIconGestureKey("folder_bad-id"));
    }

    @Test public void backupValidDanRusak() {
        String valid = "com.whatsapp/com.whatsapp.Main#0"
                + "|shortcut:com.whatsapp:Y2hhdF8xMjM:Q2hhdCBJYnU"
                + "|launcher:stats"
                + ";folder_f1|app:org.telegram.messenger|folder:f2";
        assertEquals(valid, CoreLogic.validateBackupString(
                "iconGestures", valid));
        assertEquals("", CoreLogic.validateBackupString(
                "iconGestures", ""));
        // Dua-duanya none, aksi asing, kunci dobel, record
        // kurang field: seluruh backup ditolak.
        assertNull(CoreLogic.validateBackupString("iconGestures",
                "com.whatsapp|none|none"));
        assertNull(CoreLogic.validateBackupString("iconGestures",
                "com.whatsapp|evil|none"));
        assertNull(CoreLogic.validateBackupString("iconGestures",
                "com.whatsapp|launcher:search|none"
                        + ";com.whatsapp|none|launcher:stats"));
        assertNull(CoreLogic.validateBackupString("iconGestures",
                "com.whatsapp|launcher:search"));
    }

    @Test public void parseEncodeRoundTrip() {
        Map<String, CoreLogic.IconGesture> map =
                new LinkedHashMap<>();
        map.put("com.whatsapp/com.whatsapp.Main#0",
                new CoreLogic.IconGesture(
                        "com.whatsapp/com.whatsapp.Main#0",
                        "launcher:search", "none"));
        map.put("folder_f1", new CoreLogic.IconGesture(
                "folder_f1", "none", "folder:f2"));
        // Record kosong tidak pernah ditulis.
        map.put("com.example", new CoreLogic.IconGesture(
                "com.example", "none", "none"));
        String encoded = CoreLogic.encodeIconGestures(map);
        Map<String, CoreLogic.IconGesture> parsed =
                CoreLogic.parseIconGestures(encoded);
        assertEquals(2, parsed.size());
        assertEquals("launcher:search",
                parsed.get("com.whatsapp/com.whatsapp.Main#0").up);
        assertEquals("folder:f2", parsed.get("folder_f1").down);
        assertEquals(encoded,
                CoreLogic.validateIconGestures(encoded));
        // Parse prefs rusak: record buruk dilewati, bukan crash.
        assertEquals(1, CoreLogic.parseIconGestures(
                "rusak;folder_f1|launcher:stats|none").size());
        assertTrue(CoreLogic.parseIconGestures(null).isEmpty());
    }

    @Test public void arahDanLepasKepemilikan() {
        // Ambang 36 + dominan vertikal 1.15x.
        assertEquals(-1, CoreLogic.iconGestureDirection(4f, -60f, 36f));
        assertEquals(1, CoreLogic.iconGestureDirection(4f, 60f, 36f));
        assertEquals(0, CoreLogic.iconGestureDirection(60f, -60f, 36f));
        assertEquals(0, CoreLogic.iconGestureDirection(0f, -36f, 36f));
        // Menyamping jelas lepas ke gestur halaman.
        assertTrue(CoreLogic.iconGestureRelease(
                40f, 10f, 24f, true, true));
        // Arah tanpa aksi lepas ke drawer/notifikasi.
        assertTrue(CoreLogic.iconGestureRelease(
                0f, -40f, 24f, false, true));
        assertTrue(CoreLogic.iconGestureRelease(
                0f, 40f, 24f, true, false));
        // Arah beraksi tetap milik ikon sampai ambang.
        assertFalse(CoreLogic.iconGestureRelease(
                0f, -30f, 24f, true, false));
        assertFalse(CoreLogic.iconGestureRelease(
                10f, 30f, 24f, false, true));
    }
}
