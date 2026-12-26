package com.mora.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Ikon monokrom ala GrapheneOS: lingkaran putih bersih, glyph hitam
 * satu ketebalan stroke, digambar vektor saat runtime (tanpa aset,
 * ringan). Semua aplikasi dipetakan ke glyph kategori; yang tidak
 * dikenal memakai inisial nama supaya tetap rapi dan konsisten.
 */
final class MonoIcons {

    private MonoIcons() { }

    private static final int SIZE = 168;
    private static final int INK = Color.rgb(18, 20, 20);
    private static final int PAPER = Color.rgb(244, 246, 246);

    // Kategori glyph
    private static final int GAME = 1, WRENCH = 2, PUZZLE = 3, MUSIC = 4,
            CLOUD = 5, PIN = 6, CHAT = 7, SHIELD = 8, GLOBE = 9, BOOK = 10,
            EYE_OFF = 11, FACE = 12, WIFI = 13, MAIL = 14, NOTE = 15,
            HASH = 16, AUDIO = 17, PHONE = 18, CAMERA = 19, GALLERY = 20,
            GEAR = 21, CLOCK = 22, CALENDAR = 23, CALC = 24, FOLDER = 25,
            STORE = 26, DOWNLOAD = 27, KEY = 28, LOCK = 29, TERMINAL = 30,
            CODE = 31, PLAY = 32, X = 33, INSTA = 34, FB = 35, PLANE = 36,
            HOME = 37, CHIP = 38, HEART = 39, LINK = 40, SHARE = 41,
            TRASH = 42, COPY = 43, SPARK = 44, PERSON = 45, MIC = 46,
            KEYBOARD = 47, MAGNET = 48, SLIDERS = 49, BUG = 50, CARDS = 51,
            GRID = 52, PAWN = 53, DIAMOND = 54, REFRESH = 55, SEND = 56,
            EYE = 57, BELL = 58, WALLET = 59, VIDEO = 60;

