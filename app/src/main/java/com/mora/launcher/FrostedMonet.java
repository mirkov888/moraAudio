package com.mora.launcher;

import android.Manifest;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;

/**
 * Glass frosted Monet (v1.98, diperkuat v1.99): semua
 * permukaan yang memang glass/transparan di launcher
 * (kartu cuaca, media, search home, dock, bar Fennec,
 * folder, menu, kartu Settings/Statistik, drawer
 * search/saran/chip, widget placeholder, panel bubble).
 * Permukaan solid (Kartu Pastel jam, drawer hitam, ikon)
 * tidak diubah.
 *
 * v1.98 tidak terlihat di HP: toggle default mati dan
 * tint neutral gelap alpha 128-150 menutup wallpaper,
 * tanpa blur latar di beranda (blur sistem hanya saat
 * drawer/menu). v1.99: default nyala (kunci pref hanya
 * ditulis saat user menyentuh toggle, jadi instalasi
 * lama yang belum pernah menyentuhnya langsung frosted;
 * yang sengaja mematikan tetap dihormati), tint Monet
 * terang jauh lebih transparan, highlight specular
 * atas/kiri, border terang, dan backdrop blur nyata:
 * salinan wallpaper statis diburamkan sekali (downscale
 * + box blur + saturasi naik), di-cache, lalu digambar
 * di dalam mask radius kartu dengan offset posisi kartu
 * di layar. Blur tidak dihitung ulang per frame/scroll/
 * tick media; cache dibuang hanya bila warna wallpaper
 * atau ukuran layar berubah. Wallpaper live / izin foto
 * belum diberikan / API lama = fallback translucency
 * kuat + specular (wallpaper tetap tembus terlihat),
 * tanpa meminta izin baru. RenderEffect tidak dipasang
 * ke kartu karena itu memburamkan isi kartu sendiri.
 */
final class FrostedMonet {

    /** Intensitas: 0 Ringan, 1 Sedang, 2 Kuat (default). */
    static final int INTENSITY_DEFAULT = 2;

    static final class Palette {
        final int tintTop, tintBottom, border;
        final int text, subText, accent, accent2;
        final boolean dynamic;

        Palette(int tintTop, int tintBottom, int border,
                int text, int subText, int accent, int accent2,
                boolean dynamic) {
            this.tintTop = tintTop;
            this.tintBottom = tintBottom;
            this.border = border;
            this.text = text;
            this.subText = subText;
            this.accent = accent;
            this.accent2 = accent2;
            this.dynamic = dynamic;
        }
    }

    private FrostedMonet() { }

    static int clampIntensity(int v) {
        return Math.max(0, Math.min(2, v));
    }

    /** Alpha tint atas per intensitas (makin kuat makin
     *  transparan, wallpaper makin tembus). */
    static int tintAlphaTop(int intensity) {
        switch (clampIntensity(intensity)) {
            case 0: return 148;
            case 1: return 108;
            default: return 72;
        }
    }

    static int tintAlphaBottom(int intensity) {
        switch (clampIntensity(intensity)) {
            case 0: return 128;
            case 1: return 88;
            default: return 54;
        }
    }

    /** Alpha highlight specular atas per intensitas. */
    static int specularAlpha(int intensity) {
        switch (clampIntensity(intensity)) {
            case 0: return 70;
            case 1: return 100;
            default: return 135;
        }
    }

