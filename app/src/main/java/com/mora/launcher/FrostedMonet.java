package com.mora.launcher;

import android.Manifest;
import android.app.UiModeManager;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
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
 * Glass frosted Monet (v1.98, v1.99, dirombak v2.0):
 * semua
 * permukaan yang memang glass/transparan di launcher
 * (kartu cuaca, media, search home, dock, bar Fennec,
 * folder, menu, kartu Settings/Statistik, drawer
 * search/saran/chip, widget placeholder, panel bubble).
 * Permukaan solid (Kartu Pastel jam, drawer hitam, ikon)
 * tidak diubah.
 *
 * v1.98 tidak terlihat (toggle default mati, tint
 * gelap pekat). v1.99 kebablasan sebaliknya: tint
 * alpha 54-72 terlalu bening, wallpaper wajah tembus
 * tajam, teks sulit dibaca, dan highlight specular
 * gradasi + busur elips di dalam kartu terlihat
 * seperti goresan kaca retak (screenshot user
 * 2026-12-26: "jelek aku pengen fosted bukan gini").
 * v2.0 frosted beneran ala vibrancy: specular elips/
 * arc/garis melengkung DIHAPUS total (highlight hanya
 * garis lurus 1px di tepi atas), backdrop blur jauh
 * lebih kuat dan milky (downscale 1/10 + box blur
 * radius besar tiga lintasan), tint Monet gelap alpha
 * sedang-besar sehingga permukaan kaca buram susu,
 * wallpaper hanya warna/bentuk samar, scrim adaptif
 * merata di seluruh kartu untuk kontras teks putih.
 * Intensitas Kuat = blur+tint frosted paling terasa
 * (paling milky), BUKAN paling bening. Popup/menu/
 * folder memakai alphaScale besar sehingga jauh lebih
 * opaque: teks belakang tidak terbaca menembus.
 * Default nyala (kunci pref hanya ditulis saat user
 * menyentuh toggle; yang sengaja mematikan tetap
 * dihormati, mati = persis v1.97). Blur di-cache,
 * tidak dihitung ulang per frame/scroll/tick media;
 * cache dibuang hanya bila warna wallpaper atau
 * ukuran layar berubah. Wallpaper live / izin foto
 * belum diberikan / API lama = fallback tint milky
 * pekat yang tetap terbaca, tanpa meminta izin baru.
 * RenderEffect tidak dipasang ke kartu karena itu
 * memburamkan isi kartu sendiri.
 *
 * v2.1 tekstur kaca es putih (gambar tekstur user
 * 2026-12-26: "bikin frosted nya kayak gini"): permukaan
 * kaca buram putih susu dengan grain halus merata
 * seperti permukaan kaca es, cahaya lembut menyebar,
 * bukan tint gelap polos, bukan bening, bukan garis
 * elips. Backdrop blur dibuat milky terang
 * (desaturasi + diangkat cahayanya), tint putih Monet
 * sangat muda, overlay grain prosedural dari tile
 * kecil 128x128 yang dibuat sekali, di-cache, dan
 * diulang (BitmapShader REPEAT) sehingga tidak ada
 * hitungan noise per frame dan scroll/animasi 120fps
 * tetap ringan. Intensitas mengatur kekuatan
 * milky+grain. Karena permukaan terang, teks/ikon di
 * atasnya gelap kontras (palette.text/subText gelap,
 * aksen Monet lebih pekat untuk play/progress).
 * Drawer tidak ikut: tetap solid, hitam pekat default v2.2.
 *
 * v2.2 perbagus dari screenshot v2.1 ("perbagus"):
 * blur backdrop lebih kuat lagi (1/16 + empat
 * lintasan) dan tint/scrim putih susu lebih pekat
 * merata, wallpaper hanya gradasi warna samar,
 * wajah/mata/daun tidak terbaca menembus kartu;
 * grain tile 256 amplitudo rendah rapat halus;
 * border lebih tipis lembut, bayangan sangat halus;
 * subText digelapkan supaya artis media, placeholder
 * search, label Fennec kontras jelas.
 */
final class FrostedMonet {

