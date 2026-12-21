package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Gestur tepi layar (T.4, v1.67): zona, pemicu, pelepasan. */
public class EdgeGestureTest {

    // Layar 1080x2400, zona 48px (~16dp @3x).
    @Test public void zonaKiriKananAtasTengahBawah() {
        assertEquals(0, CoreLogic.edgeZoneIndex(10, 100, 1080, 2400, 48));
        assertEquals(1, CoreLogic.edgeZoneIndex(10, 1200, 1080, 2400, 48));
        assertEquals(2, CoreLogic.edgeZoneIndex(10, 2300, 1080, 2400, 48));
        assertEquals(3, CoreLogic.edgeZoneIndex(1070, 100, 1080, 2400, 48));
        assertEquals(4, CoreLogic.edgeZoneIndex(1070, 1200, 1080, 2400, 48));
        assertEquals(5, CoreLogic.edgeZoneIndex(1070, 2300, 1080, 2400, 48));
    }

    @Test public void bukanTepiDanInputRusak() {
        assertEquals(-1, CoreLogic.edgeZoneIndex(540, 1200, 1080, 2400, 48));
        assertEquals(-1, CoreLogic.edgeZoneIndex(48, 1200, 1080, 2400, 48));
        assertEquals(-1, CoreLogic.edgeZoneIndex(10, -5, 1080, 2400, 48));
        assertEquals(-1, CoreLogic.edgeZoneIndex(10, 100, 0, 2400, 48));
        assertEquals(-1, CoreLogic.edgeZoneIndex(10, 100, 1080, 2400, 0));
    }

    @Test public void pemicuKeDalamDominanHorizontal() {
        // Ambang 108px (~36dp @3x).
        assertTrue(CoreLogic.edgeGestureTriggered(1, 120, 20, 108));
        assertTrue(CoreLogic.edgeGestureTriggered(4, -120, -20, 108));
        assertFalse(CoreLogic.edgeGestureTriggered(1, 80, 0, 108));
        assertFalse(CoreLogic.edgeGestureTriggered(1, -120, 0, 108));
        assertFalse(CoreLogic.edgeGestureTriggered(4, 120, 0, 108));
        assertFalse(CoreLogic.edgeGestureTriggered(1, 120, 110, 108));
        assertFalse(CoreLogic.edgeGestureTriggered(-1, 200, 0, 108));
    }

    @Test public void pelepasanVertikalAtauKeluar() {
        assertTrue(CoreLogic.edgeGestureRelease(1, 10, 90, 72));
        assertTrue(CoreLogic.edgeGestureRelease(1, -90, 0, 72));
        assertTrue(CoreLogic.edgeGestureRelease(4, 90, 0, 72));
        assertFalse(CoreLogic.edgeGestureRelease(1, 60, 10, 72));
        assertFalse(CoreLogic.edgeGestureRelease(4, -60, -10, 72));
    }

    @Test public void kunciDanDefaultSejajar() {
        assertEquals(6, CoreLogic.EDGE_ACTION_KEYS.length);
        assertEquals(6, CoreLogic.EDGE_ACTION_DEFAULTS.length);
        for (String a : CoreLogic.EDGE_ACTION_DEFAULTS) {
            assertTrue(a, CoreLogic.validGestureAction(a));
        }
    }
}
