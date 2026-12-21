package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.media.session.PlaybackState;

import org.junit.Test;

/**
 * Logika murni kartu media At a Glance (N1, v1.84): state
 * diputar, ekstrapolasi posisi progres, fraksi bar, dan kunci
 * backup glanceMedia (Java; Rust diuji di lib.rs).
 */
public class GlanceMediaCardTest {

    @Test public void stateDiputar() {
        assertTrue(GlanceMediaCard.isPlayingState(
                PlaybackState.STATE_PLAYING));
        assertTrue(GlanceMediaCard.isPlayingState(
                PlaybackState.STATE_BUFFERING));
        assertFalse(GlanceMediaCard.isPlayingState(
                PlaybackState.STATE_PAUSED));
        assertFalse(GlanceMediaCard.isPlayingState(
                PlaybackState.STATE_STOPPED));
        assertFalse(GlanceMediaCard.isPlayingState(
                PlaybackState.STATE_NONE));
    }

    @Test public void posisiEkstrapolasi() {
        // Diputar kecepatan normal: posisi maju ikut waktu.
        assertEquals(15000L, GlanceMediaCard.currentPositionMs(
                10000L, 1f, 5000L, true));
        // Kecepatan 2x.
        assertEquals(20000L, GlanceMediaCard.currentPositionMs(
                10000L, 2f, 5000L, true));
        // Jeda: posisi diam walau waktu berjalan.
        assertEquals(10000L, GlanceMediaCard.currentPositionMs(
                10000L, 1f, 5000L, false));
        // Posisi dasar tidak diketahui tetap -1.
        assertEquals(-1L, GlanceMediaCard.currentPositionMs(
                -1L, 1f, 5000L, true));
    }

    @Test public void fraksiProgres() {
        assertEquals(0.5f,
                GlanceMediaCard.progressFraction(30000L, 60000L),
                0.001f);
        assertEquals(0f,
                GlanceMediaCard.progressFraction(0L, 60000L), 0.001f);
        // Lewat durasi di-clamp ke 1, tidak negatif.
        assertEquals(1f,
                GlanceMediaCard.progressFraction(90000L, 60000L),
                0.001f);
        // Durasi/posisi tidak diketahui: bar kosong.
        assertEquals(0f,
                GlanceMediaCard.progressFraction(1000L, -1L), 0.001f);
        assertEquals(0f,
                GlanceMediaCard.progressFraction(-1L, 60000L), 0.001f);
    }

    @Test public void backupGlanceMedia() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(
                "# Mora Launcher backup\nglanceMedia=b:true\n");
        assertNull(r.error);
        assertEquals(Boolean.TRUE, r.parsed.get("glanceMedia"));
        // Tipe salah ditolak seluruh file.
        assertNotNull(CoreLogic.parseBackup(
                "# Mora Launcher backup\nglanceMedia=i:1\n").error);
        // Backup lama tanpa kunci ini tetap diterima.
        assertNull(CoreLogic.parseBackup(
                "# Mora Launcher backup\ncols=i:5\n").error);
    }

    @Test public void ekspansiShuffleRepeat() {
        assertEquals(1, GlanceMediaCard.nextShuffleMode(0));
        assertEquals(0, GlanceMediaCard.nextShuffleMode(1));
        assertEquals(2, GlanceMediaCard.nextRepeatMode(0));
        assertEquals(1, GlanceMediaCard.nextRepeatMode(2));
        assertEquals(0, GlanceMediaCard.nextRepeatMode(1));
    }

    @Test public void seekDanWaktu() {
        assertEquals(30000L,
                GlanceMediaCard.seekPositionMs(500, 60000L));
        assertEquals(60000L,
                GlanceMediaCard.seekPositionMs(2000, 60000L));
        assertEquals(0L, GlanceMediaCard.seekPositionMs(500, -1L));
        assertEquals("0:00", GlanceMediaCard.formatTime(0L));
        assertEquals("3:05", GlanceMediaCard.formatTime(185000L));
        assertEquals("1:02:03",
                GlanceMediaCard.formatTime(3723000L));
    }

    @Test public void deteksiCustomAction() {
        assertTrue(GlanceMediaCard.isShuffleAction(
                "com.example.SHUFFLE", ""));
        assertTrue(GlanceMediaCard.isRepeatAction("", "Repeat"));
        assertTrue(GlanceMediaCard.isFavoriteAction(
                "toggle_favorite", ""));
        assertTrue(GlanceMediaCard.isFavoriteAction("", "Suka"));
        assertFalse(GlanceMediaCard.isShuffleAction(
                "skip_next", "Berikutnya"));
        assertFalse(GlanceMediaCard.isFavoriteAction(null, null));
    }
}
