package com.mora.launcher;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Test;

/** Pemilihan dock otomatis (logika murni effectiveDock). */
public class EffectiveDockTest {

    private static Set<String> set(String... v) {
        return new HashSet<>(Arrays.asList(v));
    }

    private static Map<String, Integer> counts(Object... kv) {
        Map<String, Integer> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], (Integer) kv[i + 1]);
        }
        return m;
    }

    @Test public void manualSajaTanpaAuto() {
        List<String> dock = CoreLogic.effectiveDock(
                Arrays.asList("a", "b", "c"),
                set("a", "b", "c"), set("b"), 4, false,
                Arrays.asList("x"), counts("x", 99), set("a", "b", "c", "x"));
        // b tersembunyi dibuang, auto mati jadi x tidak masuk.
        assertEquals(Arrays.asList("a", "c"), dock);
    }

    @Test public void manualTidakHadirDanDobelDibuang() {
        List<String> dock = CoreLogic.effectiveDock(
                Arrays.asList("a", "hilang", "a", "b", "c", "d"),
                set("a", "b", "c", "d"), set(), 3, false,
                Collections.emptyList(), counts(), set("a", "b", "c", "d"));
        assertEquals(Arrays.asList("a", "b", "c"), dock);
    }

    @Test public void autoMengisiSlotKosong() {
        List<String> dock = CoreLogic.effectiveDock(
                Arrays.asList("a"), set("a"), set(), 4, true,
                Arrays.asList("x", "y", "a", "z"),
                counts("x", 5, "y", 4, "z", 3), set("a", "x", "y", "z"));
        assertEquals(Arrays.asList("a", "x", "y", "z"), dock);
    }

    @Test public void autoMenggantiPalingJarang() {
        // Seri paling jarang: yang terakhir diganti duluan.
        List<String> dock = CoreLogic.effectiveDock(
                Arrays.asList("a", "b", "c"), set("a", "b", "c"), set(),
                3, true, Arrays.asList("d", "e"),
                counts("a", 5, "b", 1, "c", 1, "d", 2, "e", 3),
                set("a", "b", "c", "d", "e"));
        assertEquals(Arrays.asList("a", "e", "d"), dock);
    }

    @Test public void autoSeriTidakChurn() {
        List<String> dock = CoreLogic.effectiveDock(
                Arrays.asList("a", "b"), set("a", "b"), set(), 2, true,
                Arrays.asList("x"), counts("a", 3, "b", 3, "x", 3),
                set("a", "b", "x"));
        assertEquals(Arrays.asList("a", "b"), dock);
    }

    @Test public void kandidatTersembunyiAtauTidakTerpasangDilewati() {
        List<String> dock = CoreLogic.effectiveDock(
                Arrays.asList("a"), set("a"), set("x"), 4, true,
                Arrays.asList("x", "hilang", "y"),
                counts("x", 9, "hilang", 9, "y", 2), set("a", "x", "y"));
        assertEquals(Arrays.asList("a", "y"), dock);
    }
}
