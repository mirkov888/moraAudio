package com.mora.launcher;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Build;
import android.widget.TextView;

/**
 * Tipografi Mora v2.2 (user: "tulisan/font juga jelek",
 * lalu upload font "pakai font ini"): font utama
 * SF Pro Regular dari user, di-embed sebagai asset
 * fonts/Regular.ttf hanya di APK launcher ini.
 * Hanya ada Regular, jadi hierarki ketebalan memakai
 * ukuran, letter spacing, dan fake bold Android
 * untuk judul/jam/angka; tidak ada weight lain.
 * Gagal memuat asset = fallback font sistem, tidak
 * crash. Pilihan: 0 SF Pro (default), 1 Sistem
 * Bersih (sans-serif sistem semibold/medium/
 * regular), 2 Lama (sebelum v2.2 persis). Angka
 * tabular (tnum) bila font mendukung.
 */
final class MoraType {
    static final int SF = 0;
    static final int SYSTEM = 1;
    static final int OLD = 2;

    private static Typeface sfRegular, sfBold;
    private static volatile boolean sfTried = false;
    private static Typeface regular, medium, semibold, bold;

    private MoraType() { }

    static int clampStyle(int v) {
        return v < 0 || v > 2 ? SF : v;
    }

    /** Muat SF Pro sekali dari asset; gagal = null. */
    static void init(Context ctx) {
        // v3.7: jalur panas bind sel tidak masuk monitor
        // synchronized tiap panggilan sesudah font dicoba.
        if (sfTried || ctx == null) return;
        synchronized (MoraType.class) {
            initLocked(ctx);
        }
    }

    private static void initLocked(Context ctx) {
        if (sfTried || ctx == null) return;
        sfTried = true;
        try {
            sfRegular = Typeface.createFromAsset(
                    ctx.getAssets(), "fonts/Regular.ttf");
            if (sfRegular != null) {
                sfBold = Typeface.create(sfRegular,
                        Typeface.BOLD);
            }
        } catch (Exception ignored) {
            sfRegular = null;
            sfBold = null;
        }
    }

    static boolean sfLoaded() { return sfRegular != null; }

    private static Typeface weight(int w) {
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                return Typeface.create(Typeface.DEFAULT, w, false);
            } catch (Exception ignored) { }
        }
        if (w >= 700) return Typeface.create("sans-serif",
                Typeface.BOLD);
        if (w >= 500) return Typeface.create(
                "sans-serif-medium", Typeface.NORMAL);
        return Typeface.create("sans-serif", Typeface.NORMAL);
    }

    static Typeface regular() {
        if (regular == null) regular = weight(400);
        return regular;
    }
    static Typeface medium() {
        if (medium == null) medium = weight(500);
        return medium;
    }
    static Typeface semibold() {
        if (semibold == null) semibold = weight(600);
        return semibold;
    }
    static Typeface bold() {
        if (bold == null) bold = weight(700);
        return bold;
    }

    /** Typeface label ikon/badge sesuai gaya font. */
    static Typeface labelTypeface(int style, boolean strong) {
        if (style == SF && sfRegular != null) {
            return strong && sfBold != null ? sfBold : sfRegular;
        }
        if (style == SYSTEM) {
            return strong ? semibold() : medium();
        }
        return strong ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
    }

    /**
     * Hierarki ke TextView dari makeText. bold=true di
     * pemanggil lama = judul/penekanan.
     */
    static void apply(TextView t, float sp, boolean boldFlag,
            int style) {
        if (style == OLD) {
            if (boldFlag) t.setTypeface(medium());
            return;
        }
        if (style == SF && sfRegular != null) {
            t.setTypeface(boldFlag && sfBold != null
                    ? sfBold : sfRegular);
            // Fake bold hanya untuk judul/jam/angka besar,
            // isi tetap Regular bersih.
            t.getPaint().setFakeBoldText(boldFlag);
            t.setLetterSpacing(boldFlag
                    ? (sp >= 28 ? -0.018f : -0.008f)
                    : (sp <= 12.5f ? 0.012f : 0f));
        } else {
            if (boldFlag) {
                t.setTypeface(sp >= 28 ? bold() : semibold());
                t.setLetterSpacing(sp >= 28 ? -0.015f : -0.005f);
            } else if (sp <= 12.5f) {
                t.setTypeface(medium());
                t.setLetterSpacing(0.015f);
            } else {
                t.setTypeface(regular());
                t.setLetterSpacing(0.002f);
            }
            t.getPaint().setFakeBoldText(false);
        }
        t.setLineSpacing(0f, sp <= 13 ? 1.18f : 1.14f);
        t.setIncludeFontPadding(true);
    }

    static void tabular(TextView t, int style) {
        if (style == OLD) return;
        try {
            t.setFontFeatureSettings("\"tnum\"");
        } catch (Exception ignored) { }
    }

    static void label(TextView t, int style) {
        if (style == OLD) return;
        if (style == SF && sfRegular != null) {
            t.setTypeface(sfRegular);
            t.getPaint().setFakeBoldText(true);
        } else {
            t.setTypeface(medium());
        }
        t.setLetterSpacing(0.09f);
    }
}
