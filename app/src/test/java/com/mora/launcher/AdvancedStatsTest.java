package com.mora.launcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/**
 * Parser fallback Java kartu sistem lanjutan (N2, v1.83):
 * hasil harus sama persis dengan parser Rust
 * stat_zram/stat_io/stat_net, termasuk input rusak/kosong.
 */
public class AdvancedStatsTest {

    @Test public void zramNyata() {
        String out = AdvancedStats.parseZram(
                "4294967296\n",
                "lzo lzo-rle [lz4] zstd\n",
                "1073741824 377487360 402653184 0 536870912 12 0 3 0\n",
                "Filename\t\t\t\tType\t\tSize\t\tUsed\t\tPriority\n"
                        + "/dev/block/zram0\t\t\tpartition\t4194300"
                        + "\t1048576\t-2\n",
                "MemTotal:        7845216 kB\n"
                        + "SwapTotal:       4194300 kB\n"
                        + "SwapFree:        3145724 kB\n");
        assertEquals("4294967296,1073741824,1073741824,377487360,"
                + "402653184,2844,lz4", out);
    }

    @Test public void zramDisksizeHilangDariSwaps() {
        assertEquals("2147483648,0,-1,-1,-1,-1,zstd",
                AdvancedStats.parseZram("", "[zstd]", "",
                        "/dev/block/zram0 partition 2097152 0 -2\n",
                        ""));
    }

    @Test public void zramKosongDanRusak() {
        assertEquals("-1,-1,-1,-1,-1,-1,",
                AdvancedStats.parseZram("", "", "", "", ""));
        assertEquals("-1,-1,-1,-1,-1,-1,",
                AdvancedStats.parseZram("abc", "a b", "x y",
                        "rusak", "SwapTotal: x"));
        assertEquals("-1,-1,-1,-1,-1,-1,",
                AdvancedStats.parseZram(null, null, null, null, null));
        // mm_stat nol (ZRAM kosong): rasio tidak tersedia.
        assertEquals("1073741824,-1,0,0,0,-1,lz4",
                AdvancedStats.parseZram("1073741824", "lz4",
                        "0 0 0 0 0 0 0 0 0", "", ""));
    }

    @Test public void ioNyata() {
        assertEquals("mq-deadline|mq-deadline · none|bbr|reno · cubic · bbr",
                AdvancedStats.parseIo("[mq-deadline] none\n", "bbr\n",
                        "reno cubic bbr\n"));
        assertEquals("bfq|none · bfq · kyber|cubic|",
                AdvancedStats.parseIo("none [bfq] kyber", "cubic", ""));
        assertEquals("none|none|bbr2|bbr2 · reno",
                AdvancedStats.parseIo("[none]", "bbr2", "bbr2 reno"));
    }

    @Test public void ioKosongDanRusak() {
        assertEquals("|||", AdvancedStats.parseIo("", "", ""));
        assertEquals("x|x||",
                AdvancedStats.parseIo("rusak!! [x]", "a b", "ok!!"));
        assertEquals("|||",
                AdvancedStats.parseIo(null, null, null));
    }

    @Test public void netNyata() {
        String dev = "Inter-|   Receive |  Transmit\n"
                + " face |bytes packets|bytes packets\n"
                + "    lo: 123456 100 0 0 0 0 0 0"
                + " 123456 100 0 0 0 0 0 0\n"
                + "  wlan0: 1000000 900 0 0 0 0 0 0"
                + " 200000 800 0 0 0 0 0 0\n"
                + "  rmnet0: 500000 400 0 0 0 0 0 0"
                + " 100000 300 0 0 0 0 0 0\n";
        assertArrayEquals(new long[]{1500000L, 300000L, 2L},
                AdvancedStats.parseNet(dev));
    }

    @Test public void netKosongDanRusak() {
        assertArrayEquals(new long[]{-1L, -1L, 0L},
                AdvancedStats.parseNet(""));
        assertArrayEquals(new long[]{-1L, -1L, 0L},
                AdvancedStats.parseNet(null));
        assertArrayEquals(new long[]{-1L, -1L, 0L},
                AdvancedStats.parseNet(
                        "rusak tanpa titik dua\nlo: 1 2 3\n"));
        assertArrayEquals(new long[]{10L, 20L, 1L},
                AdvancedStats.parseNet(
                        "wlan0: abc 1 0 0 0 0 0 0 5 1 0 0 0 0 0 0\n"
                                + "wlan1: 10 1 0 0 0 0 0 0"
                                + " 20 1 0 0 0 0 0 0\n"));
    }

    @Test public void backupStatsAdvanced() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(
                "# Mora Launcher backup\nstatsAdvanced=b:true\n");
        assertNull(r.error);
        assertEquals(Boolean.TRUE, r.parsed.get("statsAdvanced"));
        // Tipe salah ditolak; backup lama tanpa kunci diterima.
        assertEquals(true, CoreLogic.parseBackup(
                "# Mora Launcher backup\nstatsAdvanced=i:1\n").error
                != null);
        assertNull(CoreLogic.parseBackup(
                "# Mora Launcher backup\ncols=i:5\n").error);
    }
}
