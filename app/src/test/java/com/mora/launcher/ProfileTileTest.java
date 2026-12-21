package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Tile profil sekali ketuk Ekosistem Mora (T.1, v1.63). */
public class ProfileTileTest {

    @Test public void pemetaanTileTetap() {
        assertEquals("Hemat", CoreLogic.PROFILE_TILE_NAMES[0]);
        assertEquals("hemat", CoreLogic.PROFILE_TILE_OPT[0]);
        assertEquals("balanced", CoreLogic.PROFILE_TILE_NET[0]);
        assertEquals("balanced", CoreLogic.PROFILE_TILE_OPT[1]);
        assertEquals("balanced", CoreLogic.PROFILE_TILE_NET[1]);
        assertEquals("performance", CoreLogic.PROFILE_TILE_OPT[2]);
        assertEquals("game", CoreLogic.PROFILE_TILE_NET[2]);
        assertTrue(CoreLogic.validProfileTile(0));
        assertTrue(CoreLogic.validProfileTile(2));
        assertFalse(CoreLogic.validProfileTile(3));
        assertFalse(CoreLogic.validProfileTile(-1));
        assertNull(CoreLogic.profileApplyScript(3));
        assertNull(CoreLogic.profileApplyScript(-1));
    }

    @Test public void tileTerpilihDariStateNyata() {
        assertEquals(0, CoreLogic.selectedProfileTile(
                "hemat", "balanced", "0"));
        assertEquals(1, CoreLogic.selectedProfileTile(
                "balanced", "balanced", ""));
        assertEquals(2, CoreLogic.selectedProfileTile(
                "performance", "game", "0"));
        // Gaming tidak ikut tile; auto nyala = tidak ada terpilih.
        assertEquals(-1, CoreLogic.selectedProfileTile(
                "gaming", "game", "0"));
        assertEquals(-1, CoreLogic.selectedProfileTile(
                "performance", "game", "1"));
        assertEquals(-1, CoreLogic.selectedProfileTile("", "", ""));
    }

    @Test public void scriptOptimizeUrutanWebui() {
        String s = CoreLogic.profileApplyScript(2);
        int base = s.indexOf("base_profile");
        int prof = s.indexOf("> \"$opt/profile\"");
        int auto = s.indexOf("rm -f \"$opt/.auto_state\"");
        int apply = s.indexOf("(cd \"$opt\" && sh apply.sh");
        assertTrue(base >= 0 && prof > base && auto > prof
                && apply > auto);
        assertTrue(s.contains("'performance'"));
        // Cek modul aktif + id persis sebelum menulis.
        assertTrue(s.contains("grep -qx 'id=mora_optimize'"));
        assertTrue(s.contains("[ -e \"$opt/disable\" ]"));
        assertTrue(s.contains("[ -e \"$opt/remove\" ]"));
        // Verifikasi baca ulang sesudah apply.
        assertTrue(s.indexOf("__OPT__=verifyfail") > apply);
    }

    @Test public void scriptNetworkHanyaDuaBaris() {
        String s = CoreLogic.profileApplyScript(0);
        assertTrue(s.contains("grep -qx 'id=mora_network'"));
        assertTrue(s.contains("[ -e \"$net/disable\" ]"));
        // Hanya preset=/auto_mode= ditulis ulang via awk,
        // config.conf tidak ditulis dari nol.
        assertTrue(s.contains("awk -v p='balanced'"));
        assertTrue(s.contains("auto_mode=0"));
        assertTrue(s.contains("cat \"$net/.config.mora.tmp\" "
                + "> \"$net/config.conf\""));
        assertFalse(s.contains("> \"$net/config.conf\" <<"));
        int apply = s.indexOf("(cd \"$net\" && sh apply.sh");
        assertTrue(apply > 0);
        assertTrue(s.indexOf("__NET__=verifyfail") > apply);
    }

    @Test public void penandaOutput() {
        String out = "noise\n__OPT__=ok\n__OPT_BASE__=hemat\n"
                + "__NET__=missing\n__NET_AUTO__=0\n";
        assertEquals("ok", CoreLogic.profileMarker(out, "OPT"));
        assertEquals("hemat",
                CoreLogic.profileMarker(out, "OPT_BASE"));
        assertEquals("missing",
                CoreLogic.profileMarker(out, "NET"));
        assertEquals("", CoreLogic.profileMarker(out, "NET_EFF"));
        assertEquals("", CoreLogic.profileMarker(null, "OPT"));
    }
}
