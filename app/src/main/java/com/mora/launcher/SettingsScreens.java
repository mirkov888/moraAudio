package com.mora.launcher;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.provider.Settings;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/**
 * Layar Settings ala Lawnchair + semua pemilih (Fase 0.2 langkah 2,
 * v1.42). Dipindah utuh dari MainActivity tanpa mengubah perilaku:
 * daftar kategori, isi tiap kategori, pemilih style jam/blur/icon
 * pack/gestur/badge/bentuk ikon/aksen/mesin pencari/angka, preset
 * sweet2, dan Ekosistem Mora (root KazeSU + modul). State Settings
 * (halaman, kategori aktif, status root, daftar modul) milik class
 * ini; akses ke Activity/prefs/refresh permukaan lain lewat
 * interface Host supaya tidak ada referensi melingkar ke state
 * MainActivity. Membangun layar hanya membaca state, tidak pernah
 * mengubahnya (toggle hanya berubah saat diketuk pengguna).
 */
final class SettingsScreens {

    interface MenuChoice { void pick(int which); }

    interface Host {
        Activity activity();
        SharedPreferences prefs();
        BackupManager backupManager();
        Handler handler();
        ExecutorService iconExecutor();
        LruCache<String, Bitmap> iconCache();
        int dp(float v);
        boolean pref(String k, boolean def);
        TextView text(String s, float sp, int color, boolean bold);
        void toast(String s);
        void prettyMenu(String title, String subtitle, String[] items,
                        String[] icons, MenuChoice cb);
        // Label/state yang dibaca layar Settings
        int cols(); int iconDp(); int drawerCols(); int drawerIconDp();
        String clockStyleName(); int clockStyle(); String[] clockStyleNames();
        String wallpaperBlurLabel(); boolean crossBlurEnabled();
        String iconPackPkg(); String iconPackLabel(String pkg);
        boolean monoIcons(); String badgeStyleName(); int badgeStyle();
        String iconShapeName(); int iconShape(); int accentColor();
        int ambientColor(); void setAmbientColor(int c);
        String gestureActionLabel(String action);
        String weatherStatusLabel(); boolean hasPerm(String perm);
        Set<String> csvSet(String key);
        int allAppsSize(); int currentHomePage(); int homePageCount();
        boolean setHomePageCount(int count);
        int pageItemCountHost(int page);
        List<WidgetController.WidgetItem> widgetItems();
        String widgetItemLabel(WidgetController.WidgetItem item);
        List<MainActivity.Folder> folders();
        // Aksi/refresh permukaan lain
        void setClockStyle(int style);
        void applySurfaceTranslucency(); void refreshWallpaperBlur();
        void resetBlurRadius();
        List<String[]> discoverIconPacks();
        void setIconThemeChoice(boolean mono, String packPkg);
        void refreshBadges(); void refreshHome(); void refreshAdapters();
        void refreshDock(); void applyIconTheme(); void applyRefreshRate();
        void loadAppsAsync(); void refreshAmbientColor();
        void buildCategoryBubbles(); void rebuildHomeCanvas();
        void setHomePage(int page, boolean animate);
        void createFolderDialog(MainActivity.AppEntry include, int page);
        void updatePageDots(); void ensureDefaults(); void resetHomePage();
        void deleteAllWidgets(); void setSnapAnimate(boolean on);
        void markFilterDirty(); void applyFilter(); void applyDrawerLayout();
        void applyGlanceVisibility(); void applyDockSearchVisibility();
        void tickClock(); void requestWeatherPerm();
        void refreshWeather(boolean force); void refreshGlanceNow();
        void requestSearchPerms(boolean contacts);
        void requestCalendarPerm();
        void openDrawer(boolean focusSearch);
        void showWidgetPicker(int page);
        void showWidgetMenu(WidgetController.WidgetItem item);
        void folderMenu(String folderId); void showHidden();
        boolean hiddenLock(); String hiddenLockLabel();
        boolean isHiddenPkg(String pkg);
        void toggleHiddenLock();
        void exportBackup(); void importBackup();
        void showOpeningIntro();
        void syncPinnedShortcuts();
        boolean bubbleOverlayGranted();
        void requestBubbleOverlay();
        void stopBubbles();
        // Wallpaper terjadwal (T.5, v1.68).
        String wallpaperFolderLabel();
        String wallpaperStatusLabel();
        void pickWallpaperFolder();
        void changeWallpaperNow();
        void onWallpaperAutoToggled();
        // Kartu sistem lanjutan Statistik (N2, v1.83).
        void onStatsAdvancedToggled();
        void onPerfMeterToggled();
        void onDrawerBlackBgToggled();
        void onFrostedMonetToggled();
        void onFontStyleChanged();
        void onGlassStyleChanged();
        void onTiltToggled();
        void deleteEmptyPage(int page);
        void onStatsBlackBgToggled();
        GradientDrawable surfaceBg(int color, float radiusDp,
                int strokeColor);
        FrostedMonet.Palette frostedPalette();
        // Kartu media At a Glance (N1, v1.84).
        void onGlanceMediaToggled();
    }

    private final Host host;
    private LinearLayout settingsPage, settingsContent;
    private boolean settingsOpen = false;
    private String settingsCategory = null;
    private boolean rootGranted = false;
    private boolean modulesLoaded = false;
    private String rootStatus = "Belum diminta · ketuk untuk minta akses root";
    private final List<String[]> moraModules = new ArrayList<>();
    // Tile profil T.1 (v1.63): state terakhir yang dibaca root.
    private boolean profileBusy = false;
    private boolean compileBusy = false;
    private String compileStatus =
            "Compile speed via root · cold start lebih cepat";
    private String profileStatus =
            "Minta akses root untuk melihat profil aktif";
    private String optState = "", optBase = "", optEff = "";
    private String netState = "", netPreset = "", netAuto = "",
            netEff = "";

    SettingsScreens(Host host) {
        this.host = host;
    }

    void attach(LinearLayout page, LinearLayout content) {
        settingsPage = page;
        settingsContent = content;
    }

    LinearLayout page() { return settingsPage; }
    LinearLayout content() { return settingsContent; }
    boolean isOpen() { return settingsOpen; }
    String category() { return settingsCategory; }
    boolean rootGranted() { return rootGranted; }
    void setRootGranted(boolean granted) { rootGranted = granted; }

    void openSettings() {
        settingsOpen = true;
        host.refreshWallpaperBlur();
        settingsPage.setVisibility(View.VISIBLE);
        showSettingsList();
    }

    void closeSettings() {
        settingsOpen = false;
        host.refreshWallpaperBlur();
        settingsCategory = null;
        settingsPage.setVisibility(View.GONE);
        // v1.80: konten Settings dibuang saat ditutup (dibangun
        // ulang showSettingsList saat dibuka) supaya view
        // terpasang tidak menumpuk di hierarki (273 view di
        // data v1.79) dan layout/draw beranda lebih ringan.
        if (settingsContent != null) settingsContent.removeAllViews();
        host.refreshHome();
        host.tickClock();
    }

    TextView sText(String s, float sp, int color, boolean bold) {
        TextView t = host.text(s, sp, color, bold);
        t.setShadowLayer(0, 0, 0, 0);
        return t;
    }

    /** v2.1 kaca es putih: teks di kartu Settings gelap
     *  kontras; judul halaman di luar kartu tetap putih
     *  di latar gelap. Toggle mati = warna persis lama. */
    int cardText() {
        FrostedMonet.Palette fp = host.frostedPalette();
        return fp != null ? fp.text : Color.WHITE;
    }
    int cardSub() {
        FrostedMonet.Palette fp = host.frostedPalette();
        return fp != null ? fp.subText
                : Color.argb(190, 220, 230, 228);
    }

