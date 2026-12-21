package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Test;

/** Folder di dock + swipe-up folder (Fase 2.3, v1.57). */
public class FolderDockTest {

    private static Set<String> set(String... v) {
        return new HashSet<>(Arrays.asList(v));
    }

    @Test public void tokenFolderValid() {
        assertTrue(CoreLogic.validFolderToken("folder_f123"));
        assertTrue(CoreLogic.validFolderToken("folder_A_b9"));
        assertFalse(CoreLogic.validFolderToken("folder_"));
        assertFalse(CoreLogic.validFolderToken("folder_bad-id"));
        assertFalse(CoreLogic.validFolderToken("com.whatsapp"));
        assertFalse(CoreLogic.validFolderToken(null));
    }

    @Test public void backupDockFolderDanLama() {
        assertEquals("com.whatsapp,folder_f1",
                CoreLogic.validateBackupString("dock",
                        "com.whatsapp,folder_f1"));
        // Backup lama: dock hanya aplikasi tetap valid.
        assertEquals("com.whatsapp",
                CoreLogic.validateBackupString("dock", "com.whatsapp"));
        assertNull(CoreLogic.validateBackupString("dock", "folder_"));
        assertNull(CoreLogic.validateBackupString("dock",
                "folder_bad-id!"));
        assertEquals(1, CoreLogic.clampBackupInt("folderStyle", 9));
        assertEquals(0, CoreLogic.clampBackupInt("folderStyle", -3));
    }

    @Test public void autoTidakMenimpaFolderManual() {
        Map<String, Integer> counts = new HashMap<>();
        counts.put("a", 1);
        counts.put("x", 99);
        counts.put("y", 98);
        // Slot folder dilindungi: x menggantikan a, y tidak
        // bisa menimpa folder walau hitungannya tinggi.
        List<String> dock = CoreLogic.effectiveDock(
                Arrays.asList("folder_f1", "a"),
                set("folder_f1", "a"), set(), 2, true,
                Arrays.asList("x", "y"), counts,
                set("a", "x", "y"));
        assertEquals(Arrays.asList("folder_f1", "x"), dock);
    }

    @Test public void autoFolderSajaTidakTertimpa() {
        Map<String, Integer> counts = new HashMap<>();
        counts.put("x", 99);
        List<String> dock = CoreLogic.effectiveDock(
                Arrays.asList("folder_f1", "folder_f2"),
                set("folder_f1", "folder_f2"), set(), 2, true,
                Arrays.asList("x"), counts, set("x"));
        assertEquals(Arrays.asList("folder_f1", "folder_f2"), dock);
    }

    @Test public void folderHilangDibuangDariDock() {
        List<String> dock = CoreLogic.effectiveDock(
                Arrays.asList("folder_hilang", "a"),
                set("a"), set(), 4, false,
                Collections.emptyList(), new HashMap<>(), set("a"));
        assertEquals(Arrays.asList("a"), dock);
    }

    @Test public void namaFolderKontrolAmanBackup() {
        // Tab/kontrol hasil paste tidak boleh membuat backup
        // hasil export sendiri ditolak validator restore.
        assertEquals("Chat Ku",
                CoreLogic.sanitizeFolderName("Chat\tKu"));
        assertEquals("Folder",
                CoreLogic.sanitizeFolderName("\u0001\u0002"));
        assertEquals("a b c",
                CoreLogic.sanitizeFolderName("a~b;c"));
        String longName = CoreLogic.sanitizeFolderName(
                "123456789012345678901234567890123456789\uD83D\uDE00x");
        assertTrue(longName.length() <= 40);
        assertFalse(Character.isHighSurrogate(
                longName.charAt(longName.length() - 1)));
    }

    @Test public void editFolderPertahankanAnggotaDanUrutan() {
        // Anggota tersembunyi/tidak terpasang (tidak ada di daftar
        // pilihan) dipertahankan, urutan lama menang atas
        // alfabetis (cover), pilihan baru di akhir, yang
        // di-uncheck dari daftar pilihan dibuang.
        java.util.LinkedHashSet<String> merged =
                CoreLogic.mergeFolderMembers(
                        Arrays.asList("z.app", "hidden.app", "a.app"),
                        Arrays.asList("a.app", "m.app", "z.app"),
                        Arrays.asList("a.app", "m.app"));
        assertEquals(Arrays.asList("hidden.app", "a.app", "m.app"),
                new java.util.ArrayList<>(merged));
    }

    @Test public void gayaFolderDanSwipeUp() {
        assertEquals(0, CoreLogic.folderTapAction(0, true));
        assertEquals(1, CoreLogic.folderTapAction(1, true));
        // Folder kosong gaya cover tetap buka panel.
        assertEquals(0, CoreLogic.folderTapAction(1, false));
        assertTrue(CoreLogic.isFolderSwipeUp(4f, -60f, 36f));
        assertFalse(CoreLogic.isFolderSwipeUp(60f, -60f, 36f));
        assertFalse(CoreLogic.isFolderSwipeUp(0f, -20f, 36f));
        assertFalse(CoreLogic.isFolderSwipeUp(0f, 60f, 36f));
    }
}
