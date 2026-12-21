package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** Smart Search drawer: kalkulator + konverter satuan. */
public class SmartSearchTest {

    @Test public void kalkulatorDasar() {
        assertEquals("96", CoreLogic.smartSearchResult("12*8"));
        assertEquals("3,5", CoreLogic.smartSearchResult("(3+4)/2"));
        assertEquals("6", CoreLogic.smartSearchResult("2x3"));
        assertEquals("512", CoreLogic.smartSearchResult("2^3^2"));
        assertEquals("1,5", CoreLogic.smartSearchResult("50%+1"));
        assertEquals("1.000", CoreLogic.smartSearchResult("999+1"));
    }

    @Test public void kalkulatorRusakNull() {
        assertNull(CoreLogic.smartSearchResult(null));
        assertNull(CoreLogic.smartSearchResult("12"));
        assertNull(CoreLogic.smartSearchResult("abc"));
        assertNull(CoreLogic.smartSearchResult("1+"));
        assertNull(CoreLogic.smartSearchResult("((2+3)"));
        assertNull(CoreLogic.smartSearchResult("1/0"));
        assertNull(CoreLogic.smartSearchResult(""));
    }

    @Test public void konversiSatuan() {
        assertEquals("6,213712 mil",
                CoreLogic.smartSearchResult("10 km ke mil"));
        assertEquals("39,370079 inci",
                CoreLogic.smartSearchResult("100 cm ke inci"));
        assertEquals("1.024 mb", CoreLogic.smartSearchResult("1 gb ke mb"));
        assertEquals("89,6 f", CoreLogic.smartSearchResult("32 c ke f"));
        assertEquals("-40 f", CoreLogic.smartSearchResult("-40 c ke f"));
        assertEquals("96,56064 kmh",
                CoreLogic.smartSearchResult("60 mph ke kmh"));
        assertEquals("100 cm", CoreLogic.smartSearchResult("1 m ke cm"));
    }

    @Test public void konversiRusakNull() {
        // Beda jenis satuan ditolak, bukan hasil ngawur.
        assertNull(CoreLogic.smartSearchResult("100 m ke kg"));
        assertNull(CoreLogic.smartSearchResult("5 xyz ke m"));
        assertNull(CoreLogic.smartSearchResult("10 km ke"));
    }
}