    LinearLayout settingCard() {
        LinearLayout card = new LinearLayout(host.activity());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(host.surfaceBg(
                Color.rgb(28, 33, 32), 18, 0));
        card.setPadding(host.dp(18), host.dp(6), host.dp(18), host.dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = host.dp(4);
        lp.bottomMargin = host.dp(4);
        settingsContent.addView(card, lp);
        return card;
    }

    void categoryRow(String icon, String title, String subtitle, String category) {
        LinearLayout card = settingCard();
        LinearLayout row = new LinearLayout(host.activity());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, host.dp(14), 0, host.dp(14));
        TextView ic = sText(icon, 20, cardSub(), false);
        ic.setGravity(Gravity.CENTER);
        row.addView(ic, new LinearLayout.LayoutParams(host.dp(44),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout texts = new LinearLayout(host.activity());
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(sText(title, 18, cardText(), false));
        texts.addView(sText(subtitle, 14, cardSub(), false));
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(v -> showSettingsCategory(category));
        card.addView(row);
    }

    void showSettingsList() {
        settingsCategory = null;
        settingsContent.removeAllViews();
        TextView title = sText("Settings", 34, Color.WHITE, false);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.bottomMargin = host.dp(18);
        settingsContent.addView(title, titleLp);
        categoryRow("✦", "Sweet2 Tweaks", "Preset optimal Redmi Note 12 Pro 4G", "sweet2");
        categoryRow("⬢", "Ekosistem Mora", "Root KazeSU · modul Mora", "ecosystem");
        categoryRow("⚙", "General", "Colors, icon packs, notification dots", "general");
        categoryRow("⌂", "Home screen", "Style jam, grid, icons", "home");
        categoryRow("◉", "At a Glance", "Style jam, what to show", "glance");
        categoryRow("▤", "Statistik", "Kartu sistem lanjutan", "stats");
        categoryRow("☆", "Dock", "Search bar, icon count", "dock");
        categoryRow("▦", "App drawer", "Tab kategori, hidden apps, icons", "drawer");
        categoryRow("⌕", "Search bar", "Web suggestions, global search", "search");
        categoryRow("▭", "Folders", "MainActivity.Folder aplikasi halaman 1 & 2", "folders");
        categoryRow("▦", "Widgets", "Widget Android asli halaman 1 & 2", "widgets");
        categoryRow("∿", "Gestures", "Taps, swipes, cubit, dua jari", "gestures");
        categoryRow("↺", "Backup and restore", "Save current setup, restore backups", "backup");
        categoryRow("ⓘ", "About", "Mora Launcher", "about");
    }

    void settingsHeader(String title) {
        LinearLayout header = new LinearLayout(host.activity());
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = sText("‹", 34, Color.WHITE, false);
        back.setPadding(0, 0, host.dp(14), 0);
        back.setOnClickListener(v -> showSettingsList());
        header.addView(back);
        header.addView(sText(title, 26, Color.WHITE, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = host.dp(14);
        settingsContent.addView(header, lp);
    }

    interface RowAction { void run(); }

    void valueRow(LinearLayout card, String title, String value, RowAction action) {
        LinearLayout row = new LinearLayout(host.activity());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, host.dp(14), 0, host.dp(14));
        LinearLayout texts = new LinearLayout(host.activity());
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(sText(title, 16, cardText(), false));
        if (value != null) texts.addView(sText(value, 13,
                cardSub(), false));
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(sText("›", 20, cardSub(), false));
        if (action != null) row.setOnClickListener(v -> action.run());
        card.addView(row);
    }

    void toggleRow(LinearLayout card, String title, String subtitle,
                           String key, boolean def, RowAction after) {
        LinearLayout row = new LinearLayout(host.activity());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, host.dp(12), 0, host.dp(12));
        LinearLayout texts = new LinearLayout(host.activity());
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(sText(title, 16, cardText(), false));
        if (subtitle != null) texts.addView(sText(subtitle, 13,
                cardSub(), false));
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        android.widget.Switch sw = new android.widget.Switch(host.activity());
        sw.setChecked(host.pref(key, def));
        sw.setOnCheckedChangeListener((b, checked) -> {
            host.prefs().edit().putBoolean(key, checked).apply();
            if (after != null) after.run();
        });
        row.addView(sw);
        card.addView(row);
    }

    /** Anggota folder terlihat saja (tersembunyi tidak dihitung). */
    private int visibleFolderCount(MainActivity.Folder f) {
        java.util.Set<String> hidden = host.csvSet("hidden");
        int n = 0;
        for (String token : f.pkgs) {
            if (!hidden.contains(token)
                    && !host.isHiddenPkg(
                            MainActivity.pkgOfAppKey(token))) n++;
        }
        return n;
    }

    void showSettingsCategory(String category) {
        settingsCategory = category;
        settingsContent.removeAllViews();
        switch (category) {
            case "sweet2": {
                settingsHeader("Sweet2 Tweaks");
                LinearLayout card = settingCard();
                valueRow(card, "Terapkan preset optimal sweet2",
                        "120Hz, grid 5, ikon 56dp, drawer 4 kolom 62dp spacing Lawnchair, gestur nyala",
                        this::applySweet2Preset);
                toggleRow(card, "Refresh 120Hz", "Panel AMOLED sweet2",
                        "hz120", true, host::applyRefreshRate);
                toggleRow(card, "Animasi drawer", "Matikan untuk rasa paling ringan",
                        "drawerAnim", true, null);
                toggleRow(card, "Mode hemat", "60Hz + animasi drawer mati",
                        "batterySaver", false, () -> {
                            boolean saver = host.pref("batterySaver", false);
                            host.prefs().edit().putBoolean("hz120", !saver)
                                    .putBoolean("drawerAnim", !saver).apply();
                            host.applyRefreshRate();
                            showSettingsCategory("sweet2");
                        });
                valueRow(card, "Bersihkan cache ikon", host.iconCache().size() + " ikon tersimpan",
                        () -> {
                            host.iconCache().evictAll();
                            host.refreshAdapters();
                            showSettingsCategory("sweet2");
                        });
                // Jumlah total termasuk tersembunyi; selama kunci
                // nyala jangan tampilkan (selisih dengan tab drawer
                // = jumlah tersembunyi persis).
                valueRow(card, "Muat ulang daftar aplikasi",
                        host.hiddenLock()
                                ? "Ketuk untuk memuat ulang"
                                : host.allAppsSize() + " aplikasi",
                        () -> { host.loadAppsAsync(); host.toast("Memuat ulang aplikasi"); });
                valueRow(card, "Perangkat", Build.MODEL + " · Android "
                        + Build.VERSION.RELEASE, null);
                break;
            }
            case "ecosystem": {
                settingsHeader("Ekosistem Mora");
                LinearLayout card = settingCard();
                valueRow(card, "Akses root (KazeSU)", rootStatus, this::requestRootEcosystem);
                valueRow(card, rootGranted ? "Muat ulang modul Mora" : "Minta akses root",
                        "Root hanya diminta saat kamu mengetuk ini",
                        this::requestRootEcosystem);
                valueRow(card, "Buka KazeSU Manager", "Kelola modul, WebUI, dan izin root",
                        this::openKazeSu);
                valueRow(card, "Reboot perangkat",
                        "Perlu setelah mengaktifkan/menonaktifkan modul",
                        this::confirmRebootRoot);
                // v1.77 langkah 9 (opsional): compile speed AOT
                // untuk launcher ini saja, root hanya saat ketuk.
                valueRow(card, "Optimalkan (compile speed)",
                        compileBusy ? "Mengompilasi… jangan tutup"
                                : compileStatus,
                        this::confirmCompileSpeed);
                LinearLayout prof = settingCard();
                valueRow(prof, "Profil performa",
                        profileBusy ? "Menerapkan profil…"
                                : profileStatus, null);
                LinearLayout tiles = new LinearLayout(host.activity());
                tiles.setOrientation(LinearLayout.HORIZONTAL);
                tiles.setPadding(0, host.dp(4), 0, host.dp(12));
                int selected = CoreLogic.selectedProfileTile(
                        optBase, netPreset, netAuto);
                for (int i = 0; i < CoreLogic.PROFILE_TILE_NAMES.length; i++) {
                    final int tile = i;
                    TextView t = sText(CoreLogic.PROFILE_TILE_NAMES[i],
                            15, i == selected ? Color.rgb(10, 20, 18)
                                    : cardText(), i == selected);
                    t.setGravity(Gravity.CENTER);
                    t.setMinHeight(host.dp(48));
                    GradientDrawable bg = new GradientDrawable();
                    bg.setCornerRadius(host.dp(14));
                    FrostedMonet.Palette tilePalette =
                            host.frostedPalette();
                    boolean material = tilePalette != null
                            && FrostedMonet.solidStyle(
                                    tilePalette.style);
                    bg.setColor(i == selected
                            ? host.accentColor()
                            : material
                                    ? tilePalette.primaryContainer
                                    : (tilePalette != null
                                            ? FrostedMonet.withAlpha(
                                                    cardText(), 28)
                                            : Color.rgb(40, 48, 46)));
                    if (material && i != selected) {
                        t.setTextColor(
                                tilePalette.onPrimaryContainer);
                    }
                    t.setBackground(bg);
                    t.setEnabled(!profileBusy);
                    t.setAlpha(profileBusy ? 0.5f : 1f);
                    t.setOnClickListener(v -> confirmProfileTile(tile));
                    LinearLayout.LayoutParams lp =
                            new LinearLayout.LayoutParams(0,
                                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    if (i > 0) lp.leftMargin = host.dp(8);
                    tiles.addView(t, lp);
                }
                prof.addView(tiles);
                // N3 (v1.85): kartu status ekosistem, toggle
                // default mati; mati = tidak ada kartu/kerja baru.
                LinearLayout statusCard = settingCard();
                toggleRow(statusCard, "Kartu status ekosistem",
                        "Kernel, USB DAC, status Shield & Audio",
                        "ecosystemStatus", false,
                        () -> showSettingsCategory("ecosystem"));
                if (host.pref("ecosystemStatus", false)) {
                    valueRow(statusCard, "Kernel",
                            EcosystemStatus.kernelLabel(), null);
                    valueRow(statusCard, "USB DAC",
                            EcosystemStatus.dacLabel(host.activity()),
                            null);
                    if (!modulesLoaded) {
                        valueRow(statusCard, "Muat status (butuh root)",
                                "Status Mora Shield & Mora Audio",
                                this::requestRootEcosystem);
                    } else {
                        String shield = EcosystemStatus.moduleStatus(
                                moraModules, "shield");
                        valueRow(statusCard, "Mora Shield",
                                shield == null ? "Tidak terpasang"
                                        : shield, null);
                        String audio = EcosystemStatus.moduleStatus(
                                moraModules, "audio");
                        valueRow(statusCard, "Mora Audio",
                                audio == null ? "Tidak terpasang"
                                        : audio, null);
                    }
                }
                LinearLayout mods = settingCard();
                if (!rootGranted) {
                    valueRow(mods, "Modul Mora",
                            "Minta akses root dulu untuk melihat modul terpasang", null);
                } else if (moraModules.isEmpty()) {
                    valueRow(mods, "Modul Mora",
                            "Tidak ada modul Mora terdeteksi di /data/adb/modules", null);
                } else {
                    for (String[] m : moraModules) moduleRow(mods, m);
                }
                break;
            }
            case "general": {
                settingsHeader("General");
                LinearLayout card = settingCard();
                valueRow(card, "Warna aksen", accentName(), () -> chooseAccent());
                toggleRow(card, "Aksen ambient wallpaper",
                        "Warna aksen mengikuti wallpaper ala Smart "
                                + "Launcher",
                        "ambientAccent", false, () -> {
                            host.refreshAmbientColor();
                            host.refreshHome();
                            showSettingsCategory("general");
                        });
                toggleRow(card, "Label ikon", "Nama aplikasi di beranda",
                        "labels", true, host::refreshAdapters);
                toggleRow(card, "Notification dots + angka",
                        "Badge jumlah notifikasi di semua aplikasi",
                        "dots", true, host::refreshAdapters);
                valueRow(card, "Gaya badge", host.badgeStyleName()
                                + " · angka / titik saja / mati",
                        this::chooseBadgeStyle);
                valueRow(card, "Bentuk ikon", host.iconShapeName()
                                + " · ala Lawnchair",
                        this::chooseIconShape);
                valueRow(card, "Akses notification dots", "Aktifkan akses listener",
                        () -> host.activity().startActivity(new Intent(
                                "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")));
                toggleRow(card, "Tema ikon GrapheneOS",
                        "Nyala: semua aplikasi mono hitam-putih. Mati: ikon asli",
                        "monoIcons", true, () -> {
                            host.prefs().edit().remove("iconPackPkg").apply();
                            host.applyIconTheme();
                            showSettingsCategory("general");
                        });
                toggleRow(card, "Ikon mono pakai monochrome sistem",
                        "Aplikasi belum terpetakan memakai lapisan "
                                + "monochrome ikon adaptif (Android 13+), "
                                + "bukan inisial",
                        "monoSystem", true, () -> {
                            host.applyIconTheme();
                            showSettingsCategory("general");
                        });
                toggleRow(card, "Ikon bertema Monet",
                        "Lapisan monochrome ikon adaptif tint "
                                + "Monet wallpaper; aplikasi tanpa "
                                + "lapisan itu memakai ikon asli",
                        "themedMonet", false, () -> {
                            host.applyIconTheme();
                            showSettingsCategory("general");
                        });
                valueRow(card, "Icon pack eksternal",
                        host.iconPackPkg().isEmpty()
                                ? "Mono/asli · ketuk untuk pilih pack terpasang"
                                : host.iconPackLabel(host.iconPackPkg()),
                        this::chooseIconPack);
                valueRow(card, "Wallpaper blur", host.wallpaperBlurLabel()
                                + (host.crossBlurEnabled() ? ""
                                        : " · blur sistem nonaktif di ROM"),
                        this::chooseWallpaperBlur);
                valueRow(card, "Kekuatan blur",
                        String.valueOf(host.prefs().getInt(
                                "wallpaperBlurRadius", 40)),
                        this::chooseWallpaperBlurRadius);
                // Wallpaper terjadwal (T.5, v1.68): folder SAF +
                // interval, dicek saat launcher dibuka, tanpa
                // service jalan terus.
                toggleRow(card, "Wallpaper terjadwal",
                        "Ganti otomatis dari folder gambar saat "
                                + "launcher dibuka · layar utama + kunci",
                        "wallpaperAuto", false, () -> {
                            host.onWallpaperAutoToggled();
                            showSettingsCategory("general");
                        });
                valueRow(card, "Folder wallpaper",
                        host.wallpaperFolderLabel(),
                        host::pickWallpaperFolder);
                valueRow(card, "Interval wallpaper",
                        wallpaperIntervalLabel()
                                + " · dicek saat launcher dibuka",
                        this::chooseWallpaperInterval);
                valueRow(card, "Ganti wallpaper sekarang",
                        host.wallpaperStatusLabel(),
                        host::changeWallpaperNow);
                break;
            }
            case "home": {
                settingsHeader("Home screen");
                LinearLayout card = settingCard();
                valueRow(card, "Style jam", host.clockStyleName()
                                + " · Default tetap tampilan sekarang",
                        this::chooseClockStyle);
                toggleRow(card, "Dark biasa / glass",
                        "Permukaan kartu cuaca, media, search, "
                                + "dock, folder, menu, "
                                + "Settings/Statistik mengikuti "
                                + "gaya di bawah. Default Dark "
                                + "biasa abu gelap teks putih. "
                                + "Drawer hitam pekat",
                        "frostedMonet", true,
                        () -> {
                            host.prefs().edit().putBoolean(
                                    "glassStyleV25", true)
                                    .putBoolean(
                                    "glassStyleV28", true)
                                    .putBoolean(
                                    "glassStyleV29", true).apply();
                            host.onFrostedMonetToggled();
                        });
                valueRow(card, "Gaya font",
                        fontStyleLabel()
                                + " \u00b7 SF Pro dari kamu, "
                                + "Sistem, atau Lama",
                        this::chooseFontStyle);
                valueRow(card, "Gaya tampilan",
                        glassStyleLabel()
                                + " · Dark biasa default, Kaca "
                                + "Gelap v1.97, Material 3, Monet, "
                                + "Frosted, atau mati",
                        this::chooseGlassStyle);
                valueRow(card, "Tema Material 3",
                        materialThemeLabel()
                                + " \u00b7 hanya gaya Material 3: "
                                + "Sistem, Terang, atau Gelap",
                        this::chooseMaterialTheme);
                valueRow(card, "Diagnostik warna",
                        colorDiagSummary()
                                + " \u00b7 ketuk untuk salin",
                        this::copyColorDiag);
                valueRow(card, "Intensitas glass",
                        frostedIntensityLabel()
                                + " · hanya gaya transparan/"
                                + "frosted, gaya solid tidak "
                                + "berubah",
                        this::chooseFrostedIntensity);
                valueRow(card, "Kolom grid", String.valueOf(host.cols()),
                        () -> chooseInt("Kolom grid", new int[]{4, 5, 6}, host.cols(), v -> {
                            host.prefs().edit().putInt("cols", v).apply();
                            host.refreshHome(); showSettingsCategory("home");
                        }));
                valueRow(card, "Ukuran ikon", host.iconDp() + "dp",
                        () -> chooseInt("Ukuran ikon (dp)", new int[]{48, 56, 64}, host.iconDp(), v -> {
                            host.prefs().edit().putInt("iconDp", v).apply();
                            host.refreshAdapters(); showSettingsCategory("home");
                        }));
                toggleRow(card, "Label ikon", null, "labels", true, host::refreshAdapters);
                toggleRow(card, "Tema ikon GrapheneOS",
                        "Nyala: mono hitam-putih. Mati: ikon asli",
                        "monoIcons", true, () -> {
                            host.prefs().edit().remove("iconPackPkg").apply();
                            host.applyIconTheme();
                            showSettingsCategory("home");
                        });
                valueRow(card, "Icon pack eksternal",
                        host.iconPackPkg().isEmpty()
                                ? "Mono/asli · ketuk untuk pilih pack terpasang"
                                : host.iconPackLabel(host.iconPackPkg()),
                        this::chooseIconPack);
                valueRow(card, "Wallpaper blur", host.wallpaperBlurLabel(),
                        this::chooseWallpaperBlur);
                valueRow(card, "Bentuk ikon", host.iconShapeName()
                                + " · bulat/squircle/tetes/segi enam",
                        this::chooseIconShape);
                toggleRow(card, "Tilt ganti halaman",
                        "Miringkan HP kiri/kanan untuk pindah "
                                + "halaman; sensor hanya saat "
                                + "launcher terbuka",
                        "tiltPages", false, host::onTiltToggled);
                toggleRow(card, "Gelembung kategori Smart",
                        "Chip Sosial/Media/Game/Sistem/Lainnya di "
                                + "beranda, ketuk membuka kategorinya",
                        "smartBubbles", false, host::buildCategoryBubbles);
                toggleRow(card, "Kunci desktop",
                        "Layout tidak bisa diubah: drag, pin, folder, "
                                + "dock & uninstall dari menu dikunci",
                        "lockDesktop", false, null);
                toggleRow(card, "Drag bebas ikon (on/off)",
                        "Nyala: tekan lama lalu geser ke mana pun. "
                                + "Mati: ikon snap ke grid simetris",
                        "freePos", true, () -> {
                            host.setSnapAnimate(true);
                            host.rebuildHomeCanvas();
                        });
                valueRow(card, "Atur ulang posisi ikon",
                        "Kembali ke susunan grid", () -> {
                            android.content.SharedPreferences.Editor ed =
                                    host.prefs().edit();
                            for (int pg = 0; pg < 8; pg++) {
                                ed.remove(CoreLogic.posKeyForPage(pg));
                            }
                            ed.apply();
                            host.rebuildHomeCanvas();
                            host.toast("Posisi ikon diatur ulang");
                        });
                valueRow(card, "Jumlah halaman beranda",
                        host.homePageCount() + " halaman · sekarang halaman "
                                + (host.currentHomePage() + 1)
                                + " · geser kiri halaman berikutnya, "
                                + "dari terakhir ke Statistik",
                        () -> chooseInt("Jumlah halaman beranda",
                                new int[]{1, 2, 3, 4, 5, 6, 7, 8},
                                host.homePageCount(), v -> {
                                    host.setHomePageCount(v);
                                    showSettingsCategory("home");
                                }));
                if (host.homePageCount() < 8) {
                    valueRow(card, "Tambah halaman",
                            "Jadi " + (host.homePageCount() + 1)
                                    + " halaman, langsung dibuka",
                            () -> {
                                int target = host.homePageCount();
                                if (host.setHomePageCount(target + 1)) {
                                    host.setHomePage(target, true);
                                }
                                showSettingsCategory("home");
                            });
                }
                if (host.homePageCount() > 1) {
                    valueRow(card, "Hapus halaman ini",
                            "Halaman " + (host.currentHomePage() + 1)
                                    + (host.pageItemCountHost(
                                            host.currentHomePage()) == 0
                                            ? " kosong" : " masih ada isinya")
                                    + " · minimal 1 halaman",
                            () -> {
                                host.deleteEmptyPage(
                                        host.currentHomePage());
                                showSettingsCategory("home");
                            });
                }
                valueRow(card, "MainActivity.Folder baru",
                        "Di halaman " + (host.currentHomePage() + 1),
                        () -> host.createFolderDialog(null, host.currentHomePage()));
                valueRow(card, "Reset beranda & dock", null, () -> {
                    host.deleteAllWidgets();
                    android.content.SharedPreferences.Editor ed =
                            host.prefs().edit().remove("appWidgets")
                            .remove("dock").remove("folders")
                            .remove("pinnedShortcuts")
                            .remove("iconGestures")
                            .remove("homePages");
                    for (int pg = 0; pg < 8; pg++) {
                        ed.remove(CoreLogic.pinnedKeyForPage(pg));
                        ed.remove(CoreLogic.posKeyForPage(pg));
                    }
                    ed.apply();
                    // Unpin shortcut dari sistem juga, bukan
                    // hanya menghapus pref lokal.
                    host.syncPinnedShortcuts();
                    host.resetHomePage();
                    host.updatePageDots();
                    host.ensureDefaults(); host.refreshHome(); host.toast("Beranda direset");
                });
                break;
            }
            case "glance": {
                settingsHeader("At a Glance");
                LinearLayout card = settingCard();
                valueRow(card, "Style jam", host.clockStyleName()
                                + " · Default tetap tampilan sekarang",
                        this::chooseClockStyle);
                toggleRow(card, "Tampilkan kartu At a Glance", null,
                        "glanceShow", true, host::applyGlanceVisibility);
                toggleRow(card, "Kartu media",
                        "Sampul, judul, dan kontrol pemutar aktif "
                                + "di beranda; butuh akses notifikasi",
                        "glanceMedia", false,
                        host::onGlanceMediaToggled);
                toggleRow(card, "Baterai", null, "glanceBattery", true, host::tickClock);
                toggleRow(card, "Sisa storage", null, "glanceStorage", true, host::tickClock);
                toggleRow(card, "Widget cuaca",
                        "Cuaca real Open-Meteo + jam di kartu At a Glance",
                        "widgetWeather", true, () -> {
                            host.refreshGlanceNow();
                            if (host.pref("widgetWeather", true)) {
                                if (!host.hasPerm(Manifest.permission
                                        .ACCESS_COARSE_LOCATION)) {
                                    host.requestWeatherPerm();
                                } else {
                                    host.refreshWeather(true);
                                }
                            }
                            showSettingsCategory("glance");
                        });
                valueRow(card, "Perbarui cuaca sekarang",
                        host.weatherStatusLabel(),
                        () -> {
                            host.refreshWeather(true);
                            showSettingsCategory("glance");
                        });
                break;
            }
            case "stats": {
                settingsHeader("Statistik");
                LinearLayout card = settingCard();
                toggleRow(card, "Kartu sistem lanjutan",
                        "ZRAM, I/O scheduler, TCP congestion, "
                                + "kecepatan jaringan",
                        "statsAdvanced", false,
                        host::onStatsAdvancedToggled);
                toggleRow(card, "Latar Statistik hitam",
                        "Hitam pekat; mati = latar tema hijau "
                                + "gelap/transparan blur",
                        "statsBlackBg", true,
                        host::onStatsBlackBgToggled);
                toggleRow(card, "Ukur performa frame",
                        "Frame, jank, p50/p95/p99 di Statistik; "
                                + "hanya saat launcher terlihat",
                        "perfMeter", false,
                        host::onPerfMeterToggled);
                TextView note = sText(
                        "Baca saja tanpa root dan tanpa izin baru. "
                                + "Update hanya saat halaman Statistik "
                                + "terbuka; node yang tidak bisa dibaca "
                                + "tampil \"tidak tersedia\".",
                        13, cardSub(), false);
                note.setPadding(0, host.dp(6), 0, host.dp(12));
                card.addView(note);
                break;
            }
            case "dock": {
                settingsHeader("Dock");
                LinearLayout card = settingCard();
                toggleRow(card, "Search bar Fennec", "Di bawah dock",
                        "dockSearch", true, host::applyDockSearchVisibility);
                toggleRow(card, "Dock otomatis tersering",
                        "Aplikasi tersering menggantikan yang paling jarang dipakai",
                        "dockAuto", true, host::refreshDock);
                toggleRow(card, "Ring aplikasi sering dipakai",
                        "Lingkaran aksen di ikon dock tersering",
                        "dockRing", true, host::refreshDock);
                valueRow(card, "Gaya folder",
                        host.prefs().getInt("folderStyle", 0) == 1
                                ? "Cover · ketuk aplikasi pertama, "
                                        + "geser atas buka panel"
                                : "Panel · ketuk buka isi folder",
                        this::chooseFolderStyle);
                valueRow(card, "Jumlah ikon dock",
                        String.valueOf(host.prefs().getInt("dockMax", 4)),
                        () -> chooseInt("Jumlah ikon dock", new int[]{3, 4, 5},
                                host.prefs().getInt("dockMax", 4), v -> {
                                    host.prefs().edit().putInt("dockMax", v).apply();
                                    host.refreshDock(); showSettingsCategory("dock");
                                }));
                break;
            }
            case "drawer": {
                settingsHeader("App drawer");
                LinearLayout card = settingCard();
                valueRow(card, "Aplikasi tersembunyi",
                        host.hiddenLock()
                                ? "Terkunci biometrik · ketuk untuk kelola"
                                : host.csvSet("hidden").size()
                                        + " disembunyikan · ketuk untuk kelola",
                        host::showHidden);
                valueRow(card, "Kunci aplikasi tersembunyi",
                        host.hiddenLockLabel(), host::toggleHiddenLock);
                valueRow(card, "Kolom drawer", String.valueOf(host.drawerCols()),
                        () -> chooseInt("Kolom drawer", new int[]{4, 5}, host.drawerCols(), v -> {
                            host.prefs().edit().putInt("drawerCols", v).apply();
                            host.applyDrawerLayout();
                            showSettingsCategory("drawer");
                        }));
                valueRow(card, "Ukuran ikon drawer", host.drawerIconDp() + "dp",
                        () -> chooseInt("Ukuran ikon drawer", new int[]{56, 62, 64, 72},
                                host.drawerIconDp(), v -> {
                                    host.prefs().edit().putInt("drawerIconDp", v).apply();
                                    host.applyDrawerLayout();
                                    showSettingsCategory("drawer");
                                }));
                toggleRow(card, "Latar drawer hitam",
                        "Hitam pekat (default); mati = hijau "
                                + "gelap teal drawer lama",
                        "drawerBlackBg", true,
                        host::onDrawerBlackBgToggled);
                toggleRow(card, "Baris saran", "4 ikon di atas All apps",
                        "suggestions", true, null);
                toggleRow(card, "Saran sesuai jam",
                        "Baris saran mengikuti blok waktu (pagi/"
                                + "siang/malam, hari kerja vs akhir "
                                + "pekan); data lokal, tidak ikut backup",
                        "predictByHour", false, null);
                toggleRow(card, "Insight pemakaian",
                        "Waktu layar 7 hari + aplikasi teratas; "
                                + "izin Usage Access diminta saat "
                                + "dinyalakan",
                        "usageInsight", false, () -> {
                            if (host.pref("usageInsight", false)
                                    && !UsagePredictor.hasUsageAccess(
                                            host.activity())) {
                                UsagePredictor.requestUsageAccess(
                                        host.activity());
                            }
                        });
                valueRow(card, "Lihat insight pemakaian",
                        !host.pref("usageInsight", false)
                                ? "Nyalakan Insight pemakaian dulu"
                                : UsagePredictor.hasUsageAccess(
                                        host.activity())
                                        ? "Waktu layar 7 hari terakhir"
                                        : "Izin belum diberikan",
                        () -> {
                            if (host.pref("usageInsight", false)) {
                                UsagePredictor.showInsightDialog(
                                        host.activity(),
                                        hiddenPkgsForInsight(),
                                        this::labelForPkg);
                            } else {
                                host.toast("Nyalakan Insight "
                                        + "pemakaian dulu");
                            }
                        });
                valueRow(card, "Hapus data prediksi",
                        "Bersihkan hitungan buka per blok waktu",
                        () -> {
                            UsagePredictor.clearData(host.prefs());
                            host.toast("Data prediksi dihapus");
                        });
                toggleRow(card, "Tab kategori drawer",
                        "Semua/Sering/Sosial/Media/Game/Sistem/Lainnya "
                                + "ala Nova",
                        "drawerTabs", true, () -> {
                            host.markFilterDirty();
                            host.applyFilter();
                        });
                toggleRow(card, "Penanda aplikasi baru",
                        "Titik aksen di drawer untuk aplikasi yang "
                                + "dipasang < 3 hari dan belum dibuka "
                                + "lewat Mora",
                        "newAppDot", true, () -> {
                            host.markFilterDirty();
                            host.applyFilter();
                        });
                toggleRow(card, "Label ikon drawer",
                        "Nama aplikasi di bawah ikon drawer ala Nova",
                        "drawerLabels", false, host::applyDrawerLayout);
                toggleRow(card, "Scrubber huruf drawer",
                        "Strip #A-Z di tepi drawer, geser untuk lompat "
                                + "ke huruf (tab Semua, tanpa pencarian)",
                        "drawerScrubber", false, () -> {
                            host.markFilterDirty();
                            host.applyFilter();
                        });
                valueRow(card, "Posisi scrubber",
                        host.prefs().getInt("drawerScrubberSide", 0) == 1
                                ? "Kiri · satu tangan" : "Kanan",
                        this::chooseScrubberSide);
                break;
            }
            case "search": {
                settingsHeader("Search bar");
                LinearLayout card = settingCard();
                toggleRow(card, "Search bar Fennec", "Di bawah dock",
                        "dockSearch", true, host::applyDockSearchVisibility);
                toggleRow(card, "Smart Search kalkulator & konverter",
                        "Ketik 12*8 atau 10 km ke mil di drawer",
                        "smartCalc", true, null);
                toggleRow(card, "Pencarian pintar",
                        "Alias wa/ig/tt, inisial, fuzzy, aplikasi tersering naik",
                        "smartSearch", true, () -> {
                            host.markFilterDirty(); host.applyFilter();
                        });
                toggleRow(card, "Pencarian typo",
                        "Salah ketik 1-2 huruf tetap menemukan "
                                + "aplikasi, misalnya whatxapp; "
                                + "default mati",
                        "searchTypo", false, () -> {
                            host.markFilterDirty(); host.applyFilter();
                        });
                toggleRow(card, "Web suggestions",
                        "Saran pencarian web di drawer (DuckDuckGo)",
                        "webSuggestions", true, null);
                toggleRow(card, "Riwayat pencarian",
                        "Kueri yang hasilnya diketuk tampil lagi "
                                + "saat kolom pencarian kosong; "
                                + "tersimpan lokal, tidak ikut "
                                + "backup, dimatikan = dihapus",
                        "searchHistory", false, () -> {
                            if (!host.pref("searchHistory", false)) {
                                SearchHistory.clear(host.prefs());
                            }
                            host.markFilterDirty();
                            host.applyFilter();
                        });
                toggleRow(card, "Cari pengaturan sistem",
                        "Bluetooth, wifi, baterai, tampilan, dll. "
                                + "muncul saat mencari di drawer",
                        "searchSettings", true, null);
                toggleRow(card, "Cari kalender",
                        "Event 7 hari ke depan ikut dicari; izin "
                                + "kalender diminta saat dihidupkan",
                        "searchCalendar", false, () -> {
                            if (host.pref("searchCalendar", false)
                                    && !host.hasPerm(Manifest.permission
                                            .READ_CALENDAR)) {
                                host.requestCalendarPerm();
                            }
                        });
                toggleRow(card, "Cari kontak",
                        "Kontak ikut muncul; izin diminta hanya saat toggle ini dinyalakan",
                        "searchContacts", true, () -> {
                            if (host.pref("searchContacts", true)
                                    && !host.hasPerm(
                                            Manifest.permission.READ_CONTACTS)) {
                                host.requestSearchPerms(true);
                            }
                        });
                toggleRow(card, "Cari file",
                        "Foto, video, audio & unduhan ikut dicari; izin hanya saat toggle ini dinyalakan",
                        "searchFiles", true, () -> {
                            if (host.pref("searchFiles", true)
                                    && !host.hasPerm(Manifest.permission
                                            .READ_MEDIA_IMAGES)
                                    && !host.hasPerm(Manifest.permission
                                            .READ_MEDIA_VISUAL_USER_SELECTED)) {
                                host.requestSearchPerms(false);
                            }
                        });
                valueRow(card, "Mesin pencari", searchEngineName(), this::chooseSearchEngine);
                valueRow(card, "Cari aplikasi", "Buka drawer dengan pencarian",
                        () -> { closeSettings(); host.openDrawer(true); });
                break;
            }
            case "widgets": {
                settingsHeader("Widgets");
                LinearLayout card = settingCard();
                valueRow(card, "Tambah widget Android",
                        "Di halaman " + (host.currentHomePage() + 1)
                                + " · widget asli aplikasi terpasang",
                        () -> host.showWidgetPicker(host.currentHomePage()));
                if (host.currentHomePage() < host.homePageCount() - 1) {
                    valueRow(card, "Tambah di halaman "
                                    + (host.currentHomePage() + 2), null,
                            () -> host.showWidgetPicker(
                                    host.currentHomePage() + 1));
                } else if (host.homePageCount() < 8) {
                    valueRow(card, "Tambah di halaman baru "
                                    + (host.homePageCount() + 1), null,
                            () -> {
                                int target = host.homePageCount();
                                if (host.setHomePageCount(target + 1)) {
                                    host.showWidgetPicker(target);
                                }
                            });
                }
                List<WidgetController.WidgetItem> widgets = host.widgetItems();
                if (widgets.isEmpty()) {
                    valueRow(card, "Belum ada widget",
                            "Tekan lama area kosong beranda lalu "
                                    + "pilih Widget Android", null);
                } else {
                    for (WidgetController.WidgetItem w : widgets) {
                        valueRow(card, host.widgetItemLabel(w),
                                "Halaman " + (w.page + 1) + " · "
                                        + w.wDp + "×" + w.hDp
                                        + "dp · ketuk untuk atur/hapus",
                                () -> host.showWidgetMenu(w));
                    }
                }
                valueRow(card, "Cara mengatur",
                        "Tekan lama widget: geser untuk pindah, "
                                + "lepas untuk ukuran/halaman/hapus. "
                                + "Widget tidak ikut backup karena ID "
                                + "widget khusus perangkat ini.", null);
                break;
            }
            case "folders": {
                settingsHeader("Folders");
                LinearLayout card = settingCard();
                valueRow(card, "Gaya folder",
                        host.prefs().getInt("folderStyle", 0) == 1
                                ? "Cover · ketuk aplikasi pertama, "
                                        + "geser atas buka panel"
                                : "Panel · ketuk buka isi folder",
                        this::chooseFolderStyle);
                valueRow(card, "MainActivity.Folder baru",
                        "Di halaman " + (host.currentHomePage() + 1)
                                + " · atau tekan lama aplikasi",
                        () -> host.createFolderDialog(null, host.currentHomePage()));
                List<MainActivity.Folder> folderList = host.folders();
                if (folderList.isEmpty()) {
                    valueRow(card, "Belum ada folder",
                            "Buat folder lalu pilih aplikasinya", null);
                }
                for (MainActivity.Folder f : folderList) {
                    final String fid = f.id;
                    valueRow(card, f.name,
                            visibleFolderCount(f)
                                    + " aplikasi · halaman "
                                    + (f.page + 1)
                                    + (host.csvSet("dock").contains(
                                            "folder_" + f.id)
                                            ? " · di dock" : "")
                                    + " · ketuk untuk kelola",
                            () -> host.folderMenu(fid));
                }
                break;
            }
            case "gestures": {
                settingsHeader("Gestures");
                LinearLayout card = settingCard();
                toggleRow(card, "Geser atas", "Buka app drawer",
                        "gestureSwipeUp", true, null);
                toggleRow(card, "Geser bawah", "Panel notifikasi dari area atas",
                        "gestureSwipeDown", true, null);
                toggleRow(card, "Ketuk dua kali", "Aksi di beranda",
                        "gestureDoubleTap", true, null);
                valueRow(card, "Aksi ketuk dua kali",
                        host.gestureActionLabel(host.prefs().getString(
                                "gestureDoubleTapAction", "sleep")),
                        () -> chooseGestureAction("Aksi ketuk dua kali",
                                "gestureDoubleTapAction", "sleep"));
                toggleRow(card, "Geser kanan", "Aksi dari beranda",
                        "gestureSwipeRight", true, null);
                valueRow(card, "Aksi geser kanan",
                        host.gestureActionLabel(host.prefs().getString(
                                "gestureSwipeRightAction", "none")),
                        () -> chooseGestureAction("Aksi geser kanan",
                                "gestureSwipeRightAction", "none"));
                valueRow(card, "Aksi geser kiri",
                        host.gestureActionLabel(host.prefs().getString(
                                "gestureSwipeLeftAction", "stats")),
                        () -> chooseGestureAction("Aksi geser kiri",
                                "gestureSwipeLeftAction", "stats"));
                valueRow(card, "Cubit masuk (pinch in)",
                        host.gestureActionLabel(host.prefs().getString(
                                "gesturePinchInAction", "settings")),
                        () -> chooseGestureAction("Cubit masuk",
                                "gesturePinchInAction", "settings"));
                valueRow(card, "Cubit keluar (pinch out)",
                        host.gestureActionLabel(host.prefs().getString(
                                "gesturePinchOutAction", "drawer")),
                        () -> chooseGestureAction("Cubit keluar",
                                "gesturePinchOutAction", "drawer"));
                valueRow(card, "Dua jari geser bawah",
                        host.gestureActionLabel(host.prefs().getString(
                                "gestureTwoDownAction", "notifications")),
                        () -> chooseGestureAction("Dua jari geser bawah",
                                "gestureTwoDownAction", "notifications"));
                valueRow(card, "Dua jari geser atas",
                        host.gestureActionLabel(host.prefs().getString(
                                "gestureTwoUpAction", "search")),
                        () -> chooseGestureAction("Dua jari geser atas",
                                "gestureTwoUpAction", "search"));
                toggleRow(card, "Tekan lama beranda", "Menu Mora Launcher",
                        "gestureLongPress", true, null);
                toggleRow(card, "Titik gestur ikon",
                        "Penanda ikon beranda/dock yang punya gestur "
                                + "geser atas/bawah (tekan lama ikon > "
                                + "Gestur ikon)",
                        "iconGestureDot", true, host::refreshHome);
                toggleRow(card, "Gestur tepi layar",
                        "Geser ke dalam dari tepi kiri/kanan "
                                + "beranda (zona atas/tengah/bawah). "
                                + "Bila gestur back sistem mengambil "
                                + "alih, lebarkan zona di bawah",
                        "edgeGestures", false, null);
                valueRow(card, "Lebar zona tepi",
                        host.prefs().getInt("edgeZoneDp", 16) + "dp",
                        () -> chooseInt("Lebar zona tepi (dp)",
                                new int[]{12, 16, 20, 24, 32},
                                host.prefs().getInt("edgeZoneDp", 16),
                                v -> {
                                    host.prefs().edit()
                                            .putInt("edgeZoneDp", v)
                                            .apply();
                                    showSettingsCategory("gestures");
                                }));
                valueRow(card, "Tepi kiri atas",
                        host.gestureActionLabel(host.prefs().getString(
                                "edgeLeftTopAction", "notifications")),
                        () -> chooseGestureAction("Tepi kiri atas",
                                "edgeLeftTopAction", "notifications"));
                valueRow(card, "Tepi kiri tengah",
                        host.gestureActionLabel(host.prefs().getString(
                                "edgeLeftMidAction", "search")),
                        () -> chooseGestureAction("Tepi kiri tengah",
                                "edgeLeftMidAction", "search"));
                valueRow(card, "Tepi kiri bawah",
                        host.gestureActionLabel(host.prefs().getString(
                                "edgeLeftBottomAction", "drawer")),
                        () -> chooseGestureAction("Tepi kiri bawah",
                                "edgeLeftBottomAction", "drawer"));
                valueRow(card, "Tepi kanan atas",
                        host.gestureActionLabel(host.prefs().getString(
                                "edgeRightTopAction", "notifications")),
                        () -> chooseGestureAction("Tepi kanan atas",
                                "edgeRightTopAction", "notifications"));
                valueRow(card, "Tepi kanan tengah",
                        host.gestureActionLabel(host.prefs().getString(
                                "edgeRightMidAction", "stats")),
                        () -> chooseGestureAction("Tepi kanan tengah",
                                "edgeRightMidAction", "stats"));
                valueRow(card, "Tepi kanan bawah",
                        host.gestureActionLabel(host.prefs().getString(
                                "edgeRightBottomAction", "sleep")),
                        () -> chooseGestureAction("Tepi kanan bawah",
                                "edgeRightBottomAction", "sleep"));
                toggleRow(card, "App Bubbles",
                        "Tekan lama ikon > Bubble: jendela melayang "
                                + "freeform lewat root + bubble di "
                                + "tepi layar (maks 5, seret ke X "
                                + "untuk membuang)",
                        "appBubbles", true, () -> {
                            if (!host.pref("appBubbles", true)) {
                                host.stopBubbles();
                            }
                        });
                valueRow(card, "Izin bubble melayang",
                        host.bubbleOverlayGranted()
                                ? "Sudah diizinkan tampil di atas "
                                        + "aplikasi lain"
                                : "Belum diizinkan · ketuk untuk "
                                        + "mengizinkan",
                        host::requestBubbleOverlay);
                valueRow(card, "Hentikan semua bubble",
                        "Bubble hilang, aplikasi tidak dibunuh",
                        host::stopBubbles);
                valueRow(card, "Durasi tekan lama",
                        host.prefs().getInt("longPressMs", 450) + "ms",
                        () -> chooseInt("Durasi tekan lama (ms)",
                                new int[]{400, 650, 1000},
                                host.prefs().getInt("longPressMs", 450), v -> {
                                    host.prefs().edit().putInt("longPressMs", v).apply();
                                    showSettingsCategory("gestures");
                                }));
                break;
            }
            case "backup": {
                settingsHeader("Backup and restore");
                LinearLayout card = settingCard();
                valueRow(card, "Backup layout + pengaturan",
                        totalPinned() + " pin di "
                                + host.homePageCount() + " halaman · "
                                + host.folders().size() + " folder · "
                                + host.csvSet("dock").size() + " dock · "
                                + (host.hiddenLock()
                                        ? "tersembunyi terkunci · "
                                        : host.csvSet("hidden").size()
                                                + " tersembunyi · ")
                                + "posisi ikon, tema, gestur ikut tersimpan",
                        host::exportBackup);
                valueRow(card, "Restore layout + pengaturan",
                        "Pilih file backup Mora Launcher", host::importBackup);
                break;
            }
            default: {
                settingsHeader("About");
                LinearLayout card = settingCard();
                valueRow(card, "Mora Launcher", "v1.95 · dibuat oleh Mora", null);
                valueRow(card, "Opening intro",
                        "Putar lagi animasi pembuka", host::showOpeningIntro);
                valueRow(card, "Native core", NativeCore.version()
                        + " · pencarian, ikon, statistik, backup", null);
                valueRow(card, "Perangkat", "Redmi Note 12 Pro 4G (sweet2)", null);
                valueRow(card, "Jadikan launcher bawaan", null, () -> {
                    try { host.activity().startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); }
                    catch (Exception e) { host.activity().startActivity(new Intent(Settings.ACTION_SETTINGS)); }
                });
                break;
            }
        }
    }

    interface RootCallback { void done(boolean ok, String out); }

    void runRoot(String cmd, RootCallback cb) {
        runRoot(cmd, 0L, cb);
    }

    void runRoot(String cmd, long timeoutMs, RootCallback cb) {
        new Thread(() -> {
            StringBuilder out = new StringBuilder();
            boolean ok = false;
            try {
                Process proc = new ProcessBuilder("su", "-c", cmd)
                        .redirectErrorStream(true).start();
                Thread reader = new Thread(() -> {
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(proc.getInputStream()))) {
                        String line;
                        while ((line = br.readLine()) != null) {
                            synchronized (out) {
                                out.append(line).append('\n');
                            }
                        }
                    } catch (Exception ignored) { }
                }, "mora-root-out");
                reader.setDaemon(true);
                reader.start();
                if (timeoutMs > 0L) {
                    ok = proc.waitFor(timeoutMs,
                            java.util.concurrent.TimeUnit.MILLISECONDS);
                    if (ok) {
                        ok = proc.exitValue() == 0;
                    } else {
                        proc.destroyForcibly();
                        synchronized (out) {
                            out.append("\n__TIMEOUT__\n");
                        }
                    }
                } else {
                    ok = proc.waitFor() == 0;
                }
                reader.join(2000L);
            } catch (Exception e) {
                synchronized (out) {
                    out.append(String.valueOf(e.getMessage()));
                }
            }
            boolean fOk = ok;
            String fOut;
            synchronized (out) { fOut = out.toString(); }
            host.handler().post(() -> cb.done(fOk, fOut));
        }, "mora-root").start();
    }