    private static final Map<String, Integer> BY_PACKAGE = new HashMap<>();
    static {
        // Aplikasi pengguna (daftar pm list packages -3, 2026-12-19)
        put(GAME, "com.levelinfinite.sgameGlobal.midaspay", "com.fct.tc4",
                "com.pokedaisy.app", "com.tencent.igfit");
        put(WRENCH, "io.github.jqssun.maceditor", "one.dot.rex",
                "com.shisui.debloater", "io.github.auag0.imnotadeveloper",
                "com.sal.privacykit");
        put(PUZZLE, "io.github.chsbuffer.revancedxposed", "cocobo1.pupu.xposed",
                "app.morphe.manager", "org.lsposed.corepatch",
                "com.rezvorck.tiktokplugin", "com.golda.patchertiktok");
        put(MUSIC, "com.auvalys.music", "com.ss.android.ugc.trill");
        put(CLOUD, "com.dubox.drive", "com.drdisagree.teledrive",
                "mega.privacy.android.app");
        put(PIN, "page.ooooo.geoshare", "org.ungoogled.android.apps.maps",
                "com.mora.shield.locationhook");
        put(CHAT, "com.tencent.mm", "org.thoughtcrime.securesms",
                "com.whatsapp", "com.wmods.wppenhacer", "com.discord",
                "com.dresos.dressecurecomms");
        put(SHIELD, "com.krishna.omnishizuku", "eu.hxreborn.tfs",
                "com.mora.shield", "ch.protonvpn.android", "org.adaway",
                "be.mygod.vpnhotspot", "org.torproject.android");
        put(GLOBE, "org.cromite.cromite", "org.mozilla.fennec_fdroid");
        put(BOOK, "io.github.kotatsuredo.kotatsu", "md.obsidian");
        put(EYE_OFF, "io.github.lsposed.disableflagsecure",
                "io.github.auag0.hidemocklocation");
        put(FACE, "com.reddit.frontpage");
        put(WIFI, "io.github.mirukurusan.wificountrycode");
        put(MAIL, "ch.protonmail.android", "eu.faircode.email",
                "air.kukulive.mailnow");
        put(NOTE, "jp.nonbili.nora");
        put(HASH, "app.myzel394.numberhub");
        put(AUDIO, "com.extreamsd.usbaudioplayerpro",
                "com.wstxda.viper4android", "com.maxmpz.equalizer");
        put(GEAR, "com.kazesu.manager");
        put(CODE, "com.github.android");
        put(SPARK, "me.proton.android.lumo", "com.foss.aihub",
                "com.anthropic.claude");
        put(DOWNLOAD, "com.deniscerri.ytdl",
                "idm.internet.download.manager.plus",
                "dev.imranr.obtainium.fdroid");
        put(TERMINAL, "com.termux", "in.hridayan.ashell");
        put(X, "com.twitter.android", "app.fedilab.nitterizeme");
        put(COPY, "com.pengyou.cloneapp");
        put(PLAY, "InfinityLoop1309.NewPipeEnhanced",
                "app.netmirror.netmirrornew");
        put(KEY, "com.kunzisoft.keepass.free", "com.beemdevelopment.aegis");
        put(CAMERA, "com.google.android.GoogleCameraLMCR17");
        put(REFRESH, "io.github.s1ddhants1.swiftbackupprem",
                "org.swiftapps.swiftbackup");
        put(SEND, "org.localsend.localsend_app");
        put(HOME, "app.lawnchair", "com.mora.launcher");
        put(STORE, "com.aurora.store.nightly", "com.orion.store",
                "app.accrescent.client");
        put(GALLERY, "deckers.thibault.aves.libre");
        put(FOLDER, "bin.mt.plus");
        put(CALENDAR, "org.fossify.calendar");
        put(HEART, "com.strava");
        put(CHIP, "com.voidadb.gpu", "com.thesparks.ultra_ram_swapper",
                "flar2.devcheck");
        put(PAWN, "com.chess");
        put(INSTA, "com.instagram.android", "ps.reso.instaeclipse");
        put(CLOCK, "org.fossify.clock");
        put(KEYBOARD, "helium314.keyboard");
        put(PLANE, "xyz.nextalone.nagram", "io.github.re_televip.televip");
        put(LINK, "com.trianguloy.urlchecker", "org.kde.kdeconnect_tp");
        put(GRID, "inc.whew.android.fakegapps", "com.tribalfs.pixels");
        put(LOCK, "com.altervault.mobile");
        put(TRASH, "eu.darken.sdmse", "com.aistra.hail");
        put(DIAMOND, "com.binance.dev");
        put(MAGNET, "org.proninyaroslav.libretorrent");
        put(SHARE, "eu.hxreborn.cleanshare", "io.github.bs1388.ghostshare");
        put(BUG, "com.facebook.aura.mcdebug");
        put(CARDS, "com.ichi2.anki");
        put(FB, "com.facebook.katana");
        put(SLIDERS, "com.shubhang.loophole");
        put(WALLET, "com.zzz.tccmapp", "com.zarz.mornye",
                "com.burnpony.android");
    }

    private static void put(int glyph, String... pkgs) {
        for (String p : pkgs) BY_PACKAGE.put(p, glyph);
    }

    /** Glyph terpetakan (paket/kata kunci), 0 = belum terpetakan. */
    static int glyphFor(String pkg, String label) {
        // Pemetaan glyph di Rust native; fallback tabel Java bila
        // library native tidak tersedia (hasil -1).
        int glyph = NativeCore.glyphFor(pkg, label);
        if (glyph < 0) {
            Integer g = pkg == null ? null : BY_PACKAGE.get(pkg);
            glyph = g != null ? g : byKeyword(pkg, label);
        }
        return glyph;
    }

    static boolean isMapped(String pkg, String label) {
        return glyphFor(pkg, label) > 0;
    }

    private static Canvas paperCanvas(Bitmap bmp) {
        return paperCanvas(bmp, PAPER);
    }

    private static Canvas paperCanvas(Bitmap bmp, int paperColor) {
        Canvas c = new Canvas(bmp);
        Paint paper = new Paint(Paint.ANTI_ALIAS_FLAG);
        paper.setColor(paperColor);
        c.drawCircle(96, 96, 96, paper);
        // Ring tipis supaya lingkaran tetap terbaca di wallpaper terang.
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(3f);
        ring.setColor(Color.argb(46, 18, 20, 20));
        c.drawCircle(96, 96, 93.5f, ring);
        return c;
    }

