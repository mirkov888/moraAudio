package com.mora.launcher;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;

/**
 * Glass frosted Monet (v1.98): semua permukaan yang
 * memang glass/transparan di launcher (kartu cuaca,
 * media, search home, dock, bar Fennec, folder, menu,
 * kartu Settings/Statistik, drawer search/saran/chip,
 * widget placeholder, panel bubble). Permukaan solid
 * (Kartu Pastel jam, drawer hitam, ikon) tidak diubah.
 *
 * Warna diambil dari dynamic color sistem Android 12+
 * (system_accent1/2, system_neutral1/2) lewat identifier
 * runtime supaya API 29/30 tidak menyentuh konstanta baru.
 * Di bawah API 31 atau bila warna sistem tidak tersedia,
 * fallback palet pastel Mora. Permukaan semi-transparan
 * bergradasi + highlight atas + border tipis; bila blur
 * wallpaper sistem (cross-window) sedang aktif, translucency
 * ini memperlihatkan wallpaper buram di belakang kartu.
 * RenderEffect tidak dipasang ke kartu karena itu memburamkan
 * isi kartu sendiri (teks/ikon), bukan latar di belakangnya.
 *
 * Dibuat hanya saat toggle menyala; mati = class ini tidak
 * dipakai dan ketiga kartu persis v1.97. Tidak ada timer,
 * listener, atau kerja per frame: palet dibaca ulang hanya
 * saat toggle berubah / launcher resume / restore.
 */
final class FrostedMonet {

    static final class Palette {
        final int surfaceTop, surfaceBottom, border;
        final int text, subText, accent, accent2;
        final boolean dynamic;

        Palette(int surfaceTop, int surfaceBottom, int border,
                int text, int subText, int accent, int accent2,
                boolean dynamic) {
            this.surfaceTop = surfaceTop;
            this.surfaceBottom = surfaceBottom;
            this.border = border;
            this.text = text;
            this.subText = subText;
            this.accent = accent;
            this.accent2 = accent2;
            this.dynamic = dynamic;
        }
    }

    private FrostedMonet() { }

    static Palette from(Context ctx) {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                Resources r = ctx.getResources();
                int n900 = sysColor(r, "system_neutral1_900");
                int n50 = sysColor(r, "system_neutral1_50");
                int n2_100 = sysColor(r, "system_neutral2_100");
                int a1_200 = sysColor(r, "system_accent1_200");
                int a1_700 = sysColor(r, "system_accent1_700");
                int a2_200 = sysColor(r, "system_accent2_200");
                if (n900 != 0 && n50 != 0 && a1_200 != 0) {
                    int surface = blend(n900, a1_700 != 0
                            ? a1_700 : a1_200, 0.28f);
                    return new Palette(
                            withAlpha(blend(surface, 0xFFFFFFFF,
                                    0.16f), 150),
                            withAlpha(surface, 128),
                            withAlpha(a1_200, 115),
                            withAlpha(n50, 245),
                            withAlpha(n2_100 != 0 ? n2_100 : n50,
                                    225),
                            a1_200,
                            a2_200 != 0 ? a2_200 : a1_200,
                            true);
                }
            } catch (Exception ignored) { }
        }
        // Fallback pastel Mora (API <31 / dynamic tidak ada).
        int surface = blend(0xFF241E38, 0xFF7C4D8C, 0.30f);
        return new Palette(
                withAlpha(blend(surface, 0xFFFFFFFF, 0.16f), 150),
                withAlpha(surface, 128),
                withAlpha(0xFFF9A8D4, 115),
                withAlpha(0xFFFFFFFF, 245),
                withAlpha(0xFFF5E6F5, 225),
                0xFFF9A8D4, 0xFF6EE7B7, false);
    }

    private static int sysColor(Resources r, String name) {
        int id = r.getIdentifier(name, "color", "android");
        return id == 0 ? 0 : r.getColor(id, null);
    }

    /** Drawable frosted; alphaScale >1 untuk menu/popup
     *  yang butuh lebih pekat demi kontras teks. */
    static GradientDrawable drawable(Palette p, float radiusPx,
            float strokePx, float alphaScale) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{
                    withAlpha(p.surfaceTop, Math.round(
                            ((p.surfaceTop >>> 24) & 0xFF)
                                    * alphaScale)),
                    withAlpha(p.surfaceBottom, Math.round(
                            ((p.surfaceBottom >>> 24) & 0xFF)
                                    * alphaScale))});
        g.setCornerRadius(radiusPx);
        g.setStroke(Math.max(1, Math.round(strokePx)), p.border);
        return g;
    }

    /** Pasang permukaan frosted ke satu kartu, radius sama. */
    static void applyCard(View v, Palette p, float radiusPx,
            float strokePx) {
        v.setBackground(drawable(p, radiusPx, strokePx, 1f));
        v.setElevation(strokePx * 5f);
    }

    // ---- Logika warna murni (diuji unit test) ----

    static int withAlpha(int color, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (a << 24) | (color & 0x00FFFFFF);
    }

    static int blend(int c1, int c2, float t) {
        float k = Math.max(0f, Math.min(1f, t));
        int r = Math.round(red(c1) + (red(c2) - red(c1)) * k);
        int g = Math.round(green(c1)
                + (green(c2) - green(c1)) * k);
        int b = Math.round(blue(c1) + (blue(c2) - blue(c1)) * k);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    static int red(int c) { return (c >> 16) & 0xFF; }
    static int green(int c) { return (c >> 8) & 0xFF; }
    static int blue(int c) { return c & 0xFF; }

    /** Luminansi relatif 0..1 untuk cek kontras teks. */
    static double luminance(int c) {
        return (0.2126 * lin(red(c)) + 0.7152 * lin(green(c))
                + 0.0722 * lin(blue(c)));
    }

    private static double lin(int v) {
        double s = v / 255.0;
        return s <= 0.03928 ? s / 12.92
                : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    static double contrast(int fg, int bg) {
        double l1 = luminance(fg), l2 = luminance(bg);
        double hi = Math.max(l1, l2), lo = Math.min(l1, l2);
        return (hi + 0.05) / (lo + 0.05);
    }
}