    /** v1.77: cmd package compile -m speed via KazeSU root. */
    private void confirmCompileSpeed() {
        if (compileBusy) return;
        new android.app.AlertDialog.Builder(host.activity())
                .setTitle("Optimalkan (compile speed)?")
                .setMessage("Mengompilasi Mora Launcher dengan "
                        + "mode speed (AOT) lewat root KazeSU. "
                        + "Proses bisa beberapa puluh detik, "
                        + "launcher mungkin terasa berat sesaat. "
                        + "Tidak mengubah tampilan/fitur.")
                .setPositiveButton("Optimalkan", (d, w) -> {
                    compileBusy = true;
                    compileStatus = "Mengompilasi…";
                    if ("ecosystem".equals(settingsCategory)) {
                        showSettingsCategory("ecosystem");
                    }
                    runRoot("cmd package compile -m speed -f "
                            + "com.mora.launcher", 180_000L,
                            (ok, out) -> {
                        compileBusy = false;
                        String tail = out == null ? ""
                                : out.trim();
                        if (tail.length() > 120) {
                            tail = tail.substring(
                                    tail.length() - 120);
                        }
                        compileStatus = ok
                                ? "Selesai · compile speed aktif"
                                : "Gagal" + (tail.isEmpty()
                                        ? "" : ": " + tail);
                        host.toast(ok
                                ? "Compile speed selesai"
                                : "Compile speed gagal");
                        if ("ecosystem".equals(settingsCategory)) {
                            showSettingsCategory("ecosystem");
                        }
                    });
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    void requestRootEcosystem() {
        rootStatus = "Meminta akses root ke KazeSU…";
        if ("ecosystem".equals(settingsCategory)) showSettingsCategory("ecosystem");
        String script = "id; echo __MORA_MODULES__; "
                + "for d in /data/adb/modules/*/; do "
                + "[ -f \"$d/module.prop\" ] || continue; "
                + "mid=$(basename \"$d\"); "
                + "name=$(grep -m1 '^name=' \"$d/module.prop\" | cut -d= -f2-); "
                + "ver=$(grep -m1 '^version=' \"$d/module.prop\" | cut -d= -f2-); "
                + "author=$(grep -m1 '^author=' \"$d/module.prop\" | cut -d= -f2-); "
                + "dis=0; [ -e \"$d/disable\" ] && dis=1; "
                + "rem=0; [ -e \"$d/remove\" ] && rem=1; "
                + "printf '%s\t%s\t%s\t%s\t%s\t%s\n' \"$mid\" \"$name\" \"$ver\" \"$author\" \"$dis\" \"$rem\"; "
                + "done";
        runRoot(script, (ok, out) -> {
            rootGranted = ok && out.contains("uid=0");
            modulesLoaded = rootGranted;
            moraModules.clear();
            if (rootGranted) {
                boolean inMods = false;
                for (String line : out.split("\n")) {
                    if (line.contains("__MORA_MODULES__")) { inMods = true; continue; }
                    if (!inMods || line.trim().isEmpty()) continue;
                    String[] f = line.split("\t", -1);
                    if (f.length < 6) continue;
                    String id = f[0].trim(), name = f[1].trim(), author = f[3].trim();
                    boolean mora = "Mora".equalsIgnoreCase(author)
                            || name.toLowerCase(Locale.ROOT).contains("mora")
                            || id.startsWith("mora_") || id.equals("bindhosts")
                            || id.equals("hybrid_mount") || id.equals("zygisksu")
                            || id.equals("privacy_shield");
                    if (mora) moraModules.add(f);
                }
                Collections.sort(moraModules,
                        (a, b) -> a[1].compareToIgnoreCase(b[1]));
                rootStatus = "Root aktif · " + moraModules.size() + " modul Mora terdeteksi";
                host.toast("Root aktif, " + moraModules.size() + " modul Mora");
            } else {
                rootStatus = "Root ditolak/tidak tersedia · cek izin di KazeSU";
                host.toast("Akses root ditolak");
            }
            if (settingsOpen && "ecosystem".equals(settingsCategory)) {
                showSettingsCategory("ecosystem");
            }
            // Root baru saja diminta pengguna: baca profil aktif
            // sekalian supaya tile menunjukkan state nyata.
            if (rootGranted) readProfileState();
        });
    }

    String profileLabel(String v) {
        switch (v == null ? "" : v) {
            case "hemat": return "Hemat";
            case "balanced": return "Seimbang";
            case "performance": return "Performa";
            case "gaming": return "Gaming";
            case "game": return "Game";
            case "download": return "Download";
            case "streaming": return "Streaming";
            case "social": return "Sosial";
            case "browsing": return "Browsing";
            case "outdoor": return "Outdoor";
            case "default": return "Default";
            default: return v == null || v.isEmpty() ? "-" : v;
        }
    }

    void refreshProfileStatusText() {
        StringBuilder sb = new StringBuilder();
        sb.append("Optimize: ");
        if ("missing".equals(optState)) sb.append("tidak terpasang");
        else if ("disabled".equals(optState)) sb.append("nonaktif");
        else {
            sb.append("dasar ").append(profileLabel(optBase));
            if (!optEff.isEmpty() && !optEff.equals(optBase)) {
                sb.append(" · aktif ").append(profileLabel(optEff))
                        .append(" (otomatis)");
            }
        }
        sb.append("\nNetwork: ");
        if ("missing".equals(netState)) sb.append("tidak terpasang");
        else if ("disabled".equals(netState)) sb.append("nonaktif");
        else {
            sb.append("preset ").append(profileLabel(netPreset));
            if ("1".equals(netAuto)) {
                sb.append(" · Mode Auto Pintar nyala");
                String eff = netEff;
                if (eff.startsWith("preset=")) eff = eff.substring(7);
                if (!eff.isEmpty() && !eff.equals(netPreset)) {
                    sb.append(" · aktif ").append(profileLabel(eff));
                }
            }
        }
        sb.append("\nKetuk tile untuk mengganti keduanya, tanpa reboot");
        profileStatus = sb.toString();
    }

    void readProfileState() {
        runRoot(CoreLogic.profileReadScript(), (ok, out) -> {
            if (!ok || !out.contains("__OPT_STATE__=")) return;
            optState = CoreLogic.profileMarker(out, "OPT_STATE");
            optBase = CoreLogic.profileMarker(out, "OPT_BASE");
            optEff = CoreLogic.profileMarker(out, "OPT_EFF");
            netState = CoreLogic.profileMarker(out, "NET_STATE");
            netPreset = CoreLogic.profileMarker(out, "NET_PRESET");
            netAuto = CoreLogic.profileMarker(out, "NET_AUTO");
            netEff = CoreLogic.profileMarker(out, "NET_EFF");
            refreshProfileStatusText();
            if (settingsOpen && "ecosystem".equals(settingsCategory)) {
                showSettingsCategory("ecosystem");
            }
        });
    }

    void confirmProfileTile(int tile) {
        if (profileBusy || !CoreLogic.validProfileTile(tile)) return;
        String name = CoreLogic.PROFILE_TILE_NAMES[tile];
        String msg = "Optimize jadi "
                + profileLabel(CoreLogic.PROFILE_TILE_OPT[tile])
                + ", Network jadi "
                + profileLabel(CoreLogic.PROFILE_TILE_NET[tile])
                + ". Tuning jaringan diterapkan ulang. "
                + ("1".equals(netAuto)
                        ? "Mode Auto Pintar Network akan dimatikan "
                                + "supaya pilihan ini berlaku. "
                        : "Bila Mode Auto Pintar Network menyala, "
                                + "mode itu akan dimatikan supaya "
                                + "pilihan ini berlaku. ")
                + "Modul yang tidak terpasang/nonaktif dilewati "
                + "dan dilaporkan. Tanpa reboot.";
        new AlertDialog.Builder(host.activity())
                .setTitle("Profil " + name + "?")
                .setMessage(msg)
                .setPositiveButton("Terapkan",
                        (d, w) -> applyProfileTile(tile))
                .setNegativeButton("Batal", null)
                .show();
    }

    String profileResultText(String what, String code) {
        switch (code) {
            case "ok": return what + " berhasil";
            case "missing": return what + " tidak terpasang, dilewati";
            case "disabled": return what + " nonaktif, dilewati";
            case "verifyfail":
                return what + " gagal diverifikasi";
            default: return what + " gagal";
        }
    }

    void applyProfileTile(int tile) {
        String script = CoreLogic.profileApplyScript(tile);
        if (script == null || profileBusy) return;
        profileBusy = true;
        if (settingsOpen && "ecosystem".equals(settingsCategory)) {
            showSettingsCategory("ecosystem");
        }
        // Root hanya diminta sekarang, saat tile diketuk dan
        // konfirmasi disetujui. Timeout 90 detik: apply kedua
        // modul tidak boleh menggantung tile selamanya.
        runRoot(script, 90_000L, (ok, out) -> {
            profileBusy = false;
            String opt = CoreLogic.profileMarker(out, "OPT");
            String net = CoreLogic.profileMarker(out, "NET");
            if (opt.isEmpty() && net.isEmpty()) {
                profileStatus = "Gagal: root ditolak/tidak tersedia "
                        + "atau proses timeout · cek izin di KazeSU";
                host.toast("Profil gagal: root ditolak/timeout");
            } else {
                rootGranted = true;
                optState = "ok".equals(opt) || "verifyfail".equals(opt)
                        ? "active" : opt;
                netState = "ok".equals(net) || "verifyfail".equals(net)
                        ? "active" : net;
                optBase = CoreLogic.profileMarker(out, "OPT_BASE");
                optEff = CoreLogic.profileMarker(out, "OPT_EFF");
                netPreset = CoreLogic.profileMarker(out, "NET_PRESET");
                netAuto = CoreLogic.profileMarker(out, "NET_AUTO");
                netEff = CoreLogic.profileMarker(out, "NET_EFF");
                refreshProfileStatusText();
                String msg = "Profil "
                        + CoreLogic.PROFILE_TILE_NAMES[tile] + ": "
                        + profileResultText("Optimize", opt) + ", "
                        + profileResultText("Network", net);
                profileStatus = msg + "\n" + profileStatus;
                host.toast(msg);
            }
            if (settingsOpen && "ecosystem".equals(settingsCategory)) {
                showSettingsCategory("ecosystem");
            }
        });
    }

    void moduleRow(LinearLayout card, String[] m) {
        String id = m[0].trim(), name = m[1].trim(), ver = m[2].trim();
        boolean disabled = "1".equals(m[4].trim());
        boolean remove = "1".equals(m[5].trim());
        LinearLayout row = new LinearLayout(host.activity());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, host.dp(12), 0, host.dp(12));
        LinearLayout texts = new LinearLayout(host.activity());
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(sText(name.isEmpty() ? id : name, 16, cardText(), false));
        texts.addView(sText(id + (ver.isEmpty() ? "" : " · " + ver)
                        + (remove ? " · akan dihapus saat reboot"
                        : disabled ? " · nonaktif" : " · aktif"),
                13, Color.argb(190, 220, 230, 228), false));
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        android.widget.Switch sw = new android.widget.Switch(host.activity());
        sw.setChecked(!disabled && !remove);
        sw.setEnabled(!remove);
        sw.setOnCheckedChangeListener((b, checked) -> toggleModule(id, checked));
        row.addView(sw);
        card.addView(row);
    }

    void toggleModule(String id, boolean enable) {
        if (!id.matches("[A-Za-z0-9_.-]+")) { host.toast("ID modul tidak valid"); return; }
        String cmd = enable
                ? "rm -f /data/adb/modules/" + id + "/disable"
                : "touch /data/adb/modules/" + id + "/disable";
        runRoot(cmd, (ok, out) -> {
            host.toast(ok ? (enable ? "Modul diaktifkan, reboot untuk menerapkan"
                    : "Modul dinonaktifkan, reboot untuk menerapkan")
                    : "Gagal mengubah modul");
            requestRootEcosystem();
        });
    }

    void openKazeSu() {
        Intent i = host.activity().getPackageManager().getLaunchIntentForPackage("com.kazesu.manager");
        if (i != null) host.activity().startActivity(i);
        else host.toast("KazeSU Manager tidak ditemukan");
    }

    void confirmRebootRoot() {
        new AlertDialog.Builder(host.activity())
                .setTitle("Reboot perangkat?")
                .setMessage("Perubahan modul Mora diterapkan setelah reboot.")
                .setPositiveButton("Reboot", (d, w) ->
                        runRoot("reboot", (ok, out) -> {
                            if (!ok) host.toast("Reboot gagal, cek izin root");
                        }))
                .setNegativeButton("Batal", null)
                .show();
    }

    String accentName() {
        if (host.pref("ambientAccent", false) && host.ambientColor() != 0) {
            return "Ambient wallpaper";
        }
        int a = host.accentColor();
        if (a == Color.rgb(143, 216, 232)) return "Cyan";
        if (a == Color.rgb(64, 200, 180)) return "Teal";
        if (a == Color.rgb(255, 200, 90)) return "Emas";
        return "Pink";
    }

    void chooseAccent() {
        String[] names = {"Pink", "Cyan", "Teal", "Emas"};
        int[] colors = {Color.rgb(255, 92, 138), Color.rgb(143, 216, 232),
                Color.rgb(64, 200, 180), Color.rgb(255, 200, 90)};
        host.prettyMenu("Warna aksen", null, names,
                new String[]{"●", "●", "●", "●"}, which -> {
                    host.prefs().edit().putInt("accent", colors[which])
                            .putBoolean("ambientAccent", false).apply();
                    host.setAmbientColor(0);
                    host.refreshAdapters();
                    showSettingsCategory("general");
                });
    }

    String searchEngineName() {
        String url = host.prefs().getString("searchUrl", "https://duckduckgo.com/");
        if (url.contains("google")) return "Google";
        if (url.contains("bing")) return "Bing";
        return "DuckDuckGo";
    }

    void chooseSearchEngine() {
        String[] names = {"DuckDuckGo", "Google", "Bing"};
        String[] urls = {"https://duckduckgo.com/", "https://www.google.com/",
                "https://www.bing.com/"};
        host.prettyMenu("Mesin pencari", null, names,
                new String[]{"⌕", "⌕", "⌕"}, which -> {
                    host.prefs().edit().putString("searchUrl", urls[which]).apply();
                    showSettingsCategory("search");
                });
    }

    void applySweet2Preset() {
        host.prefs().edit()
                .putBoolean("hz120", true)
                .putBoolean("drawerAnim", true)
                .putBoolean("batterySaver", false)
                .putInt("cols", 5)
                .putInt("iconDp", 56)
                .putBoolean("labels", true)
                .putInt("drawerCols", 4)
                .putInt("drawerIconDp", 62)
                .putBoolean("suggestions", true)
                .putBoolean("dockSearch", true)
                .putBoolean("dockButton", false)
                .putInt("dockMax", 4)
                .putBoolean("glanceShow", true)
                .putBoolean("gestureSwipeUp", true)
                .putBoolean("gestureSwipeDown", true)
                .putBoolean("gestureDoubleTap", true)
                .putBoolean("gestureLongPress", true)
                .putBoolean("gestureSwipeRight", true)
                .putString("gestureSwipeRightAction", "none")
                .putString("gestureSwipeLeftAction", "stats")
                .putString("gestureDoubleTapAction", "sleep")
                .putBoolean("freePos", true)
                .putBoolean("smartSearch", true)
                .putInt("longPressMs", 450)
                .apply();
        host.applyRefreshRate();
        host.applyGlanceVisibility();
        host.applyDockSearchVisibility();
        host.refreshAdapters();
        host.toast("Preset optimal sweet2 diterapkan");
        showSettingsCategory("sweet2");
    }

    interface IntChoice { void pick(int v); }

    private int totalPinned() {
        int n = 0;
        for (int pg = 0; pg < 8; pg++) {
            n += host.csvSet(CoreLogic.pinnedKeyForPage(pg)).size();
        }
        return n;
    }

    void chooseInt(String title, int[] values, int current, IntChoice cb) {
        String[] labels = new String[values.length];
        for (int i = 0; i < values.length; i++)
            labels[i] = values[i] + (values[i] == current ? "  ✓" : "");
        new AlertDialog.Builder(host.activity()).setTitle(title)
                .setItems(labels, (d, which) -> cb.pick(values[which])).show();
    }

    void chooseClockStyle() {
        int current = host.clockStyle();
        String[] labels = new String[host.clockStyleNames().length];
        String[] icons = new String[host.clockStyleNames().length];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = host.clockStyleNames()[i] + (i == current ? "  ✓" : "");
            icons[i] = i == 0 ? "◷" : String.valueOf(i);
        }
        host.prettyMenu("Style jam",
                "Default tetap tampilan sekarang, lainnya opsi kostumisasi",
                labels, icons, which -> {
                    host.setClockStyle(which);
                    if (settingsOpen && ("home".equals(settingsCategory)
                            || "glance".equals(settingsCategory))) {
                        showSettingsCategory(settingsCategory);
                    }
                });
    }

    String fontStyleLabel() {
        switch (MoraType.clampStyle(host.prefs()
                .getInt("fontStyle", 0))) {
            case MoraType.SYSTEM: return "Sistem";
            case MoraType.OLD: return "Lama";
            default: return "SF Pro";
        }
    }

    void chooseFontStyle() {
        String[] names = {"SF Pro", "Sistem", "Lama"};
        int current = MoraType.clampStyle(host.prefs()
                .getInt("fontStyle", 0));
        for (int i = 0; i < names.length; i++) {
            if (i == current) names[i] += "  \u2713";
        }
        host.prettyMenu("Gaya font",
                "SF Pro = font dari kamu (Regular, "
                        + "judul fake bold). Sistem = font "
                        + "sistem Android. Lama = sebelum v2.2",
                names, new String[]{"Aa", "Aa", "Aa"}, which -> {
                    host.prefs().edit().putInt(
                            "fontStyle", which).apply();
                    host.onFontStyleChanged();
                    if (settingsOpen && "home".equals(
                            settingsCategory)) {
                        showSettingsCategory("home");
                    }
                });
    }

    String frostedIntensityLabel() {
        switch (FrostedMonet.clampIntensity(host.prefs()
                .getInt("frostedIntensity",
                        FrostedMonet.INTENSITY_DEFAULT))) {
            case 0: return "Ringan";
            case 1: return "Sedang";
            default: return "Kuat";
        }
    }

    void chooseFrostedIntensity() {
        String[] names = {"Ringan", "Sedang", "Kuat"};
        int current = FrostedMonet.clampIntensity(host.prefs()
                .getInt("frostedIntensity",
                        FrostedMonet.INTENSITY_DEFAULT));
        for (int i = 0; i < names.length; i++) {
            if (i == current) names[i] += "  \u2713";
        }
        host.prettyMenu("Intensitas glass",
                "Hanya Monet transparan/frosted putih. "
                        + "gaya solid tetap tidak berubah",
                names, new String[]{"\u25cb", "\u25d0",
                        "\u25cf"}, which -> {
                    host.prefs().edit().putInt(
                            "frostedIntensity", which).apply();
                    host.onFrostedMonetToggled();
                    if (settingsOpen && "home".equals(
                            settingsCategory)) {
                        showSettingsCategory("home");
                    }
                });
    }

    String glassStyleLabel() {
        int style = FrostedMonet.resolveStyle(host.prefs());
        if (!host.pref("frostedMonet", true)) return "Mati (lama)";
        if (style == FrostedMonet.STYLE_DARK) {
            return "Dark biasa";
        }
        if (style == FrostedMonet.STYLE_GLASS_DARK) {
            return "Kaca Gelap v1.97";
        }
        if (style == FrostedMonet.STYLE_MATERIAL3) {
            int theme = FrostedMonet.clampTheme(host.prefs()
                    .getInt("materialTheme",
                            FrostedMonet.THEME_LIGHT));
            return theme == FrostedMonet.THEME_DARK
                    ? "Material 3 Gelap"
                    : theme == FrostedMonet.THEME_SYSTEM
                    ? "Material 3 Sistem"
                    : "Material 3 Terang";
        }
        return style == FrostedMonet.STYLE_FROSTED
                ? "Frosted putih" : "Monet transparan";
    }

    void chooseGlassStyle() {
        String[] names = {"Dark biasa",
                "Kaca Gelap v1.97",
                "Material 3 Terang seperti jam",
                "Material 3 Gelap", "Monet transparan",
                "Frosted putih", "Mati (lama)"};
        int style = FrostedMonet.resolveStyle(host.prefs());
        boolean on = host.pref("frostedMonet", true);
        int theme = FrostedMonet.clampTheme(host.prefs()
                .getInt("materialTheme",
                        FrostedMonet.THEME_LIGHT));
        int current = !on ? 6
                : style == FrostedMonet.STYLE_DARK ? 0
                : style == FrostedMonet.STYLE_GLASS_DARK ? 1
                : style == FrostedMonet.STYLE_MATERIAL3
                        ? (theme == FrostedMonet.THEME_DARK
                                ? 3 : 2)
                : style == FrostedMonet.STYLE_MONET ? 4 : 5;
        for (int i = 0; i < names.length; i++) {
            if (i == current) names[i] += "  \u2713";
        }
        host.prettyMenu("Gaya tampilan",
                "Dark biasa = abu gelap solid teks putih "
                        + "default. Kaca Gelap v1.97 = hitam "
                        + "transparan teks putih aksen pink "
                        + "seperti sebelum frost. Material 3 "
                        + "Terang seperti Kartu Pastel jam, "
                        + "Material 3 Gelap skema gelap resmi. "
                        + "Monet transparan dan Frosted gaya "
                        + "lama. Mati = tampilan lama",
                names, new String[]{"\u25cf", "\u25d0",
                        "\u25cb", "\u25cf", "\u25d0",
                        "\u25cb", "\u2014"},
                which -> {
                    android.content.SharedPreferences.Editor e =
                            host.prefs().edit()
                                    .putBoolean("glassStyleV24", true)
                                    .putBoolean("glassStyleV25", true)
                                    .putBoolean("glassStyleV28", true)
                                    .putBoolean("glassStyleV29", true);
                    if (which == 6) {
                        e.putBoolean("frostedMonet", false);
                    } else {
                        e.putBoolean("frostedMonet", true)
                                .putInt("glassStyle", which == 0
                                        ? FrostedMonet.STYLE_DARK
                                        : which == 1
                                        ? FrostedMonet
                                                .STYLE_GLASS_DARK
                                        : which == 2 || which == 3
                                        ? FrostedMonet
                                                .STYLE_MATERIAL3
                                        : which == 4
                                        ? FrostedMonet.STYLE_MONET
                                        : FrostedMonet
                                                .STYLE_FROSTED);
                        if (which == 2) {
                            e.putInt("materialTheme",
                                    FrostedMonet.THEME_LIGHT);
                        } else if (which == 3) {
                            e.putInt("materialTheme",
                                    FrostedMonet.THEME_DARK);
                        }
                    }
                    e.apply();
                    host.onGlassStyleChanged();
                    if (settingsOpen && "home".equals(
                            settingsCategory)) {
                        showSettingsCategory("home");
                    }
                });
    }

    String materialThemeLabel() {
        switch (FrostedMonet.clampTheme(host.prefs()
                .getInt("materialTheme",
                        FrostedMonet.THEME_LIGHT))) {
            case FrostedMonet.THEME_SYSTEM:
                return "Sistem";
            case FrostedMonet.THEME_LIGHT:
                return "Terang";
            default:
                return "Gelap";
        }
    }

    void chooseMaterialTheme() {
        String[] names = {"Sistem", "Terang", "Gelap"};
        int current = FrostedMonet.clampTheme(host.prefs()
                .getInt("materialTheme",
                        FrostedMonet.THEME_LIGHT));
        for (int i = 0; i < names.length; i++) {
            if (i == current) names[i] += "  \u2713";
        }
        host.prettyMenu("Tema Material 3",
                "Hanya untuk gaya Material 3 biasa. "
                        + "Sistem mengikuti mode gelap "
                        + "Android, Terang seperti Kartu "
                        + "Pastel jam, Gelap skema gelap "
                        + "resmi. Dark biasa tidak berubah",
                names, new String[]{"\u25d0", "\u25cb",
                        "\u25cf"}, which -> {
                    host.prefs().edit().putInt(
                            "materialTheme", which)
                            .putBoolean("glassStyleV28", true)
                            .putBoolean("glassStyleV29", true)
                            .apply();
                    host.onGlassStyleChanged();
                    if (settingsOpen && "home".equals(
                            settingsCategory)) {
                        showSettingsCategory("home");
                    }
                });
    }

    String colorDiagSummary() {
        FrostedMonet.Palette fp = host.frostedPalette();
        if (fp == null) return "mati";
        return fp.source + " " + FrostedMonet.hex(
                fp.surfaceContainer) + "/"
                + FrostedMonet.hex(fp.text);
    }

    void copyColorDiag() {
        String diag = FrostedMonet.diagnostic(
                host.frostedPalette(),
                FrostedMonet.resolveStyle(host.prefs()),
                FrostedMonet.clampTheme(host.prefs().getInt(
                        "materialTheme",
                        FrostedMonet.THEME_LIGHT)),
                host.pref("frostedMonet", true));
        android.content.ClipboardManager cm =
                (android.content.ClipboardManager) host
                        .activity().getSystemService(
                                Activity.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(android.content.ClipData
                    .newPlainText(
                            "Mora Launcher diagnostik warna",
                            diag));
            host.toast("Diagnostik warna disalin");
        }
    }

    void chooseWallpaperBlur() {
        String[] names = {"Mati", "Otomatis (drawer/menu)", "Selalu"};
        host.prettyMenu("Wallpaper blur",
                host.crossBlurEnabled()
                        ? "Blur sistem di belakang launcher"
                        : "Blur sistem nonaktif di ROM/hemat baterai",
                names, new String[]{"○", "◐", "●"}, which -> {
                    host.prefs().edit().putInt("wallpaperBlurMode", which).apply();
                    host.applySurfaceTranslucency();
                    host.refreshWallpaperBlur();
                    if (settingsOpen && settingsCategory != null) {
                        showSettingsCategory(settingsCategory);
                    }
                });
    }

    void chooseWallpaperBlurRadius() {
        int[] values = {20, 40, 70};
        String[] names = {"Lembut (20)", "Sedang (40)", "Kuat (70)"};
        host.prettyMenu("Kekuatan blur", null, names,
                new String[]{"○", "◐", "●"}, which -> {
                    host.prefs().edit().putInt("wallpaperBlurRadius",
                            values[which]).apply();
                    host.resetBlurRadius();
                    host.refreshWallpaperBlur();
                    if (settingsOpen && settingsCategory != null) {
                        showSettingsCategory(settingsCategory);
                    }
                });
    }

    /** Label interval wallpaper terjadwal (T.5, v1.68). */
    String wallpaperIntervalLabel() {
        int h = CoreLogic.clampWallpaperIntervalH(
                host.prefs().getInt("wallpaperIntervalH", 24));
        return h == 24 ? "24 jam (harian)" : h + " jam";
    }

    void chooseWallpaperInterval() {
        int[] values = CoreLogic.WALLPAPER_INTERVALS_H;
        int current = CoreLogic.clampWallpaperIntervalH(
                host.prefs().getInt("wallpaperIntervalH", 24));
        String[] names = new String[values.length];
        String[] icons = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            names[i] = (values[i] == 24
                    ? "24 jam (harian)" : values[i] + " jam")
                    + (values[i] == current ? "  ✓" : "");
            icons[i] = "◷";
        }
        host.prettyMenu("Interval wallpaper",
                "Dicek saat launcher dibuka, tanpa service jalan terus",
                names, icons, which -> {
                    host.prefs().edit().putInt("wallpaperIntervalH",
                            values[which]).apply();
                    if (settingsOpen && "general".equals(
                            settingsCategory)) {
                        showSettingsCategory("general");
                    }
                });
    }