    static Bitmap render(String pkg, String label) {
        Bitmap bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = paperCanvas(bmp);
        int glyph = glyphFor(pkg, label);
        if (glyph > 0) {
            drawGlyph(c, glyph);
        } else {
            drawInitial(c, label);
        }
        return bmp;
    }

    /**
     * Fallback v1.53: lapisan monochrome ikon adaptif sistem
     * (Android 13+) digambar satu warna tinta di lingkaran putih
     * yang sama. Lapisan adaptif dirancang di kanvas 108dp dengan
     * zona aman 72dp di tengah, jadi bounds sedikit diperkecil
     * supaya glyph tidak terlalu besar dibanding glyph mono.
     * Dipanggil hanya dari thread background pemuat ikon.
     */
    static Bitmap renderMonochrome(Drawable layer) {
        return renderMonochrome(layer, PAPER, INK);
    }

    /** v2.3 ikon bertema Monet (adopsi Lawnchair): lapisan
     *  monochrome adaptif di atas latar Monet muda, glyph warna
     *  aksen Monet pekat. Null bila aplikasi tidak menyediakan
     *  lapisan monochrome, pemanggil jatuh ke ikon asli. */
    static Bitmap renderThemed(Drawable layer, int bg, int fg) {
        return renderMonochrome(layer, bg, fg);
    }

    private static Bitmap renderMonochrome(Drawable layer,
            int paperColor, int inkColor) {
        if (layer == null) return null;
        Bitmap bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = paperCanvas(bmp, paperColor);
        Drawable d = layer.mutate();
        d.setColorFilter(new PorterDuffColorFilter(inkColor, PorterDuff.Mode.SRC_IN));
        int inset = 10;
        d.setBounds(inset, inset, SIZE - inset, SIZE - inset);
        // Clip lingkaran paper: layer full-bleed tidak mengecat
        // tinta di luar lingkaran putih.
        c.save();
        android.graphics.Path clip = new android.graphics.Path();
        clip.addCircle(SIZE / 2f, SIZE / 2f, SIZE / 2f,
                android.graphics.Path.Direction.CW);
        c.clipPath(clip);
        d.draw(c);
        c.restore();
        d.setColorFilter(null);
        // Layer kosong/nyaris transparan = lingkaran putih kosong;
        // kembalikan null supaya pemanggil jatuh ke inisial.
        // Sampling langkah 4px cukup dan murah di thread ikon.
        int ink = 0, sampled = 0;
        for (int y = 2; y < SIZE; y += 4) {
            for (int x = 2; x < SIZE; x += 4) {
                int dx = x - SIZE / 2, dy = y - SIZE / 2;
                if (dx * dx + dy * dy > (SIZE / 2 - 4) * (SIZE / 2 - 4)) {
                    continue;
                }
                sampled++;
                int px = bmp.getPixel(x, y);
                if (Math.abs(Color.red(px) - Color.red(paperColor))
                        + Math.abs(Color.green(px) - Color.green(paperColor))
                        + Math.abs(Color.blue(px) - Color.blue(paperColor))
                        > 90) ink++;
            }
        }
        if (sampled == 0 || ink * 1000 < sampled) return null;
        return bmp;
    }

