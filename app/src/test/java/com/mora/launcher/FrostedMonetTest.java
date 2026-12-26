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
        assertEquals(3, FrostedMonet.clampStyle(7));
        assertEquals(1, FrostedMonet.clampStyle(1));
        assertEquals(0, FrostedMonet.clampStyle(0));
    }

    @Test public void material3SolidOpaqueTanpaGlass() {
        int m3 = FrostedMonet.STYLE_MATERIAL3;
        // Solid opaque: alpha penuh, tanpa scrim/grain/
        // highlight kaca, intensitas tidak mengubahnya.
        for (int i = 0; i <= 2; i++) {
            assertEquals(255, FrostedMonet.tintAlphaTop(i, m3));
            assertEquals(255,
                    FrostedMonet.tintAlphaBottom(i, m3));
            assertEquals(0, FrostedMonet.scrimAlpha(i, m3));
            assertEquals(0, FrostedMonet.grainAlpha(i, m3));
            assertEquals(0,
                    FrostedMonet.topHighlightAlpha(i, m3));
        }
        assertEquals(4, CoreLogic.clampBackupInt(
                "glassStyle", 9));
        assertEquals(0, CoreLogic.clampBackupInt(
                "glassStyle", -3));
        boolean style = false;
        boolean marker = false;
        boolean marker25 = false;
        for (String[] spec : CoreLogic.BACKUP_KEYS) {
            if ("glassStyle".equals(spec[0])) {
                style = true;
                assertEquals("3", spec[2]);
            }
            if ("glassStyleV24".equals(spec[0])) {
                marker = true;
                assertEquals("b", spec[1]);
                assertEquals("false", spec[2]);
            }
            if ("glassStyleV25".equals(spec[0])) {
                marker25 = true;
                assertEquals("b", spec[1]);
                assertEquals("false", spec[2]);
            }
        }
        assertTrue(style);
        assertTrue(marker);
        assertTrue(marker25);
        // v2.5: alphaScale lama tidak boleh membuat
        // Material 3 tembus wallpaper lagi.
        assertEquals(255, FrostedMonet.surfaceAlpha(
                255, 0.95f, m3));
        assertEquals(255, FrostedMonet.surfaceAlpha(
                148, 1.6f, m3));
        assertTrue(FrostedMonet.surfaceAlpha(148, 1f,
                FrostedMonet.STYLE_MONET) < 255);
    }

    @Test public void pemetaanPeranResmiDarkLight() {
        // Android 14+ peran eksplisit *_dark/*_light.
        String[] dark14 = FrostedMonet.materialRoleNames(
                true, true);
        assertEquals("system_primary_dark",
                dark14[FrostedMonet.R_PRIMARY]);
        assertEquals("system_primary_container_dark",
                dark14[FrostedMonet.R_PRIMARY_CONTAINER]);
        assertEquals("system_surface_container_dark",
                dark14[FrostedMonet.R_SURFACE_CONTAINER]);
        assertEquals("system_surface_container_highest_dark",
                dark14[FrostedMonet.R_SURFACE_HIGHEST]);
        String[] light14 = FrostedMonet.materialRoleNames(
                false, true);
        assertEquals("system_surface_light",
                light14[FrostedMonet.R_SURFACE]);
        assertEquals("system_on_surface_light",
                light14[FrostedMonet.R_ON_SURFACE]);
        // Android 12-13 indeks Material You AOSP.
        String[] dark = FrostedMonet.materialRoleNames(
                true, false);
        assertEquals("system_accent1_200",
                dark[FrostedMonet.R_PRIMARY]);
        assertEquals("system_accent1_800",
                dark[FrostedMonet.R_ON_PRIMARY]);
        assertEquals("system_accent1_700",
                dark[FrostedMonet.R_PRIMARY_CONTAINER]);
        assertEquals("system_accent1_100",
                dark[FrostedMonet.R_ON_PRIMARY_CONTAINER]);
        assertEquals("system_accent2_200",
                dark[FrostedMonet.R_SECONDARY]);
        assertEquals("system_neutral1_900",
                dark[FrostedMonet.R_SURFACE]);
        assertEquals("system_neutral1_100",
                dark[FrostedMonet.R_ON_SURFACE]);
        assertEquals("system_neutral1_1000",
                dark[FrostedMonet.R_SURFACE_LOWEST]);
        String[] light = FrostedMonet.materialRoleNames(
                false, false);
        assertEquals("system_accent1_600",
                light[FrostedMonet.R_PRIMARY]);
        assertEquals("system_accent1_100",
                light[FrostedMonet.R_PRIMARY_CONTAINER]);
        assertEquals("system_accent1_900",
                light[FrostedMonet.R_ON_PRIMARY_CONTAINER]);
        assertEquals("system_neutral1_10",
                light[FrostedMonet.R_SURFACE]);
        assertEquals("system_neutral1_900",
                light[FrostedMonet.R_ON_SURFACE]);
        assertEquals(FrostedMonet.ROLE_COUNT, dark.length);
        assertEquals(FrostedMonet.ROLE_COUNT, light.length);
    }

    @Test public void fallbackPeranKontrasBerpasangan() {
        int[] dark = FrostedMonet.materialFallbackRoles(true);
        FrostedMonet.Palette dp = new FrostedMonet.Palette(
                dark, true, false);
        assertTrue(dp.dark);
        assertTrue(FrostedMonet.luminance(
                dp.surfaceContainer) < 0.05);
        assertTrue(FrostedMonet.contrast(dp.text,
                dp.surfaceContainer) >= 7.0);
        assertTrue(FrostedMonet.contrast(dp.subText,
                dp.surfaceContainer) >= 4.5);
        assertTrue(FrostedMonet.contrast(
                dp.onPrimaryContainer,
                dp.primaryContainer) >= 4.5);
        assertTrue(FrostedMonet.contrast(
                dp.onSecondaryContainer,
                dp.secondaryContainer) >= 4.5);
        assertEquals(255, dp.surfaceContainer >>> 24);
        int[] light = FrostedMonet.materialFallbackRoles(
                false);
        FrostedMonet.Palette lp = new FrostedMonet.Palette(
                light, false, false);
        assertTrue(FrostedMonet.contrast(lp.text,
                lp.surfaceContainer) >= 7.0);
        assertTrue(FrostedMonet.contrast(lp.subText,
                lp.surfaceContainer) >= 4.5);
        // Tema default Gelap, clamp aman, backup ikut.
        assertEquals(FrostedMonet.THEME_LIGHT,
                FrostedMonet.clampTheme(9));
        assertEquals(FrostedMonet.THEME_SYSTEM,
                FrostedMonet.clampTheme(0));
        boolean theme = false;
        for (String[] spec : CoreLogic.BACKUP_KEYS) {
            if ("materialTheme".equals(spec[0])) {
                theme = true;
                assertEquals("i", spec[1]);
                assertEquals("1", spec[2]);
            }
        }
        assertTrue(theme);
        assertEquals(2, CoreLogic.clampBackupInt(
                "materialTheme", 9));
        // v2.8 validasi palet: putih washed + teks pink
        // pudar ditolak, baseline terang/gelap lolos.
        int[] washed = FrostedMonet
                .materialFallbackRoles(false);
        washed[FrostedMonet.R_SURFACE] = 0xFFFFFFFF;
        washed[FrostedMonet.R_SURFACE_LOW] = 0xFFFFFFFF;
        washed[FrostedMonet.R_SURFACE_CONTAINER] =
                0xFFFFFFFF;
        washed[FrostedMonet.R_SURFACE_HIGH] = 0xFFFFFFFF;
        washed[FrostedMonet.R_SURFACE_HIGHEST] =
                0xFFFFFFFF;
        washed[FrostedMonet.R_ON_SURFACE] = 0xFFF2B8C6;
        washed[FrostedMonet.R_ON_SURFACE_VARIANT] =
                0xFFF2B8C6;
        assertTrue(!FrostedMonet.validMaterialRoles(
                washed, false));
        assertTrue(FrostedMonet.validMaterialRoles(
                FrostedMonet.materialFallbackRoles(false),
                false));
        assertTrue(FrostedMonet.validMaterialRoles(
                FrostedMonet.materialFallbackRoles(true),
                true));
        int[] darkWashed = FrostedMonet
                .materialFallbackRoles(true);
        darkWashed[FrostedMonet.R_SURFACE_CONTAINER] =
                0xFFFFFFFF;
        assertTrue(!FrostedMonet.validMaterialRoles(
                darkWashed, true));
        // Baseline terang resmi persis.
        int[] lb = FrostedMonet.materialFallbackRoles(false);
        assertEquals(0xFFFEF7FF,
                lb[FrostedMonet.R_SURFACE]);
        assertEquals(0xFFF3EDF7,
                lb[FrostedMonet.R_SURFACE_CONTAINER]);
        assertEquals(0xFF1D1B20,
                lb[FrostedMonet.R_ON_SURFACE]);
        assertEquals(0xFFFFD8E4,
                lb[FrostedMonet.R_TERTIARY_CONTAINER]);
        boolean marker28 = false;
        for (String[] spec : CoreLogic.BACKUP_KEYS) {
            if ("glassStyleV28".equals(spec[0])) {
                marker28 = true;
                assertEquals("false", spec[2]);
            }
        }
        assertTrue(marker28);
        boolean marker29 = false;
        for (String[] spec : CoreLogic.BACKUP_KEYS) {
            if ("glassStyleV29".equals(spec[0])) {
                marker29 = true;
                assertEquals("b", spec[1]);
                assertEquals("false", spec[2]);
            }
        }
        assertTrue(marker29);
    }

    @Test public void darkBiasaSolidKontras() {
        FrostedMonet.Palette dp = FrostedMonet.darkPalette();
        assertEquals(FrostedMonet.STYLE_DARK, dp.style);
        assertTrue(dp.dark);
        assertEquals("dark biasa", dp.source);
        assertEquals(0xFF1C1C1E, dp.surfaceContainer);
        assertEquals(0xFF242426, dp.surfaceHigh);
        assertEquals(0xFFFFFFFF, dp.text);
        assertEquals(0xFFB0B0B0, dp.subText);
        assertTrue(FrostedMonet.contrast(dp.text,
                dp.surfaceContainer) >= 7.0);
        assertTrue(FrostedMonet.contrast(dp.subText,
                dp.surfaceContainer) >= 4.5);
        assertTrue(FrostedMonet.contrast(
                dp.onPrimaryContainer,
                dp.primaryContainer) >= 4.5);
        for (int i = 0; i <= 2; i++) {
            assertEquals(255, FrostedMonet.tintAlphaTop(
                    i, FrostedMonet.STYLE_DARK));
            assertEquals(0, FrostedMonet.scrimAlpha(
                    i, FrostedMonet.STYLE_DARK));
            assertEquals(0, FrostedMonet.grainAlpha(
                    i, FrostedMonet.STYLE_DARK));
        }
        String diag = FrostedMonet.diagnostic(dp,
                FrostedMonet.STYLE_DARK,
                FrostedMonet.THEME_LIGHT, true);
        assertTrue(diag.contains("gaya=Dark biasa"));
        assertTrue(diag.contains("sumber=dark biasa"));
        assertTrue(diag.contains("container=#1C1C1E"));
        assertTrue(diag.contains("onSurface=#FFFFFF"));
    }

    @Test public void kacaGelapV197TransparanPink() {
        FrostedMonet.Palette gp =
                FrostedMonet.glassDarkPalette();
        assertEquals(FrostedMonet.STYLE_GLASS_DARK,
                gp.style);
        assertEquals(4, FrostedMonet.clampStyle(4));
        assertEquals("kaca gelap v1.97", gp.source);
        assertEquals(0xFF000000, gp.surfaceContainer);
        assertEquals(0xFFFFFFFF, gp.text);
        assertEquals(0xFFF06292, gp.accent);
        assertEquals(0x5AFFFFFF, gp.border);
        int top = FrostedMonet.tintAlphaTop(2,
                FrostedMonet.STYLE_GLASS_DARK);
        int bottom = FrostedMonet.tintAlphaBottom(2,
                FrostedMonet.STYLE_GLASS_DARK);
        assertTrue(top >= 140 && top <= 166);
        assertTrue(bottom >= 140 && bottom <= 166);
        assertEquals(0, FrostedMonet.scrimAlpha(2,
                FrostedMonet.STYLE_GLASS_DARK));
        assertEquals(0, FrostedMonet.grainAlpha(2,
                FrostedMonet.STYLE_GLASS_DARK));
        assertTrue(FrostedMonet.surfaceAlpha(top, 1f,
                FrostedMonet.STYLE_GLASS_DARK) <= 166);
        assertTrue(FrostedMonet.surfaceAlpha(top, 1.6f,
                FrostedMonet.STYLE_GLASS_DARK) <= 225);
        String diag = FrostedMonet.diagnostic(gp,
                FrostedMonet.STYLE_GLASS_DARK,
                FrostedMonet.THEME_LIGHT, true);
        assertTrue(diag.contains("gaya=Kaca Gelap v1.97"));
        assertTrue(diag.contains("sumber=kaca gelap v1.97"));
    }
}