    void chooseIconPack() {
        host.toast("Mencari icon pack terpasang…");
        host.iconExecutor().execute(() -> {
            List<String[]> packs = host.discoverIconPacks();
            host.handler().post(() -> {
                List<String> labels = new ArrayList<>();
                labels.add("Mono GrapheneOS"
                        + (host.iconPackPkg().isEmpty() && host.monoIcons()
                                ? "  ✓" : ""));
                labels.add("Ikon asli"
                        + (host.iconPackPkg().isEmpty() && !host.monoIcons()
                                ? "  ✓" : ""));
                for (String[] pack : packs) {
                    labels.add(pack[1]
                            + (pack[0].equals(host.iconPackPkg()) ? "  ✓" : ""));
                }
                String title = packs.isEmpty()
                        ? "Tema ikon (tidak ada icon pack terpasang)"
                        : "Tema ikon / icon pack";
                new AlertDialog.Builder(host.activity())
                        .setTitle(title)
                        .setItems(labels.toArray(new String[0]),
                                (d, which) -> {
                                    if (which == 0) {
                                        host.setIconThemeChoice(true, "");
                                    } else if (which == 1) {
                                        host.setIconThemeChoice(false, "");
                                    } else {
                                        String[] pack = packs.get(which - 2);
                                        host.setIconThemeChoice(false, pack[0]);
                                    }
                                    if (settingsOpen
                                            && settingsCategory != null) {
                                        showSettingsCategory(
                                                settingsCategory);
                                    }
                                })
                        .show();
            });
        });
    }