    private static int byKeyword(String pkg, String label) {
        String s = ((pkg == null ? "" : pkg) + " "
                + (label == null ? "" : label)).toLowerCase(Locale.ROOT);
        if (has(s, "dialer", "phone", "telepon", "call")) return PHONE;
        if (has(s, "messag", "sms", "chat", "pesan")) return CHAT;
        if (has(s, "contact", "kontak", "people")) return PERSON;
        if (has(s, "camera", "kamera")) return CAMERA;
        if (has(s, "gallery", "galeri", "photo", "foto", "image")) return GALLERY;
        if (has(s, "settings", "pengaturan", "setting")) return GEAR;
        if (has(s, "clock", "jam", "alarm", "timer")) return CLOCK;
        if (has(s, "calendar", "kalender")) return CALENDAR;
        if (has(s, "calcul", "kalkulator")) return CALC;
        if (has(s, "browser", "chrome", "firefox", "web")) return GLOBE;
        if (has(s, "mail", "email", "gmail")) return MAIL;
        if (has(s, "music", "musik", "audio", "player")) return MUSIC;
        if (has(s, "video", "youtube", "tube")) return PLAY;
        if (has(s, "map", "peta", "location", "lokasi", "gps")) return PIN;
        if (has(s, "file", "berkas", "document", "dokumen", "explorer")) return FOLDER;
        if (has(s, "store", "shop", "market", "toko")) return STORE;
        if (has(s, "download", "unduh")) return DOWNLOAD;
        if (has(s, "vpn", "shield", "privacy", "privasi", "secure", "keamanan")) return SHIELD;
        if (has(s, "password", "sandi", "auth", "keepass", "vault")) return KEY;
        if (has(s, "terminal", "shell", "console")) return TERMINAL;
        if (has(s, "code", "git", "develop")) return CODE;
        if (has(s, "weather", "cuaca")) return CLOUD;
        if (has(s, "note", "catatan", "memo", "write")) return NOTE;
        if (has(s, "book", "buku", "read", "baca", "manga", "comic")) return BOOK;
        if (has(s, "game", "permainan")) return GAME;
        if (has(s, "wallet", "dompet", "pay", "bank", "finance")) return WALLET;
        if (has(s, "record", "rekam", "mic", "voice", "suara")) return MIC;
        if (has(s, "keyboard", "papan")) return KEYBOARD;
        if (has(s, "wifi", "wi-fi", "network", "jaringan")) return WIFI;
        if (has(s, "bell", "notif")) return BELL;
        if (has(s, "launcher", "home", "beranda")) return HOME;
        if (has(s, "backup", "cadangan", "sync", "sinkron")) return REFRESH;
        if (has(s, "share", "bagikan")) return SHARE;
        if (has(s, "health", "kesehatan", "fit", "sport", "olahraga")) return HEART;
        if (has(s, "radio")) return AUDIO;
        if (has(s, "sim", "carrier")) return HASH;
        if (has(s, "eye", "mata")) return EYE;
        return 0;
    }

    private static boolean has(String s, String... keys) {
        for (String k : keys) if (s.contains(k)) return true;
        return false;
    }

    private static void drawInitial(Canvas c, String label) {
        String t = "?";
        if (label != null) {
            for (int i = 0; i < label.length(); i++) {
                char ch = label.charAt(i);
                if (Character.isLetterOrDigit(ch)) {
                    t = String.valueOf(Character.toUpperCase(ch));
                    break;
                }
            }
        }
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(INK);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(84);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(t, 96, 96 - (fm.ascent + fm.descent) / 2f, p);
    }

    // ---- Glyph: satu stroke 11px, ujung membulat, kotak ~54..138 ----

