package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Logika warna frosted Monet v2.0 (murni, tanpa Android). */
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

    @Test public void backupKeyFrostedDefaultNyala() {
        // v1.99: default nyala supaya langsung terlihat;
        // kunci hanya ditulis saat toggle disentuh.
        boolean found = false;
        boolean intensity = false;
        for (String[] spec : CoreLogic.BACKUP_KEYS) {
            if ("frostedMonet".equals(spec[0])) {
                found = true;
                assertEquals("b", spec[1]);
                assertEquals("true", spec[2]);
            }
            if ("frostedIntensity".equals(spec[0])) {
                intensity = true;
                assertEquals("i", spec[1]);
                assertEquals("2", spec[2]);
            }
        }
        assertTrue(found);
        assertTrue(intensity);
        assertEquals(2, CoreLogic.clampBackupInt(
                "frostedIntensity", 9));
        assertEquals(0, CoreLogic.clampBackupInt(
                "frostedIntensity", -3));
    }

    @Test public void intensitasKuatPalingMilky() {
        // v2.0 Kuat = frosted paling terasa (milky),
        // bukan paling bening seperti v1.99.
        assertTrue(FrostedMonet.tintAlphaTop(2)
                > FrostedMonet.tintAlphaTop(1));
        assertTrue(FrostedMonet.tintAlphaTop(1)
                > FrostedMonet.tintAlphaTop(0));
        assertTrue(FrostedMonet.tintAlphaTop(2) >= 185);
        assertTrue(FrostedMonet.tintAlphaBottom(2) >= 175);
        assertTrue(FrostedMonet.scrimAlpha(2)
                > FrostedMonet.scrimAlpha(0));
        // Highlight hanya garis tepi tipis, alpha kecil.
        assertTrue(FrostedMonet.topHighlightAlpha(2) <= 80);
        assertEquals(2, FrostedMonet.clampIntensity(7));
        assertEquals(0, FrostedMonet.clampIntensity(-1));
    }
}