    void chooseGestureAction(String title, String key, String def) {
        String[] actions = {"none", "sleep", "drawer", "search",
                "notifications", "settings", "stats", "hidden"};
        String[] labels = new String[actions.length];
        String current = host.prefs().getString(key, def);
        for (int i = 0; i < actions.length; i++) {
            labels[i] = host.gestureActionLabel(actions[i])
                    + (actions[i].equals(current) ? "  ✓" : "");
        }
        new AlertDialog.Builder(host.activity()).setTitle(title)
                .setItems(labels, (d, which) -> {
                    host.prefs().edit().putString(key, actions[which]).apply();
                    showSettingsCategory("gestures");
                }).show();
    }

    void chooseBadgeStyle() {
        String[] names = {"Angka", "Titik saja", "Mati", "Angka kecil"};
        String[] labels = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            labels[i] = names[i] + (i == host.badgeStyle() ? "  ✓" : "");
        }
        new AlertDialog.Builder(host.activity()).setTitle("Gaya badge notifikasi")
                .setItems(labels, (d, which) -> {
                    host.prefs().edit().putInt("badgeStyle", which).apply();
                    host.refreshBadges();
                    host.refreshHome();
                    if (settingsOpen) showSettingsCategory(settingsCategory);
                }).show();
    }

    /** Gaya folder (Fase 2.3): panel vs cover swipe-up. */
    void chooseFolderStyle() {
        String[] labels = {
                "Panel · ketuk buka isi folder",
                "Cover · ketuk aplikasi pertama, geser atas buka panel"};
        new AlertDialog.Builder(host.activity())
                .setTitle("Gaya folder")
                .setItems(labels, (d, which) -> {
                    host.prefs().edit().putInt("folderStyle", which).apply();
                    host.refreshHome();
                    showSettingsCategory(category());
                })
                .show();
    }

    // N4: paket tersembunyi tidak ikut insight.
    private java.util.Set<String> hiddenPkgsForInsight() {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (String k : host.csvSet("hidden")) {
            int slash = k.indexOf('/');
            out.add(slash > 0 ? k.substring(0, slash) : k);
        }
        return out;
    }

    private String labelForPkg(String pkg) {
        try {
            android.content.pm.PackageManager pm =
                    host.activity().getPackageManager();
            CharSequence label = pm.getApplicationLabel(
                    pm.getApplicationInfo(pkg, 0));
            return label == null ? pkg : label.toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    void chooseScrubberSide() {
        String[] names = {"Kanan", "Kiri (satu tangan)"};
        int current = host.prefs().getInt("drawerScrubberSide", 0);
        String[] labels = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            labels[i] = names[i] + (i == current ? "  ✓" : "");
        }
        new AlertDialog.Builder(host.activity())
                .setTitle("Posisi scrubber huruf")
                .setItems(labels, (d, which) -> {
                    host.prefs().edit()
                            .putInt("drawerScrubberSide", which).apply();
                    host.markFilterDirty();
                    host.applyFilter();
                    if (settingsOpen) showSettingsCategory(settingsCategory);
                }).show();
    }

    void chooseIconShape() {
        String[] names = {"Bulat", "Squircle", "Kotak membulat",
                "Tetes", "Segi enam", "Kotak", "Squircle lembut",
                "Oval"};
        String[] labels = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            labels[i] = names[i] + (i == host.iconShape() ? "  ✓" : "");
        }
        new AlertDialog.Builder(host.activity()).setTitle("Bentuk ikon")
                .setItems(labels, (d, which) -> {
                    host.prefs().edit().putInt("iconShape", which).apply();
                    host.applyIconTheme();
                    if (settingsOpen) showSettingsCategory(settingsCategory);
                }).show();
    }
}