    private static Paint stroke() {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(11f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(INK);
        return p;
    }

    private static Paint fill() {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(INK);
        return p;
    }

    private static void line(Canvas c, Paint p, float... pts) {
        Path path = new Path();
        path.moveTo(pts[0], pts[1]);
        for (int i = 2; i + 1 < pts.length; i += 2) path.lineTo(pts[i], pts[i + 1]);
        c.drawPath(path, p);
    }

    private static void rrect(Canvas c, Paint p, float l, float t, float r, float b, float rad) {
        c.drawRoundRect(new RectF(l, t, r, b), rad, rad, p);
    }

    private static void drawGlyph(Canvas c, int g) {
        Paint s = stroke();
        Paint f = fill();
        switch (g) {
            case GAME:
                rrect(c, s, 44, 70, 148, 122, 26);
                line(c, s, 70, 86, 70, 106);
                line(c, s, 60, 96, 80, 96);
                c.drawCircle(118, 88, 6, f);
                c.drawCircle(132, 102, 6, f);
                break;
            case WRENCH: {
                Path p = new Path();
                p.moveTo(126, 52);
                p.arcTo(new RectF(98, 52, 142, 96), -55, 235, false);
                p.lineTo(66, 128);
                c.drawPath(p, s);
                line(c, s, 56, 138, 66, 128);
                break;
            }
            case PUZZLE:
                rrect(c, s, 58, 58, 126, 134, 14);
                c.drawCircle(92, 58, 13, s);
                c.drawCircle(126, 96, 13, s);
                break;
            case MUSIC:
                line(c, s, 84, 128, 84, 62, 128, 52, 128, 116);
                c.drawCircle(72, 128, 13, s);
                c.drawCircle(116, 116, 13, s);
                break;
            case CLOUD: {
                Path p = new Path();
                p.moveTo(58, 128);
                p.arcTo(new RectF(44, 92, 92, 140), 90, 150, false);
                p.arcTo(new RectF(70, 58, 128, 116), 180, 150, false);
                p.arcTo(new RectF(104, 92, 148, 140), 210, 120, false);
                p.lineTo(58, 128);
                c.drawPath(p, s);
                break;
            }
            case PIN: {
                Path p = new Path();
                p.moveTo(96, 144);
                p.cubicTo(70, 112, 58, 96, 58, 78);
                p.arcTo(new RectF(58, 44, 134, 112), 180, 180, false);
                p.cubicTo(134, 96, 122, 112, 96, 144);
                c.drawPath(p, s);
                c.drawCircle(96, 80, 13, s);
                break;
            }
            case CHAT:
                rrect(c, s, 50, 56, 142, 118, 20);
                line(c, s, 72, 118, 70, 140, 96, 118);
                c.drawCircle(74, 87, 5.5f, f);
                c.drawCircle(96, 87, 5.5f, f);
                c.drawCircle(118, 87, 5.5f, f);
                break;
            case SHIELD: {
                Path p = new Path();
                p.moveTo(96, 46);
                p.lineTo(132, 60);
                p.lineTo(132, 96);
                p.cubicTo(132, 120, 116, 134, 96, 146);
                p.cubicTo(76, 134, 60, 120, 60, 96);
                p.lineTo(60, 60);
                p.close();
                c.drawPath(p, s);
                line(c, s, 80, 96, 92, 108, 114, 82);
                break;
            }
            case GLOBE:
                c.drawCircle(96, 96, 44, s);
                line(c, s, 52, 96, 140, 96);
                c.drawOval(new RectF(74, 52, 118, 140), s);
                break;
            case BOOK:
                line(c, s, 96, 64, 96, 136);
                Path bl = new Path();
                bl.moveTo(96, 64);
                bl.cubicTo(82, 54, 66, 52, 54, 56);
                bl.lineTo(54, 132);
                bl.cubicTo(66, 128, 82, 130, 96, 136);
                bl.cubicTo(110, 130, 126, 128, 138, 132);
                bl.lineTo(138, 56);
                bl.cubicTo(126, 52, 110, 54, 96, 64);
                c.drawPath(bl, s);
                break;
            case EYE:
            case EYE_OFF:
                Path eye = new Path();
                eye.moveTo(46, 96);
                eye.cubicTo(66, 66, 126, 66, 146, 96);
                eye.cubicTo(126, 126, 66, 126, 46, 96);
                c.drawPath(eye, s);
                c.drawCircle(96, 96, 15, s);
                if (g == EYE_OFF) line(c, s, 54, 140, 140, 54);
                break;
            case FACE:
                c.drawCircle(96, 100, 40, s);
                line(c, s, 96, 60, 96, 46);
                c.drawCircle(96, 42, 6, s);
                c.drawCircle(80, 94, 5.5f, f);
                c.drawCircle(112, 94, 5.5f, f);
                Path smile = new Path();
                smile.arcTo(new RectF(74, 96, 118, 132), 25, 130, false);
                c.drawPath(smile, s);
                break;
            case WIFI:
                for (int i = 0; i < 3; i++) {
                    float r = 24 + i * 20;
                    Path arc = new Path();
                    arc.arcTo(new RectF(96 - r, 118 - r, 96 + r, 118 + r),
                            215, 110, false);
                    c.drawPath(arc, s);
                }
                c.drawCircle(96, 124, 7, f);
                break;
            case MAIL:
                rrect(c, s, 48, 64, 144, 128, 12);
                line(c, s, 52, 70, 96, 104, 140, 70);
                break;
            case NOTE:
                rrect(c, s, 62, 48, 130, 144, 10);
                line(c, s, 78, 78, 114, 78);
                line(c, s, 78, 98, 114, 98);
                line(c, s, 78, 118, 100, 118);
                break;
            case HASH:
                line(c, s, 80, 54, 72, 138);
                line(c, s, 120, 54, 112, 138);
                line(c, s, 56, 82, 136, 82);
                line(c, s, 52, 112, 132, 112);
                break;
            case AUDIO:
                line(c, s, 58, 82, 58, 110);
                line(c, s, 78, 64, 78, 128);
                line(c, s, 98, 50, 98, 142);
                line(c, s, 118, 72, 118, 120);
                line(c, s, 136, 86, 136, 106);
                break;
            case PHONE: {
                Path p = new Path();
                p.moveTo(66, 50);
                p.lineTo(84, 50);
                p.lineTo(92, 76);
                p.lineTo(80, 88);
                p.cubicTo(88, 102, 102, 114, 116, 120);
                p.lineTo(128, 108);
                p.lineTo(144, 116);
                p.lineTo(144, 136);
                p.cubicTo(104, 140, 56, 96, 60, 56);
                p.close();
                c.drawPath(p, s);
                break;
            }
            case CAMERA:
                rrect(c, s, 46, 66, 146, 132, 16);
                line(c, s, 74, 66, 84, 50, 112, 50, 122, 66);
                c.drawCircle(96, 99, 19, s);
                c.drawCircle(132, 80, 4.5f, f);
                break;
            case GALLERY:
                rrect(c, s, 50, 54, 142, 138, 14);
                c.drawCircle(76, 80, 8, s);
                line(c, s, 54, 128, 88, 94, 108, 112, 120, 100, 138, 120);
                break;
            case GEAR:
                c.drawCircle(96, 96, 17, s);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    float x1 = 96 + (float) Math.cos(a) * 30;
                    float y1 = 96 + (float) Math.sin(a) * 30;
                    float x2 = 96 + (float) Math.cos(a) * 44;
                    float y2 = 96 + (float) Math.sin(a) * 44;
                    line(c, s, x1, y1, x2, y2);
                }
                break;
            case CLOCK:
                c.drawCircle(96, 96, 44, s);
                line(c, s, 96, 70, 96, 96, 116, 108);
                break;
            case CALENDAR:
                rrect(c, s, 52, 58, 140, 140, 12);
                line(c, s, 52, 86, 140, 86);
                line(c, s, 74, 46, 74, 68);
                line(c, s, 118, 46, 118, 68);
                c.drawCircle(76, 106, 5, f);
                c.drawCircle(96, 106, 5, f);
                c.drawCircle(116, 106, 5, f);
                c.drawCircle(76, 124, 5, f);
                c.drawCircle(96, 124, 5, f);
                break;
            case CALC:
                rrect(c, s, 60, 48, 132, 144, 12);
                line(c, s, 74, 70, 118, 70);
                for (int r = 0; r < 3; r++)
                    for (int col = 0; col < 3; col++)
                        c.drawCircle(78 + col * 18, 94 + r * 18, 4.5f, f);
                break;
            case FOLDER:
                Path fo = new Path();
                fo.moveTo(48, 64);
                fo.lineTo(84, 64);
                fo.lineTo(96, 78);
                fo.lineTo(144, 78);
                fo.lineTo(144, 134);
                fo.lineTo(48, 134);
                fo.close();
                c.drawPath(fo, s);
                break;
            case STORE:
                line(c, s, 58, 74, 134, 74, 128, 140, 64, 140, 58, 74);
                Path handle = new Path();
                handle.arcTo(new RectF(74, 44, 118, 92), 180, 180, false);
                c.drawPath(handle, s);
                break;
            case DOWNLOAD:
                line(c, s, 96, 50, 96, 112);
                line(c, s, 72, 88, 96, 114, 120, 88);
                line(c, s, 56, 134, 136, 134);
                break;
            case KEY:
                c.drawCircle(74, 118, 24, s);
                line(c, s, 92, 100, 136, 56);
                line(c, s, 118, 74, 132, 88);
                line(c, s, 104, 88, 116, 100);
                break;
            case LOCK:
                rrect(c, s, 56, 88, 136, 142, 12);
                Path shackle = new Path();
                shackle.arcTo(new RectF(68, 48, 124, 104), 180, 180, false);
                c.drawPath(shackle, s);
                c.drawCircle(96, 112, 7, f);
                line(c, s, 96, 116, 96, 128);
                break;
            case TERMINAL:
                rrect(c, s, 46, 56, 146, 136, 14);
                line(c, s, 66, 82, 86, 96, 66, 110);
                line(c, s, 96, 112, 120, 112);
                break;
            case CODE:
                line(c, s, 74, 66, 50, 96, 74, 126);
                line(c, s, 118, 66, 142, 96, 118, 126);
                line(c, s, 106, 56, 86, 136);
                break;
            case PLAY:
                c.drawCircle(96, 96, 44, s);
                Path tri = new Path();
                tri.moveTo(84, 74);
                tri.lineTo(122, 96);
                tri.lineTo(84, 118);
                tri.close();
                c.drawPath(tri, f);
                break;
            case VIDEO:
                rrect(c, s, 48, 66, 116, 126, 12);
                line(c, s, 116, 88, 144, 70, 144, 122, 116, 104);
                break;
            case X:
                line(c, s, 64, 56, 128, 136);
                line(c, s, 128, 56, 64, 136);
                break;
            case INSTA:
                rrect(c, s, 54, 54, 138, 138, 24);
                c.drawCircle(96, 96, 20, s);
                c.drawCircle(122, 70, 5.5f, f);
                break;
            case FB: {
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setColor(INK);
                p.setTextAlign(Paint.Align.CENTER);
                p.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                p.setTextSize(96);
                c.drawText("f", 96, 132, p);
                break;
            }
            case PLANE: {
                Path p = new Path();
                p.moveTo(142, 52);
                p.lineTo(52, 92);
                p.lineTo(84, 106);
                p.lineTo(94, 140);
                p.lineTo(110, 112);
                p.lineTo(134, 128);
                p.close();
                c.drawPath(p, s);
                line(c, s, 84, 106, 142, 52);
                break;
            }
            case SEND:
                line(c, s, 56, 96, 136, 56, 112, 138, 92, 108, 56, 96);
                break;
            case HOME:
                line(c, s, 52, 96, 96, 54, 140, 96);
                line(c, s, 64, 88, 64, 138, 128, 138, 128, 88);
                line(c, s, 86, 138, 86, 110, 106, 110, 106, 138);
                break;
            case CHIP:
                rrect(c, s, 64, 64, 128, 128, 10);
                rrect(c, s, 82, 82, 110, 110, 6);
                for (int i = 0; i < 4; i++) {
                    float o = 76 + i * 14;
                    line(c, s, o, 48, o, 64);
                    line(c, s, o, 128, o, 144);
                    line(c, s, 48, o, 64, o);
                    line(c, s, 128, o, 144, o);
                }
                break;
            case HEART: {
                Path p = new Path();
                p.moveTo(96, 140);
                p.cubicTo(52, 108, 52, 62, 76, 56);
                p.cubicTo(88, 53, 96, 62, 96, 70);
                p.cubicTo(96, 62, 104, 53, 116, 56);
                p.cubicTo(140, 62, 140, 108, 96, 140);
                c.drawPath(p, s);
                break;
            }
            case LINK:
                rrect(c, s, 48, 76, 104, 116, 20);
                rrect(c, s, 88, 76, 144, 116, 20);
                break;
            case SHARE:
                c.drawCircle(62, 96, 13, s);
                c.drawCircle(128, 60, 13, s);
                c.drawCircle(128, 132, 13, s);
                line(c, s, 74, 88, 116, 68);
                line(c, s, 74, 104, 116, 124);
                break;
            case TRASH:
                line(c, s, 52, 66, 140, 66);
                line(c, s, 64, 66, 70, 140, 122, 140, 128, 66);
                line(c, s, 82, 66, 82, 50, 110, 50, 110, 66);
                line(c, s, 84, 88, 86, 120);
                line(c, s, 108, 88, 106, 120);
                break;
            case COPY:
                rrect(c, s, 68, 68, 140, 140, 12);
                Path cp = new Path();
                cp.moveTo(124, 68);
                cp.lineTo(124, 56);
                cp.lineTo(52, 56);
                cp.lineTo(52, 128);
                cp.lineTo(68, 128);
                c.drawPath(cp, s);
                break;
            case SPARK: {
                Path p = new Path();
                p.moveTo(96, 46);
                p.cubicTo(102, 76, 116, 90, 146, 96);
                p.cubicTo(116, 102, 102, 116, 96, 146);
                p.cubicTo(90, 116, 76, 102, 46, 96);
                p.cubicTo(76, 90, 90, 76, 96, 46);
                c.drawPath(p, s);
                break;
            }
            case PERSON:
                c.drawCircle(96, 74, 20, s);
                Path body = new Path();
                body.arcTo(new RectF(54, 96, 138, 164), 180, 180, false);
                c.drawPath(body, s);
                break;
            case MIC:
                rrect(c, s, 82, 46, 110, 104, 14);
                Path micArc = new Path();
                micArc.arcTo(new RectF(62, 66, 130, 134), 0, 180, false);
                c.drawPath(micArc, s);
                line(c, s, 96, 134, 96, 148);
                break;
            case KEYBOARD:
                rrect(c, s, 44, 66, 148, 126, 12);
                for (int r = 0; r < 2; r++)
                    for (int col = 0; col < 5; col++)
                        c.drawCircle(64 + col * 16, 86 + r * 18, 3.5f, f);
                line(c, s, 76, 116, 116, 116);
                break;
            case MAGNET:
                Path mg = new Path();
                mg.moveTo(66, 50);
                mg.lineTo(66, 104);
                mg.arcTo(new RectF(66, 74, 126, 134), 180, -180, false);
                mg.lineTo(126, 50);
                c.drawPath(mg, s);
                line(c, s, 54, 50, 78, 50);
                line(c, s, 114, 50, 138, 50);
                break;
            case SLIDERS:
                line(c, s, 54, 70, 138, 70);
                line(c, s, 54, 96, 138, 96);
                line(c, s, 54, 122, 138, 122);
                c.drawCircle(82, 70, 11, s);
                c.drawCircle(112, 96, 11, s);
                c.drawCircle(72, 122, 11, s);
                break;
            case BUG:
                c.drawOval(new RectF(68, 66, 124, 140), s);
                line(c, s, 96, 66, 96, 140);
                line(c, s, 68, 92, 48, 80);
                line(c, s, 68, 116, 48, 126);
                line(c, s, 124, 92, 144, 80);
                line(c, s, 124, 116, 144, 126);
                line(c, s, 84, 60, 72, 46);
                line(c, s, 108, 60, 120, 46);
                break;
            case CARDS:
                rrect(c, s, 56, 62, 124, 130, 12);
                Path cd = new Path();
                cd.moveTo(124, 78);
                cd.lineTo(140, 78);
                cd.lineTo(140, 140);
                cd.lineTo(72, 140);
                c.drawPath(cd, s);
                line(c, s, 72, 88, 108, 88);
                line(c, s, 72, 106, 96, 106);
                break;
            case GRID:
                rrect(c, s, 54, 54, 90, 90, 10);
                rrect(c, s, 102, 54, 138, 90, 10);
                rrect(c, s, 54, 102, 90, 138, 10);
                rrect(c, s, 102, 102, 138, 138, 10);
                break;
            case PAWN:
                c.drawCircle(96, 62, 16, s);
                line(c, s, 78, 92, 114, 92);
                Path pw = new Path();
                pw.moveTo(82, 92);
                pw.cubicTo(84, 112, 78, 122, 66, 132);
                pw.lineTo(126, 132);
                pw.cubicTo(114, 122, 108, 112, 110, 92);
                c.drawPath(pw, s);
                line(c, s, 58, 144, 134, 144);
                break;
            case DIAMOND:
                line(c, s, 96, 48, 140, 96, 96, 144, 52, 96, 96, 48);
                line(c, s, 52, 96, 140, 96);
                line(c, s, 96, 48, 78, 96, 96, 144);
                line(c, s, 96, 48, 114, 96, 96, 144);
                break;
            case REFRESH:
                Path rf = new Path();
                rf.arcTo(new RectF(54, 54, 138, 138), -40, 290, false);
                c.drawPath(rf, s);
                line(c, s, 122, 44, 134, 66, 110, 68);
                break;
            case BELL:
                Path bl2 = new Path();
                bl2.moveTo(62, 126);
                bl2.cubicTo(70, 104, 70, 84, 76, 70);
                bl2.arcTo(new RectF(70, 48, 122, 100), 180, 180, false);
                bl2.cubicTo(122, 84, 122, 104, 130, 126);
                bl2.close();
                c.drawPath(bl2, s);
                c.drawCircle(96, 140, 7, f);
                break;
            case WALLET:
                rrect(c, s, 48, 62, 144, 132, 14);
                line(c, s, 48, 86, 144, 86);
                c.drawCircle(122, 110, 6, f);
                break;
            default:
                drawInitial(c, "");
                break;
        }
    }
}