    /** Intensitas: 0 Ringan, 1 Sedang, 2 Kuat (default). */
    static final int INTENSITY_DEFAULT = 2;
    /** Gaya permukaan: 0 Monet transparan (v2.3),
     *  1 frosted putih susu lama, 2 Material 3 biasa
     *  solid opaque (default baru v2.4, koreksi user
     *  "bukan monet transparant monet/material 3 biasa").
     *  Mati/lama disimpan terpisah di pref frostedMonet. */
    static final int STYLE_MONET = 0;
    static final int STYLE_FROSTED = 1;
    static final int STYLE_MATERIAL3 = 2;
    static int clampStyle(int v) {
        return v == STYLE_MONET || v == STYLE_FROSTED
                ? v : STYLE_MATERIAL3;
    }

    /**
     * Migrasi default v2.5 sekali jalan. Screenshot user
     * v2.4 membuktikan state lama masih bisa tertinggal
     * Monet transparan/mati: menu Beranda, cuaca, media,
     * dan dock tembus wallpaper, sementara permukaan
     * alphaScale besar terlihat solid cokelat. Karena itu
     * instalasi yang belum memilih gaya SESUDAH v2.5
     * dipaksa sekali ke Material 3 biasa solid menyala,
     * apa pun penanda v2.4/gaya lama. Picker Settings dan
     * toggle Material 3/glass menulis glassStyleV25 saat
     * user sengaja memilih, dan pilihan itu dihormati.
     */
    static int resolveStyle(SharedPreferences prefs) {
        try {
            if (!prefs.getBoolean("glassStyleV25", false)) {
                prefs.edit()
                        .putInt("glassStyle", STYLE_MATERIAL3)
                        .putBoolean("frostedMonet", true)
                        .putBoolean("glassStyleV24", true)
                        .putBoolean("glassStyleV25", true)
                        .apply();
                return STYLE_MATERIAL3;
            }
        } catch (Exception ignored) { }
        return clampStyle(prefs.getInt("glassStyle",
                STYLE_MATERIAL3));
    }

    /** Alpha permukaan akhir. Material 3 biasa selalu
     *  opaque 100% walau pemanggil lama memberi alphaScale
     *  0,95/1,6; gaya transparan/frosted tetap diskala. */
    static int surfaceAlpha(int alpha, float alphaScale,
            int style) {
        if (clampStyle(style) == STYLE_MATERIAL3) return 255;
        return Math.max(0, Math.min(255,
                Math.round(alpha * alphaScale)));
    }

    static final class Palette {
        final int tintTop, tintBottom, border;
        final int text, subText, accent, accent2;
        /** Teks/ikon di atas aksen primary (tombol play). */
        final int onAccent;
        /** Komponen Material 3 design kit: filled tonal
         *  button/chip memakai primary container, teksnya
         *  on-primary-container, divider outline variant. */
        final int primaryContainer, onPrimaryContainer;
        final int outlineVariant;
        final boolean dynamic;
        final int style;

        Palette(int tintTop, int tintBottom, int border,
                int text, int subText, int accent, int accent2,
                boolean dynamic) {
            this(tintTop, tintBottom, border, text, subText,
                    accent, accent2, dynamic, STYLE_FROSTED);
        }

        Palette(int tintTop, int tintBottom, int border,
                int text, int subText, int accent, int accent2,
                boolean dynamic, int style) {
            // v2.6: semua warna palet opaque. Warna dynamic
            // sistem yang kebetulan ber-alpha rendah tidak
            // boleh membuat teks/surface pudar di wallpaper.
            this.tintTop = withAlpha(tintTop, 255);
            this.tintBottom = withAlpha(tintBottom, 255);
            this.border = border;
            this.text = withAlpha(text, 255);
            this.subText = withAlpha(subText, 255);
            this.accent = withAlpha(accent, 255);
            this.accent2 = withAlpha(accent2, 255);
            this.onAccent = contrast(0xFFFFFFFF, accent)
                    >= contrast(0xFF111418, accent)
                    ? 0xFFFFFFFF : 0xFF111418;
            this.primaryContainer = withAlpha(blend(
                    this.tintBottom, this.accent, 0.58f), 255);
            this.onPrimaryContainer = ensureContrast(this.text,
                    primaryContainer, 4.5);
            this.outlineVariant = withAlpha(blend(
                    border, tintBottom, 0.45f), 255);
            this.dynamic = dynamic;
            this.style = clampStyle(style);
        }
    }

    private FrostedMonet() { }

    static int clampIntensity(int v) {
        return Math.max(0, Math.min(2, v));
    }

