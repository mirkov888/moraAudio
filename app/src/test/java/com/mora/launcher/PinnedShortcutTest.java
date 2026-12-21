package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** Shortcut terpin di beranda (Fase 1.3, v1.52). */
public class PinnedShortcutTest {

    @Test
    public void encodeParseRoundTrip() {
        List<CoreLogic.PinnedShortcut> list = new ArrayList<>();
        // Id + label bebas: spasi, simbol pemisah, Unicode aman.
        list.add(new CoreLogic.PinnedShortcut("s1", "com.whatsapp",
                "chat|ibu;1", "Chat | Ibu; é", 0));
        list.add(new CoreLogic.PinnedShortcut("s2",
                "com.example.camera", "selfie", "Kamera selfie", 1));
        String encoded = CoreLogic.encodePinnedShortcuts(list);
        assertEquals(encoded,
                CoreLogic.validatePinnedShortcuts(encoded));
        List<CoreLogic.PinnedShortcut> back =
                CoreLogic.parsePinnedShortcuts(encoded);
        assertEquals(2, back.size());
        assertEquals("chat|ibu;1", back.get(0).shortcutId);
        assertEquals("Chat | Ibu; é", back.get(0).label);
        assertEquals(0, back.get(0).page);
        assertEquals("shortcut_s1", back.get(0).posKey());
        assertEquals(1, back.get(1).page);
        // Posisi shortcut valid di homePos (token shortcut_<id>).
        assertTrue(CoreLogic.validateBackupString("homePos",
                "shortcut_s1=10:20") != null);
        // Backup penuh dengan kunci baru lolos parse.
        CoreLogic.BackupParse parsed = CoreLogic.parseBackup(
                "# Mora Launcher backup\npinnedShortcuts=s:"
                        + encoded + "\n");
        assertNull(parsed.error);
        assertEquals(encoded, parsed.parsed.get("pinnedShortcuts"));
    }

    @Test
    public void emptyAndSanitize() {
        assertEquals("", CoreLogic.encodePinnedShortcuts(null));
        assertEquals("", CoreLogic.validatePinnedShortcuts(""));
        assertTrue(CoreLogic.parsePinnedShortcuts(null).isEmpty());
        assertTrue(CoreLogic.parsePinnedShortcuts("rusak").isEmpty());
        assertEquals("Chat Ibu",
                CoreLogic.sanitizeShortcutLabel("  Chat\n\t Ibu  "));
        assertEquals("", CoreLogic.sanitizeShortcutLabel(null));
        assertEquals(80, CoreLogic.sanitizeShortcutLabel(
                "1234567890123456789012345678901234567890"
                        + "1234567890123456789012345678901234567890XYZ")
                .length());
        // Dobel pkg+id tidak ditulis dua kali.
        List<CoreLogic.PinnedShortcut> list = new ArrayList<>();
        list.add(new CoreLogic.PinnedShortcut("s1", "com.whatsapp",
                "chat_123", "Chat Ibu", 0));
        list.add(new CoreLogic.PinnedShortcut("s2", "com.whatsapp",
                "chat_123", "Chat Ibu", 1));
        assertEquals(1, CoreLogic.parsePinnedShortcuts(
                CoreLogic.encodePinnedShortcuts(list)).size());
    }

    @Test
    public void validationRejectsBad() {
        String ok = "s1|com.whatsapp|Y2hhdF8xMjM|Q2hhdCBJYnU|0";
        assertEquals(ok, CoreLogic.validatePinnedShortcuts(ok));
        // Dobel id lokal dan dobel pkg+shortcut.
        assertNull(CoreLogic.validatePinnedShortcuts(ok + ";" + ok));
        assertNull(CoreLogic.validatePinnedShortcuts(ok
                + ";s2|com.whatsapp|Y2hhdF8xMjM|Q2hhdCBJYnU|1"));
        // Halaman, paket, base64, label kosong rusak.
        assertNull(CoreLogic.validatePinnedShortcuts(
                "s1|com.whatsapp|Y2hhdF8xMjM|Q2hhdCBJYnU|8"));
        assertNull(CoreLogic.validatePinnedShortcuts(
                "s1|bad-pkg!|Y2hhdF8xMjM|Q2hhdCBJYnU|0"));
        assertNull(CoreLogic.validatePinnedShortcuts(
                "s1|com.whatsapp|!!!|Q2hhdCBJYnU|0"));
        assertNull(CoreLogic.validatePinnedShortcuts(
                "s1|com.whatsapp|Y2hhdF8xMjM||0"));
        assertNull(CoreLogic.validatePinnedShortcuts(
                "s1|com.whatsapp|Y2hhdF8xMjM|Q2hhdCBJYnU"));
        // Parse melewati record rusak, yang valid tetap masuk.
        assertEquals(1, CoreLogic.parsePinnedShortcuts(
                "rusak;" + ok).size());
    }

    @Test
    public void encodeLabelKosongTetapValidUntukBackup() {
        // Label/id whitespace-only: field label tidak boleh
        // kosong, validator backup menolak label kosong.
        List<CoreLogic.PinnedShortcut> list = new ArrayList<>();
        list.add(new CoreLogic.PinnedShortcut("s9", "com.example",
                "   ", "  ", 0));
        String encoded = CoreLogic.encodePinnedShortcuts(list);
        assertEquals(encoded,
                CoreLogic.validatePinnedShortcuts(encoded));
        assertEquals("Shortcut",
                CoreLogic.parsePinnedShortcuts(encoded).get(0).label);
        // Id berisi karakter kontrol dibuang dari encode.
        list.clear();
        list.add(new CoreLogic.PinnedShortcut("s10", "com.example",
                "a\nb", "Label", 0));
        assertEquals("", CoreLogic.encodePinnedShortcuts(list));
    }
}
