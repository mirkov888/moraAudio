package com.mora.launcher;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Tebakan kategori tab drawer: 2 Sosial, 3 Media, 4 Game,
 *  5 Sistem, 6 Lainnya. category = ApplicationInfo.category. */
public class DrawerCategoryTest {

    @Test public void kategoriDariApplicationInfo() {
        assertEquals(4, CoreLogic.computeDrawerCategory(
                "com.contoh.apa", "Apa", 0, false)); // GAME
        assertEquals(2, CoreLogic.computeDrawerCategory(
                "com.contoh.apa", "Apa", 4, false)); // SOCIAL
        assertEquals(3, CoreLogic.computeDrawerCategory(
                "com.contoh.apa", "Apa", 1, false)); // AUDIO
        assertEquals(3, CoreLogic.computeDrawerCategory(
                "com.contoh.apa", "Apa", 2, false)); // VIDEO
        assertEquals(3, CoreLogic.computeDrawerCategory(
                "com.contoh.apa", "Apa", 3, false)); // IMAGE
    }

    @Test public void kategoriDariKataKunci() {
        assertEquals(2, CoreLogic.computeDrawerCategory(
                "com.whatsapp", "WhatsApp", -1, false));
        assertEquals(2, CoreLogic.computeDrawerCategory(
                "org.telegram.messenger", "Telegram", -1, false));
        assertEquals(4, CoreLogic.computeDrawerCategory(
                "com.mojang.minecraftpe", "Minecraft", -1, false));
        assertEquals(3, CoreLogic.computeDrawerCategory(
                "com.spotify.music", "Spotify", -1, false));
        assertEquals(3, CoreLogic.computeDrawerCategory(
                "com.contoh.kamera", "Camera", -1, false));
    }

    @Test public void sistemDanLainnya() {
        assertEquals(5, CoreLogic.computeDrawerCategory(
                "com.android.settings", "Settings", -1, true));
        assertEquals(6, CoreLogic.computeDrawerCategory(
                "com.contoh.catatan", "Catatan", -1, false));
        // Kategori tak dikenal (MAPS=6, PRODUCTIVITY=7) jatuh ke Lainnya.
        assertEquals(6, CoreLogic.computeDrawerCategory(
                "com.contoh.peta", "Peta", 6, false));
        assertEquals(6, CoreLogic.computeDrawerCategory(
                "com.contoh.kerja", "Kerja", 7, false));
    }

    @Test public void kataKunciMenangAtasSistem() {
        assertEquals(2, CoreLogic.computeDrawerCategory(
                "com.whatsapp", "WhatsApp", -1, true));
        assertEquals(4, CoreLogic.computeDrawerCategory(
                "com.contoh.chess", "Chess", -1, true));
    }
}
