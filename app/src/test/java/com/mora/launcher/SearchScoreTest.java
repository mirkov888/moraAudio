package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.Test;

/** Skor pencarian fallback Java (tanpa native Rust). */
public class SearchScoreTest {

    private static int score(String label, String pkg, String q) {
        return CoreLogic.searchScoreFallback(label, pkg,
                pkg + "/.Main#0", q, Collections.emptyMap(),
                Collections.emptySet(), Collections.emptySet());
    }

    @Test public void urutanSkor() {
        assertEquals(1000, score("WhatsApp", "com.whatsapp", "whatsapp"));
        assertEquals(900, score("WhatsApp", "com.whatsapp", "whats"));
        assertEquals(800, score("Google Photos", "com.google.photos", "photos"));
        assertEquals(750, score("Google Photos", "com.google.photos", "gp"));
        assertEquals(650, score("MyWhatsApp", "com.contoh", "whats"));
        assertEquals(450, score("WhatsApp", "com.whatsapp", "whtsp"));
        assertEquals(350, score("Chat", "com.contoh.messenger", "messenger"));
        assertEquals(-1, score("Chat", "com.contoh", "xyz"));
    }

    @Test public void alias() {
        assertEquals(850, score("Chat", "com.whatsapp", "wa"));
        assertTrue(score("WhatsApp", "com.whatsapp", "wa") >= 850);
    }

    @Test public void bonusFrekuensiPinDock() {
        String key = "com.whatsapp/.Main#0";
        Map<String, Integer> counts = new HashMap<>();
        counts.put(key, 100); // bonus frekuensi di-cap 60
        Set<String> pinned = new HashSet<>(Collections.singleton(key));
        Set<String> dock = new HashSet<>(Collections.singleton(key));
        assertEquals(1000 + 60 + 25 + 20,
                CoreLogic.searchScoreFallback("WhatsApp", "com.whatsapp",
                        key, "whatsapp", counts, pinned, dock));
        // Tanpa cocok sama sekali bonus tidak ikut.
        assertEquals(-1, CoreLogic.searchScoreFallback("WhatsApp",
                "com.whatsapp", key, "xyz", counts, pinned, dock));
    }

    @Test public void normalizeAksen() {
        assertEquals("cafe", CoreLogic.normalizeSearchFallback("  Café "));
        assertEquals("", CoreLogic.normalizeSearchFallback(null));
        assertTrue(CoreLogic.isSubsequence("whtsp", "whatsapp"));
    }
}
