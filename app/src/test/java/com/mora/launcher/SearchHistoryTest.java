package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** N5 (v1.89): riwayat pencarian lokal + backup toggle saja. */
public class SearchHistoryTest {

    @Test
    public void addNewestFirstNoDuplicatesMax20() {
        List<String> h = SearchHistory.add(
                Arrays.asList("wifi", "bluetooth"), "Bluetooth");
        assertEquals(Arrays.asList("Bluetooth", "wifi"), h);
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            many = SearchHistory.add(many, "q" + i);
        }
        assertEquals(20, many.size());
        assertEquals("q24", many.get(0));
        assertEquals("q5", many.get(19));
    }

    @Test
    public void serializeParseRoundTripAndClean() {
        List<String> h = Arrays.asList("wa", "10 km ke mil", "wifi");
        assertEquals(h, SearchHistory.parse(
                SearchHistory.serialize(h)));
        assertEquals("", SearchHistory.clean("  \u0001\u001f "));
        assertEquals("wifi", SearchHistory.clean("  wifi  "));
        assertTrue(SearchHistory.parse(null).isEmpty());
        assertTrue(SearchHistory.parse("").isEmpty());
        // Data rusak/duplikat dibersihkan saat parse.
        assertEquals(Arrays.asList("a", "b"),
                SearchHistory.parse("a\u001fA\u001f\u001fb"));
    }

    @Test
    public void removeOne() {
        assertEquals(Arrays.asList("wifi"),
                SearchHistory.remove(
                        Arrays.asList("wifi", "Bluetooth"),
                        "bluetooth"));
    }

    @Test
    public void backupToggleOnlyDataNotIncluded() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(
                "# Mora Launcher backup\nsearchHistory=b:true\n");
        assertEquals(Boolean.TRUE, r.parsed.get("searchHistory"));
        assertNotNull(CoreLogic.parseBackup(
                "# Mora Launcher backup\nsearchHistory=i:1\n").error);
        // Data riwayat tidak ikut backup: kunci data ditolak
        // sebagai kunci asing, backup lama tetap diterima.
        assertNotNull(CoreLogic.parseBackup(
                "# Mora Launcher backup\nsearchHistoryData=s:wa\n")
                .error);
        assertTrue(CoreLogic.parseBackup(
                "# Mora Launcher backup\ncols=i:5\n").error == null);
    }
}