    /** Alpha tint atas per intensitas v2.0: makin kuat
     *  makin milky/opaque (frosted paling terasa), bukan
     *  makin bening seperti v1.99. */
    static int tintAlphaTop(int intensity) {
        return tintAlphaTop(intensity, STYLE_FROSTED);
    }
    static int tintAlphaTop(int intensity, int style) {
        if (clampStyle(style) == STYLE_MATERIAL3) return 255;
        if (clampStyle(style) == STYLE_MONET) {
            switch (clampIntensity(intensity)) {
                case 0: return 92;
                case 1: return 118;
                default: return 148;
            }
        }
        switch (clampIntensity(intensity)) {
            case 0: return 182;
            case 1: return 206;
            default: return 228;
        }
    }

    static int tintAlphaBottom(int intensity) {
        return tintAlphaBottom(intensity, STYLE_FROSTED);
    }
    static int tintAlphaBottom(int intensity, int style) {
        if (clampStyle(style) == STYLE_MATERIAL3) return 255;
        if (clampStyle(style) == STYLE_MONET) {
            switch (clampIntensity(intensity)) {
                case 0: return 84;
                case 1: return 108;
                default: return 136;
            }
        }
        switch (clampIntensity(intensity)) {
            case 0: return 174;
            case 1: return 198;
            default: return 220;
        }
    }

    /** Scrim putih susu merata: permukaan terang merata
     *  seperti kaca es, teks gelap kontras di wallpaper
     *  segelap apa pun. */
    static int scrimAlpha(int intensity) {
        return scrimAlpha(intensity, STYLE_FROSTED);
    }
    static int scrimAlpha(int intensity, int style) {
        if (clampStyle(style) == STYLE_MATERIAL3) return 0;
        if (clampStyle(style) == STYLE_MONET) {
            switch (clampIntensity(intensity)) {
                case 0: return 52;
                case 1: return 68;
                default: return 84;
            }
        }
        switch (clampIntensity(intensity)) {
            case 0: return 56;
            case 1: return 72;
            default: return 88;
        }
    }
    static int scrimColor(int style) {
        return clampStyle(style) == STYLE_MONET
                ? 0xFF0B1220 : 0xFFFFFFFF;
    }

    /** Alpha overlay grain kaca es per intensitas. */
    static int grainAlpha(int intensity) {
        return grainAlpha(intensity, STYLE_FROSTED);
    }
    static int grainAlpha(int intensity, int style) {
        if (clampStyle(style) == STYLE_MATERIAL3) return 0;
        if (clampStyle(style) == STYLE_MONET) {
            switch (clampIntensity(intensity)) {
                case 0: return 0;
                case 1: return 6;
                default: return 10;
            }
        }
        switch (clampIntensity(intensity)) {
            case 0: return 42;
            case 1: return 58;
            default: return 74;
        }
    }

    /** Highlight hanya garis lurus 1px tepi atas;
     *  Material 3 solid tanpa highlight kaca. */
    static int topHighlightAlpha(int intensity) {
        return topHighlightAlpha(intensity, STYLE_FROSTED);
    }
    static int topHighlightAlpha(int intensity, int style) {
        if (clampStyle(style) == STYLE_MATERIAL3) return 0;
        switch (clampIntensity(intensity)) {
            case 0: return 48;
            case 1: return 62;
            default: return 76;
        }
    }

    static Palette from(Context ctx) {
        return from(ctx, STYLE_MATERIAL3);
    }

