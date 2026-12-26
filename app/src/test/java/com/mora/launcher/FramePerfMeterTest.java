package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Histogram alat ukur frame v1.97. */
public class FramePerfMeterTest {

    @Test public void kosongBelumAdaSampel() {
        FramePerfMeter m = new FramePerfMeter();
        assertEquals(0, m.frames());
        assertEquals(-1, m.percentile(95));
        assertTrue(m.summary().contains("Belum ada frame"));
    }

    @Test public void jankDanPersentil() {
        FramePerfMeter m = new FramePerfMeter();
        for (int i = 0; i < 90; i++) m.recordMs(8);
        for (int i = 0; i < 9; i++) m.recordMs(20);
        m.recordMs(50);
        assertEquals(100, m.frames());
        assertEquals(10, m.jank16());
        assertEquals(1, m.jank32());
        assertEquals(8, m.percentile(50));
        assertEquals(20, m.percentile(95));
        assertEquals(20, m.percentile(99));
        assertTrue(m.summary().contains("p95 20ms"));
    }

    @Test public void target120fps() {
        FramePerfMeter m = new FramePerfMeter();
        m.recordNs(8_000_000L);
        m.recordNs(8_333_333L);
        m.recordNs(16_700_000L);
        assertEquals(3, m.frames());
        assertEquals(1, m.jank8());
        assertTrue(m.summary().contains("<=8,3ms (target 120fps): 2 (66.7%)"));
        assertTrue(m.summary().contains("p95 target <=8,3ms:"));
    }

    @Test public void resetMengosongkan() {
        FramePerfMeter m = new FramePerfMeter();
        m.recordMs(200);
        assertEquals(101, m.percentile(99));
        m.reset();
        assertEquals(0, m.frames());
        assertEquals(0, m.jank32());
    }
}