    static Palette from(Context ctx) {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                Resources r = ctx.getResources();
                int n50 = sysColor(r, "system_neutral1_50");
                int n2_100 = sysColor(r, "system_neutral2_100");
                int a1_200 = sysColor(r, "system_accent1_200");
                int a1_300 = sysColor(r, "system_accent1_300");
                int a2_200 = sysColor(r, "system_accent2_200");
                if (n50 != 0 && a1_200 != 0) {
                    // Tint terang jenuh Monet, bukan neutral
                    // gelap: wallpaper harus tembus terlihat.
                    int top = blend(blend(a1_200, 0xFFFFFFFF,
                            0.38f), a2_200 != 0 ? a2_200 : a1_200,
                            0.22f);
                    int bottom = blend(a1_300 != 0 ? a1_300
                            : a1_200, 0xFF101018, 0.30f);
                    return new Palette(top, bottom,
                            withAlpha(blend(a1_200, 0xFFFFFFFF,
                                    0.55f), 215),
                            withAlpha(n50, 248),
                            withAlpha(n2_100 != 0 ? n2_100 : n50,
                                    232),
                            a1_200,
                            a2_200 != 0 ? a2_200 : a1_200,
                            true);
                }
            } catch (Exception ignored) { }
        }
        // Fallback pastel Mora (API <31 / dynamic tidak ada).
        return new Palette(
                blend(0xFFF9A8D4, 0xFFFFFFFF, 0.38f),
                blend(0xFF7C4D8C, 0xFF101018, 0.30f),
                withAlpha(0xFFFBCFE8, 215),
                withAlpha(0xFFFFFFFF, 248),
                withAlpha(0xFFF5E6F5, 232),
                0xFFF9A8D4, 0xFF6EE7B7, false);
    }

    private static int sysColor(Resources r, String name) {
        int id = r.getIdentifier(name, "color", "android");
        return id == 0 ? 0 : r.getColor(id, null);
    }

    // ---------- Backdrop blur wallpaper (cache) ----------

    private static Bitmap backdropCache = null;
    private static int backdropKey = 0;
    private static long backdropCheckedAt = 0L;
    private static boolean backdropTried = false;

    /**
     * Bitmap wallpaper statis yang sudah diburamkan +
     * saturasi naik, ukuran ~1/6 layar. Null bila wallpaper
     * live, izin foto belum ada, atau gagal: pemanggil
     * fallback translucency. Dicek ulang maks tiap 5 detik
     * dan hanya dibangun ulang bila warna wallpaper /
     * ukuran layar berubah.
     */
    static synchronized Bitmap backdrop(Context ctx) {
        long now = System.currentTimeMillis();
        if (backdropTried && now - backdropCheckedAt < 5000L) {
            return backdropCache;
        }
        backdropCheckedAt = now;
        backdropTried = true;
        try {
            WallpaperManager wm = WallpaperManager
                    .getInstance(ctx);
            if (wm == null || wm.getWallpaperInfo() != null) {
                backdropCache = null;
                return null; // live wallpaper: jangan palsu
            }
            boolean allowed = ctx.checkSelfPermission(
                    Manifest.permission.READ_MEDIA_IMAGES)
                    == PackageManager.PERMISSION_GRANTED
                    || ctx.checkSelfPermission(
                    Manifest.permission.READ_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
            if (!allowed) {
                backdropCache = null;
                return null;
            }
            int key = backdropKeyOf(ctx, wm);
            if (backdropCache != null && key == backdropKey) {
                return backdropCache;
            }
            Drawable d = wm.getDrawable();
            if (d == null) {
                backdropCache = null;
                return null;
            }
            android.util.DisplayMetrics dm = ctx.getResources()
                    .getDisplayMetrics();
            int sw = Math.max(1, dm.widthPixels);
            int sh = Math.max(1, dm.heightPixels);
            int bw = Math.max(48, sw / 6);
            int bh = Math.max(48, sh / 6);
            Bitmap small = Bitmap.createBitmap(bw, bh,
                    Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(small);
            // Cover-crop wallpaper ke aspek layar.
            int dw = Math.max(1, d.getIntrinsicWidth());
            int dh = Math.max(1, d.getIntrinsicHeight());
            float scale = Math.max((float) bw / dw,
                    (float) bh / dh);
            int w = Math.round(dw * scale);
            int h = Math.round(dh * scale);
            d.setBounds((bw - w) / 2, (bh - h) / 2,
                    (bw + w) / 2, (bh + h) / 2);
            Paint sat = new Paint(Paint.FILTER_BITMAP_FLAG);
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1.35f);
            sat.setColorFilter(new ColorMatrixColorFilter(cm));
            c.saveLayer(null, sat);
            d.draw(c);
            c.restore();
            boxBlur(small, 6);
            boxBlur(small, 6);
            backdropCache = small;
            backdropKey = key;
            return small;
        } catch (Exception e) {
            backdropCache = null;
            return null;
        }
    }

    private static int backdropKeyOf(Context ctx,
            WallpaperManager wm) {
        int key = 0;
        try {
            if (Build.VERSION.SDK_INT >= 27) {
                android.app.WallpaperColors wc = wm
                        .getWallpaperColors(
                                WallpaperManager.FLAG_SYSTEM);
                if (wc != null) {
                    key = wc.getPrimaryColor().toArgb() * 31
                            + (wc.getSecondaryColor() != null
                            ? wc.getSecondaryColor().toArgb()
                            : 0);
                    key = key * 31 + (wc.getTertiaryColor()
                            != null
                            ? wc.getTertiaryColor().toArgb()
                            : 0);
                }
            }
        } catch (Exception ignored) { }
        android.util.DisplayMetrics dm = ctx.getResources()
                .getDisplayMetrics();
        return key * 31 + dm.widthPixels * 7
                + dm.heightPixels;
    }

    /** Box blur in-place dua arah; bitmap kecil saja. */
    static void boxBlur(Bitmap bmp, int radius) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        if (w < 3 || h < 3 || radius < 1) return;
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        int[] tmp = new int[w * h];
        blurPass(px, tmp, w, h, radius, true);
        blurPass(tmp, px, w, h, radius, false);
        bmp.setPixels(px, 0, w, 0, 0, w, h);
    }

    private static void blurPass(int[] src, int[] dst,
            int w, int h, int radius, boolean horizontal) {
        int span = radius * 2 + 1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                long a = 0, r = 0, g = 0, b = 0;
                for (int k = -radius; k <= radius; k++) {
                    int sx = horizontal
                            ? Math.max(0, Math.min(w - 1, x + k))
                            : x;
                    int sy = horizontal ? y
                            : Math.max(0, Math.min(h - 1, y + k));
                    int c = src[sy * w + sx];
                    a += (c >>> 24) & 0xFF;
                    r += red(c); g += green(c); b += blue(c);
                }
                dst[y * w + x] = ((int) (a / span) << 24)
                        | ((int) (r / span) << 16)
                        | ((int) (g / span) << 8)
                        | (int) (b / span);
            }
        }
    }

    // ---------- Drawable frosted ----------

    /**
     * Drawable frosted; alphaScale >1 untuk menu/popup
     * yang butuh lebih pekat demi kontras teks. Backdrop
     * boleh null (fallback translucency kuat).
     */
    static GradientDrawable drawable(Palette p, float radiusPx,
            float strokePx, float alphaScale, int intensity,
            Bitmap backdrop, int screenW, int screenH) {
        return new FrostedDrawable(p, radiusPx, strokePx,
                alphaScale, clampIntensity(intensity),
                backdrop, screenW, screenH);
    }

    /** Pasang permukaan frosted ke satu kartu, radius sama. */
    static void applyCard(View v, Palette p, float radiusPx,
            float strokePx, int intensity, Bitmap backdrop,
            int screenW, int screenH) {
        v.setBackground(drawable(p, radiusPx, strokePx, 1f,
                intensity, backdrop, screenW, screenH));
        v.setElevation(strokePx * 6f);
    }

    /**
     * Permukaan frosted: backdrop blur wallpaper di dalam
     * mask radius (offset posisi kartu di layar), tint
     * Monet transparan, specular atas/kiri, scrim bawah
     * tipis untuk kontras teks, border terang. Extends
     * GradientDrawable supaya pemanggil lama yang memanggil
     * setStroke (chip kategori) tetap jalan.
     */
    static final class FrostedDrawable extends GradientDrawable {
        private final Palette palette;
        private final float radiusPx;
        private float strokePx;
        private int strokeColor;
        private final float alphaScale;
        private final int intensity;
        private final Bitmap backdrop;
        private final int screenW, screenH;
        private final Paint paint = new Paint(
                Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Path clip = new Path();
        private final RectF rect = new RectF();
        private final Rect dst = new Rect();
        private final int[] loc = new int[2];

        FrostedDrawable(Palette p, float radiusPx,
                float strokePx, float alphaScale,
                int intensity, Bitmap backdrop,
                int screenW, int screenH) {
            super(Orientation.TOP_BOTTOM, new int[]{
                    withAlpha(p.tintTop, tintAlphaTop(intensity)),
                    withAlpha(p.tintBottom,
                            tintAlphaBottom(intensity))});
            this.palette = p;
            this.radiusPx = radiusPx;
            this.strokePx = strokePx;
            this.strokeColor = p.border;
            this.alphaScale = alphaScale;
            this.intensity = intensity;
            this.backdrop = backdrop;
            this.screenW = screenW;
            this.screenH = screenH;
            setCornerRadius(radiusPx);
            setStroke(Math.max(1, Math.round(strokePx)),
                    p.border);
        }

        @Override public void setStroke(int width, int color) {
            super.setStroke(width, color);
            strokePx = width;
            strokeColor = color;
        }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            rect.set(b);
            float r = Math.min(radiusPx,
                    Math.min(b.width(), b.height()) / 2f);
            clip.reset();
            clip.addRoundRect(rect, r, r, Path.Direction.CW);
            int save = canvas.save();
            canvas.clipPath(clip);
            if (backdrop != null && screenW > 0
                    && screenH > 0) {
                // Wallpaper buram sejajar posisi kartu di
                // layar: kartu terlihat seperti kaca di atas
                // wallpaper yang sama.
                loc[0] = 0; loc[1] = 0;
                Object cb = getCallback();
                if (cb instanceof View) {
                    ((View) cb).getLocationOnScreen(loc);
                }
                dst.set(b.left - loc[0], b.top - loc[1],
                        b.left - loc[0] + screenW,
                        b.top - loc[1] + screenH);
                paint.setShader(null);
                paint.setColor(0xFFFFFFFF);
                canvas.drawBitmap(backdrop, null, dst, paint);
            }
            // Tint Monet transparan di atas backdrop.
            paint.setShader(new LinearGradient(0, b.top, 0,
                    b.bottom,
                    withAlpha(palette.tintTop, scaled(
                            tintAlphaTop(intensity))),
                    withAlpha(palette.tintBottom, scaled(
                            tintAlphaBottom(intensity))),
                    Shader.TileMode.CLAMP));
            canvas.drawRect(rect, paint);
            // Specular atas: pantulan cahaya kaca.
            int spec = specularAlpha(intensity);
            paint.setShader(new LinearGradient(0, b.top, 0,
                    b.top + b.height() * 0.55f,
                    withAlpha(0xFFFFFFFF, spec),
                    withAlpha(0xFFFFFFFF, 0),
                    Shader.TileMode.CLAMP));
            canvas.drawRect(rect, paint);
            // Specular kiri tipis.
            paint.setShader(new LinearGradient(b.left, 0,
                    b.left + b.width() * 0.35f, 0,
                    withAlpha(0xFFFFFFFF, spec / 2),
                    withAlpha(0xFFFFFFFF, 0),
                    Shader.TileMode.CLAMP));
            canvas.drawRect(rect, paint);
            // Scrim bawah tipis: teks putih tetap terbaca
            // di wallpaper terang/ramai tanpa kartu opaque.
            paint.setShader(new LinearGradient(0,
                    b.top + b.height() * 0.45f, 0, b.bottom,
                    withAlpha(0xFF06060C, 0),
                    withAlpha(0xFF06060C, intensity == 2
                            ? 78 : intensity == 1 ? 62 : 48),
                    Shader.TileMode.CLAMP));
            canvas.drawRect(rect, paint);
            paint.setShader(null);
            canvas.restoreToCount(save);
            // Border terang + garis highlight dalam atas.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, strokePx));
            paint.setColor(strokeColor);
            float inset = Math.max(1f, strokePx) / 2f;
            rect.set(b.left + inset, b.top + inset,
                    b.right - inset, b.bottom - inset);
            canvas.drawRoundRect(rect, r, r, paint);
            paint.setColor(withAlpha(0xFFFFFFFF,
                    Math.min(255, spec + 40)));
            paint.setStrokeWidth(Math.max(1f, strokePx * 0.8f));
            rect.set(b.left + inset + strokePx,
                    b.top + inset + strokePx,
                    b.right - inset - strokePx,
                    b.bottom - inset - strokePx);
            canvas.drawArc(rect, 180f, 180f, false, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private int scaled(int alpha) {
            return Math.max(0, Math.min(255,
                    Math.round(alpha * alphaScale)));
        }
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
