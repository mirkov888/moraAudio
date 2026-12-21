package com.mora.launcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Resize widget tarik tepi (Fase 2.2, v1.56): snap grid +
 *  batas min/max provider + canvas, tepi seberang tetap. */
public class WidgetResizeTest {

    private int[] rect(int side, int delta) {
        int[] out = new int[4];
        // Canvas 1000x1600, grid kolom 200, baris 260; widget
        // di (200,260) ukuran 400x260; min 150x100, tanpa max.
        CoreLogic.resizeWidgetRect(out, side, 200, 260, 400, 260,
                delta, 200, 260, 150, 100, 0, 0, 1000, 1600);
        return out;
    }

    @Test public void snapKeGridTerdekat() {
        assertEquals(600, CoreLogic.snapEdgeToGrid(610, 200));
        assertEquals(800, CoreLogic.snapEdgeToGrid(710, 200));
        assertEquals(0, CoreLogic.snapEdgeToGrid(40, 200));
        // Step rusak: tepi apa adanya, tidak crash.
        assertEquals(123, CoreLogic.snapEdgeToGrid(123, 0));
    }

    @Test public void tarikKananSnapDanKiriTetap() {
        // Tepi kanan 600+150=750 snap ke 800: lebar 600.
        assertArrayEquals(new int[]{200, 260, 600, 260},
                rect(CoreLogic.RESIZE_RIGHT, 150));
        // Tarik kecil belum melewati tengah sel: tetap.
        assertArrayEquals(new int[]{200, 260, 400, 260},
                rect(CoreLogic.RESIZE_RIGHT, 60));
    }

    @Test public void tarikKiriKananTetap() {
        // Tepi kiri 200-150=50 snap ke 0: lebar 600, kanan tetap 600.
        assertArrayEquals(new int[]{0, 260, 600, 260},
                rect(CoreLogic.RESIZE_LEFT, -150));
        // Menyusut dari kiri: 200+150=350 snap 400, lebar 200.
        assertArrayEquals(new int[]{400, 260, 200, 260},
                rect(CoreLogic.RESIZE_LEFT, 150));
    }

    @Test public void tarikAtasBawah() {
        // Bawah 520+200=720 snap 780: tinggi 520.
        assertArrayEquals(new int[]{200, 260, 400, 520},
                rect(CoreLogic.RESIZE_BOTTOM, 200));
        // Atas 260-200=60 snap 0: tinggi 520, bawah tetap 520.
        assertArrayEquals(new int[]{200, 0, 400, 520},
                rect(CoreLogic.RESIZE_TOP, -200));
    }

    @Test public void minimumProviderDihormati() {
        // Menyusut jauh dari kanan: lebar berhenti di min 150.
        assertArrayEquals(new int[]{200, 260, 150, 260},
                rect(CoreLogic.RESIZE_RIGHT, -900));
        // Menyusut dari kiri: kiri menyesuaikan, kanan tetap.
        assertArrayEquals(new int[]{450, 260, 150, 260},
                rect(CoreLogic.RESIZE_LEFT, 900));
        // Tinggi minimum 100 dari bawah.
        assertArrayEquals(new int[]{200, 260, 400, 100},
                rect(CoreLogic.RESIZE_BOTTOM, -900));
    }

    @Test public void maksimumProviderDanCanvas() {
        int[] out = new int[4];
        // Max provider 500 menang atas snap 800.
        CoreLogic.resizeWidgetRect(out, CoreLogic.RESIZE_RIGHT,
                200, 260, 400, 260, 900, 200, 260,
                150, 100, 500, 0, 1000, 1600);
        assertArrayEquals(new int[]{200, 260, 500, 260}, out);
        // Tanpa max: berhenti di tepi canvas (1000-200=800).
        assertArrayEquals(new int[]{200, 260, 800, 260},
                rect(CoreLogic.RESIZE_RIGHT, 900));
        // Max lebih kecil dari min (provider rusak): max menang,
        // sama seperti preset lama.
        CoreLogic.resizeWidgetRect(out, CoreLogic.RESIZE_RIGHT,
                200, 260, 400, 260, 900, 200, 260,
                300, 100, 200, 0, 1000, 1600);
        assertArrayEquals(new int[]{200, 260, 200, 260}, out);
    }

    @Test public void canvasSempitMenangAtasMinimum() {
        int[] out = new int[4];
        // Ruang canvas dari kiri hanya 120 < min 150: tidak keluar.
        CoreLogic.resizeWidgetRect(out, CoreLogic.RESIZE_RIGHT,
                880, 260, 100, 260, 900, 200, 260,
                150, 100, 0, 0, 1000, 1600);
        assertArrayEquals(new int[]{880, 260, 120, 260}, out);
    }
}
