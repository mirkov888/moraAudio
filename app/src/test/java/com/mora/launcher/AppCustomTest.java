package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

/** Kustomisasi per aplikasi (Fase 1.2, v1.51): encode/parse/validasi. */
public class AppCustomTest {

    @Test
    public void encodeParseRoundTrip() {
        Map<String, CoreLogic.AppCustom> map = new LinkedHashMap<>();
        // Label bebas: spasi, simbol pemisah, dan Unicode aman.
        map.put("com.whatsapp/com.whatsapp.Main#0",
                new CoreLogic.AppCustom(
                        "com.whatsapp/com.whatsapp.Main#0",
                        "mono", "Chat | Ku; é", ""));
        map.put("org.mozilla.fennec_fdroid/org.mozilla.fennec_fdroid.App#0",
                new CoreLogic.AppCustom(
                        "org.mozilla.fennec_fdroid/org.mozilla.fennec_fdroid.App#0",
                        "pack", "", "com.example.iconpack"));
        map.put("com.example/com.example.Main#0",
                new CoreLogic.AppCustom("com.example/com.example.Main#0",
                        "gallery", "", ""));
        String encoded = CoreLogic.encodeAppCustom(map);
        assertEquals(encoded, CoreLogic.validateAppCustom(encoded));
        Map<String, CoreLogic.AppCustom> back =
                CoreLogic.parseAppCustom(encoded);
        assertEquals(3, back.size());
        assertEquals("Chat | Ku; é",
                back.get("com.whatsapp/com.whatsapp.Main#0").label);
        assertEquals("mono",
                back.get("com.whatsapp/com.whatsapp.Main#0").source);
        assertEquals("com.example.iconpack", back.get(
                "org.mozilla.fennec_fdroid/org.mozilla.fennec_fdroid.App#0").pack);
        assertEquals("gallery",
                back.get("com.example/com.example.Main#0").source);
    }

    @Test
    public void emptyAndSanitize() {
        assertEquals("", CoreLogic.encodeAppCustom(null));
        assertEquals("", CoreLogic.validateAppCustom(""));
        assertTrue(CoreLogic.parseAppCustom(null).isEmpty());
        assertTrue(CoreLogic.parseAppCustom("rusak").isEmpty());
        assertEquals("Nama Rapi",
                CoreLogic.sanitizeCustomLabel("  Nama\n\t Rapi  "));
        assertEquals("", CoreLogic.sanitizeCustomLabel(null));
        assertEquals(40, CoreLogic.sanitizeCustomLabel(
                "1234567890123456789012345678901234567890XYZ").length());
        // Record kosong tidak ditulis.
        Map<String, CoreLogic.AppCustom> map = new LinkedHashMap<>();
        map.put("com.example/com.example.Main#0",
                new CoreLogic.AppCustom("com.example/com.example.Main#0",
                        "", "", ""));
        assertEquals("", CoreLogic.encodeAppCustom(map));
    }

    @Test
    public void validationRejectsBad() {
        String key = "com.example/com.example.Main#0";
        assertNull(CoreLogic.validateAppCustom(key + "|evil||"));
        assertNull(CoreLogic.validateAppCustom(key + "|pack||bad-pkg!"));
        assertNull(CoreLogic.validateAppCustom(key + "|pack||"));
        assertNull(CoreLogic.validateAppCustom(key + "|mono||com.example.pack"));
        assertNull(CoreLogic.validateAppCustom(key + "|mono|!!!|"));
        assertNull(CoreLogic.validateAppCustom(key + "|||"));
        assertNull(CoreLogic.validateAppCustom(
                key + "|mono||;" + key + "|orig||"));
        assertNull(CoreLogic.validateAppCustom("bad-pkg!|mono||"));
        // Label saja (source kosong = ikut tema global) valid.
        assertTrue(CoreLogic.validateAppCustom(
                key + "||Q2hhdCBLdQ|") != null);
        assertEquals("Chat Ku", CoreLogic.decodeCustomLabel("Q2hhdCBLdQ"));
        assertNull(CoreLogic.decodeCustomLabel("Q"));
        assertNull(CoreLogic.decodeCustomLabel("a b"));
    }

    @Test
    public void whitespaceLabelDanEmoji() {
        // Label whitespace hasil restore tidak ditulis ulang jadi
        // record kosong yang ditolak validator sendiri.
        Map<String, CoreLogic.AppCustom> map = new LinkedHashMap<>();
        map.put("com.example/com.example.Main#0",
                new CoreLogic.AppCustom("com.example/com.example.Main#0",
                        "", "   ", ""));
        assertEquals("", CoreLogic.encodeAppCustom(map));
        // Batas label dihitung code point, sama dengan Rust:
        // 21 emoji (42 unit UTF-16) tetap sah.
        StringBuilder emoji = new StringBuilder();
        for (int i = 0; i < 21; i++) emoji.append("\uD83D\uDE00");
        String encoded = CoreLogic.encodeText(emoji.toString());
        assertEquals(emoji.toString(),
                CoreLogic.decodeCustomLabel(encoded));
    }

    @Test
    public void backupKey() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(
                "# Mora Launcher backup\n"
                        + "appCustom=s:com.whatsapp/com.whatsapp.Main#0"
                        + "|mono|Q2hhdCBLdQ|\n");
        assertEquals(null, r.error);
        assertTrue(String.valueOf(r.parsed.get("appCustom"))
                .contains("com.whatsapp"));
        // Backup lama tanpa appCustom tetap bisa direstore.
        assertEquals(null, CoreLogic.parseBackup(
                "# Mora Launcher backup\ncols=i:5\n").error);
        assertTrue(CoreLogic.parseBackup(
                "# Mora Launcher backup\nappCustom=s:rusak\n").error != null);
    }
}
