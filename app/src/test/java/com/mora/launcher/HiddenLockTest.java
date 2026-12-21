package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Kunci aplikasi tersembunyi biometrik (Fase 3.2, v1.62). */
public class HiddenLockTest {

    @Test public void sesiTigaPuluhDetik() {
        long t0 = 1_000_000L;
        assertTrue(CoreLogic.hiddenLockSessionValid(t0, t0));
        assertTrue(CoreLogic.hiddenLockSessionValid(t0, t0 + 29_999L));
        assertFalse(CoreLogic.hiddenLockSessionValid(t0, t0 + 30_000L));
        assertFalse(CoreLogic.hiddenLockSessionValid(t0, t0 + 60_000L));
        // Belum pernah autentikasi / jam mundur tidak sah.
        assertFalse(CoreLogic.hiddenLockSessionValid(0L, t0));
        assertFalse(CoreLogic.hiddenLockSessionValid(t0, t0 - 1L));
    }

    @Test public void backupToggleBaru() {
        boolean found = false;
        for (String[] spec : CoreLogic.BACKUP_KEYS) {
            if (spec[0].equals("hiddenLock")) {
                found = true;
                assertEquals("b", spec[1]);
                // Default mati: kunci hanya nyala atas pilihan
                // pengguna sesudah autentikasi berhasil.
                assertEquals("false", spec[2]);
            }
        }
        assertTrue(found);
        CoreLogic.BackupParse parsed = CoreLogic.parseBackup(
                "# Mora Launcher backup\n"
                        + "hiddenLock=b:true\n");
        assertNull(parsed.error);
        assertEquals(Boolean.TRUE, parsed.parsed.get("hiddenLock"));
        // Tipe salah ditolak, backup lama tanpa kunci OK.
        assertTrue(CoreLogic.parseBackup(
                "# Mora Launcher backup\nhiddenLock=i:1\n")
                .error != null);
        CoreLogic.BackupParse old = CoreLogic.parseBackup(
                "# Mora Launcher backup\ncols=i:5\n");
        assertNull(old.error);
        assertEquals(5, old.parsed.get("cols"));
    }
}
