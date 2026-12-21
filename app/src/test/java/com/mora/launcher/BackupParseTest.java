package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Validasi/parse backup (fallback Java) di CoreLogic. */
public class BackupParseTest {

    private static final String HEADER = "# Mora Launcher backup v2\n";

    @Test public void backupValidDiterima() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(HEADER
                + "pinned=s:com.whatsapp/com.whatsapp.Main#0,com.example\n"
                + "cols=i:5\n"
                + "hz120=b:true\n"
                + "gestureDoubleTapAction=s:sleep\n");
        assertNull(r.error);
        assertEquals(5, r.parsed.get("cols"));
        assertEquals(Boolean.TRUE, r.parsed.get("hz120"));
        assertEquals("sleep", r.parsed.get("gestureDoubleTapAction"));
    }

    @Test public void backupTokenLamaDanPendekDiterima() {
        // Token pkg lama dan bentuk pendek pkg/.Class harus lolos
        // validasi (dinormalisasi saat migrasi restore, v1.41).
        CoreLogic.BackupParse r = CoreLogic.parseBackup(HEADER
                + "dock=s:com.whatsapp,com.example/.MainActivity\n"
                + "hidden=s:\n");
        assertNull(r.error);
    }

    @Test public void kunciAsingDitolak() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(HEADER
                + "kunciAsing=s:apa\n");
        assertNotNull(r.error);
        assertTrue(r.error.contains("kunci tidak dikenal"));
    }

    @Test public void tipeSalahDitolak() {
        assertNotNull(CoreLogic.parseBackup(HEADER + "cols=s:5\n").error);
        assertNotNull(CoreLogic.parseBackup(HEADER + "hz120=i:1\n").error);
        assertNotNull(CoreLogic.parseBackup(HEADER + "pinned=b:true\n").error);
    }

    @Test public void kunciDobelDitolak() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(HEADER
                + "cols=i:5\ncols=i:4\n");
        assertNotNull(r.error);
        assertTrue(r.error.contains("dobel"));
    }

    @Test public void tanpaHeaderDitolak() {
        assertNotNull(CoreLogic.parseBackup("cols=i:5\n").error);
        assertNotNull(CoreLogic.parseBackup("").error);
        assertNotNull(CoreLogic.parseBackup(null).error);
    }

    @Test public void booleanDanAngkaRusakDitolak() {
        assertNotNull(CoreLogic.parseBackup(HEADER + "hz120=b:True\n").error);
        assertNotNull(CoreLogic.parseBackup(HEADER + "hz120=b:1\n").error);
        assertNotNull(CoreLogic.parseBackup(HEADER + "cols=i:abc\n").error);
        assertNotNull(CoreLogic.parseBackup(HEADER + "cols=i:\n").error);
    }

    @Test public void intDiClampKeRentang() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(HEADER
                + "cols=i:99\ndrawerCols=i:1\nclockStyle=i:8\n"
                + "accent=i:-12345678\n");
        assertNull(r.error);
        assertEquals(8, r.parsed.get("cols"));
        assertEquals(3, r.parsed.get("drawerCols"));
        assertEquals(8, r.parsed.get("clockStyle"));
        // Warna aksen bebas, tidak di-clamp.
        assertEquals(-12345678, r.parsed.get("accent"));
    }

    @Test public void tokenRusakDitolak() {
        assertNotNull(CoreLogic.parseBackup(HEADER
                + "pinned=s:com.example,\n").error);
        assertNotNull(CoreLogic.parseBackup(HEADER
                + "pinned=s:bukan paket!\n").error);
        assertNotNull(CoreLogic.parseBackup(HEADER
                + "dock=s:com.example/Main#x\n").error);
    }

    @Test public void homePosDiClampDanNaNDitolak() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(HEADER
                + "homePos=s:com.example=-5:2000\n");
        assertNull(r.error);
        assertEquals("com.example=0.0:1000.0", r.parsed.get("pos_1"));
        assertNotNull(CoreLogic.parseBackup(HEADER
                + "homePos=s:com.example=NaN:1\n").error);
        assertNotNull(CoreLogic.parseBackup(HEADER
                + "homePos=s:com.example=1\n").error);
    }

    @Test public void folderDanLaunchCountsRusakDitolak() {
        assertNull(CoreLogic.parseBackup(HEADER
                + "folders=s:f1~0~Sosial~com.whatsapp,com.example\n").error);
        assertNotNull(CoreLogic.parseBackup(HEADER
                + "folders=s:f1~0~A~;f1~1~B~\n").error);
        assertNull(CoreLogic.parseBackup(HEADER
                + "folders=s:f1~2~A~\n").error);
        assertNotNull(CoreLogic.parseBackup(HEADER
                + "folders=s:f1~8~A~\n").error);
        assertNotNull(CoreLogic.parseBackup(HEADER
                + "launchCounts=s:com.example=-1\n").error);
        assertNotNull(CoreLogic.parseBackup(HEADER
                + "launchCounts=s:com.example=1000001\n").error);
    }

    @Test public void aksiGesturDanUrlRusakDitolak() {
        assertNotNull(CoreLogic.parseBackup(HEADER
                + "gesturePinchInAction=s:terbang\n").error);
        assertNotNull(CoreLogic.parseBackup(HEADER
                + "searchUrl=s:ftp://contoh.id/\n").error);
        assertNull(CoreLogic.parseBackup(HEADER
                + "searchUrl=s:https://duckduckgo.com/?q=\n").error);
    }

    @Test public void komentarDanBarisKosongDiabaikan() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(
                "\n" + HEADER + "# komentar\n\ncols=i:4\n");
        assertNull(r.error);
        assertEquals(4, r.parsed.get("cols"));
    }

    @Test public void validAppKeyTokenBatas() {
        assertTrue(CoreLogic.validAppKeyToken("com.example"));
        assertTrue(CoreLogic.validAppKeyToken("android"));
        assertTrue(CoreLogic.validAppKeyToken("com.example/.Main#0"));
        assertTrue(CoreLogic.validAppKeyToken("com.example/Main$Inner#10"));
        assertFalse(CoreLogic.validAppKeyToken(null));
        assertFalse(CoreLogic.validAppKeyToken(""));
        assertFalse(CoreLogic.validAppKeyToken("com..example"));
        assertFalse(CoreLogic.validAppKeyToken("com.example/"));
        assertFalse(CoreLogic.validAppKeyToken("com.example/Main#"));
        assertFalse(CoreLogic.validAppKeyToken("com.example/Main#12345678901"));
        assertFalse(CoreLogic.validAppKeyToken(".com.example"));
    }
}
