package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Collections;

import org.junit.Test;

/** v3.3 pencarian typo, konversi, badge, folder preview. */
public class SmartDrawerV33Test {

    private static int score(String label, String pkg, String q,
            boolean typo) {
        return CoreLogic.searchScoreFallback(label, pkg,
                pkg + "/.Main#0", q, Collections.emptyMap(),
                Collections.emptySet(), Collections.emptySet(), typo);
    }

    @Test public void typoHanyaSaatToggleNyala() {
        assertEquals(-1, score("WhatsApp", "com.whatsapp",
                "whatxapp", false));
        assertTrue(score("WhatsApp", "com.whatsapp",
                "whatxapp", true) > 0);
        assertTrue(score("WhatsApp", "com.whatsapp",
                "whtasapp", true) > 0);
        assertTrue(score("Telegram", "org.telegram.messenger",
                "telegarm", true) > 0);
        assertEquals(-1, score("WhatsApp", "com.whatsapp",
                "xyzabc", true));
        // Skor biasa tetap menang atas typo.
        assertEquals(1000, score("WhatsApp", "com.whatsapp",
                "whatsapp", true));
    }

    @Test public void konversiBaru() {
        assertEquals("1.500 ml",
                CoreLogic.smartSearchResult("1,5 liter ke ml"));
        assertEquals("120 menit",
                CoreLogic.smartSearchResult("2 jam ke menit"));
        assertEquals("2 kw",
                CoreLogic.smartSearchResult("2000 watt ke kw"));
        assertNull(CoreLogic.smartSearchResult("2 jam ke liter"));
    }

    @Test public void badgeDanFolder() {
        assertEquals("99+", SmartDrawerV33.badgeLabel(120, 0));
        assertEquals("", SmartDrawerV33.badgeLabel(120, 1));
        assertEquals("", SmartDrawerV33.badgeLabel(120, 2));
        assertEquals("7", SmartDrawerV33.badgeLabel(7, 3));
        assertEquals(16, SmartDrawerV33.badgeHeightDp(3));
        assertTrue(SmartDrawerV33.folderCornerFraction(7) > 0.4f);
    }

    @Test public void backupPrefBaru() {
        boolean found = false;
        for (String[] spec : CoreLogic.BACKUP_KEYS) {
            if ("searchTypo".equals(spec[0])) {
                found = true;
                assertEquals("b", spec[1]);
                assertEquals("false", spec[2]);
            }
        }
        assertTrue(found);
        assertEquals(7, CoreLogic.clampBackupInt("iconShape", 99));
        assertEquals(3, CoreLogic.clampBackupInt("badgeStyle", 99));
    }
}
