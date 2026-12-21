package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

/** Pencarian pengaturan + kalender (Fase 3.1, v1.61). */
public class SettingsCalendarSearchTest {

    private static String firstId(String q) {
        List<String[]> out = CoreLogic.settingsShortcutMatches(q, 3);
        return out.isEmpty() ? null : out.get(0)[0];
    }

    @Test public void aliasIndonesiaInggris() {
        assertEquals("bluetooth", firstId("bluetooth"));
        assertEquals("wifi", firstId("wifi"));
        assertEquals("wifi", firstId("wi-fi"));
        assertEquals("wifi", firstId("wi fi"));
        assertEquals("battery", firstId("baterai"));
        assertEquals("battery", firstId("battery"));
        assertEquals("display", firstId("tampilan"));
        assertEquals("display", firstId("kecerahan"));
        assertEquals("sound", firstId("suara"));
        assertEquals("notifications", firstId("notifikasi"));
        assertEquals("storage", firstId("penyimpanan"));
        assertEquals("location", firstId("gps"));
        assertEquals("security", firstId("sidik jari"));
        assertEquals("privacy", firstId("izin"));
        assertEquals("language", firstId("bahasa"));
        assertEquals("airplane", firstId("mode pesawat"));
        assertEquals("developer", firstId("usb debugging"));
        assertEquals("about", firstId("tentang"));
    }

    @Test public void batasDanQueryRusak() {
        assertTrue(CoreLogic.settingsShortcutMatches("", 3).isEmpty());
        assertTrue(CoreLogic.settingsShortcutMatches("b", 3).isEmpty());
        assertTrue(CoreLogic.settingsShortcutMatches(null, 3).isEmpty());
        assertTrue(CoreLogic.settingsShortcutMatches(
                "xyzzytidakada", 3).isEmpty());
        assertTrue(CoreLogic.settingsShortcutMatches(
                "bluetooth", 0).isEmpty());
        // Maksimal 3 hasil walau banyak yang mengandung "a".
        assertTrue(CoreLogic.settingsShortcutMatches("an", 3)
                .size() <= 3);
    }

    @Test public void backupToggleBaru() {
        boolean settings = false;
        boolean calendar = true;
        for (String[] spec : CoreLogic.BACKUP_KEYS) {
            if (spec[0].equals("searchSettings")) {
                settings = true;
                assertEquals("b", spec[1]);
                assertEquals("true", spec[2]);
            }
            if (spec[0].equals("searchCalendar")) {
                calendar = false;
                assertEquals("b", spec[1]);
                // Default mati: izin kalender hanya diminta
                // saat pengguna menghidupkan toggle.
                assertEquals("false", spec[2]);
            }
        }
        assertTrue(settings);
        assertFalse(calendar);
        CoreLogic.BackupParse parsed = CoreLogic.parseBackup(
                "# Mora Launcher backup\n"
                        + "searchSettings=b:false\n"
                        + "searchCalendar=b:true\n");
        assertNull(parsed.error);
        assertEquals(Boolean.FALSE, parsed.parsed.get("searchSettings"));
        assertEquals(Boolean.TRUE, parsed.parsed.get("searchCalendar"));
        // Backup lama tanpa kunci baru tetap bisa direstore.
        CoreLogic.BackupParse old = CoreLogic.parseBackup(
                "# Mora Launcher backup\ncols=i:5\n");
        assertNull(old.error);
        assertEquals(5, old.parsed.get("cols"));
    }
}
