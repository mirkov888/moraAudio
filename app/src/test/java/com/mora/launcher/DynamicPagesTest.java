package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Halaman beranda dinamis 1..8 (v2.3 hapus halaman kosong). */
public class DynamicPagesTest {

    @Test public void kunciGenerikPerHalaman() {
        assertEquals("pinned_1", CoreLogic.pinnedKeyForPage(0));
        assertEquals("pinned_8", CoreLogic.pinnedKeyForPage(7));
        assertEquals("pos_3", CoreLogic.posKeyForPage(2));
        // Di luar rentang di-clamp, tidak pernah kunci liar.
        assertEquals("pinned_1", CoreLogic.pinnedKeyForPage(-5));
        assertEquals("pos_8", CoreLogic.posKeyForPage(99));
        assertEquals(0, CoreLogic.clampPage(-1));
        assertEquals(7, CoreLogic.clampPage(8));
    }

    @Test public void backupBaruSkemaGenerik() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(
                "# Mora Launcher backup v3\n"
                + "homePages=i:99\n"
                + "pinned_3=s:com.whatsapp\n"
                + "pos_3=s:com.whatsapp=10:20\n"
                + "folders=s:f1~7~Jauh~com.whatsapp\n");
        assertNull(r.error);
        assertEquals(8, r.parsed.get("homePages"));
        assertEquals("com.whatsapp", r.parsed.get("pinned_3"));
        assertEquals("com.whatsapp=10.0:20.0", r.parsed.get("pos_3"));
    }

    @Test public void backupLamaDimigrasiKeKunciBaru() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(
                "# Mora Launcher backup v2\n"
                + "pinned=s:com.whatsapp\n"
                + "pinned2=s:org.telegram.messenger\n"
                + "homePos=s:com.whatsapp=1:2\n"
                + "homePos2=s:org.telegram.messenger=3:4\n");
        assertNull(r.error);
        assertEquals("com.whatsapp", r.parsed.get("pinned_1"));
        assertEquals("org.telegram.messenger", r.parsed.get("pinned_2"));
        assertEquals("com.whatsapp=1.0:2.0", r.parsed.get("pos_1"));
        assertEquals("org.telegram.messenger=3.0:4.0",
                r.parsed.get("pos_2"));
        assertTrue(!r.parsed.containsKey("pinned"));
        assertTrue(!r.parsed.containsKey("homePos2"));
    }

    @Test public void lamaDanBaruDobelDitolak() {
        assertNotNull(CoreLogic.parseBackup(
                "# Mora Launcher backup\n"
                + "pinned=s:com.whatsapp\n"
                + "pinned_1=s:com.whatsapp\n").error);
        assertNotNull(CoreLogic.parseBackup(
                "# Mora Launcher backup\n"
                + "pinned_9=s:com.whatsapp\n").error);
        assertNotNull(CoreLogic.parseBackup(
                "# Mora Launcher backup\nhomePages=b:true\n").error);
    }

    @Test public void satuHalamanDanGeserHapus() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(
                "# Mora Launcher backup v3\nhomePages=i:1\n"
                + "themedMonet=b:true\ntiltPages=b:false\n"
                + "glassStyle=i:9\n");
        assertNull(r.error);
        assertEquals(1, r.parsed.get("homePages"));
        assertEquals(4, r.parsed.get("glassStyle"));
        assertEquals(0, CoreLogic.shiftedPageAfterDelete(0, 1));
        assertEquals(1, CoreLogic.shiftedPageAfterDelete(2, 1));
        assertEquals(0, CoreLogic.shiftedPageAfterDelete(1, 0));
    }
}
