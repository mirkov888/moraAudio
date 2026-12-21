package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Pemetaan aksi gestur ke label + validasi aksi. */
public class GestureActionTest {

    @Test public void labelSemuaAksi() {
        assertEquals("Tidur", CoreLogic.labelForGestureAction("sleep"));
        assertEquals("App drawer", CoreLogic.labelForGestureAction("drawer"));
        assertEquals("Pencarian aplikasi",
                CoreLogic.labelForGestureAction("search"));
        assertEquals("Panel notifikasi",
                CoreLogic.labelForGestureAction("notifications"));
        assertEquals("Pengaturan launcher",
                CoreLogic.labelForGestureAction("settings"));
        assertEquals("Statistik", CoreLogic.labelForGestureAction("stats"));
        assertEquals("Aplikasi tersembunyi",
                CoreLogic.labelForGestureAction("hidden"));
        assertEquals("Tidak ada", CoreLogic.labelForGestureAction("none"));
    }

    @Test public void labelAksiAsingDanNull() {
        assertEquals("Tidak ada", CoreLogic.labelForGestureAction(null));
        assertEquals("Tidak ada", CoreLogic.labelForGestureAction("terbang"));
        assertEquals("Tidak ada", CoreLogic.labelForGestureAction(""));
    }

    @Test public void validGestureAction() {
        String[] valid = {"none", "sleep", "drawer", "search",
                "notifications", "settings", "stats", "hidden"};
        for (String a : valid) assertTrue(a, CoreLogic.validGestureAction(a));
        assertFalse(CoreLogic.validGestureAction(null));
        assertFalse(CoreLogic.validGestureAction("Sleep"));
        assertFalse(CoreLogic.validGestureAction(""));
    }
}
