package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

/** Wallpaper terjadwal (T.5, v1.68): jatuh tempo, urutan gambar,
 *  validasi URI/waktu backup. */
public class WallpaperScheduleTest {

    private static final long HOUR = 3_600_000L;

    @Test public void jatuhTempoInterval() {
        long last = 1_766_000_000_000L;
        assertTrue(CoreLogic.wallpaperDue(0L, last, 24));
        assertFalse(CoreLogic.wallpaperDue(last, last + 23 * HOUR, 24));
        assertTrue(CoreLogic.wallpaperDue(last, last + 24 * HOUR, 24));
        assertTrue(CoreLogic.wallpaperDue(last, last + HOUR, 1));
        assertFalse(CoreLogic.wallpaperDue(last, last + HOUR - 1, 1));
    }

    @Test public void jamMundurDanIntervalDijepit() {
        long last = 1_766_000_000_000L;
        // Jam perangkat mundur: jangan ganti berulang.
        assertFalse(CoreLogic.wallpaperDue(last, last - HOUR, 1));
        // Interval rusak dijepit 1..168 jam.
        assertEquals(1, CoreLogic.clampWallpaperIntervalH(0));
        assertEquals(168, CoreLogic.clampWallpaperIntervalH(999));
        assertTrue(CoreLogic.wallpaperDue(last, last + HOUR, 0));
        assertFalse(CoreLogic.wallpaperDue(last, last + 100 * HOUR, 999));
    }

    @Test public void gambarBerikutnyaUrutMemutar() {
        java.util.List<String> uris = Arrays.asList("a", "b", "c");
        assertEquals("a", CoreLogic.pickNextWallpaper(uris, ""));
        assertEquals("b", CoreLogic.pickNextWallpaper(uris, "a"));
        assertEquals("a", CoreLogic.pickNextWallpaper(uris, "c"));
        // Gambar terakhir sudah dihapus dari folder: mulai awal.
        assertEquals("a", CoreLogic.pickNextWallpaper(uris, "hilang"));
        assertEquals("a", CoreLogic.pickNextWallpaper(
                Collections.singletonList("a"), "a"));
        assertNull(CoreLogic.pickNextWallpaper(
                Collections.emptyList(), "a"));
        assertNull(CoreLogic.pickNextWallpaper(null, "a"));
    }

    @Test public void validasiUriDanWaktuBackup() {
        assertTrue(CoreLogic.validWallpaperUri(""));
        assertTrue(CoreLogic.validWallpaperUri(
                "content://com.android.externalstorage.documents/tree/"
                        + "primary%3APictures%2FWallpaper"));
        assertFalse(CoreLogic.validWallpaperUri("/sdcard/Pictures"));
        assertFalse(CoreLogic.validWallpaperUri("content://x y"));
        assertFalse(CoreLogic.validWallpaperUri(null));
        assertTrue(CoreLogic.validWallpaperLastMs("0"));
        assertTrue(CoreLogic.validWallpaperLastMs("1766000000000"));
        assertFalse(CoreLogic.validWallpaperLastMs(""));
        assertFalse(CoreLogic.validWallpaperLastMs("-5"));
        assertFalse(CoreLogic.validWallpaperLastMs("kemarin"));
        assertEquals(1766000000000L,
                CoreLogic.parseWallpaperLastMs("1766000000000"));
        assertEquals(0L, CoreLogic.parseWallpaperLastMs("rusak"));
        // Jalur validasi backup yang sama dipakai restore.
        assertEquals("", CoreLogic.validateBackupString(
                "wallpaperFolder", ""));
        assertNull(CoreLogic.validateBackupString(
                "wallpaperFolder", "file:///sdcard/a.jpg"));
        assertNull(CoreLogic.validateBackupString(
                "wallpaperLastMs", "besok"));
    }
}
