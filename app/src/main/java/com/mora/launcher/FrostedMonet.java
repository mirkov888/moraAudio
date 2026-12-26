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
    /** v2.9 dark mode biasa: abu gelap solid, teks
     *  putih, aksen biru/teal secukupnya. */
    static final int STYLE_DARK = 3;
    /** v2.9 opsi Kaca Gelap v1.97: hitam transparan
     *  55-65%, border putih tipis, teks putih, aksen
     *  pink, seperti screenshot sebelum frost. */
    static final int STYLE_GLASS_DARK = 4;
    static int clampStyle(int v) {
        return v == STYLE_MONET || v == STYLE_FROSTED
                || v == STYLE_MATERIAL3
                || v == STYLE_GLASS_DARK ? v : STYLE_DARK;
    }
    static boolean solidStyle(int style) {
        int s = clampStyle(style);
        return s == STYLE_MATERIAL3 || s == STYLE_DARK;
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
            // v2.9 migrasi paksa sekali: user minta
            // "bikin jadi dark mode biasa aja deh".
            // Instalasi yang belum memilih sesudah v2.9
            // dipaksa Dark biasa; picker/toggle sesudah
            // v2.9 menulis glassStyleV29 dan dihormati.
            // Tema Material 3 lama tidak ditimpa, jadi
            // pilihan Terang/Gelap tetap ada bila gaya
            // Material 3 dipilih lagi.
            if (!prefs.getBoolean("glassStyleV29", false)) {
                prefs.edit()
                        .putInt("glassStyle", STYLE_DARK)
                        .putBoolean("frostedMonet", true)
                        .putBoolean("glassStyleV24", true)
                        .putBoolean("glassStyleV25", true)
                        .putBoolean("glassStyleV28", true)
                        .putBoolean("glassStyleV29", true)
                        .apply();
                return STYLE_DARK;
            }
        } catch (Exception ignored) { }
        return clampStyle(prefs.getInt("glassStyle",
                STYLE_DARK));
    }

    /** Alpha permukaan akhir. Material 3 biasa selalu
     *  opaque 100% walau pemanggil lama memberi alphaScale
     *  0,95/1,6; gaya transparan/frosted tetap diskala. */
    static int surfaceAlpha(int alpha, float alphaScale,
            int style) {
        if (solidStyle(style)) return 255;
        if (clampStyle(style) == STYLE_GLASS_DARK) {
            // Kartu 55-65% hitam; menu/popup sedikit
            // lebih pekat demi teks, tetap kaca gelap.
            return Math.max(0, Math.min(225,
                    Math.round(alpha * Math.min(
                            alphaScale, 1.35f))));
        }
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
        final int secondaryContainer, onSecondaryContainer;
        final int tertiaryContainer, onTertiaryContainer;
        final int surface, surfaceLowest, surfaceLow;
        final int surfaceContainer, surfaceHigh;
        final int surfaceHighest, outline;
        final int outlineVariant;
        final boolean dark;
        final boolean dynamic;
        final int style;
        /** Sumber palet untuk diagnostik: dynamic valid,
         *  baseline resmi, atau gaya lama. */
        final String source;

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
            this.onPrimaryContainer = contrast(
                    0xFFFFFFFF, primaryContainer)
                    >= contrast(0xFF111418, primaryContainer)
                    ? 0xFFFFFFFF : 0xFF111418;
            this.secondaryContainer = this.primaryContainer;
            this.onSecondaryContainer =
                    this.onPrimaryContainer;
            this.tertiaryContainer = this.primaryContainer;
            this.onTertiaryContainer =
                    this.onPrimaryContainer;
            this.surface = this.tintBottom;
            this.surfaceLowest = this.tintBottom;
            this.surfaceLow = this.tintBottom;
            this.surfaceContainer = this.tintBottom;
            this.surfaceHigh = this.tintTop;
            this.surfaceHighest = this.tintTop;
            this.outline = withAlpha(border, 255);
            this.outlineVariant = withAlpha(blend(
                    border, tintBottom, 0.45f), 255);
            this.dark = luminance(this.tintBottom) < 0.18;
            this.dynamic = dynamic;
            this.style = clampStyle(style);
            this.source = dynamic ? "dynamic" : "baseline";
        }

        /** Palet Material 3 dari peran resmi, tanpa blend. */
        Palette(int[] roles, boolean dark, boolean dynamic) {
            this(roles, dark, dynamic,
                    dynamic ? "dynamic" : "baseline");
        }

        Palette(int[] roles, boolean dark, boolean dynamic,
                String source) {
            this(roles, dark, dynamic, source,
                    STYLE_MATERIAL3);
        }

        Palette(int[] roles, boolean dark, boolean dynamic,
                String source, int style) {
            this.surface = withAlpha(roles[R_SURFACE], 255);
            this.surfaceLowest = withAlpha(
                    roles[R_SURFACE_LOWEST], 255);
            this.surfaceLow = withAlpha(
                    roles[R_SURFACE_LOW], 255);
            this.surfaceContainer = withAlpha(
                    roles[R_SURFACE_CONTAINER], 255);
            this.surfaceHigh = withAlpha(
                    roles[R_SURFACE_HIGH], 255);
            this.surfaceHighest = withAlpha(
                    roles[R_SURFACE_HIGHEST], 255);
            this.tintTop = this.surfaceHigh;
            this.tintBottom = this.surfaceContainer;
            this.text = withAlpha(roles[R_ON_SURFACE], 255);
            this.subText = withAlpha(
                    roles[R_ON_SURFACE_VARIANT], 255);
            this.accent = withAlpha(roles[R_PRIMARY], 255);
            this.onAccent = withAlpha(
                    roles[R_ON_PRIMARY], 255);
            this.accent2 = withAlpha(roles[R_SECONDARY], 255);
            this.primaryContainer = withAlpha(
                    roles[R_PRIMARY_CONTAINER], 255);
            this.onPrimaryContainer = withAlpha(
                    roles[R_ON_PRIMARY_CONTAINER], 255);
            this.secondaryContainer = withAlpha(
                    roles[R_SECONDARY_CONTAINER], 255);
            this.onSecondaryContainer = withAlpha(
                    roles[R_ON_SECONDARY_CONTAINER], 255);
            this.tertiaryContainer = withAlpha(
                    roles[R_TERTIARY_CONTAINER], 255);
            this.onTertiaryContainer = withAlpha(
                    roles[R_ON_TERTIARY_CONTAINER], 255);
            boolean glass = clampStyle(style)
                    == STYLE_GLASS_DARK;
            this.outline = glass ? 0x5AFFFFFF
                    : withAlpha(roles[R_OUTLINE], 255);
            this.outlineVariant = glass ? 0x46FFFFFF
                    : withAlpha(
                    roles[R_OUTLINE_VARIANT], 255);
            this.border = this.outline;
            this.dark = dark;
            this.dynamic = dynamic;
            this.style = clampStyle(style);
            this.source = source;
        }

        /** v3.0: palet sama persis (gaya + warna kunci),
         *  drawable kartu resume tidak perlu dibuat ulang. */
        boolean sameAs(Palette o) {
            return o != null && style == o.style
                    && dark == o.dark
                    && tintTop == o.tintTop
                    && tintBottom == o.tintBottom
                    && text == o.text && subText == o.subText
                    && accent == o.accent && border == o.border
                    && surfaceContainer == o.surfaceContainer
                    && surfaceHigh == o.surfaceHigh
                    && primaryContainer == o.primaryContainer;
        }
    }

    // Indeks peran Material 3 (urutan array peran).
    static final int R_PRIMARY = 0;
    static final int R_ON_PRIMARY = 1;
    static final int R_PRIMARY_CONTAINER = 2;
    static final int R_ON_PRIMARY_CONTAINER = 3;
    static final int R_SECONDARY = 4;
    static final int R_ON_SECONDARY = 5;
    static final int R_SECONDARY_CONTAINER = 6;
    static final int R_ON_SECONDARY_CONTAINER = 7;
    static final int R_SURFACE = 8;
    static final int R_ON_SURFACE = 9;
    static final int R_ON_SURFACE_VARIANT = 10;
    static final int R_OUTLINE = 11;
    static final int R_OUTLINE_VARIANT = 12;
    static final int R_SURFACE_LOWEST = 13;
    static final int R_SURFACE_LOW = 14;
    static final int R_SURFACE_CONTAINER = 15;
    static final int R_SURFACE_HIGH = 16;
    static final int R_SURFACE_HIGHEST = 17;
    static final int R_TERTIARY_CONTAINER = 18;
    static final int R_ON_TERTIARY_CONTAINER = 19;
    static final int ROLE_COUNT = 20;

    /** Tema Material 3: 0 Sistem, 1 Terang, 2 Gelap. */
    static final int THEME_SYSTEM = 0;
    static final int THEME_LIGHT = 1;
    static final int THEME_DARK = 2;
    static int clampTheme(int v) {
        return v == THEME_SYSTEM || v == THEME_DARK
                ? v : THEME_LIGHT;
    }

    /**
     * Nama resource peran resmi. Android 14+ memakai
     * peran eksplisit system_*_dark/*_light. Android
     * 12-13 memakai indeks Material You AOSP:
     * dark Primary=accent1_200, OnPrimary=accent1_800,
     * PrimaryContainer=accent1_700,
     * OnPrimaryContainer=accent1_100,
     * Secondary=accent2_200, Surface=neutral1_900,
     * OnSurface=neutral1_100; light Primary=accent1_600,
     * PrimaryContainer=accent1_100,
     * OnPrimaryContainer=accent1_900,
     * Surface=neutral1_10, OnSurface=neutral1_900.
     * Container bertingkat dari neutral1 gelap/terang
     * yang benar, bukan indeks terang di skema gelap.
     */
    static String[] materialRoleNames(boolean dark,
            boolean android14) {
        if (android14) {
            String s = dark ? "_dark" : "_light";
            return new String[]{
                    "system_primary" + s,
                    "system_on_primary" + s,
                    "system_primary_container" + s,
                    "system_on_primary_container" + s,
                    "system_secondary" + s,
                    "system_on_secondary" + s,
                    "system_secondary_container" + s,
                    "system_on_secondary_container" + s,
                    "system_surface" + s,
                    "system_on_surface" + s,
                    "system_on_surface_variant" + s,
                    "system_outline" + s,
                    "system_outline_variant" + s,
                    "system_surface_container_lowest" + s,
                    "system_surface_container_low" + s,
                    "system_surface_container" + s,
                    "system_surface_container_high" + s,
                    "system_surface_container_highest" + s,
                    "system_tertiary_container" + s,
                    "system_on_tertiary_container" + s};
        }
        if (dark) {
            return new String[]{
                    "system_accent1_200", "system_accent1_800",
                    "system_accent1_700", "system_accent1_100",
                    "system_accent2_200", "system_accent2_800",
                    "system_accent2_700", "system_accent2_100",
                    "system_neutral1_900", "system_neutral1_100",
                    "system_neutral2_200", "system_neutral2_400",
                    "system_neutral2_700", "system_neutral1_1000",
                    "system_neutral1_900", "system_neutral1_900",
                    "system_neutral1_800", "system_neutral1_800",
                    "system_accent3_700", "system_accent3_100"};
        }
        return new String[]{
                "system_accent1_600", "system_accent1_0",
                "system_accent1_100", "system_accent1_900",
                "system_accent2_600", "system_accent2_0",
                "system_accent2_100", "system_accent2_900",
                "system_neutral1_10", "system_neutral1_900",
                "system_neutral2_700", "system_neutral2_500",
                "system_neutral2_200", "system_neutral1_0",
                "system_neutral1_50", "system_neutral1_50",
                "system_neutral1_100", "system_neutral1_100",
                "system_accent3_100", "system_accent3_900"};
    }

    /** Baseline Material 3 bila dynamic tidak tersedia. */
    static int[] materialFallbackRoles(boolean dark) {
        if (dark) {
            return new int[]{
                    0xFFD0BCFF, 0xFF381E72, 0xFF4F378B,
                    0xFFEADDFF, 0xFFCCC2DC, 0xFF332D41,
                    0xFF4A4458, 0xFFE8DEF8, 0xFF141218,
                    0xFFE6E1E5, 0xFFCAC4D0, 0xFF938F99,
                    0xFF49454F, 0xFF0F0D13, 0xFF1D1B20,
                    0xFF211F26, 0xFF2B2930, 0xFF36343B,
                    0xFF633B48, 0xFFFFD8E4};
        }
        return new int[]{
                0xFF6750A4, 0xFFFFFFFF, 0xFFEADDFF,
                0xFF21005D, 0xFF625B71, 0xFFFFFFFF,
                0xFFE8DEF8, 0xFF1D192B, 0xFFFEF7FF,
                0xFF1D1B20, 0xFF49454F, 0xFF79747E,
                0xFFCAC4D0, 0xFFFFFFFF, 0xFFF7F2FA,
                0xFFF3EDF7, 0xFFECE6F0, 0xFFE6E0E9,
                0xFFFFD8E4, 0xFF31111D};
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
        if (solidStyle(style)) return 255;
        if (clampStyle(style) == STYLE_GLASS_DARK) {
            switch (clampIntensity(intensity)) {
                case 0: return 140;
                case 1: return 153;
                default: return 166;
            }
        }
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
        if (solidStyle(style)) return 255;
        if (clampStyle(style) == STYLE_GLASS_DARK) {
            switch (clampIntensity(intensity)) {
                case 0: return 128;
                case 1: return 140;
                default: return 153;
            }
        }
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
        if (solidStyle(style)
                || clampStyle(style) == STYLE_GLASS_DARK) {
            return 0;
        }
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
        if (solidStyle(style)
                || clampStyle(style) == STYLE_GLASS_DARK) {
            return 0;
        }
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
        if (solidStyle(style)) return 0;
        if (clampStyle(style) == STYLE_GLASS_DARK) {
            return 36;
        }
        switch (clampIntensity(intensity)) {
            case 0: return 48;
            case 1: return 62;
            default: return 76;
        }
    }

    static Palette from(Context ctx) {
        return from(ctx, STYLE_DARK);
    }

    static Palette from(Context ctx, int style) {
        return from(ctx, style, null);
    }

    static Palette from(Context ctx, int style,
            SharedPreferences prefs) {
        style = clampStyle(style);
        if (style == STYLE_DARK) {
            return darkPalette();
        }
        if (style == STYLE_GLASS_DARK) {
            return glassDarkPalette();
        }
        if (style == STYLE_MATERIAL3) {
            return materialPalette(ctx, prefs);
        }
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
     * Skema gelap Material 3. Default pref Gelap karena
     * drawer/Statistik launcher hitam dan screenshot
     * user menunjukkan surface putih washed saat skema
     * terang terbaca. Pilihan Sistem mengikuti uiMode;
     * tidak terdefinisi = gelap. Terang hanya pilihan
     * eksplisit atau sistem eksplisit bukan malam pada
     * pilihan Sistem.
     */
    static boolean isDark(Context ctx,
            SharedPreferences prefs) {
        int theme = prefs == null ? THEME_LIGHT
                : clampTheme(prefs.getInt("materialTheme",
                        THEME_LIGHT));
        if (theme == THEME_DARK) return true;
        if (theme == THEME_LIGHT) return false;
        int night = ctx.getResources().getConfiguration()
                .uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (night == Configuration.UI_MODE_NIGHT_YES) {
            return true;
        }
        if (night == Configuration.UI_MODE_NIGHT_NO) {
            return false;
        }
        try {
            UiModeManager um = (UiModeManager) ctx
                    .getSystemService(Context.UI_MODE_SERVICE);
            if (um != null && um.getNightMode()
                    == UiModeManager.MODE_NIGHT_YES) {
                return true;
            }
            if (um != null && um.getNightMode()
                    == UiModeManager.MODE_NIGHT_NO) {
                return false;
            }
        } catch (Exception ignored) { }
        return true;
    }

    static boolean isDark(Context ctx) {
        return isDark(ctx, null);
    }

    /**
     * Material 3 dari peran resmi saja, tanpa blend atau
     * luminansi tebakan. Android 14+ membaca peran
     * system_*_dark/*_light; Android 12-13 membaca
     * indeks accent/neutral AOSP; peran yang hilang
     * diganti baseline Material 3 peran yang sama.
     * Akar putih washed sebelumnya: surface dan teks
     * diturunkan terpisah dengan blend/luminansi dan
     * skema terang terbaca, sehingga pasangan peran
     * tidak lagi cocok.
     */
    /**
     * Validasi hasil dynamic sebelum dipakai. Screenshot
     * device membuktikan dynamic bisa menghasilkan
     * surface putih + teks pink pudar walau nama peran
     * benar, jadi pasangan peran wajib lolos gelap/
     * terang + kontras. Gagal = baseline resmi utuh,
     * bukan campuran dynamic/baseline per peran.
     */
    static boolean validMaterialRoles(int[] roles,
            boolean dark) {
        if (roles == null || roles.length < ROLE_COUNT) {
            return false;
        }
        int[] surfaces = {R_SURFACE, R_SURFACE_LOW,
                R_SURFACE_CONTAINER, R_SURFACE_HIGH,
                R_SURFACE_HIGHEST};
        for (int idx : surfaces) {
            double lum = luminance(roles[idx]);
            if (dark && lum > 0.10) return false;
            // Terang seperti Kartu Pastel jam: container
            // terang berwarna, bukan putih washed. Surface
            // dasar baseline resmi memang sangat terang.
            if (!dark && (lum < 0.45
                    || (idx != R_SURFACE && lum > 0.92))) {
                return false;
            }
        }
        double textLum = luminance(roles[R_ON_SURFACE]);
        if (dark && textLum < 0.45) return false;
        if (!dark && textLum > 0.10) return false;
        if (contrast(roles[R_ON_SURFACE],
                roles[R_SURFACE_CONTAINER]) < 7.0) {
            return false;
        }
        if (contrast(roles[R_ON_SURFACE_VARIANT],
                roles[R_SURFACE_CONTAINER]) < 4.5) {
            return false;
        }
        if (contrast(roles[R_ON_PRIMARY_CONTAINER],
                roles[R_PRIMARY_CONTAINER]) < 4.5) {
            return false;
        }
        if (contrast(roles[R_ON_SECONDARY_CONTAINER],
                roles[R_SECONDARY_CONTAINER]) < 4.5) {
            return false;
        }
        if (contrast(roles[R_ON_TERTIARY_CONTAINER],
                roles[R_TERTIARY_CONTAINER]) < 4.5) {
            return false;
        }
        if (!dark) {
            int c = roles[R_SURFACE_CONTAINER];
            int chroma = Math.max(red(c),
                    Math.max(green(c), blue(c)))
                    - Math.min(red(c),
                    Math.min(green(c), blue(c)));
            // Putih/abu washed tanpa tint pastel ditolak.
            if (chroma < 8) return false;
        }
        return true;
    }

    static String hex(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
    }

    static String diagnostic(Palette p, int style,
            int theme, boolean frostedOn) {
        String styleName = !frostedOn ? "Mati (lama)"
                : style == STYLE_GLASS_DARK
                ? "Kaca Gelap v1.97"
                : style == STYLE_DARK ? "Dark biasa"
                : style == STYLE_MATERIAL3 ? "Material 3"
                : style == STYLE_FROSTED
                ? "Frosted putih" : "Monet transparan";
        String themeName = theme == THEME_SYSTEM
                ? "Sistem" : theme == THEME_LIGHT
                ? "Terang" : "Gelap";
        if (p == null) {
            return "Mora Launcher diagnostik warna\n"
                    + "gaya=" + styleName
                    + " tema=" + themeName
                    + " sumber=mati";
        }
        return "Mora Launcher diagnostik warna\n"
                + "gaya=" + styleName
                + " tema=" + themeName
                + " sumber=" + p.source
                + " dark=" + p.dark + "\n"
                + "surface=" + hex(p.surface)
                + " container=" + hex(p.surfaceContainer)
                + " onSurface=" + hex(p.text)
                + " onSurfaceVariant=" + hex(p.subText)
                + "\nprimary=" + hex(p.accent)
                + " primaryContainer="
                + hex(p.primaryContainer)
                + " onPrimaryContainer="
                + hex(p.onPrimaryContainer)
                + " tertiaryContainer="
                + hex(p.tertiaryContainer)
                + "\nkontras teks/container="
                + String.format("%.2f", contrast(p.text,
                        p.surfaceContainer));
    }

    /** Peran dark mode biasa v2.9, tetap dan teruji
     *  kontras: kartu #1C1C1E, menu #242426, teks putih,
     *  sekunder #B0B0B0, chip gelap teks terang. */
    static int[] darkRoles() {
        return new int[]{
                0xFF64B5F6, 0xFF0D1B2A, 0xFF2C2C2E,
                0xFFFFFFFF, 0xFF4DB6AC, 0xFF0D1B2A,
                0xFF2C2C2E, 0xFFFFFFFF, 0xFF1C1C1E,
                0xFFFFFFFF, 0xFFB0B0B0, 0xFF48484A,
                0xFF38383A, 0xFF121212, 0xFF1C1C1E,
                0xFF1C1C1E, 0xFF242426, 0xFF2C2C2E,
                0xFF2C2C2E, 0xFFFFFFFF};
    }

    static int[] glassDarkRoles() {
        return new int[]{
                0xFFF06292, 0xFFFFFFFF, 0xFF2A2A2A,
                0xFFFFFFFF, 0xFFF48FB1, 0xFF2A0A14,
                0xFF2A2A2A, 0xFFFFFFFF, 0xFF000000,
                0xFFFFFFFF, 0xFFD8D8D8, 0xFFFFFFFF,
                0xFFFFFFFF, 0xFF000000, 0xFF000000,
                0xFF000000, 0xFF0A0A0A, 0xFF141414,
                0xFF2A2A2A, 0xFFFFFFFF};
    }

    static Palette glassDarkPalette() {
        return new Palette(glassDarkRoles(), true, false,
                "kaca gelap v1.97", STYLE_GLASS_DARK);
    }

    static Palette darkPalette() {
        return new Palette(darkRoles(), true, false,
                "dark biasa", STYLE_DARK);
    }

    private static Palette materialPalette(Context ctx,
            SharedPreferences prefs) {
        boolean dark = isDark(ctx, prefs);
        int[] roles = materialFallbackRoles(dark);
        boolean dynamic = false;
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                Resources r = ctx.getResources();
                String[] names = materialRoleNames(dark,
                        Build.VERSION.SDK_INT >= 34);
                int found = 0;
                for (int i = 0; i < ROLE_COUNT; i++) {
                    int c = sysColor(r, names[i]);
                    if (c != 0) {
                        roles[i] = withAlpha(c, 255);
                        found++;
                    }
                }
                // Android 14 ROM tanpa peran eksplisit:
                // turun ke indeks accent/neutral resmi.
                if (found == 0
                        && Build.VERSION.SDK_INT >= 34) {
                    names = materialRoleNames(dark, false);
                    for (int i = 0; i < ROLE_COUNT; i++) {
                        int c = sysColor(r, names[i]);
                        if (c != 0) {
                            roles[i] = withAlpha(c, 255);
                            found++;
                        }
                    }
                }
                dynamic = found > 0;
            } catch (Exception ignored) { }
        }
        if (dynamic && !validMaterialRoles(roles, dark)) {
            // Dynamic device tidak valid (surface terang/
            // teks pudar di skema gelap): buang seluruh
            // hasil dynamic, pakai baseline resmi utuh.
            return new Palette(materialFallbackRoles(dark),
                    dark, false, "baseline");
        }
        return new Palette(roles, dark, dynamic,
                dynamic ? "dynamic" : "baseline");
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
        return backdrop(ctx, STYLE_DARK);
    }

    static synchronized Bitmap backdrop(Context ctx, int style) {
        style = clampStyle(style);
        // Gaya solid: tidak ada backdrop blur sama
        // sekali, lebih ringan dari gaya glass.
        if (solidStyle(style)
                || style == STYLE_GLASS_DARK) return null;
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
            if (!solidStyle(palette.style)) {
                return top ? palette.tintTop
                        : palette.tintBottom;
            }
            // Peran container resmi dari alphaScale lama:
            // menu/dialog high, kartu container, dock low.
            if (alphaScale >= 1.5f) {
                return palette.surfaceHigh;
            }
            if (alphaScale < 0.98f) {
                return palette.surfaceLow;
            }
            return palette.surfaceContainer;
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
