package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Logika warna frosted Monet v1.98 (murni, tanpa Android). */
public class FrostedMonetTest {

    @Test public void blendDanAlpha() {
        assertEquals(0xFF808080,
                FrostedMonet.blend(0xFF000000, 0xFFFFFFFF, 0.5f));
        assertEquals(0xFF000000,
                FrostedMonet.blend(0xFF000000, 0xFFFFFFFF, -1f));
        assertEquals(0x80FF0000,
                FrostedMonet.withAlpha(0xFFFF0000, 128));
        assertEquals(0x00FF0000,
                FrostedMonet.withAlpha(0xFFFF0000, -5));
    }

    @Test public void kontrasTeksDiPermukaanGelap() {
        int surface = FrostedMonet.blend(0xFF1A1C1E,
                0xFF5B4A8A, 0.28f);
        assertTrue(FrostedMonet.contrast(0xFFFFFFFF, surface)
                > 7.0);
        assertTrue(FrostedMonet.luminance(0xFFFFFFFF)
                > FrostedMonet.luminance(0xFF000000));
    }

    @Test public void backupKeyFrostedDefaultMati() {
        boolean found = false;
        for (String[] spec : CoreLogic.BACKUP_KEYS) {
            if ("frostedMonet".equals(spec[0])) {
                found = true;
                assertEquals("b", spec[1]);
                assertEquals("false", spec[2]);
            }
        }
        assertTrue(found);
    }
}
