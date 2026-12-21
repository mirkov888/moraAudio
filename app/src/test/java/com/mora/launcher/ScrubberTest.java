package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Scrubber huruf drawer (Fase 1.1, v1.49): indeks huruf + tujuan. */
public class ScrubberTest {

    @Test
    public void letterIndex() {
        assertEquals(23, CoreLogic.scrubberLetterIndex("WhatsApp"));
        assertEquals(1, CoreLogic.scrubberLetterIndex("aurora"));
        assertEquals(26, CoreLogic.scrubberLetterIndex("ZArchiver"));
        // Aksen dinormalisasi seperti pencarian.
        assertEquals(5, CoreLogic.scrubberLetterIndex("Éclair"));
        // Angka, simbol, kosong, null masuk '#'.
        assertEquals(0, CoreLogic.scrubberLetterIndex("2048"));
        assertEquals(0, CoreLogic.scrubberLetterIndex("!Bang"));
        assertEquals(0, CoreLogic.scrubberLetterIndex(""));
        assertEquals(0, CoreLogic.scrubberLetterIndex(null));
        assertEquals(0, CoreLogic.scrubberLetterIndex("  "));
    }

    @Test
    public void targetIndex() {
        int[] first = new int[27];
        java.util.Arrays.fill(first, -1);
        first[0] = 0;    // #
        first[1] = 2;    // A
        first[3] = 9;    // C
        first[26] = 40;  // Z
        assertEquals(0, CoreLogic.scrubberTargetIndex(first, 0));
        assertEquals(2, CoreLogic.scrubberTargetIndex(first, 1));
        // B kosong: lompat ke huruf berikutnya yang ada (C).
        assertEquals(9, CoreLogic.scrubberTargetIndex(first, 2));
        assertEquals(40, CoreLogic.scrubberTargetIndex(first, 25));
        assertEquals(40, CoreLogic.scrubberTargetIndex(first, 26));
        // Di luar rentang di-clamp, bukan crash.
        assertEquals(0, CoreLogic.scrubberTargetIndex(first, -5));
        assertEquals(40, CoreLogic.scrubberTargetIndex(first, 99));
        // Daftar kosong / null: tidak ada tujuan.
        int[] empty = new int[27];
        java.util.Arrays.fill(empty, -1);
        assertEquals(-1, CoreLogic.scrubberTargetIndex(empty, 13));
        assertEquals(-1, CoreLogic.scrubberTargetIndex(null, 13));
    }

    @Test
    public void backupKeys() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(
                "# Mora Launcher backup\ndrawerScrubber=b:true\n"
                        + "drawerScrubberSide=i:9\n");
        assertEquals(null, r.error);
        assertEquals(Boolean.TRUE, r.parsed.get("drawerScrubber"));
        // Sisi di luar rentang di-clamp ke 1 (kiri), bukan ditolak.
        assertEquals(1, r.parsed.get("drawerScrubberSide"));
        assertTrue(CoreLogic.parseBackup(
                "# Mora Launcher backup\ndrawerScrubberSide=b:true\n")
                .error != null);
    }
}