    static Palette from(Context ctx, int style) {
        style = clampStyle(style);
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                Resources r = ctx.getResources();
                int n50 = sysColor(r, "system_neutral1_50");
                int n900 = sysColor(r, "system_neutral1_900");
                int n700 = sysColor(r, "system_neutral1_700");
                int a1_50 = sysColor(r, "system_accent1_50");
                int a1_100 = sysColor(r, "system_accent1_100");
                int a1_600 = sysColor(r, "system_accent1_600");
                int a2_100 = sysColor(r, "system_accent2_100");
                int a2_600 = sysColor(r, "system_accent2_600");
                if (n50 != 0 && a1_50 != 0) {
                    if (style == STYLE_MATERIAL3) {
                        return materialPalette(ctx, r, true);
                    }
                    if (style == STYLE_MONET) {
                        int a1_200 = sysColor(r, "system_accent1_200");
                        int a1_300 = sysColor(r, "system_accent1_300");
                        int a2_200 = sysColor(r, "system_accent2_200");
                        int a2_300 = sysColor(r, "system_accent2_300");
                        int top = blend(a1_300 != 0 ? a1_300 : a1_600,
                                0xFF101826, 0.38f);
                        int bottom = blend(a2_300 != 0 ? a2_300
                                : (a1_300 != 0 ? a1_300 : a1_600),
                                0xFF0B1220, 0.48f);
                        return new Palette(top, bottom,
                                withAlpha(0xFFFFFFFF, 92),
                                0xFFFFFFFF,
                                withAlpha(0xFFFFFFFF, 218),
                                a1_200 != 0 ? a1_200 : 0xFFBFD7EA,
                                a2_200 != 0 ? a2_200 : 0xFFC9E8DD,
                                true, STYLE_MONET);
                    }
                    // v2.1 kaca es putih susu: tint putih
                    // Monet sangat muda, teks gelap kontras,
                    // aksen lebih pekat untuk play/progress
                    // di atas permukaan terang.
                    int top = blend(blend(a1_50, 0xFFFFFFFF,
                            0.55f), a2_100 != 0 ? a2_100 : a1_50,
                            0.18f);
                    int bottom = blend(a1_100 != 0 ? a1_100
                            : a1_50, 0xFFFFFFFF, 0.62f);
                    int text = n900 != 0 ? n900 : 0xFF1B1D21;
                    int sub = n700 != 0 ? n700 : 0xFF4A4F57;
                    return new Palette(top, bottom,
                            withAlpha(0xFFFFFFFF, 118),
                            withAlpha(text, 255),
                            withAlpha(blend(sub, 0xFF000000, 0.28f), 255),
                            a1_600 != 0 ? a1_600 : 0xFF3E5C76,
                            a2_600 != 0 ? a2_600
                                    : (a1_600 != 0 ? a1_600
                                            : 0xFF3E5C76),
                            true);
                }
            } catch (Exception ignored) { }
        }
        if (style == STYLE_MATERIAL3) {
            return materialPalette(ctx, null, false);
        }
        if (style == STYLE_MONET) {
            return new Palette(0xFF35455E, 0xFF24384A,
                    withAlpha(0xFFFFFFFF, 92), 0xFFFFFFFF,
                    withAlpha(0xFFFFFFFF, 218), 0xFFF2B8C6,
                    0xFFBFE3DD, false, STYLE_MONET);
        }
        // Fallback pastel Mora (API <31 / dynamic tidak
        // ada): tetap kaca es putih susu, teks gelap.
        return new Palette(
                blend(0xFFF9A8D4, 0xFFFFFFFF, 0.82f),
                blend(0xFFBFE3DD, 0xFFFFFFFF, 0.78f),
                withAlpha(0xFFFFFFFF, 118),
                withAlpha(0xFF1E141C, 255),
                withAlpha(0xFF3E323B, 255),
                0xFFC2437E, 0xFF0E7C66, false);
    }

    /**
     * Material 3 biasa (v2.4): permukaan SOLID opaque
     * tonal surface dynamic color Monet sistem, tanpa
     * transparansi/backdrop blur/grain. Terang/gelap
     * mengikuti mode malam sistem; teks on-surface,
     * aksen primary, outline tipis. API <31 / dynamic
     * tidak tersedia = palet Mora terang/gelap yang sama
     * strukturnya. Kontras teks/aksen dicek terhadap
     * surface dan dibalik bila perlu.
     */
    /**
     * Mode gelap sistem dari beberapa sinyal. v2.5 hanya
     * membaca uiMode konfigurasi dan hasilnya di HP user
     * surface jadi putih washed dengan teks pudar, jauh
     * dari preview tonal gelap. Sinyal: uiMode malam,
     * UiModeManager MODE_NIGHT_YES; uiMode tidak
     * terdefinisi + manager otomatis = gelap (estetika
     * launcher/drawer hitam). Terang hanya bila sistem
     * eksplisit bukan malam.
     */
    static boolean isDark(Context ctx) {
        int night = ctx.getResources().getConfiguration()
                .uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (night == Configuration.UI_MODE_NIGHT_YES) {
            return true;
        }
        try {
            UiModeManager um = (UiModeManager) ctx
                    .getSystemService(Context.UI_MODE_SERVICE);
            if (um != null && um.getNightMode()
                    == UiModeManager.MODE_NIGHT_YES) {
                return true;
            }
            if (night == Configuration.UI_MODE_NIGHT_UNDEFINED
                    && um != null && um.getNightMode()
                    == UiModeManager.MODE_NIGHT_AUTO) {
                return true;
            }
        } catch (Exception ignored) { }
        return night == Configuration.UI_MODE_NIGHT_UNDEFINED;
    }

    /**
     * Paksa surface ke rentang tonal yang benar walau
     * warna dynamic ROM memberi nilai di luar rentang:
     * gelap = luminansi rendah berwarna, terang =
     * luminansi tinggi. Hue dynamic dipertahankan,
     * hanya digeser ke hitam/putih seperlunya. Ini akar
     * perbaikan v2.6: surface tidak bisa lagi putih
     * washed di mode gelap.
     */
    static int tonalSurface(int color, boolean dark) {
        int c = withAlpha(color, 255);
        for (int i = 0; i < 12; i++) {
            double lum = luminance(c);
            if (dark && lum <= 0.085) break;
            if (!dark && lum >= 0.52) break;
            c = blend(c, dark ? 0xFF000000 : 0xFFFFFFFF,
                    0.28f);
        }
        return c;
    }

    /** Teks utama diturunkan dari luminansi surface
     *  akhir, bukan warna dynamic terpisah yang bisa
     *  tidak cocok: kontras selalu >= 7. */
    static int onSurface(int surface) {
        return luminance(surface) < 0.18
                ? 0xFFFFFFFF : 0xFF14100F;
    }

    /** Teks sekunder: campuran teks/surface yang
     *  digeser sampai kontras >= 4,5, tidak pudar. */
    static int onSurfaceVariant(int surface) {
        int text = onSurface(surface);
        int c = blend(text, surface, 0.28f);
        for (int i = 0; i < 10
                && contrast(c, surface) < 4.5; i++) {
            c = blend(c, text, 0.35f);
        }
        return withAlpha(c, 255);
    }

    private static Palette materialPalette(Context ctx,
            Resources r, boolean dynamic) {
        boolean dark = isDark(ctx);
        int surfaceTop, surfaceBottom, text, sub;
        int accent, accent2, outline;
        if (dynamic && r != null) {
            int n50 = sysColor(r, "system_neutral1_50");
            int n100 = sysColor(r, "system_neutral1_100");
            int n300 = sysColor(r, "system_neutral1_300");
            int n700 = sysColor(r, "system_neutral1_700");
            int n800 = sysColor(r, "system_neutral1_800");
            int n900 = sysColor(r, "system_neutral1_900");
            int a1_50 = sysColor(r, "system_accent1_50");
            int a1_100 = sysColor(r, "system_accent1_100");
            int a1_200 = sysColor(r, "system_accent1_200");
            int a1_600 = sysColor(r, "system_accent1_600");
            int a1_800 = sysColor(r, "system_accent1_800");
            int a1_900 = sysColor(r, "system_accent1_900");
            int a2_100 = sysColor(r, "system_accent2_100");
            int a2_200 = sysColor(r, "system_accent2_200");
            int a2_600 = sysColor(r, "system_accent2_600");
            int a2_800 = sysColor(r, "system_accent2_800");
            int o300 = sysColor(r, "system_neutral2_300");
            int o600 = sysColor(r, "system_neutral2_600");
            if (dark) {
                // Material 3 Expressive: tonal ungu/pink
                // dynamic berani tapi harmonis, bukan
                // cokelat datar. Tetap solid opaque.
                surfaceTop = blend(n800 != 0 ? n800 : 0xFF23262B,
                        a1_800 != 0 ? a1_800 : 0xFF2A3040, 0.58f);
                surfaceBottom = blend(n900 != 0 ? n900
                        : 0xFF17191D,
                        a1_900 != 0 ? a1_900 : 0xFF1D2230, 0.50f);
                text = n100 != 0 ? n100 : 0xFFF2F4F7;
                sub = n300 != 0 ? n300 : 0xFFC7CCD4;
                accent = a1_200 != 0 ? a1_200 : 0xFFBFD7EA;
                accent2 = a2_200 != 0 ? a2_200 : accent;
                outline = o600 != 0 ? o600 : 0xFF5B6470;
            } else {
                surfaceTop = blend(n50 != 0 ? n50 : 0xFFF7F8FA,
                        a1_50 != 0 ? a1_50 : 0xFFF3EAF2, 0.58f);
                surfaceBottom = blend(n100 != 0 ? n100
                        : 0xFFEEF0F3,
                        a1_100 != 0 ? a1_100 : 0xFFEADCE8, 0.48f);
                text = n900 != 0 ? n900 : 0xFF1B1D21;
                sub = n700 != 0 ? n700 : 0xFF4A4F57;
                accent = a1_600 != 0 ? a1_600 : 0xFF8A3B63;
                accent2 = a2_600 != 0 ? a2_600 : accent;
                outline = o300 != 0 ? o300 : 0xFFB9C0C9;
            }
            // a2_100/a2_800 dibaca untuk kelengkapan tonal;
            // aksen kedua tetap shade kontras di atas.
            if (a2_100 == 0 && a2_800 == 0) accent2 = accent;
        } else if (dark) {
            surfaceTop = 0xFF2A2430;
            surfaceBottom = 0xFF1F1B26;
            text = 0xFFF6EFF4;
            sub = 0xFFD8CBD6;
            accent = 0xFFF2B8C6;
            accent2 = 0xFFBFE3DD;
            outline = 0xFF6B5D6E;
        } else {
            surfaceTop = blend(0xFFF9A8D4, 0xFFFFFFFF, 0.78f);
            surfaceBottom = blend(0xFFBFE3DD, 0xFFFFFFFF, 0.72f);
            text = 0xFF24141F;
            sub = 0xFF55404E;
            accent = 0xFFB03A6E;
            accent2 = 0xFF0E7C66;
            outline = 0xFFC4A9B8;
        }
        // v2.6 akar perbaikan: surface dipaksa tonal
        // gelap/terang sesuai mode, teks diturunkan dari
        // surface akhir. Warna dynamic text/sub lama
        // tidak dipakai lagi karena di HP user pasangan
        // surface/teks tidak cocok (putih + abu pudar).
        surfaceTop = tonalSurface(surfaceTop, dark);
        surfaceBottom = tonalSurface(surfaceBottom, dark);
        text = onSurface(surfaceBottom);
        sub = onSurfaceVariant(surfaceBottom);
        accent = ensureContrast(withAlpha(accent, 255),
                surfaceBottom, 3.0);
        accent2 = ensureContrast(withAlpha(accent2, 255),
                surfaceBottom, 3.0);
        outline = withAlpha(outline, 255);
        return new Palette(surfaceTop, surfaceBottom,
                withAlpha(outline, 255), text, sub,
                accent, accent2, dynamic, STYLE_MATERIAL3);
    }

    /** Balik ke hitam/putih bila warna pilihan tidak
     *  mencapai kontras minimum di atas surface. */
    static int ensureContrast(int color, int surface,
            double min) {
        if (contrast(color, surface) >= min) return color;
        return contrast(0xFF111418, surface)
                >= contrast(0xFFFFFFFF, surface)
                ? 0xFF111418 : 0xFFFFFFFF;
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
     * saturasi naik, ukuran ~1/10 layar. Null bila wallpaper
     * live, izin foto belum ada, atau gagal: pemanggil
     * fallback translucency. Dicek ulang maks tiap 5 detik
     * dan hanya dibangun ulang bila warna wallpaper /
     * ukuran layar berubah.
     */
    static synchronized Bitmap backdrop(Context ctx) {
        return backdrop(ctx, STYLE_MATERIAL3);
    }

    static synchronized Bitmap backdrop(Context ctx, int style) {
        style = clampStyle(style);
        // v2.4 Material 3 solid: tidak ada backdrop blur
        // sama sekali, lebih ringan dari gaya glass.
        if (style == STYLE_MATERIAL3) return null;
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
            int key = backdropKeyOf(ctx, wm) * 31 + style;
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
            int div = style == STYLE_MONET ? 10 : 16;
            int bw = Math.max(24, sw / div);
            int bh = Math.max(24, sh / div);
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
            // v2.1 milky terang: desaturasi + cahaya
            // diangkat, backdrop jadi susu samar bukan
            // wallpaper gelap tajam di balik kaca.
            ColorMatrix cm = new ColorMatrix();
            boolean monet = style == STYLE_MONET;
            cm.setSaturation(monet ? 1.05f : 0.52f);
            float gain = monet ? 0.82f : 0.40f;
            float off = monet ? 8f : 152f;
            ColorMatrix lift = new ColorMatrix(new float[]{
                    gain, 0, 0, 0, off,
                    0, gain, 0, 0, off,
                    0, 0, gain, 0, off,
                    0, 0, 0, 1f, 0});
            lift.postConcat(cm);
            sat.setColorFilter(new ColorMatrixColorFilter(lift));
            c.saveLayer(null, sat);
            d.draw(c);
            c.restore();
            // v2.0 blur milky kuat: tiga lintasan radius
            // besar di bitmap 1/10, bentuk wajah/detail
            // hilang tinggal warna samar.
            if (style == STYLE_MONET) {
                boxBlur(small, 10);
                boxBlur(small, 10);
            } else {
                boxBlur(small, 14);
                boxBlur(small, 14);
                boxBlur(small, 14);
                boxBlur(small, 14);
            }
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

    // ---------- Grain kaca es (tile ter-cache) ----------

    private static Bitmap grainTileCache = null;

    /**
     * Tile grain halus 128x128 dibuat sekali lalu
     * diulang di semua permukaan frosted. Speckle
     * deterministik putih/abu sangat tipis seperti
     * permukaan kaca es pada gambar tekstur user;
     * tidak dihitung ulang per frame/scroll/animasi.
     */
    static synchronized Bitmap grainTile() {
        if (grainTileCache != null) return grainTileCache;
        // v2.2 grain jauh lebih halus dan rapat seperti
        // tekstur kaca es acuan: tile 256, amplitudo
        // rendah, hampir semua speckle putih sangat
        // tipis, abu hanya sentuhan sangat lembut.
        // Bukan bintik kasar abu seperti v2.1.
        int n = 256;
        Bitmap bmp = Bitmap.createBitmap(n, n,
                Bitmap.Config.ARGB_8888);
        int[] px = new int[n * n];
        long seed = 0x4D4F524146524F53L; // "MORAFROS"
        for (int i = 0; i < px.length; i++) {
            seed = seed * 6364136223846793005L
                    + 1442695040888963407L;
            int v = (int) (seed >>> 40) & 0x3F; // 0..63
            if (v < 34) {
                px[i] = ((18 + v) << 24) | 0x00FFFFFF;
            } else if (v < 52) {
                px[i] = ((8 + (v - 34)) << 24) | 0x00E8EEF2;
            } else {
                px[i] = ((4 + (v - 52)) << 24) | 0x00B9C4CC;
            }
        }
        bmp.setPixels(px, 0, n, 0, 0, n, n);
        grainTileCache = bmp;
        return bmp;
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
        v.setElevation(strokePx * 2.5f);
    }

    /**
     * Permukaan frosted v2.1 kaca es putih: backdrop
     * blur milky terang di dalam mask radius (offset
     * posisi kartu di layar), tint putih Monet sangat
     * muda, scrim putih susu merata, grain halus tile
     * ter-cache, border tipis terang, highlight
     * hanya garis lurus 1px tepi atas. Tidak ada
     * specular elips/arc/kurva di tengah kartu. Extends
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
        private final Rect src = new Rect();
        private final int[] loc = new int[2];
        // v2.0 smooth: shader tint di-cache, draw animasi
        // tanpa alokasi LinearGradient per frame.
        private BitmapShader grainShader = null;
        private LinearGradient tintShader = null;
        private int tintShaderTop = Integer.MIN_VALUE;
        private int tintShaderBottom = Integer.MIN_VALUE;

        FrostedDrawable(Palette p, float radiusPx,
                float strokePx, float alphaScale,
                int intensity, Bitmap backdrop,
                int screenW, int screenH) {
            super(Orientation.TOP_BOTTOM, new int[]{
                    withAlpha(p.tintTop, tintAlphaTop(intensity, p.style)),
                    withAlpha(p.tintBottom,
                            tintAlphaBottom(intensity, p.style))});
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
                // v2.0: crop potongan backdrop sebesar
                // kartu saja, bukan gambar bitmap
                // full-screen di tiap kartu tiap frame.
                float sx = (float) backdrop.getWidth()
                        / screenW;
                float sy = (float) backdrop.getHeight()
                        / screenH;
                src.set(Math.max(0, Math.round(
                                (loc[0] - b.left) * sx)),
                        Math.max(0, Math.round(
                                (loc[1] - b.top) * sy)),
                        Math.min(backdrop.getWidth(),
                                Math.round((loc[0] - b.left
                                        + b.width()) * sx)),
                        Math.min(backdrop.getHeight(),
                                Math.round((loc[1] - b.top
                                        + b.height()) * sy)));
                if (src.width() > 0 && src.height() > 0) {
                    paint.setShader(null);
                    paint.setColor(0xFFFFFFFF);
                    canvas.drawBitmap(backdrop, src, b,
                            paint);
                }
            }
            // Tint Monet milky di atas backdrop, shader
            // di-cache selama bounds tidak berubah.
            if (tintShader == null
                    || tintShaderTop != b.top
                    || tintShaderBottom != b.bottom) {
                tintShaderTop = b.top;
                tintShaderBottom = b.bottom;
                tintShader = new LinearGradient(0, b.top,
                        0, b.bottom,
                        withAlpha(materialColor(true), scaled(
                                tintAlphaTop(intensity, palette.style))),
                        withAlpha(materialColor(false), scaled(
                                tintAlphaBottom(intensity, palette.style))),
                        Shader.TileMode.CLAMP);
            }
            paint.setShader(tintShader);
            canvas.drawRect(rect, paint);
            // Scrim putih susu merata seluruh kartu:
            // cahaya lembut menyebar seperti kaca es,
            // teks gelap terbaca di wallpaper apa pun.
            paint.setShader(null);
            paint.setColor(withAlpha(scrimColor(palette.style),
                    scaled(scrimAlpha(intensity, palette.style))));
            canvas.drawRect(rect, paint);
            // Grain halus kaca es dari tile ter-cache
            // yang diulang; shader dibuat sekali per
            // drawable, draw hanya fill rect ter-clip.
            int grainA = scaled(grainAlpha(intensity, palette.style));
            if (grainA > 0) {
                if (grainShader == null) {
                    grainShader = new BitmapShader(grainTile(),
                            Shader.TileMode.REPEAT,
                            Shader.TileMode.REPEAT);
                }
                paint.setShader(grainShader);
                paint.setAlpha(grainA);
                canvas.drawRect(rect, paint);
                paint.setAlpha(255);
            }
            paint.setShader(null);
            canvas.restoreToCount(save);
            // Border tipis netral.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, strokePx));
            paint.setColor(strokeColor);
            float inset = Math.max(1f, strokePx) / 2f;
            rect.set(b.left + inset, b.top + inset,
                    b.right - inset, b.bottom - inset);
            canvas.drawRoundRect(rect, r, r, paint);
            // Highlight HANYA garis lurus 1px di tepi
            // atas, terpotong radius sudut. Tanpa kurva.
            int hlSave = canvas.save();
            clip.reset();
            rect.set(b);
            clip.addRoundRect(rect, r, r, Path.Direction.CW);
            canvas.clipPath(clip);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(withAlpha(0xFFFFFFFF,
                    topHighlightAlpha(intensity, palette.style)));
            canvas.drawRect(b.left + r * 0.6f, b.top,
                    b.right - r * 0.6f,
                    b.top + Math.max(1f, strokePx), paint);
            canvas.restoreToCount(hlSave);
            paint.setStyle(Paint.Style.FILL);
        }

        private int scaled(int alpha) {
            return surfaceAlpha(alpha, alphaScale,
                    palette.style);
        }

        /** Tingkat tonal Material 3 dari peran permukaan:
         *  alphaScale lama dipakai sebagai petunjuk peran,
         *  bukan transparansi. Menu/dialog/popup (1,6)
         *  container-high, kartu (1) container, dock/
         *  permukaan rendah (<1) container-low. Semua
         *  tetap opaque dan satu keluarga dynamic color. */
        private int materialColor(boolean top) {
            int base = top ? palette.tintTop
                    : palette.tintBottom;
            if (palette.style != STYLE_MATERIAL3) return base;
            if (alphaScale >= 1.5f) {
                return blend(base, palette.accent, top ? 0.10f : 0.14f);
            }
            if (alphaScale < 0.98f) {
                return blend(base, palette.text, top ? 0.04f : 0.07f);
            }
            return base;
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
