package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Logika warna frosted kaca es putih v2.1 (murni). */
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

    @Test public void kontrasTeksGelapDiKacaPutih() {
        // v2.1 permukaan putih susu: teks gelap kontras.
        int surface = FrostedMonet.blend(0xFFF4F7F8,
                0xFFFFFFFF, 0.6f);
        assertTrue(FrostedMonet.contrast(0xFF1B1D21, surface)
                > 10.0);
        assertTrue(FrostedMonet.contrast(0xFF4A4F57, surface)
                > 6.0);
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
        // v2.2 gaya font ikut backup, clamp 0..1.
        boolean font = false;
        for (String[] spec : CoreLogic.BACKUP_KEYS) {
            if ("fontStyle".equals(spec[0])) {
                font = true;
                assertEquals("i", spec[1]);
                assertEquals("0", spec[2]);
            }
        }
        assertTrue(font);
        assertEquals(2, CoreLogic.clampBackupInt("fontStyle", 9));
        assertEquals(0, MoraType.clampStyle(7));
        assertEquals(1, MoraType.clampStyle(1));
        assertEquals(2, MoraType.clampStyle(2));
    }

    @Test public void intensitasKuatPalingMilky() {
        // v2.0 Kuat = frosted paling terasa (milky),
        // bukan paling bening seperti v1.99.
        assertTrue(FrostedMonet.tintAlphaTop(2)
                > FrostedMonet.tintAlphaTop(1));
        assertTrue(FrostedMonet.tintAlphaTop(1)
                > FrostedMonet.tintAlphaTop(0));
        assertTrue(FrostedMonet.tintAlphaTop(2) >= 220);
        assertTrue(FrostedMonet.tintAlphaBottom(2) >= 212);
        assertTrue(FrostedMonet.scrimAlpha(2)
                > FrostedMonet.scrimAlpha(0));
        // Grain kaca es makin kuat bersama intensitas.
        assertTrue(FrostedMonet.grainAlpha(2)
                > FrostedMonet.grainAlpha(1));
        assertTrue(FrostedMonet.grainAlpha(1)
                > FrostedMonet.grainAlpha(0));
        // Highlight hanya garis tepi tipis, alpha kecil.
        assertTrue(FrostedMonet.topHighlightAlpha(2) <= 90);
        // v2.2 grain amplitudo rendah, tidak kasar.
        assertTrue(FrostedMonet.grainAlpha(2) <= 80);
        assertEquals(2, FrostedMonet.clampIntensity(7));
        assertEquals(0, FrostedMonet.clampIntensity(-1));
    }

    @Test public void monetTransparanLebihBening() {
        int m = FrostedMonet.STYLE_MONET;
        assertTrue(FrostedMonet.tintAlphaTop(2, m)
                < FrostedMonet.tintAlphaTop(2));
        assertTrue(FrostedMonet.tintAlphaTop(2, m) <= 160);
        assertTrue(FrostedMonet.grainAlpha(2, m) <= 12);
        assertEquals(0, FrostedMonet.clampStyle(7));
        assertEquals(1, FrostedMonet.clampStyle(1));
    }
}
