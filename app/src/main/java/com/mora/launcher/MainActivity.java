package com.mora.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.app.WallpaperManager;
import android.app.ActivityOptions;
import android.animation.ValueAnimator;
import android.Manifest;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentUris;
import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.database.Cursor;
import android.os.UserHandle;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.util.Log;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Outline;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Display;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Mora Launcher - lightweight Lawnchair-style launcher tuned for
 * Redmi Note 12 Pro 4G (sweet2), LineageOS, 120Hz AMOLED.
 * No blur, no heavy effects: icon cache + async load keep it light
 * on Snapdragon 732G / Adreno 618 (819 driver kit).
 */
public class MainActivity extends Activity {

    static class AppEntry {
        String label, pkg, cls;
        // v1.39 (Fase 0.1): identitas per ikon launcher, bukan per
        // paket. Format pkg/class#userId; userId selalu 0 untuk
        // sekarang, disiapkan agar kelak siap work profile.
        // Pin/dock/folder/hidden/posisi/cache/hitungan memakai key;
        // pkg tetap untuk hal per paket (badge, info, copot,
        // shortcut, glyph mono, kata kunci kategori).
        final String key;
        boolean system;
        int category = -1; // ApplicationInfo.category (API 26+)
        int drawerCat = -1; // cache kategori tab drawer (v1.38)
        AppEntry(String l, String p, String c) {
            label = l; pkg = p; cls = c; key = appKey(p, c);
        }
    }

    static String appKey(String pkg, String cls) {
        return pkg + "/" + cls + "#0";
    }

    /** Paket dari kunci identitas; token lama tanpa '/' = paket. */
    static String pkgOfAppKey(String token) {
        int slash = token == null ? -1 : token.indexOf('/');
        return slash < 0 ? token : token.substring(0, slash);
    }

    /** Token identitas valid: pkg lama, atau pkg/class[#userId]. */
    static boolean validAppKeyToken(String t) {
        if (t == null || t.isEmpty() || t.length() > 512) return false;
        int slash = t.indexOf('/');
        if (slash < 0) return validPkgToken(t);
        if (!validPkgToken(t.substring(0, slash))) return false;
        String rest = t.substring(slash + 1);
        int hash = rest.indexOf('#');
        if (hash >= 0) {
            String user = rest.substring(hash + 1);
            if (user.isEmpty() || user.length() > 10) return false;
            for (int i = 0; i < user.length(); i++) {
                if (!Character.isDigit(user.charAt(i))) return false;
            }
            rest = rest.substring(0, hash);
        }
        if (rest.startsWith(".")) rest = rest.substring(1);
        if (rest.isEmpty()) return false;
        for (String part : rest.split("\\.", -1)) {
            if (part.isEmpty()) return false;
            for (int i = 0; i < part.length(); i++) {
                char ch = part.charAt(i);
                boolean ascii = (ch >= 'a' && ch <= 'z')
                        || (ch >= 'A' && ch <= 'Z')
                        || (ch >= '0' && ch <= '9');
                if (!ascii && ch != '_' && ch != '$') {
                    return false;
                }
            }
        }
        return true;
    }

    // v1.34: folder aplikasi di beranda (halaman 1 atau 2).
    static class Folder {
        String id, name;
        int page;
        // Isi: kunci identitas aplikasi (v1.39), bukan paket.
        final LinkedHashSet<String> pkgs = new LinkedHashSet<>();
        Folder(String id, String name, int page) {
            this.id = id; this.name = name; this.page = page;
        }
    }

    // v1.36: widget Android asli (AppWidgetHost). ID widget dialokasi
    // sistem dan khusus perangkat/host ini, jadi tidak ikut backup.
    static class WidgetItem {
        int id, page, wDp, hDp;
        float x, y; // permille canvas beranda
        WidgetItem(int id, int page, float x, float y, int wDp, int hDp) {
            this.id = id; this.page = page; this.x = x; this.y = y;
            this.wDp = wDp; this.hDp = hDp;
        }
    }
    private static final int WIDGET_HOST_ID = 1024;
    private static final int REQ_WIDGET_BIND = 4101;
    private static final int REQ_WIDGET_CONFIG = 4102;
    private AppWidgetManager widgetManager;
    private AppWidgetHost widgetHost;
    private int pendingWidgetId = 0;
    private int pendingWidgetPage = 0;
    private boolean pendingWidgetExisting = false;
    private boolean widgetTouchActive = false;
    private boolean draggingWidget = false;
    private boolean widgetRebuildDeferred = false;
    private final java.util.Map<Integer, AppWidgetHostView> widgetViewCache =
            new java.util.HashMap<>();
    private final java.util.Map<Integer, String> widgetSizeCache =
            new java.util.HashMap<>();

    private SharedPreferences prefs;
    private final List<AppEntry> allApps = new ArrayList<>();
    private final List<AppEntry> filtered = new ArrayList<>();
    // v1.38: cache ikon dibatasi byte (24MB), bukan jumlah entri.
    // 384 entri x bitmap 192px bisa ~55MB di sweet2; 24MB cukup
    // untuk +-170 ikon dan sisanya dimuat ulang async bila perlu.
    private final LruCache<String, Bitmap> iconCache =
            new LruCache<String, Bitmap>(24 * 1024) {
                @Override protected int sizeOf(String key, Bitmap bmp) {
                    return Math.max(1, bmp.getByteCount() / 1024);
                }
            };
    private final Handler handler = new Handler(Looper.getMainLooper());

    private FrameLayout rootView;
    private FrameLayout homeMenuOverlay;
    private boolean homeMenuOpen = false;
    private FrameLayout appMenuOverlay;
    private boolean appMenuOpen = false;
    private FrameLayout externalDragOverlay;
    private ImageView externalDragIcon;
    private View externalPlaceholder;
    private TextView externalCancelZone, externalUninstallZone;
    private int externalHoverZone = 0;
    private AppEntry externalDragEntry;
    private LinearLayout undoBar;
    private Runnable undoDismissRunnable;
    private float lastDrawerProgress = -1f;
    private LinearLayout home, drawer, dockRow, suggestionsRow;
    private LinearLayout pageDots;
    private HorizontalScrollView categoryBubblesScroll;
    private LinearLayout categoryBubblesRow;
    private int homePage = 0; // 0 = halaman 1, 1 = halaman 2
    private boolean pageAnimating = false;
    private FrameLayout folderOverlay;
    private boolean folderOpen = false;
    private String openFolderId = null;
    private ScrollView drawerScroll;
    private LinearLayout webSuggestBox;
    private LinearLayout localSearchBox;
    private int localSearchToken = 0;
    private final Runnable localSearchRunnable = this::fetchLocalSearch;
    private final ExecutorService searchExecutor =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "mora-search");
                t.setDaemon(true);
                return t;
            });
    private TextView emptySearchLabel;
    private int suggestToken = 0;
    private final Runnable suggestRunnable = this::fetchWebSuggestions;
    private TextView allAppsLabel;
    private HorizontalScrollView drawerTabsScroll;
    private LinearLayout drawerTabsRow;
    private int drawerTab = 0;
    private boolean multiActive = false;
    private boolean multiFired = false;
    private float multiSpan0 = 0f;
    private float multiCentroidY0 = 0f;
    private LinearLayout webSearchBar;
    private LinearLayout settingsPage, settingsContent;
    private boolean settingsOpen = false;
    private String settingsCategory = null;
    private boolean rootGranted = false;
    private String rootStatus = "Belum diminta · ketuk untuk minta akses root";
    private final List<String[]> moraModules = new ArrayList<>();
    private ImageView webSearchIcon;
    private GridView drawerGrid;
    private FrameLayout homeCanvas;
    private View dragView;
    private AppEntry dragEntry;
    private boolean draggingIcon = false;
    private boolean snapAnimate = false;
    private FrameLayout dragOverlay;
    private TextView dragRemoveZone, dragUninstallZone;
    private int dragHoverZone = 0; // 0 tidak ada, 1 lepas, 2 copot
    private float dragOffX, dragOffY;
    // Pembatal drag aktif (jari kedua / onResume): pulihkan ikon,
    // sembunyikan overlay, jangan sampai draggingIcon nyangkut.
    private Runnable dragCancelAction = null;
    private LinearLayout clockContainer;
    private TextView clockView, dateView, glanceView;
    private TextView clockMinuteView, clockExtraView;
    private TextView clockChipView, clockChip2View;
    private AnalogClockView analogClockView;
    private int appliedClockStyle = -1;
    // Tick jam hanya jalan saat activity resumed; tanpa ini style
    // Mono Digital update tiap detik selamanya di background
    // (aplikasi lain foreground / layar mati tapi proses hidup).
    private boolean activityResumed = false;
    // Cache data lambat (baterai/storage/glance): tidak perlu dibaca
    // ulang tiap detik hanya karena detik Mono berubah.
    private int cachedBattery = -1;
    private long cachedFreeGb = -1L;
    private long lastClockDataMs = 0L;
    private long lastGlanceMs = 0L;
    private EditText searchBox;
    private AppAdapter drawerAdapter;
    private boolean drawerOpen = false;
    private int statusInset = 0;
    private int navInset = 0;
    private int imeInset = 0;
    private BroadcastReceiver pkgReceiver;
    private boolean filterDirty = true;
    private boolean refreshScheduled = false;
    private boolean iconRefreshScheduled = false;
    private float downX, downY;
    private boolean swipeHandled = false;
    // Drag drawer mengikuti jari (ala Lawnchair): posisi, kecepatan,
    // dan titik mulai drag untuk hitung progress 0..1.
    private boolean drawerDragging = false;
    private boolean drawerDragWasOpen = false;
    private boolean drawerSettling = false;
    private int drawerAnimGen = 0;
    private float dragStartDy = 0f;
    private float dragBaseTranslation = 0f;
    private float lastTouchY = 0f;
    private long lastTouchTime = 0L;
    private float velocityY = 0f; // px per ms, negatif = ke atas
    private List<String> frequentCache = null;
    private boolean drawerDirty = true;
    // Halaman statistik (geser kiri dari beranda)
    private LinearLayout statsPage, statsContent;
    private boolean statsOpen = false;
    private boolean statsDragging = false;
    private boolean statsDragWasOpen = false;
    private boolean statsSettling = false;
    private int statsAnimGen = 0;
    private float velocityX = 0f;
    private float lastTouchX = 0f;
    private float dragStartDx = 0f;
    private float dragBaseTranslationX = 0f;
    private long prevCpuTotal = -1L;
    private long prevCpuIdle = -1L;
    private final Runnable statsRunnable = this::statsTick;
    private TextView clearCacheButton, clearCacheStatus;
    private FrameLayout introOverlay;
    private boolean introOpen = false;
    private final Runnable introFinishRunnable = () -> finishOpeningIntro(false);
    private boolean clearCacheRunning = false;
    private boolean longPressFired = false;
    private final Runnable longPressRunnable = () -> {
        if (swipeHandled || drawerDragging || statsDragging
                || drawerOpen || statsOpen || homeMenuOpen || folderOpen) return;
        longPressFired = true;
        if (home != null) home.performHapticFeedback(
                android.view.HapticFeedbackConstants.LONG_PRESS);
        showHomeMenu();
    };
    private Bitmap placeholderIcon;
    // Naik tiap ganti tema ikon: hasil load background tema lama dibuang,
    // tidak mengotori cache tema baru.
    private volatile int iconGen = 0;
    private final Set<String> pendingIcons =
            Collections.synchronizedSet(new HashSet<>());
    private final ExecutorService iconExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "mora-icons");
        t.setDaemon(true);
        return t;
    });
    private final Runnable tickRunnable = this::tickClock;
    // v1.33: widget cuaca, blur wallpaper, icon pack eksternal.
    private GradientDrawable drawerBgRef, statsBgRef;
    private int appliedBlurRadius = -1;
    private volatile boolean weatherLoading = false;
    private volatile String weatherError = null;
    private long lastWeatherAttemptMs = 0L;
    private final ExecutorService weatherExecutor =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "mora-weather");
                t.setDaemon(true);
                return t;
            });
    private final Object iconPackLock = new Object();
    private String iconPackLoadedPkg = null;
    private Resources iconPackRes = null;
    private java.util.Map<String, String> iconPackMap = null;
    private String iconPackBack = null, iconPackMask = null;
    private String iconPackUpon = null;
    private float iconPackScale = 1f;

    private int cols() { return prefs.getInt("cols", 5); }
    private int iconDp() { return prefs.getInt("iconDp", 56); }
    private boolean showLabels() { return prefs.getBoolean("labels", true); }
    private boolean drawerAsGrid() { return prefs.getBoolean("drawerGrid", true); }
    private int drawerCols() { return prefs.getInt("drawerCols", 4); }
    private int drawerIconDp() { return prefs.getInt("drawerIconDp", 62); }
    private int ambientColor = 0;
    private int accentColor() {
        if (pref("ambientAccent", false) && ambientColor != 0) {
            return ambientColor;
        }
        return prefs.getInt("accent", Color.rgb(255, 92, 138));
    }

    /** Aksen ambient ala Smart Launcher: warna utama wallpaper
     *  (WallpaperColors, tanpa izin), kecerahan dijepit supaya
     *  tetap terbaca sebagai aksen di UI gelap/terang. */
    private void refreshAmbientColor() {
        if (!pref("ambientAccent", false)) { ambientColor = 0; return; }
        try {
            android.app.WallpaperColors colors = WallpaperManager
                    .getInstance(this).getWallpaperColors(
                            WallpaperManager.FLAG_SYSTEM);
            if (colors == null || colors.getPrimaryColor() == null) return;
            int c = colors.getPrimaryColor().toArgb();
            float[] hsv = new float[3];
            Color.colorToHSV(c, hsv);
            hsv[1] = Math.max(0.35f, Math.min(0.85f, hsv[1]));
            hsv[2] = Math.max(0.55f, Math.min(0.92f, hsv[2]));
            int next = Color.HSVToColor(hsv);
            if (next != ambientColor) {
                ambientColor = next;
                if (home != null) {
                    updatePageDots();
                    buildDrawerTabs();
                    buildCategoryBubbles();
                    refreshBadges();
                }
            }
        } catch (Exception ignored) { }
    }
    private boolean pref(String k, boolean def) { return prefs.getBoolean(k, def); }
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private Set<String> csvSet(String key) {
        String s = prefs.getString(key, "");
        Set<String> out = new LinkedHashSet<>();
        if (s != null && !s.isEmpty()) out.addAll(Arrays.asList(s.split(",")));
        return out;
    }
    private void putCsv(String key, Set<String> set) {
        prefs.edit().putString(key, String.join(",", set)).apply();
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("mora_launcher", MODE_PRIVATE);
        widgetManager = AppWidgetManager.getInstance(this);
        widgetHost = new AppWidgetHost(this, WIDGET_HOST_ID);
        restorePendingWidget();
        sanitizePrefs();
        cleanupRemovedRecentData();
        migrateV123();
        migrateV126();
        applyEdgeToEdge();
        applyRefreshRate();
        buildUi();
        refreshAmbientColor();
        buildCategoryBubbles();
        applyGlanceVisibility();
        applyDockSearchVisibility();
        applySurfaceTranslucency();
        refreshWallpaperBlur();
        preloadIconPackAsync();
        maybeRefreshWeather();
        loadAppsAsync();
        registerPkgReceiver();
        DotService.listener = () -> {
            if (refreshScheduled) return;
            refreshScheduled = true;
            handler.postDelayed(() -> {
                refreshScheduled = false;
                refreshBadges();
            }, 400);
        };
        tickClock();
        showOpeningIntroIfFirstLaunch();
    }

    /**
     * v1.27 opening intro: tampil sekali pada launch pertama
     * (instalasi baru maupun launch pertama setelah update ke
     * v1.27), lalu tidak muncul lagi. Ditandai sebelum animasi
     * jalan supaya proses yang mati di tengah tidak mengulanginya
     * tiap launch. Bisa diputar lagi dari Settings > About.
     */
    private void showOpeningIntroIfFirstLaunch() {
        if (prefs.getBoolean("introV127Shown", false)) return;
        prefs.edit().putBoolean("introV127Shown", true).commit();
        showOpeningIntro();
    }

    private TextView introText(String value, float sp, int color,
            boolean bold) {
        TextView t = text(value, sp, color, bold);
        t.setShadowLayer(0, 0, 0, 0);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private void introEnter(View v, long delay, float fromY) {
        v.setAlpha(0f);
        v.setTranslationY(dp(fromY));
        v.animate().alpha(1f).translationY(0f)
                .setStartDelay(delay).setDuration(520)
                .setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }

    /** Rekreasi native preview intro: ikon anime + ring/glow,
     *  judul Mora LAUNCHER, tagline, lalu fade ke beranda.
     *  Transform/alpha saja, ringan di 120Hz; ketuk = skip. */
    private void showOpeningIntro() {
        if (introOpen || rootView == null) return;
        introOpen = true;
        handler.removeCallbacks(longPressRunnable);

        FrameLayout overlay = new FrameLayout(this);
        introOverlay = overlay;
        overlay.setClickable(true);
        overlay.setContentDescription("Mora Launcher, ketuk untuk melewati intro");
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(4, 31, 38), Color.rgb(8, 57, 64),
                        Color.rgb(17, 96, 94)});
        overlay.setBackground(bg);
        overlay.setOnClickListener(v -> finishOpeningIntro(true));

        // Partikel bintang deterministik seperti preview.
        int width = getResources().getDisplayMetrics().widthPixels;
        int height = getResources().getDisplayMetrics().heightPixels;
        int[] particleColors = {Color.rgb(255, 143, 181),
                Color.rgb(143, 232, 222), Color.WHITE};
        java.util.Random random = new java.util.Random(127L);
        for (int i = 0; i < 42; i++) {
            View dot = new View(this);
            int size = dp(2f + random.nextFloat() * 2.5f);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(particleColors[i % particleColors.length]);
            dot.setBackground(dotBg);
            dot.setAlpha(0.25f + random.nextFloat() * 0.65f);
            FrameLayout.LayoutParams lp =
                    new FrameLayout.LayoutParams(size, size);
            lp.leftMargin = random.nextInt(Math.max(1, width - size));
            lp.topMargin = random.nextInt(Math.max(1, height - size));
            overlay.addView(dot, lp);
            float baseAlpha = dot.getAlpha();
            dot.animate().alpha(Math.max(0.12f, baseAlpha * 0.35f))
                    .translationY(-dp(10 + random.nextInt(18)))
                    .setStartDelay(random.nextInt(900))
                    .setDuration(1600 + random.nextInt(900))
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams columnLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        columnLp.leftMargin = dp(32);
        columnLp.rightMargin = dp(32);
        overlay.addView(column, columnLp);

        FrameLayout iconWrap = new FrameLayout(this);
        View glow = new View(this);
        GradientDrawable glowBg = new GradientDrawable();
        glowBg.setShape(GradientDrawable.OVAL);
        glowBg.setColor(Color.argb(70, 255, 143, 181));
        glow.setBackground(glowBg);
        iconWrap.addView(glow, new FrameLayout.LayoutParams(dp(164), dp(164),
                Gravity.CENTER));
        View ring = new View(this);
        GradientDrawable ringBg = new GradientDrawable();
        ringBg.setShape(GradientDrawable.OVAL);
        ringBg.setColor(Color.TRANSPARENT);
        ringBg.setStroke(dp(2), Color.argb(190, 255, 143, 181));
        ring.setBackground(ringBg);
        iconWrap.addView(ring, new FrameLayout.LayoutParams(dp(150), dp(150),
                Gravity.CENTER));
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_launcher);
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        icon.setClipToOutline(true);
        icon.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                        dp(30));
            }
        });
        iconWrap.addView(icon, new FrameLayout.LayoutParams(dp(132), dp(132),
                Gravity.CENTER));
        column.addView(iconWrap, new LinearLayout.LayoutParams(dp(176), dp(176)));

        TextView title = introText("Mora", 54, Color.WHITE, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(22);
        column.addView(title, titleLp);

        TextView subtitle = introText("LAUNCHER", 20,
                Color.rgb(143, 232, 222), true);
        subtitle.setLetterSpacing(0.42f);
        column.addView(subtitle);

        View divider = new View(this);
        GradientDrawable dividerBg = new GradientDrawable();
        dividerBg.setColor(Color.rgb(255, 92, 138));
        dividerBg.setCornerRadius(dp(999));
        divider.setBackground(dividerBg);
        LinearLayout.LayoutParams dividerLp =
                new LinearLayout.LayoutParams(dp(84), dp(4));
        dividerLp.gravity = Gravity.CENTER_HORIZONTAL;
        dividerLp.topMargin = dp(18);
        dividerLp.bottomMargin = dp(18);
        column.addView(divider, dividerLp);

        TextView tagline = introText("Ringan  \u2022  Smooth  \u2022  120Hz",
                17, Color.argb(235, 255, 255, 255), false);
        column.addView(tagline);
        TextView author = introText("dibuat oleh Mora", 14,
                Color.argb(190, 210, 240, 240), false);
        LinearLayout.LayoutParams authorLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        authorLp.topMargin = dp(6);
        column.addView(author, authorLp);

        LinearLayout dots = new LinearLayout(this);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dotsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        dotsLp.gravity = Gravity.CENTER_HORIZONTAL;
        dotsLp.topMargin = dp(28);
        column.addView(dots, dotsLp);
        for (int i = 0; i < 3; i++) {
            View dot = new View(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(Color.rgb(255, 92, 138));
            dot.setBackground(dotBg);
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(dp(9), dp(9));
            lp.leftMargin = dp(5);
            lp.rightMargin = dp(5);
            dots.addView(dot, lp);
            dot.animate().translationY(-dp(7)).setStartDelay(500 + i * 160L)
                    .setDuration(420)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(() -> dot.animate().translationY(0f)
                            .setDuration(420)
                            .setInterpolator(new DecelerateInterpolator())
                            .start())
                    .start();
        }

        overlay.setAlpha(0f);
        rootView.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.animate().alpha(1f).setDuration(260).start();

        iconWrap.setAlpha(0f);
        iconWrap.setScaleX(0.72f);
        iconWrap.setScaleY(0.72f);
        iconWrap.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setStartDelay(120).setDuration(680)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.35f))
                .start();
        ring.setScaleX(0.82f);
        ring.setScaleY(0.82f);
        ring.animate().scaleX(1.18f).scaleY(1.18f).alpha(0f)
                .setStartDelay(220).setDuration(1250)
                .setInterpolator(new DecelerateInterpolator()).start();
        glow.setScaleX(0.8f);
        glow.setScaleY(0.8f);
        glow.animate().scaleX(1.08f).scaleY(1.08f).alpha(0.45f)
                .setStartDelay(120).setDuration(1100)
                .setInterpolator(new DecelerateInterpolator()).start();
        introEnter(title, 420, 22);
        introEnter(subtitle, 540, 18);
        introEnter(divider, 660, 12);
        introEnter(tagline, 780, 16);
        introEnter(author, 900, 14);
        introEnter(dots, 1020, 12);

        if (home != null) {
            home.setAlpha(0.86f);
            home.setScaleX(0.975f);
            home.setScaleY(0.975f);
        }
        handler.postDelayed(introFinishRunnable, 2650);
    }

    private void cancelIntroAnimations(View view) {
        view.animate().cancel();
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                cancelIntroAnimations(group.getChildAt(i));
            }
        }
    }

    private void finishOpeningIntro(boolean skipped) {
        if (!introOpen || introOverlay == null) return;
        introOpen = false;
        handler.removeCallbacks(introFinishRunnable);
        FrameLayout overlay = introOverlay;
        introOverlay = null;
        overlay.setClickable(false);
        if (home != null) {
            home.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(skipped ? 220 : 460)
                    .setInterpolator(new DecelerateInterpolator(1.5f)).start();
        }
        overlay.animate().alpha(0f).scaleX(1.035f).scaleY(1.035f)
                .setDuration(skipped ? 200 : 440)
                .setInterpolator(new DecelerateInterpolator(1.5f))
                .withEndAction(() -> {
                    cancelIntroAnimations(overlay);
                    if (overlay.getParent() instanceof ViewGroup) {
                        ((ViewGroup) overlay.getParent()).removeView(overlay);
                    }
                }).start();
    }

    /** Rotasi: canvas beranda dibangun ulang + posisi di-clamp ke
     *  ukuran baru, ikon bebas tidak tertinggal di luar layar. */
    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (homeCanvas == null) return;
        homeCanvas.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                    int ol, int ot, int orr, int ob) {
                v.removeOnLayoutChangeListener(this);
                rebuildHomeCanvas();
            }
        });
        homeCanvas.requestLayout();
        homeCanvas.post(this::rebuildHomeCanvas);
    }

    /** v1.23: geser kanan default lama (pencarian = drawer) dimatikan,
     *  tekan lama dipendekkan supaya menu terasa responsif. */
    private void migrateV123() {
        if (prefs.getBoolean("v123Migrated", false)) return;
        SharedPreferences.Editor ed = prefs.edit()
                .putBoolean("v123Migrated", true);
        if ("search".equals(prefs.getString("gestureSwipeRightAction", "none"))) {
            ed.putString("gestureSwipeRightAction", "none");
        }
        if (prefs.getInt("longPressMs", 450) == 650) {
            ed.putInt("longPressMs", 450);
        }
        ed.apply();
    }

    /** v1.26: ketuk dua kali di beranda default-nya tidur dan aktif.
     *  Migrasi sekali supaya instalasi lama yang aksinya sempat
     *  berubah ikut memakai default baru; setelah itu pilihan user
     *  di Settings > Gestures tetap dihormati. */
    private void migrateV126() {
        if (prefs.getBoolean("v126Migrated", false)) return;
        prefs.edit()
                .putBoolean("v126Migrated", true)
                .putBoolean("gestureDoubleTap", true)
                .putString("gestureDoubleTapAction", "sleep")
                .apply();
    }

    /**
     * v1.13: fitur Recent dihapus total. Bersihkan data lamanya sekali
     * (riwayat, snapshot lokal, pref gestur) supaya tidak ada sisa.
     */
    private void cleanupRemovedRecentData() {
        try {
            if (prefs.contains("recentPkgs") || prefs.contains("recentTimes")
                    || prefs.contains("recentDismissed")
                    || prefs.contains("gestureSwipeRightRecents")
                    || prefs.contains("recentsUsage")) {
                prefs.edit()
                        .remove("recentPkgs").remove("recentTimes")
                        .remove("recentDismissed")
                        .remove("gestureSwipeRightRecents")
                        .remove("recentsUsage")
                        .apply();
            }
            File dir = new File(getFilesDir(), "recents");
            File[] files = dir.listFiles();
            if (files != null) for (File f : files) f.delete();
            dir.delete();
        } catch (Exception ignored) { }
    }

    /**
     * Edge-to-edge seperti Lawnchair: background drawer (dark teal)
     * memanjang sampai ke belakang gesture/navigation bar, tanpa strip
     * hitam. Scrim kontras sistem dimatikan, warna bar transparan;
     * isi tetap aman lewat padding inset di applyInsets().
     */
    private void applyEdgeToEdge() {
        try {
            Window w = getWindow();
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                    | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 29) {
                // Hanya navigation bar: setStatusBarContrastEnforced
                // baru ada di API 35, compileSdk 34 tidak mengenalnya.
                w.setNavigationBarContrastEnforced(false);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                w.setDecorFitsSystemWindows(false);
            } else {
                w.getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
            }
        } catch (Exception ignored) { }
    }

    /** Padding dari inset sistem: isi tidak ketutup status/gesture bar/keyboard. */
    private void applyInsets() {
        int bottom = Math.max(navInset, imeInset);
        if (home != null) {
            home.setPadding(dp(18), statusInset + dp(44), dp(18),
                    bottom + dp(14));
        }
        if (drawer != null) {
            // Background teal tetap penuh sampai bawah (di belakang
            // gesture bar), area scroll berhenti di atasnya. Tambahan
            // 28dp + fallback gesture 24dp: inset gesture bar di
            // sebagian ROM bernilai 0/kecil, tanpa ini baris ikon
            // paling bawah kepotong di tepi layar (v1.20).
            int gesture = imeInset > 0 ? bottom
                    : Math.max(bottom, dp(20));
            drawer.setPadding(dp(14), statusInset + dp(10), dp(14),
                    gesture + dp(20));
        }
        if (statsContent != null) {
            statsContent.setPadding(dp(18), statusInset + dp(28), dp(18),
                    bottom + dp(24));
        }
        if (settingsContent != null) {
            settingsContent.setPadding(dp(18), statusInset + dp(48), dp(18),
                    bottom + dp(28));
        }
    }

    /** sweet2 panel is 120Hz: ask SurfaceFlinger for the 120Hz mode. */
    private void applyRefreshRate() {
        try {
            Window w = getWindow();
            WindowManager.LayoutParams lp = w.getAttributes();
            if (prefs.getBoolean("hz120", true)) {
                lp.preferredRefreshRate = 120f;
                Display display = getWindowManager().getDefaultDisplay();
                Display.Mode current = display.getMode();
                for (Display.Mode m : display.getSupportedModes()) {
                    if (m.getPhysicalWidth() == current.getPhysicalWidth()
                            && m.getPhysicalHeight() == current.getPhysicalHeight()
                            && m.getRefreshRate() >= 119f) {
                        lp.preferredDisplayModeId = m.getModeId();
                        break;
                    }
                }
            } else {
                lp.preferredRefreshRate = 0f;
                lp.preferredDisplayModeId = 0;
            }
            w.setAttributes(lp);
            try {
                // API 35+: minta frame rate 120 eksplisit ke compositor.
                w.getDecorView().getClass()
                        .getMethod("setFrameRate", float.class, int.class)
                        .invoke(w.getDecorView(),
                                prefs.getBoolean("hz120", true) ? 120f : 60f, 1);
            } catch (Exception ignored) { }
        } catch (Exception ignored) { }
    }

    private GradientDrawable glass(int alpha, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.argb(alpha, 18, 16, 28));
        g.setCornerRadius(dp(radiusDp));
        g.setStroke(dp(1), Color.argb(70, 255, 255, 255));
        return g;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setShadowLayer(dp(2), 0, dp(1), Color.argb(160, 0, 0, 0));
        return t;
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        rootView = root;
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars =
                        insets.getInsets(WindowInsets.Type.systemBars());
                statusInset = bars.top;
                navInset = bars.bottom;
                imeInset = insets.getInsets(WindowInsets.Type.ime()).bottom;
            } else {
                statusInset = insets.getSystemWindowInsetTop();
                navInset = insets.getSystemWindowInsetBottom();
                imeInset = 0;
            }
            applyInsets();
            return insets;
        });

        home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setPadding(dp(18), dp(44), dp(18), dp(14));

        // Style jam bisa diganti di Settings > Home screen / At a
        // Glance atau menu tekan lama. Default (0) persis tampilan
        // lama; style lain hanya mengganti isi container ini.
        clockContainer = new LinearLayout(this);
        clockContainer.setOrientation(LinearLayout.VERTICAL);
        clockContainer.setContentDescription("Jam dan tanggal");
        home.addView(clockContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        applyClockStyle();

        glanceView = text("", 13, Color.argb(220, 255, 255, 255), false);
        glanceView.setBackground(glass(90, 20));
        glanceView.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gp.topMargin = dp(12);
        home.addView(glanceView, gp);
        glanceView.setContentDescription("Widget jam dan cuaca Mora");
        glanceView.setOnClickListener(v -> {
            if (pref("widgetWeather", true)
                    && !hasPerm(Manifest.permission.ACCESS_COARSE_LOCATION)) {
                requestWeatherPerm();
            } else if (pref("widgetWeather", true)
                    && (weatherError != null || weatherStale())) {
                refreshWeather(true);
                toast("Memperbarui cuaca…");
            } else {
                openSettings();
            }
        });
        glanceView.setOnLongClickListener(v -> {
            openSettings();
            return true;
        });

        TextView searchPill = text("  Cari aplikasi…", 15, Color.argb(210, 255, 255, 255), false);
        searchPill.setBackground(glass(110, 28));
        searchPill.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(14);
        home.addView(searchPill, sp);
        searchPill.setOnClickListener(v -> openDrawer(true));

        // Canvas posisi bebas: ikon beranda bisa di-drag ke mana pun
        // (tekan lama lalu geser), posisi tersimpan per aplikasi.
        homeCanvas = new FrameLayout(this);
        homeCanvas.setClipChildren(false);
        homeCanvas.setClipToPadding(false);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        fp.topMargin = dp(10);
        home.addView(homeCanvas, fp);

        // Gelembung kategori ala Smart Launcher (opsional, default
        // mati): ketuk membuka drawer langsung di tab kategori itu.
        categoryBubblesScroll = new HorizontalScrollView(this);
        categoryBubblesScroll.setHorizontalScrollBarEnabled(false);
        categoryBubblesScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        categoryBubblesRow = new LinearLayout(this);
        categoryBubblesRow.setOrientation(LinearLayout.HORIZONTAL);
        categoryBubblesRow.setGravity(Gravity.CENTER);
        categoryBubblesRow.setPadding(dp(2), dp(4), dp(2), dp(2));
        categoryBubblesScroll.addView(categoryBubblesRow);
        home.addView(categoryBubblesScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // Indikator halaman 1/2: ketuk titik untuk pindah halaman.
        pageDots = new LinearLayout(this);
        pageDots.setOrientation(LinearLayout.HORIZONTAL);
        pageDots.setGravity(Gravity.CENTER);
        pageDots.setContentDescription("Halaman beranda");
        for (int i = 0; i < 2; i++) {
            final int page = i;
            View dot = new View(this);
            LinearLayout.LayoutParams dlp =
                    new LinearLayout.LayoutParams(dp(8), dp(8));
            dlp.leftMargin = dp(5);
            dlp.rightMargin = dp(5);
            dlp.topMargin = dp(8);
            dlp.bottomMargin = dp(8);
            dot.setLayoutParams(dlp);
            dot.setOnClickListener(v -> setHomePage(page, true));
            pageDots.addView(dot);
        }
        home.addView(pageDots, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        updatePageDots();

        dockRow = new LinearLayout(this);
        dockRow.setOrientation(LinearLayout.HORIZONTAL);
        dockRow.setGravity(Gravity.CENTER);
        dockRow.setBackground(glass(120, 30));
        dockRow.setPadding(dp(8), dp(8), dp(8), dp(8));
        home.addView(dockRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Search bar di bawah dock seperti screenshot kanan: pill gelap,
        // ikon Fennec di kiri, ketuk = pencarian Fennec F-Droid.
        webSearchBar = new LinearLayout(this);
        webSearchBar.setOrientation(LinearLayout.HORIZONTAL);
        webSearchBar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable webBg = new GradientDrawable();
        webBg.setColor(Color.argb(238, 26, 31, 33));
        webBg.setCornerRadius(dp(999));
        webSearchBar.setBackground(webBg);
        webSearchBar.setPadding(dp(18), dp(12), dp(18), dp(12));
        webSearchBar.setContentDescription("Cari di Fennec");
        webSearchIcon = new ImageView(this);
        webSearchIcon.setImageResource(android.R.drawable.ic_menu_search);
        webSearchIcon.setColorFilter(Color.rgb(143, 216, 232));
        webSearchBar.addView(webSearchIcon, new LinearLayout.LayoutParams(dp(30), dp(30)));
        TextView webLabel = text("Cari di Fennec", 15, Color.argb(200, 255, 255, 255), false);
        webLabel.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams webLabelLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        webLabelLp.leftMargin = dp(14);
        webSearchBar.addView(webLabel, webLabelLp);
        webSearchBar.setOnClickListener(v -> openFennecSearch());
        LinearLayout.LayoutParams webLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        webLp.topMargin = dp(10);
        home.addView(webSearchBar, webLp);

        root.addView(home, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        drawer = new LinearLayout(this);
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setPadding(dp(14), dp(10), dp(14), dp(36));
        GradientDrawable drawerBg = new GradientDrawable();
        drawerBgRef = drawerBg;
        drawerBg.setColor(Color.rgb(19, 47, 53)); // dark teal seperti screenshot
        drawerBg.setCornerRadii(new float[]{dp(28), dp(28), dp(28), dp(28), 0, 0, 0, 0});
        drawer.setBackground(drawerBg);
        drawer.setVisibility(View.GONE);

        View handle = new View(this);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(Color.argb(220, 255, 255, 255));
        handleBg.setCornerRadius(dp(3));
        handle.setBackground(handleBg);
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(38), dp(4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = dp(10);
        drawer.addView(handle, handleLp);

        FrameLayout searchWrap = new FrameLayout(this);
        searchBox = new EditText(this);
        searchBox.setHint("Search web and more");
        // Sebesar search bar Lawnchair: pill 64dp, teks 18sp.
        searchBox.setTextSize(18);
        searchBox.setMinHeight(dp(64));
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setTextColor(Color.WHITE);
        searchBox.setHintTextColor(Color.argb(160, 255, 255, 255));
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(Color.rgb(43, 47, 49));
        searchBg.setCornerRadius(dp(999));
        searchBox.setBackground(searchBg);
        searchBox.setPadding(dp(62), dp(14), dp(22), dp(14));
        searchBox.setSingleLine(true);
        searchBox.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        searchBox.setImeOptions(EditorInfo.IME_ACTION_SEARCH
                | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        searchBox.setSelectAllOnFocus(true);
        searchBox.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { filterDirty = true; applyFilter(); }
            public void afterTextChanged(Editable s) { }
        });
        searchBox.setOnEditorActionListener((v, actionId, event) -> {
            String q = searchBox.getText().toString().trim();
            if (!filtered.isEmpty()) launch(filtered.get(0), v);
            else if (!q.isEmpty()) openWebQuery(q);
            return true;
        });
        searchWrap.addView(searchBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));
        ImageView searchIcon = new ImageView(this);
        searchIcon.setImageResource(android.R.drawable.ic_menu_search);
        searchIcon.setColorFilter(Color.rgb(143, 216, 232));
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(dp(28), dp(28));
        iconLp.gravity = Gravity.CENTER_VERTICAL | Gravity.START;
        iconLp.leftMargin = dp(22);
        searchWrap.addView(searchIcon, iconLp);
        drawer.addView(searchWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Satu area scroll di bawah search bar: saran + "All apps" + grid
        // ikut scroll bersama, jadi potongan (cut) ada tepat di bawah
        // search bar seperti Lawnchair, bukan di "All apps".
        drawerScroll = new ScrollView(this);
        drawerScroll.setVerticalScrollBarEnabled(false);
        drawerScroll.setHorizontalScrollBarEnabled(false);
        drawerScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        drawerScroll.setFillViewport(false);
        drawerScroll.setSmoothScrollingEnabled(true);
        LinearLayout drawerContent = new LinearLayout(this);
        drawerContent.setOrientation(LinearLayout.VERTICAL);
        // Padding bawah besar: baris terakhir harus bisa scroll
        // sampai utuh di atas gesture bar, tidak kepotong (v1.20).
        drawerContent.setPadding(0, dp(18), 0, dp(28));
        drawerScroll.addView(drawerContent, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        drawer.addView(drawerScroll, scrollLp);

        // v1.35: tab kategori drawer ala Nova (Semua/Sering/Sosial/
        // Media/Game/Sistem/Lainnya), chip bisa digeser horizontal.
        drawerTabsScroll = new HorizontalScrollView(this);
        drawerTabsScroll.setHorizontalScrollBarEnabled(false);
        drawerTabsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        drawerTabsRow = new LinearLayout(this);
        drawerTabsRow.setOrientation(LinearLayout.HORIZONTAL);
        drawerTabsRow.setPadding(dp(2), dp(2), dp(2), dp(6));
        drawerTabsScroll.addView(drawerTabsRow);
        drawerContent.addView(drawerTabsScroll,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        buildDrawerTabs();

        suggestionsRow = new LinearLayout(this);
        suggestionsRow.setOrientation(LinearLayout.HORIZONTAL);
        suggestionsRow.setGravity(Gravity.CENTER);
        drawerContent.addView(suggestionsRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        allAppsLabel = text("All apps", 15, Color.WHITE, false);
        allAppsLabel.setShadowLayer(0, 0, 0, 0);
        allAppsLabel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams allLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        allLp.topMargin = dp(16);
        allLp.bottomMargin = dp(4);
        drawerContent.addView(allAppsLabel, allLp);

        emptySearchLabel = text("", 15, Color.argb(210, 220, 240, 242), false);
        emptySearchLabel.setShadowLayer(0, 0, 0, 0);
        emptySearchLabel.setGravity(Gravity.CENTER);
        emptySearchLabel.setVisibility(View.GONE);
        LinearLayout.LayoutParams emptyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        emptyLp.topMargin = dp(18);
        emptyLp.bottomMargin = dp(6);
        drawerContent.addView(emptySearchLabel, emptyLp);

        localSearchBox = new LinearLayout(this);
        localSearchBox.setOrientation(LinearLayout.VERTICAL);
        localSearchBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams lsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lsLp.topMargin = dp(6);
        drawerContent.addView(localSearchBox, lsLp);

        webSuggestBox = new LinearLayout(this);
        webSuggestBox.setOrientation(LinearLayout.VERTICAL);
        webSuggestBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams wsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wsLp.topMargin = dp(6);
        drawerContent.addView(webSuggestBox, wsLp);

        drawerGrid = new GridView(this);
        drawerGrid.setNumColumns(4);
        drawerGrid.setVerticalSpacing(dp(26));
        drawerGrid.setHorizontalSpacing(dp(4));
        drawerGrid.setSelector(android.R.color.transparent);
        drawerGrid.setFastScrollEnabled(false);
        drawerGrid.setVerticalScrollBarEnabled(false);
        drawerGrid.setHorizontalScrollBarEnabled(false);
        drawerGrid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        drawerGrid.setNestedScrollingEnabled(false);
        drawerAdapter = new AppAdapter(filtered, false, 62);
        drawerGrid.setAdapter(drawerAdapter);
        LinearLayout.LayoutParams dgp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dgp.topMargin = dp(8);
        drawerContent.addView(drawerGrid, dgp);

        root.addView(drawer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Swipe drawer/notifikasi ditangani di dispatchTouchEvent supaya
        // tetap jalan walau swipe mulai di atas grid/dock (sebelumnya
        // listener hanya di latar beranda, jadi ketutup grid = tidak bisa).
        GestureDetector gestures = new GestureDetector(this,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override public boolean onDown(MotionEvent e) { return true; }
                    @Override public boolean onDoubleTap(MotionEvent e) {
                        if (!drawerOpen && pref("gestureDoubleTap", true)) { performGestureAction(prefs.getString("gestureDoubleTapAction", "sleep")); return true; }
                        return false;
                    }
                });
        home.setOnTouchListener((v, ev) -> gestures.onTouchEvent(ev));

        buildStatsPage(root);

        settingsPage = new LinearLayout(this);
        settingsPage.setOrientation(LinearLayout.VERTICAL);
        settingsPage.setBackgroundColor(Color.rgb(13, 21, 18));
        settingsPage.setVisibility(View.GONE);
        ScrollView settingsScroll = new ScrollView(this);
        settingsContent = new LinearLayout(this);
        settingsContent.setOrientation(LinearLayout.VERTICAL);
        settingsContent.setPadding(dp(18), dp(48), dp(18), dp(28));
        settingsScroll.addView(settingsContent);
        settingsPage.addView(settingsScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(settingsPage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
    }

    // ---------- Halaman statistik (geser kiri dari beranda) ----------
    private static class StatCard {
        TextView value;
        TextView detail;
        View barFill;
        View barSpacer;
    }

    private StatCard cpuCard, gpuCard, tempCard, ramCard, storageCard;

    private StatCard makeStatCard(LinearLayout parent, String title) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(22, 52, 58));
        bg.setCornerRadius(dp(24));
        bg.setStroke(dp(1), Color.argb(45, 255, 255, 255));
        card.setBackground(bg);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        parent.addView(card, lp);

        TextView t = text(title, 12, Color.rgb(143, 216, 232), true);
        t.setShadowLayer(0, 0, 0, 0);
        t.setLetterSpacing(0.12f);
        card.addView(t);

        StatCard sc = new StatCard();
        sc.value = text("-", 30, Color.WHITE, true);
        sc.value.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = dp(4);
        card.addView(sc.value, vlp);

        sc.detail = text("", 13, Color.argb(190, 210, 235, 240), false);
        sc.detail.setShadowLayer(0, 0, 0, 0);
        card.addView(sc.detail);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(Color.argb(70, 0, 0, 0));
        barBg.setCornerRadius(dp(999));
        bar.setBackground(barBg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        blp.topMargin = dp(12);
        sc.barFill = new View(this);
        GradientDrawable fillBg = new GradientDrawable();
        fillBg.setColor(accentColor());
        fillBg.setCornerRadius(dp(999));
        sc.barFill.setBackground(fillBg);
        bar.addView(sc.barFill, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 0f));
        sc.barSpacer = new View(this);
        bar.addView(sc.barSpacer, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        card.addView(bar, blp);
        return sc;
    }

    private void setStatBar(StatCard sc, float fraction) {
        float f = Math.max(0f, Math.min(1f, fraction));
        LinearLayout.LayoutParams a =
                (LinearLayout.LayoutParams) sc.barFill.getLayoutParams();
        LinearLayout.LayoutParams b =
                (LinearLayout.LayoutParams) sc.barSpacer.getLayoutParams();
        a.weight = f;
        b.weight = 1f - f;
        sc.barFill.setLayoutParams(a);
        sc.barSpacer.setLayoutParams(b);
    }

    private void buildStatsPage(FrameLayout root) {
        statsPage = new LinearLayout(this);
        statsPage.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable statsBg = new GradientDrawable();
        statsBgRef = statsBg;
        statsBg.setColor(Color.rgb(19, 47, 53));
        float r = dp(28);
        statsBg.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
        statsPage.setBackground(statsBg);
        statsPage.setElevation(dp(16));
        statsPage.setVisibility(View.GONE);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        statsContent = new LinearLayout(this);
        statsContent.setOrientation(LinearLayout.VERTICAL);
        statsContent.setPadding(dp(18), dp(28), dp(18), dp(24));
        scroll.addView(statsContent);
        statsPage.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        TextView title = text("Statistik", 30, Color.WHITE, true);
        title.setShadowLayer(0, 0, 0, 0);
        statsContent.addView(title);
        TextView sub = text("Geser kanan untuk kembali · update tiap detik",
                13, Color.argb(180, 210, 235, 240), false);
        sub.setShadowLayer(0, 0, 0, 0);
        statsContent.addView(sub);

        cpuCard = makeStatCard(statsContent, "CPU");
        gpuCard = makeStatCard(statsContent, "GPU");
        tempCard = makeStatCard(statsContent, "SUHU");
        ramCard = makeStatCard(statsContent, "RAM");
        storageCard = makeStatCard(statsContent, "MEMORY / STORAGE");
        buildClearCacheCard(statsContent);

        TextView foot = text(Build.MODEL + " · Android " + Build.VERSION.RELEASE
                + " · geser kiri dari beranda untuk membuka halaman ini",
                12, Color.argb(150, 210, 235, 240), false);
        foot.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(16);
        statsContent.addView(foot, flp);

        root.addView(statsPage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private String readFirstLine(String path) {
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String line = br.readLine();
            return line == null ? null : line.trim();
        } catch (Exception e) {
            return null;
        }
    }

    private long readLong(String path, long fallback) {
        String s = readFirstLine(path);
        if (s == null) return fallback;
        try {
            return Long.parseLong(s.split("\\s+")[0]);
        } catch (Exception e) {
            return fallback;
        }
    }

    private void statsTick() {
        if (!statsOpen) return;
        updateStats();
        handler.postDelayed(statsRunnable, 1000);
    }

    private void updateStats() {
        updateCpuStat();
        updateGpuStat();
        updateTempStat();
        updateRamStat();
        updateStorageStat();
    }

    private void updateCpuStat() {
        long[] nativeCpu = NativeCore.statCpu();
        if (nativeCpu != null) {
            long total = nativeCpu[0];
            long idle = nativeCpu[1];
            int usage = -1;
            if (total > 0 && prevCpuTotal > 0 && total > prevCpuTotal) {
                long dTotal = total - prevCpuTotal;
                long dIdle = idle - prevCpuIdle;
                usage = (int) Math.round(100.0 * (dTotal - dIdle) / dTotal);
            }
            if (total > 0) { prevCpuTotal = total; prevCpuIdle = idle; }
            long cores = nativeCpu[2];
            cpuCard.value.setText(usage >= 0 ? usage + "%" : "…");
            StringBuilder detail = new StringBuilder();
            if (cores > 0) {
                detail.append(cores).append(" core · rata-rata ")
                        .append(nativeCpu[3] / cores / 1000)
                        .append(" MHz · maks ")
                        .append(nativeCpu[4] / 1000).append(" MHz");
            }
            String governor = NativeCore.cpuGovernor();
            if (governor != null) {
                if (detail.length() > 0) detail.append(" · ");
                detail.append(governor);
            }
            cpuCard.detail.setText(detail.length() > 0
                    ? detail.toString() : "Data CPU tidak tersedia");
            setStatBar(cpuCard, usage >= 0 ? usage / 100f : 0f);
            return;
        }
        String line = readFirstLine("/proc/stat");
        int usage = -1;
        if (line != null && line.startsWith("cpu ")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length >= 5) {
                try {
                    long total = 0;
                    for (int i = 1; i < parts.length; i++) {
                        total += Long.parseLong(parts[i]);
                    }
                    long idle = Long.parseLong(parts[4])
                            + (parts.length > 5 ? Long.parseLong(parts[5]) : 0);
                    if (prevCpuTotal > 0 && total > prevCpuTotal) {
                        long dTotal = total - prevCpuTotal;
                        long dIdle = idle - prevCpuIdle;
                        usage = (int) Math.round(
                                100.0 * (dTotal - dIdle) / dTotal);
                    }
                    prevCpuTotal = total;
                    prevCpuIdle = idle;
                } catch (Exception ignored) { }
            }
        }
        int cores = 0;
        long freqSum = 0;
        long freqMax = 0;
        for (int i = 0; i < 8; i++) {
            long khz = readLong("/sys/devices/system/cpu/cpu" + i
                    + "/cpufreq/scaling_cur_freq", -1);
            if (khz > 0) {
                cores++;
                freqSum += khz;
                freqMax = Math.max(freqMax, khz);
            }
        }
        String governor = readFirstLine(
                "/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor");
        cpuCard.value.setText(usage >= 0 ? usage + "%" : "…");
        StringBuilder detail = new StringBuilder();
        if (cores > 0) {
            detail.append(cores).append(" core · rata-rata ")
                    .append(freqSum / cores / 1000).append(" MHz · maks ")
                    .append(freqMax / 1000).append(" MHz");
        }
        if (governor != null) {
            if (detail.length() > 0) detail.append(" · ");
            detail.append(governor);
        }
        cpuCard.detail.setText(detail.length() > 0
                ? detail.toString() : "Data CPU tidak tersedia");
        setStatBar(cpuCard, usage >= 0 ? usage / 100f : 0f);
    }

    private void updateGpuStat() {
        long[] nativeGpu = NativeCore.statGpu();
        if (nativeGpu != null) {
            int busy = (int) nativeGpu[0];
            long clk = nativeGpu[1];
            long maxClk = nativeGpu[2];
            gpuCard.value.setText(busy >= 0 ? busy + "%" : "-");
            StringBuilder detail = new StringBuilder("Adreno");
            if (clk > 0) {
                detail.append(" · ").append(clk / 1000000).append(" MHz");
                if (maxClk > 0) {
                    detail.append(" / ").append(maxClk / 1000000)
                            .append(" MHz");
                }
            }
            if (busy < 0 && clk <= 0) {
                detail.append(" · data GPU tidak tersedia");
            }
            gpuCard.detail.setText(detail.toString());
            setStatBar(gpuCard, busy >= 0 ? busy / 100f
                    : (clk > 0 && maxClk > 0 ? (float) clk / maxClk : 0f));
            return;
        }
        String busyRaw = readFirstLine(
                "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage");
        if (busyRaw == null) {
            busyRaw = readFirstLine("/sys/class/kgsl/kgsl-3d0/gpubusy");
        }
        int busy = -1;
        if (busyRaw != null) {
            try {
                busy = Integer.parseInt(
                        busyRaw.replace("%", "").trim().split("\\s+")[0]);
            } catch (Exception ignored) { }
        }
        long clk = readLong("/sys/class/kgsl/kgsl-3d0/gpuclk", -1);
        long maxClk = readLong("/sys/class/kgsl/kgsl-3d0/max_gpuclk", -1);
        gpuCard.value.setText(busy >= 0 ? busy + "%" : "-");
        StringBuilder detail = new StringBuilder("Adreno");
        if (clk > 0) {
            detail.append(" · ").append(clk / 1000000).append(" MHz");
            if (maxClk > 0) {
                detail.append(" / ").append(maxClk / 1000000).append(" MHz");
            }
        }
        if (busy < 0 && clk <= 0) detail.append(" · data GPU tidak tersedia");
        gpuCard.detail.setText(detail.toString());
        setStatBar(gpuCard, busy >= 0 ? busy / 100f
                : (clk > 0 && maxClk > 0 ? (float) clk / maxClk : 0f));
    }

    private float thermalMax(String... keywords) {
        float best = -1f;
        for (int i = 0; i < 48; i++) {
            String base = "/sys/class/thermal/thermal_zone" + i;
            String type = readFirstLine(base + "/type");
            if (type == null) continue;
            String t = type.toLowerCase(Locale.ROOT);
            boolean match = false;
            for (String k : keywords) if (t.contains(k)) match = true;
            if (!match) continue;
            long raw = readLong(base + "/temp", -1);
            if (raw <= 0) continue;
            float celsius = raw > 1000 ? raw / 1000f : raw;
            if (celsius > 5 && celsius < 130) best = Math.max(best, celsius);
        }
        return best;
    }

    private void updateTempStat() {
        float[] nativeThermal = NativeCore.statThermal();
        float cpu = nativeThermal != null ? nativeThermal[0]
                : thermalMax("cpu", "soc", "tsens", "cluster");
        float gpu = nativeThermal != null ? nativeThermal[1]
                : thermalMax("gpu");
        float battery = -1f;
        int level = -1;
        try {
            Intent bat = registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bat != null) {
                int temp = bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                if (temp > 0) battery = temp / 10f;
                int lv = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (lv >= 0) level = lv * 100 / scale;
            }
        } catch (Exception ignored) { }
        float main = cpu > 0 ? cpu : battery;
        tempCard.value.setText(main > 0
                ? String.format(Locale.ROOT, "%.1f°C", main) : "-");
        StringBuilder detail = new StringBuilder();
        if (cpu > 0) detail.append("CPU ").append(
                String.format(Locale.ROOT, "%.1f°C", cpu));
        if (gpu > 0) {
            if (detail.length() > 0) detail.append(" · ");
            detail.append("GPU ").append(
                    String.format(Locale.ROOT, "%.1f°C", gpu));
        }
        if (battery > 0) {
            if (detail.length() > 0) detail.append(" · ");
            detail.append("Baterai ").append(
                    String.format(Locale.ROOT, "%.1f°C", battery));
            if (level >= 0) detail.append(" (").append(level).append("%)");
        }
        tempCard.detail.setText(detail.length() > 0
                ? detail.toString() : "Data suhu tidak tersedia");
        setStatBar(tempCard, main > 0 ? main / 90f : 0f);
    }

    private String gb(long bytes) {
        return String.format(Locale.ROOT, "%.1f GB", bytes / 1073741824.0);
    }

    private void updateRamStat() {
        try {
            ActivityManager am = (ActivityManager)
                    getSystemService(ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(info);
            long used = info.totalMem - info.availMem;
            int pct = info.totalMem > 0
                    ? (int) Math.round(100.0 * used / info.totalMem) : 0;
            ramCard.value.setText(pct + "%");
            ramCard.detail.setText(gb(used) + " terpakai · " + gb(info.availMem)
                    + " bebas · total " + gb(info.totalMem));
            setStatBar(ramCard, pct / 100f);
        } catch (Exception e) {
            ramCard.value.setText("-");
            ramCard.detail.setText("Data RAM tidak tersedia");
            setStatBar(ramCard, 0f);
        }
    }

    private void updateStorageStat() {
        try {
            StatFs fs = new StatFs(new File("/data").getPath());
            long total = fs.getTotalBytes();
            long free = fs.getAvailableBytes();
            long used = total - free;
            int pct = total > 0
                    ? (int) Math.round(100.0 * used / total) : 0;
            storageCard.value.setText(pct + "%");
            storageCard.detail.setText(gb(used) + " terpakai · " + gb(free)
                    + " bebas · total " + gb(total));
            setStatBar(storageCard, pct / 100f);
        } catch (Exception e) {
            storageCard.value.setText("-");
            storageCard.detail.setText("Data storage tidak tersedia");
            setStatBar(storageCard, 0f);
        }
    }

    private void buildClearCacheCard(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(22, 52, 58));
        bg.setCornerRadius(dp(24));
        bg.setStroke(dp(1), Color.argb(45, 255, 255, 255));
        card.setBackground(bg);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        parent.addView(card, lp);

        TextView title = text("CACHE", 12, Color.rgb(143, 216, 232), true);
        title.setShadowLayer(0, 0, 0, 0);
        title.setLetterSpacing(0.12f);
        card.addView(title);

        clearCacheStatus = text(
                "Cache semua aplikasi · root KazeSU · data/login aman",
                13, Color.argb(190, 210, 235, 240), false);
        clearCacheStatus.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(6);
        card.addView(clearCacheStatus, slp);

        clearCacheButton = text("Clear cache semua aplikasi", 15,
                Color.WHITE, true);
        clearCacheButton.setShadowLayer(0, 0, 0, 0);
        clearCacheButton.setGravity(Gravity.CENTER);
        clearCacheButton.setMinHeight(dp(52));
        GradientDrawable buttonBg = new GradientDrawable();
        buttonBg.setColor(accentColor());
        buttonBg.setCornerRadius(dp(16));
        clearCacheButton.setBackground(buttonBg);
        clearCacheButton.setOnClickListener(v -> confirmClearCache());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        blp.topMargin = dp(14);
        card.addView(clearCacheButton, blp);
    }

    private void confirmClearCache() {
        if (clearCacheRunning) return;
        new AlertDialog.Builder(this)
                .setTitle("Clear cache semua aplikasi?")
                .setMessage("Mora Launcher akan meminta akses root KazeSU, "
                        + "lalu Android membersihkan cache semua aplikasi. "
                        + "Data, akun/login, dan file pribadi tidak dihapus. "
                        + "Aplikasi mungkin memuat ulang data saat dibuka lagi.")
                .setPositiveButton("Clear cache", (d, w) -> clearCacheRoot())
                .setNegativeButton("Batal", null)
                .show();
    }

    private long freeStorageBytes() {
        try {
            return new StatFs(new File("/data").getPath())
                    .getAvailableBytes();
        } catch (Exception e) {
            return -1L;
        }
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0);
        }
        if (bytes < 1024L * 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.0f MB",
                    bytes / 1048576.0);
        }
        return gb(bytes);
    }

    private void clearCacheRoot() {
        if (clearCacheRunning) return;
        clearCacheRunning = true;
        long freeBefore = freeStorageBytes();
        if (clearCacheButton != null) {
            clearCacheButton.setEnabled(false);
            clearCacheButton.setAlpha(0.55f);
            clearCacheButton.setText("Membersihkan cache…");
        }
        if (clearCacheStatus != null) {
            clearCacheStatus.setText("Meminta root dan membersihkan cache…");
        }
        // Target bebas jauh di atas storage sweet2: Android men-trim
        // cache aplikasi yang eligible. Ini bukan pm clear, jadi data
        // aplikasi/login tidak ikut terhapus.
        String script = "id; pm trim-caches 999G; "
                + "echo __MORA_CLEAR_CACHE_OK__";
        runRoot(script, (ok, out) -> {
            clearCacheRunning = false;
            boolean rootOk = out.contains("uid=0");
            rootGranted = rootOk;
            boolean success = ok && rootOk
                    && out.contains("__MORA_CLEAR_CACHE_OK__")
                    && !out.contains("Exception")
                    && !out.contains("Failure");
            if (clearCacheButton != null) {
                clearCacheButton.setEnabled(true);
                clearCacheButton.setAlpha(1f);
                clearCacheButton.setText("Clear cache semua aplikasi");
            }
            if (success) {
                long freeAfter = freeStorageBytes();
                long freed = freeBefore >= 0 && freeAfter > freeBefore
                        ? freeAfter - freeBefore : 0L;
                String result = freed > 0
                        ? "Selesai · ruang bebas bertambah "
                                + formatBytes(freed)
                        : "Selesai · tidak ada ruang tambahan terukur";
                if (clearCacheStatus != null) {
                    clearCacheStatus.setText(result);
                }
                updateStorageStat();
                toast("Cache semua aplikasi dibersihkan");
            } else {
                String result = rootOk
                        ? "Gagal membersihkan cache · coba lagi"
                        : "Root ditolak/tidak tersedia · cek izin KazeSU";
                if (clearCacheStatus != null) {
                    clearCacheStatus.setText(result);
                }
                toast(result);
            }
        });
    }

    private int statsTravel() {
        int w = home != null && home.getWidth() > 0 ? home.getWidth()
                : getResources().getDisplayMetrics().widthPixels;
        return Math.max(1, w);
    }

    private float statsProgress() {
        float p = 1f - statsPage.getTranslationX() / statsTravel();
        return Math.max(0f, Math.min(1f, p));
    }

    private void applyStatsProgress() {
        float p = statsProgress();
        if (home != null && !drawerOpen) {
            float scale = 1f - 0.04f * p;
            home.setScaleX(scale);
            home.setScaleY(scale);
            home.setAlpha(1f - 0.25f * p);
            home.setTranslationX(-dp(24) * p);
        }
    }

    private void settleStats(boolean open, float velocity) {
        statsDragging = false;
        statsOpen = open;
        final int gen = ++statsAnimGen;
        statsSettling = true;
        float target = open ? 0f : statsTravel();
        float distance = Math.abs(target - statsPage.getTranslationX());
        handler.removeCallbacks(statsRunnable);
        if (!pref("drawerAnim", true) || distance < 1f) {
            statsPage.animate().cancel();
            statsPage.setTranslationX(target);
            statsSettling = false;
            finishStatsSettle(open);
            return;
        }
        float speed = Math.max(1.6f, Math.abs(velocity));
        long duration = (long) Math.max(180,
                Math.min(360, distance / speed));
        statsPage.animate().cancel();
        statsPage.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        statsPage.animate().translationX(target)
                .setDuration(duration)
                .setInterpolator(new PathInterpolator(0.05f, 0.7f, 0.1f, 1f))
                .setUpdateListener(a -> applyStatsProgress())
                // Cancel (drag baru menyela) juga memicu end action:
                // generasi lama tidak boleh menyembunyikan halaman.
                .withEndAction(() -> {
                    if (gen == statsAnimGen && !statsDragging) {
                        statsSettling = false;
                        finishStatsSettle(open);
                    }
                })
                .start();
    }

    private void finishStatsSettle(boolean open) {
        statsOpen = open;
        refreshWallpaperBlur();
        statsPage.setLayerType(View.LAYER_TYPE_NONE, null);
        if (open) {
            statsPage.setTranslationX(0f);
            applyStatsProgress();
            prevCpuTotal = -1L;
            updateStats();
            handler.removeCallbacks(statsRunnable);
            handler.postDelayed(statsRunnable, 1000);
        } else {
            statsPage.setVisibility(View.GONE);
            statsPage.setTranslationX(0f);
            handler.removeCallbacks(statsRunnable);
            if (home != null && !drawerOpen) {
                home.setScaleX(1f);
                home.setScaleY(1f);
                home.setAlpha(1f);
                home.setTranslationX(0f);
            }
            tickClock();
        }
    }

    private void openStats() {
        refreshWallpaperBlur();
        if (statsOpen && !statsDragging && !statsSettling) return;
        boolean wasGone = statsPage.getVisibility() != View.VISIBLE;
        statsOpen = true;
        refreshWallpaperBlur();
        statsPage.setVisibility(View.VISIBLE);
        if (wasGone) statsPage.setTranslationX(statsTravel());
        applyStatsProgress();
        settleStats(true, 3.2f);
    }

    private void closeStats() {
        if (statsPage.getVisibility() != View.VISIBLE) {
            statsOpen = false;
            statsDragging = false;
            return;
        }
        settleStats(false, 3.6f);
    }

    private void beginStatsDrag(float dx) {
        statsAnimGen++;
        statsSettling = false;
        statsPage.animate().cancel();
        handler.removeCallbacks(statsRunnable);
        statsDragWasOpen = statsPage.getVisibility() == View.VISIBLE
                && statsProgress() > 0.85f;
        if (statsPage.getVisibility() != View.VISIBLE) {
            statsPage.setVisibility(View.VISIBLE);
            statsPage.setTranslationX(statsTravel());
            prevCpuTotal = -1L;
            // Baca /proc+sysfs ditunda sebentar: frame drag pertama
            // tidak boleh hitch gara-gara update statistik.
            handler.postDelayed(() -> {
                if (statsOpen) updateStats();
            }, 90);
        }
        statsOpen = true;
        statsPage.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        statsDragging = true;
        dragStartDx = dx;
        dragBaseTranslationX = statsPage.getTranslationX();
        applyStatsProgress();
    }

    private void dragStatsTo(float dx) {
        float t = dragBaseTranslationX + (dx - dragStartDx);
        t = Math.max(0f, Math.min(statsTravel(), t));
        statsPage.setTranslationX(t);
        applyStatsProgress();
    }

    // ---------- Style jam home screen ----------
    // 0 = Default (tampilan lama, tidak berubah). 1..8 = contoh
    // style yang dipilih user sebagai opsi kostumisasi.
    private static final String[] CLOCK_STYLE_NAMES = {
            "Default (sekarang)", "Minimal Tipis", "Bold Pixel",
            "Serif Elegan", "Analog", "Mono Digital", "Outline",
            "Rounded Cute", "Kartu Pastel"
    };

    private int clockStyle() {
        return Math.max(0, Math.min(CLOCK_STYLE_NAMES.length - 1,
                prefs.getInt("clockStyle", 0)));
    }

    private String clockStyleName() {
        return CLOCK_STYLE_NAMES[clockStyle()];
    }

    private void chooseClockStyle() {
        int current = clockStyle();
        String[] labels = new String[CLOCK_STYLE_NAMES.length];
        String[] icons = new String[CLOCK_STYLE_NAMES.length];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = CLOCK_STYLE_NAMES[i] + (i == current ? "  ✓" : "");
            icons[i] = i == 0 ? "◷" : String.valueOf(i);
        }
        prettyMenu("Style jam",
                "Default tetap tampilan sekarang, lainnya opsi kostumisasi",
                labels, icons, which -> {
                    setClockStyle(which);
                    if (settingsOpen && ("home".equals(settingsCategory)
                            || "glance".equals(settingsCategory))) {
                        showSettingsCategory(settingsCategory);
                    }
                });
    }

    private void setClockStyle(int style) {
        int next = Math.max(0, Math.min(CLOCK_STYLE_NAMES.length - 1, style));
        if (clockStyle() == next && appliedClockStyle == next) return;
        prefs.edit().putInt("clockStyle", next).apply();
        applyClockStyle();
        if (homeCanvas != null) homeCanvas.post(this::rebuildHomeCanvas);
        toast("Style jam: " + CLOCK_STYLE_NAMES[next]);
    }

    private TextView clockText(float sp, int color, Typeface typeface) {
        TextView t = text("", sp, color, false);
        t.setTypeface(typeface);
        t.setIncludeFontPadding(false);
        return t;
    }

    private LinearLayout.LayoutParams clockLp(int width, int height,
            int gravity, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height);
        lp.gravity = gravity;
        lp.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return lp;
    }

    private View clockDivider(int widthDp, int color) {
        View divider = new View(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(2));
        divider.setBackground(bg);
        divider.setLayoutParams(clockLp(dp(widthDp), dp(3),
                Gravity.START, 0, 8, 0, 0));
        return divider;
    }

    private TextView clockChip(int bgColor, int textColor) {
        TextView chip = clockText(12, textColor,
                Typeface.create("sans-serif-medium", Typeface.NORMAL));
        chip.setShadowLayer(0, 0, 0, 0);
        chip.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(999));
        chip.setBackground(bg);
        return chip;
    }

    /** Jam analog ringan: lingkaran + tick + jarum, tanpa aset. */
    private class AnalogClockView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int hour;
        private int minute;

        AnalogClockView() {
            super(MainActivity.this);
            setContentDescription("Jam analog");
        }

        void setTime(int h, int m) {
            if (hour == h && minute == m) return;
            hour = h;
            minute = m;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = Math.min(getWidth(), getHeight());
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float radius = size / 2f - dp(4);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(dp(1.5f));
            paint.setColor(Color.argb(210, 255, 255, 255));
            canvas.drawCircle(cx, cy, radius, paint);
            for (int i = 0; i < 12; i++) {
                double angle = Math.toRadians(i * 30 - 90);
                float inner = radius - dp(i % 3 == 0 ? 10 : 6);
                canvas.drawLine(
                        cx + (float) Math.cos(angle) * inner,
                        cy + (float) Math.sin(angle) * inner,
                        cx + (float) Math.cos(angle) * (radius - dp(3)),
                        cy + (float) Math.sin(angle) * (radius - dp(3)),
                        paint);
            }
            double minuteAngle = Math.toRadians(minute * 6 - 90);
            double hourAngle = Math.toRadians(
                    (hour % 12) * 30 + minute * 0.5 - 90);
            paint.setColor(Color.rgb(143, 216, 232));
            paint.setStrokeWidth(dp(3));
            canvas.drawLine(cx, cy,
                    cx + (float) Math.cos(minuteAngle) * radius * 0.68f,
                    cy + (float) Math.sin(minuteAngle) * radius * 0.68f,
                    paint);
            paint.setColor(Color.WHITE);
            paint.setStrokeWidth(dp(4));
            canvas.drawLine(cx, cy,
                    cx + (float) Math.cos(hourAngle) * radius * 0.48f,
                    cy + (float) Math.sin(hourAngle) * radius * 0.48f,
                    paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(255, 92, 138));
            canvas.drawCircle(cx, cy, dp(4), paint);
        }
    }

    private void applyClockStyle() {
        if (clockContainer == null) return;
        int style = clockStyle();
        if (style == appliedClockStyle && clockContainer.getChildCount() > 0) {
            return;
        }
        appliedClockStyle = style;
        lastClockDataMs = 0L;
        lastGlanceMs = 0L;
        clockContainer.removeAllViews();
        clockContainer.setBackground(null);
        clockContainer.setPadding(0, 0, 0, 0);
        clockContainer.setGravity(Gravity.NO_GRAVITY);
        clockView = null;
        dateView = null;
        clockMinuteView = null;
        clockExtraView = null;
        clockChipView = null;
        clockChip2View = null;
        analogClockView = null;

        Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL);
        Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);
        int white = Color.WHITE;
        int softWhite = Color.argb(230, 255, 255, 255);
        int cyan = Color.rgb(143, 216, 232);
        int pink = Color.rgb(255, 92, 138);

        switch (style) {
            case 1: { // Minimal Tipis
                clockView = clockText(50, white, light);
                clockContainer.addView(clockView);
                dateView = clockText(15, softWhite, medium);
                clockContainer.addView(dateView,
                        clockLp(ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                Gravity.START, 0, 2, 0, 0));
                clockContainer.addView(clockDivider(44, accentColor()));
                break;
            }
            case 2: { // Bold Pixel: jam bertumpuk + tanggal di kanan
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout stacked = new LinearLayout(this);
                stacked.setOrientation(LinearLayout.VERTICAL);
                clockView = clockText(56, white, bold);
                clockMinuteView = clockText(56, cyan, bold);
                stacked.addView(clockView);
                stacked.addView(clockMinuteView);
                row.addView(stacked);
                LinearLayout side = new LinearLayout(this);
                side.setOrientation(LinearLayout.VERTICAL);
                dateView = clockText(21, white, bold);
                clockExtraView = clockText(15,
                        Color.argb(205, 255, 255, 255), light);
                clockExtraView.setLineSpacing(dp(3), 1f);
                side.addView(dateView);
                side.addView(clockExtraView,
                        clockLp(ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                Gravity.START, 0, 4, 0, 0));
                row.addView(side, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER_VERTICAL, 20, 0, 0, 0));
                clockContainer.addView(row);
                break;
            }
            case 3: { // Serif Elegan
                clockContainer.setGravity(Gravity.CENTER_HORIZONTAL);
                dateView = clockText(15, softWhite, Typeface.SERIF);
                dateView.setGravity(Gravity.CENTER);
                clockContainer.addView(dateView, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER_HORIZONTAL, 0, 0, 0, 0));
                clockView = clockText(58, white, Typeface.SERIF);
                clockView.setGravity(Gravity.CENTER);
                clockContainer.addView(clockView, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER_HORIZONTAL, 0, 2, 0, 0));
                View divider = clockDivider(72, pink);
                LinearLayout.LayoutParams dividerLp =
                        (LinearLayout.LayoutParams) divider.getLayoutParams();
                dividerLp.gravity = Gravity.CENTER_HORIZONTAL;
                dividerLp.topMargin = dp(6);
                clockContainer.addView(divider);
                clockExtraView = clockText(14,
                        Color.argb(205, 255, 255, 255),
                        Typeface.create("serif", Typeface.ITALIC));
                clockExtraView.setGravity(Gravity.CENTER);
                clockContainer.addView(clockExtraView, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER_HORIZONTAL, 0, 6, 0, 0));
                break;
            }
            case 4: { // Analog + jam digital kecil
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                analogClockView = new AnalogClockView();
                row.addView(analogClockView,
                        new LinearLayout.LayoutParams(dp(132), dp(132)));
                LinearLayout side = new LinearLayout(this);
                side.setOrientation(LinearLayout.VERTICAL);
                clockView = clockText(36, white, light);
                dateView = clockText(18, white, bold);
                clockExtraView = clockText(15,
                        Color.argb(205, 255, 255, 255), light);
                side.addView(clockView);
                side.addView(dateView, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.START, 0, 4, 0, 0));
                side.addView(clockExtraView, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.START, 0, 2, 0, 0));
                row.addView(side, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER_VERTICAL, 18, 0, 0, 0));
                clockContainer.addView(row);
                break;
            }
            case 5: { // Mono Digital
                int mint = Color.rgb(167, 243, 208);
                clockView = clockText(36, mint,
                        Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
                clockContainer.addView(clockView);
                dateView = clockText(14, softWhite, Typeface.MONOSPACE);
                clockContainer.addView(dateView, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.START, 0, 6, 0, 0));
                clockExtraView = clockText(13,
                        Color.argb(205, 255, 255, 255), Typeface.MONOSPACE);
                clockExtraView.setLineSpacing(dp(3), 1f);
                clockContainer.addView(clockExtraView, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.START, 0, 4, 0, 0));
                break;
            }
            case 6: { // Outline
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                clockView = clockText(62, white, bold);
                clockView.setShadowLayer(0, 0, 0, 0);
                clockView.getPaint().setStyle(Paint.Style.STROKE);
                clockView.getPaint().setStrokeWidth(dp(1.4f));
                clockMinuteView = clockText(62, cyan, bold);
                clockMinuteView.setShadowLayer(0, 0, 0, 0);
                clockMinuteView.getPaint().setStyle(Paint.Style.STROKE);
                clockMinuteView.getPaint().setStrokeWidth(dp(1.4f));
                row.addView(clockView);
                row.addView(clockMinuteView, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER_VERTICAL, 22, 0, 0, 0));
                clockContainer.addView(row);
                dateView = clockText(14, white, bold);
                dateView.setLetterSpacing(0.08f);
                clockContainer.addView(dateView, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.START, 0, 4, 0, 0));
                clockContainer.addView(clockDivider(120, pink));
                break;
            }
            case 7: { // Rounded Cute
                FrameLayout wrap = new FrameLayout(this);
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setGravity(Gravity.CENTER_HORIZONTAL);
                GradientDrawable cardBg = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[]{Color.argb(218, 82, 45, 78),
                                Color.argb(198, 35, 61, 68)});
                cardBg.setCornerRadius(dp(32));
                cardBg.setStroke(dp(1), Color.argb(90, 255, 180, 205));
                card.setBackground(cardBg);
                card.setPadding(dp(18), dp(16), dp(18), dp(16));
                clockView = clockText(54, Color.rgb(255, 241, 246), bold);
                clockView.setGravity(Gravity.CENTER);
                card.addView(clockView, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER_HORIZONTAL, 0, 0, 0, 0));
                dateView = clockText(15,
                        Color.argb(225, 255, 235, 242), medium);
                dateView.setGravity(Gravity.CENTER);
                card.addView(dateView, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER_HORIZONTAL, 0, 4, 0, 0));
                wrap.addView(card, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                int[] plusGravity = {Gravity.TOP | Gravity.START,
                        Gravity.TOP | Gravity.END,
                        Gravity.BOTTOM | Gravity.END};
                for (int gravity : plusGravity) {
                    TextView plus = clockText(17,
                            Color.rgb(255, 200, 90), medium);
                    plus.setText("+");
                    plus.setShadowLayer(0, 0, 0, 0);
                    FrameLayout.LayoutParams plusLp =
                            new FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    gravity);
                    plusLp.setMargins(dp(16), dp(8), dp(16), dp(8));
                    wrap.addView(plus, plusLp);
                }
                clockContainer.addView(wrap, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                break;
            }
            case 8: { // Kartu Pastel
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                GradientDrawable cardBg = new GradientDrawable();
                cardBg.setColor(Color.rgb(220, 239, 247));
                cardBg.setCornerRadius(dp(28));
                card.setBackground(cardBg);
                card.setPadding(dp(18), dp(15), dp(18), dp(15));
                clockView = clockText(48, Color.rgb(18, 43, 66), bold);
                clockView.setShadowLayer(0, 0, 0, 0);
                card.addView(clockView);
                dateView = clockText(16, Color.rgb(23, 83, 96), bold);
                dateView.setShadowLayer(0, 0, 0, 0);
                card.addView(dateView, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.START, 0, 3, 0, 0));
                LinearLayout chips = new LinearLayout(this);
                chips.setOrientation(LinearLayout.HORIZONTAL);
                clockChipView = clockChip(Color.rgb(191, 232, 200),
                        Color.rgb(20, 83, 45));
                clockChip2View = clockChip(Color.rgb(246, 215, 174),
                        Color.rgb(124, 63, 0));
                clockExtraView = clockChip(Color.rgb(199, 221, 247),
                        Color.rgb(23, 74, 124));
                chips.addView(clockChipView);
                chips.addView(clockChip2View, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER_VERTICAL, 8, 0, 0, 0));
                chips.addView(clockExtraView, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER_VERTICAL, 8, 0, 0, 0));
                card.addView(chips, clockLp(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.START, 0, 10, 0, 0));
                clockContainer.addView(card, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                break;
            }
            default: { // Default: persis tampilan sebelum v1.30
                clockView = text("", 54, Color.WHITE, false);
                clockView.setTypeface(light);
                clockContainer.addView(clockView);
                dateView = text("", 16, softWhite, true);
                clockContainer.addView(dateView);
                break;
            }
        }
        tickClock();
    }

    private int batteryPercent() {
        try {
            Intent bat = registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bat == null) return -1;
            int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            return level >= 0 && scale > 0 ? level * 100 / scale : -1;
        } catch (Exception ignored) {
            return -1;
        }
    }

    private long storageFreeGb() {
        try {
            return new StatFs(new File("/data").getPath())
                    .getAvailableBytes() / (1024L * 1024L * 1024L);
        } catch (Exception ignored) {
            return -1;
        }
    }

    private String refreshLabel() {
        return pref("hz120", true) && !pref("batterySaver", false)
                ? "120Hz" : "60Hz";
    }

    private void tickClock() {
        handler.removeCallbacks(tickRunnable);
        // Background (aplikasi lain / layar mati): berhenti total,
        // onResume yang menghidupkan lagi. Tanpa gate ini Mono
        // Digital tick tiap detik selamanya walau tidak terlihat.
        if (!activityResumed) return;
        if (clockView == null || dateView == null) {
            handler.postDelayed(tickRunnable, 20000);
            return;
        }
        Date now = new Date();
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(now);
        Locale indonesia = new Locale("id", "ID");
        String hour = new SimpleDateFormat("HH", Locale.US).format(now);
        String minute = new SimpleDateFormat("mm", Locale.US).format(now);
        String fullDate = new SimpleDateFormat("EEEE, d MMMM", indonesia)
                .format(now);
        String day = new SimpleDateFormat("EEEE", indonesia).format(now);
        String dateOnly = new SimpleDateFormat("d MMMM", indonesia).format(now);
        // Baterai/storage hanya untuk style yang menampilkannya,
        // dan di-cache 15 detik: tick detik Mono tidak boleh
        // membaca sticky broadcast + StatFs tiap detik.
        boolean needsData = appliedClockStyle == 2
                || appliedClockStyle == 5 || appliedClockStyle == 8;
        long nowMs = now.getTime();
        if (needsData && nowMs - lastClockDataMs >= 15000L) {
            lastClockDataMs = nowMs;
            cachedBattery = batteryPercent();
            cachedFreeGb = storageFreeGb();
        }
        int battery = needsData ? cachedBattery : -1;
        String batteryText = battery >= 0 ? "Baterai " + battery + "%" : null;

        switch (appliedClockStyle) {
            case 2:
                clockView.setText(hour);
                if (clockMinuteView != null) clockMinuteView.setText(minute);
                dateView.setText(day);
                if (clockExtraView != null) {
                    clockExtraView.setText(dateOnly + "\n"
                            + (batteryText == null ? refreshLabel()
                                    : batteryText + " · " + refreshLabel()));
                }
                break;
            case 3: {
                clockView.setText(hour + ":" + minute);
                dateView.setText(fullDate);
                int h = calendar.get(Calendar.HOUR_OF_DAY);
                String phrase = h < 11 ? "pagi yang tenang"
                        : h < 15 ? "siang yang tenang"
                        : h < 19 ? "sore yang tenang" : "malam yang tenang";
                if (clockExtraView != null) clockExtraView.setText(phrase);
                break;
            }
            case 4:
                clockView.setText(hour + ":" + minute);
                dateView.setText(day);
                if (clockExtraView != null) clockExtraView.setText(dateOnly);
                if (analogClockView != null) {
                    analogClockView.setTime(
                            calendar.get(Calendar.HOUR_OF_DAY),
                            calendar.get(Calendar.MINUTE));
                }
                break;
            case 5: {
                String second = new SimpleDateFormat("ss", Locale.US)
                        .format(now);
                clockView.setText("[ " + hour + ":" + minute + ":"
                        + second + " ]");
                dateView.setText(new SimpleDateFormat(
                        "EEE  yyyy-MM-dd", indonesia).format(now)
                        .toUpperCase(indonesia));
                if (clockExtraView != null) {
                    StringBuilder progress = new StringBuilder();
                    int filled = Math.round(calendar.get(Calendar.SECOND) / 3f);
                    for (int i = 0; i < 20; i++) {
                        progress.append(i < filled ? "▰" : "▱");
                    }
                    long free = cachedFreeGb;
                    clockExtraView.setText(
                            (battery >= 0 ? "BAT " + battery + "%  " : "")
                                    + (free >= 0 ? "SISA " + free + " GB  " : "")
                                    + refreshLabel() + "\n" + progress);
                }
                break;
            }
            case 6:
                clockView.setText(hour);
                if (clockMinuteView != null) clockMinuteView.setText(minute);
                dateView.setText((day + " — " + dateOnly)
                        .toUpperCase(indonesia));
                break;
            case 8:
                clockView.setText(hour + ":" + minute);
                dateView.setText(fullDate);
                if (clockChipView != null) {
                    clockChipView.setText(battery >= 0
                            ? battery + "%" : "Baterai -");
                }
                if (clockChip2View != null) {
                    clockChip2View.setText(refreshLabel());
                }
                if (clockExtraView != null) {
                    long free = cachedFreeGb;
                    clockExtraView.setText(free >= 0
                            ? "Sisa " + free + " GB" : "Storage -");
                }
                break;
            default:
                clockView.setText(hour + ":" + minute);
                dateView.setText(fullDate);
                break;
        }
        if (glanceView != null
                && glanceView.getVisibility() == View.VISIBLE
                && nowMs - lastGlanceMs >= 15000L) {
            lastGlanceMs = nowMs;
            glanceView.setText(glanceText());
            maybeRefreshWeather();
        }
        // Detik Mono hanya saat beranda benar-benar terlihat,
        // selaras batas detik berikutnya. Style lain (dan Mono saat
        // drawer/settings/statistik terbuka) selaras batas menit
        // berikutnya + buffer 50ms: menit berganti tepat waktu dan
        // wakeup lebih jarang daripada delay tetap 20 detik yang
        // bisa terlambat ~20 detik. Ditick ulang saat ditutup
        // (finishSettle/closeSettings/finishStatsSettle).
        boolean homeVisible = !drawerOpen && !settingsOpen && !statsOpen;
        long delay;
        if (appliedClockStyle == 5 && homeVisible) {
            delay = Math.max(50L, 1000L - calendar.get(Calendar.MILLISECOND));
        } else {
            long intoMinuteMs = calendar.get(Calendar.SECOND) * 1000L
                    + calendar.get(Calendar.MILLISECOND);
            delay = 60000L - intoMinuteMs + 50L;
        }
        handler.postDelayed(tickRunnable, delay);
    }

    private String glanceText() {
        StringBuilder sb = new StringBuilder();
        if (pref("widgetWeather", true)) {
            sb.append(weatherLine()).append("\n");
        } else {
            sb.append("Mora Launcher  ·  sweet2 120Hz\n");
        }
        boolean first = true;
        try {
            Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bat != null && pref("glanceBattery", true)) {
                int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (level >= 0) {
                    sb.append("Baterai ").append(level * 100 / scale).append("%");
                    first = false;
                }
            }
            if (pref("glanceStorage", true)) {
                StatFs fs = new StatFs(new File("/data").getPath());
                long freeGb = fs.getAvailableBytes() / (1024L * 1024L * 1024L);
                if (!first) sb.append("  ·  ");
                sb.append("Sisa ").append(freeGb).append(" GB");
                first = false;
            }
        } catch (Exception ignored) { }
        if (!first) sb.append("\n");
        sb.append(pref("widgetWeather", true)
                && !hasPerm(Manifest.permission.ACCESS_COARSE_LOCATION)
                ? "Ketuk untuk izinkan lokasi cuaca · tekan lama pengaturan"
                : "Ketuk untuk pengaturan launcher");
        return sb.toString();
    }

    // ---------- v1.33: widget jam & cuaca native ----------
    // Cuaca real Open-Meteo (tanpa API key), lokasi kasar hanya
    // setelah user mengizinkan; tidak ada prompt saat launcher dibuka
    // dan tidak ada cuaca palsu: belum izin/memuat/gagal ditampilkan
    // apa adanya, data lama diberi label.
    private boolean weatherStale() {
        long updated = prefs.getLong("weatherUpdatedMs", 0L);
        return System.currentTimeMillis() - updated > 30L * 60L * 1000L;
    }

    private String weatherLine() {
        String time = new SimpleDateFormat("HH:mm", Locale.US)
                .format(new Date());
        float temp = prefs.getFloat("weatherTempC", Float.NaN);
        int code = prefs.getInt("weatherCode", -1);
        String city = prefs.getString("weatherCity", "");
        boolean hasData = !Float.isNaN(temp) && code >= 0;
        if (!hasPerm(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            return hasData
                    ? weatherGlyph(code) + " " + Math.round(temp) + "° "
                            + weatherLabel(code)
                            + (city.isEmpty() ? "" : " · " + city)
                            + " · " + time + " · data lama"
                    : "☁ Cuaca belum aktif · " + time;
        }
        if (!hasData) {
            return weatherLoading ? "☁ Cuaca memuat… · " + time
                    : weatherError != null
                            ? "☁ Cuaca gagal dimuat · ketuk coba lagi"
                            : "☁ Cuaca · ketuk untuk memuat · " + time;
        }
        String line = weatherGlyph(code) + " " + Math.round(temp) + "° "
                + weatherLabel(code)
                + (city.isEmpty() ? "" : " · " + city) + " · " + time;
        if (weatherError != null) line += " · data lama";
        else if (weatherLoading) line += " · memperbarui…";
        return line;
    }

    private String weatherGlyph(int code) {
        if (code == 0 || code == 1) return "☀";
        if (code == 2) return "⛅";
        if (code == 3) return "☁";
        if (code == 45 || code == 48) return "≋";
        if (code >= 51 && code <= 67) return "☂";
        if (code >= 71 && code <= 77) return "❄";
        if (code >= 80 && code <= 82) return "☂";
        if (code == 85 || code == 86) return "❄";
        if (code >= 95) return "⚡";
        return "☁";
    }

    private String weatherLabel(int code) {
        switch (code) {
            case 0: return "Cerah";
            case 1: return "Cerah berawan";
            case 2: return "Berawan sebagian";
            case 3: return "Mendung";
            case 45: case 48: return "Berkabut";
            case 51: case 53: case 55: return "Gerimis";
            case 56: case 57: return "Gerimis dingin";
            case 61: return "Hujan ringan";
            case 63: return "Hujan";
            case 65: return "Hujan lebat";
            case 66: case 67: return "Hujan dingin";
            case 71: case 73: case 75: case 77: return "Salju";
            case 80: return "Hujan lokal ringan";
            case 81: return "Hujan lokal";
            case 82: return "Hujan lokal lebat";
            case 85: case 86: return "Salju lokal";
            case 95: return "Badai petir";
            case 96: case 99: return "Badai petir + es";
            default: return "Cuaca";
        }
    }

    private void requestWeatherPerm() {
        requestPermissions(new String[]{
                Manifest.permission.ACCESS_COARSE_LOCATION}, 1331);
    }

    private void maybeRefreshWeather() {
        if (!pref("widgetWeather", true)) return;
        if (!hasPerm(Manifest.permission.ACCESS_COARSE_LOCATION)) return;
        if (weatherStale()) refreshWeather(false);
    }

    private void refreshGlanceNow() {
        lastGlanceMs = 0L;
        if (glanceView != null
                && glanceView.getVisibility() == View.VISIBLE) {
            glanceView.setText(glanceText());
            lastGlanceMs = System.currentTimeMillis();
        }
    }

    private void refreshWeather(boolean force) {
        if (!pref("widgetWeather", true) || weatherLoading) return;
        if (!hasPerm(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            requestWeatherPerm();
            return;
        }
        long now = System.currentTimeMillis();
        if (!force && now - lastWeatherAttemptMs < 5L * 60L * 1000L) return;
        lastWeatherAttemptMs = now;
        weatherLoading = true;
        weatherError = null;
        refreshGlanceNow();
        try {
            LocationManager lm = (LocationManager)
                    getSystemService(Context.LOCATION_SERVICE);
            Location best = null;
            if (lm != null) {
                for (String provider : new String[]{
                        LocationManager.NETWORK_PROVIDER,
                        LocationManager.GPS_PROVIDER,
                        LocationManager.PASSIVE_PROVIDER}) {
                    try {
                        Location loc = lm.getLastKnownLocation(provider);
                        if (loc != null && (best == null
                                || loc.getTime() > best.getTime())) {
                            best = loc;
                        }
                    } catch (Exception ignored) { }
                }
            }
            if (best != null
                    && now - best.getTime() < 2L * 60L * 60L * 1000L) {
                fetchWeather(best.getLatitude(), best.getLongitude());
                return;
            }
            if (lm == null) {
                weatherFailed("layanan lokasi tidak tersedia");
                return;
            }
            String provider = lm.isProviderEnabled(
                    LocationManager.NETWORK_PROVIDER)
                    ? LocationManager.NETWORK_PROVIDER
                    : LocationManager.GPS_PROVIDER;
            final boolean[] done = {false};
            LocationListener listener = new LocationListener() {
                @Override public void onLocationChanged(Location loc) {
                    if (done[0]) return;
                    done[0] = true;
                    try { lm.removeUpdates(this); } catch (Exception ignored) { }
                    fetchWeather(loc.getLatitude(), loc.getLongitude());
                }
            };
            lm.requestLocationUpdates(provider, 0L, 0f, listener,
                    Looper.getMainLooper());
            final Location staleBest = best;
            handler.postDelayed(() -> {
                if (done[0]) return;
                done[0] = true;
                try { lm.removeUpdates(listener); }
                catch (Exception ignored) { }
                if (staleBest != null) {
                    fetchWeather(staleBest.getLatitude(),
                            staleBest.getLongitude());
                } else {
                    weatherFailed("lokasi tidak tersedia, nyalakan GPS");
                }
            }, 12000L);
        } catch (Exception e) {
            Log.w("MoraLauncher", "cuaca lokasi gagal", e);
            weatherFailed("lokasi gagal dibaca");
        }
    }

    private void weatherFailed(String reason) {
        weatherLoading = false;
        weatherError = reason;
        handler.post(this::refreshGlanceNow);
    }

    private void fetchWeather(double lat, double lon) {
        weatherExecutor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                String url = "https://api.open-meteo.com/v1/forecast"
                        + "?latitude=" + lat + "&longitude=" + lon
                        + "&current=temperature_2m,weather_code,is_day"
                        + "&timezone=auto";
                conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("User-Agent", "MoraLauncher/1.33");
                int status = conn.getResponseCode();
                if (status != 200) {
                    throw new IllegalStateException("HTTP " + status);
                }
                StringBuilder body = new StringBuilder();
                try (InputStream in = conn.getInputStream();
                     BufferedReader br = new BufferedReader(
                             new InputStreamReader(in,
                                     java.nio.charset.StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) body.append(line);
                }
                org.json.JSONObject current = new org.json.JSONObject(
                        body.toString()).getJSONObject("current");
                float temp = (float) current.getDouble("temperature_2m");
                int code = current.getInt("weather_code");
                boolean isDay = current.optInt("is_day", 1) == 1;
                String city = "";
                try {
                    List<Address> addrs = new Geocoder(this,
                            new Locale("id", "ID"))
                            .getFromLocation(lat, lon, 1);
                    if (addrs != null && !addrs.isEmpty()) {
                        Address a = addrs.get(0);
                        city = a.getSubAdminArea() != null
                                ? a.getSubAdminArea()
                                : a.getLocality() != null
                                        ? a.getLocality() : "";
                        if (city == null) city = "";
                    }
                } catch (Exception ignored) { }
                prefs.edit()
                        .putFloat("weatherTempC", temp)
                        .putInt("weatherCode", code)
                        .putBoolean("weatherIsDay", isDay)
                        .putString("weatherCity", city)
                        .putLong("weatherUpdatedMs",
                                System.currentTimeMillis())
                        .apply();
                weatherLoading = false;
                weatherError = null;
                handler.post(this::refreshGlanceNow);
            } catch (Exception e) {
                Log.w("MoraLauncher", "cuaca fetch gagal", e);
                weatherFailed("jaringan/Open-Meteo gagal");
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    // ---------- v1.33: wallpaper blur otomatis ----------
    // Blur sistem (cross-window, API 31+): wallpaper di belakang
    // jendela launcher diburamkan compositor. Mode 1 (default):
    // otomatis hanya saat drawer/statistik/settings/menu terbuka,
    // beranda tetap tajam. Mode 2: selalu. Mode 0: mati.
    private int wallpaperBlurMode() {
        return Math.max(0, Math.min(2,
                prefs.getInt("wallpaperBlurMode", 1)));
    }

    private String wallpaperBlurLabel() {
        switch (wallpaperBlurMode()) {
            case 0: return "Mati";
            case 2: return "Selalu";
            default: return "Otomatis (drawer/menu)";
        }
    }

    private boolean crossBlurEnabled() {
        if (Build.VERSION.SDK_INT < 31) return false;
        try {
            WindowManager wm = (WindowManager)
                    getSystemService(Context.WINDOW_SERVICE);
            return wm != null && wm.isCrossWindowBlurEnabled();
        } catch (Exception e) {
            return false;
        }
    }

    /** Drawer/statistik/settings sedikit tembus supaya blur terlihat. */
    private void applySurfaceTranslucency() {
        int alpha = wallpaperBlurMode() != 0 && crossBlurEnabled()
                ? 232 : 255;
        if (drawerBgRef != null) {
            drawerBgRef.setColor(Color.argb(alpha, 19, 47, 53));
        }
        if (statsBgRef != null) {
            statsBgRef.setColor(Color.argb(alpha, 19, 47, 53));
        }
        if (settingsPage != null) {
            settingsPage.setBackgroundColor(
                    Color.argb(alpha, 13, 21, 18));
        }
    }

    private void refreshWallpaperBlur() {
        if (Build.VERSION.SDK_INT < 31) return;
        int mode = wallpaperBlurMode();
        boolean surfaceOpen = drawerOpen || drawerDragging || statsOpen
                || statsDragging || settingsOpen || homeMenuOpen
                || appMenuOpen || folderOpen;
        int radius = mode == 0 ? 0
                : mode == 2 ? prefs.getInt("wallpaperBlurRadius", 40)
                : surfaceOpen
                        ? prefs.getInt("wallpaperBlurRadius", 40) : 0;
        radius = Math.max(0, Math.min(100, radius));
        if (radius == appliedBlurRadius) return;
        appliedBlurRadius = radius;
        try {
            Window w = getWindow();
            WindowManager.LayoutParams lp = w.getAttributes();
            if (radius > 0) {
                lp.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
                lp.setBlurBehindRadius(radius);
            } else {
                lp.flags &= ~WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
                lp.setBlurBehindRadius(0);
            }
            w.setAttributes(lp);
        } catch (Exception e) {
            Log.w("MoraLauncher", "wallpaper blur gagal", e);
        }
    }

    private String weatherStatusLabel() {
        if (!pref("widgetWeather", true)) return "Widget cuaca mati";
        if (!hasPerm(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            return "Belum izin lokasi · ketuk untuk izinkan";
        }
        if (weatherLoading) return "Memuat cuaca…";
        long updated = prefs.getLong("weatherUpdatedMs", 0L);
        if (updated > 0) {
            String when = new SimpleDateFormat("HH:mm", Locale.US)
                    .format(new Date(updated));
            return (weatherError != null ? "Gagal: " + weatherError
                    + " · data " : "Terakhir diperbarui ") + when;
        }
        return weatherError != null ? "Gagal: " + weatherError
                : "Belum ada data cuaca";
    }

    private void chooseWallpaperBlur() {
        String[] names = {"Mati", "Otomatis (drawer/menu)", "Selalu"};
        prettyMenu("Wallpaper blur",
                crossBlurEnabled()
                        ? "Blur sistem di belakang launcher"
                        : "Blur sistem nonaktif di ROM/hemat baterai",
                names, new String[]{"○", "◐", "●"}, which -> {
                    prefs.edit().putInt("wallpaperBlurMode", which).apply();
                    applySurfaceTranslucency();
                    refreshWallpaperBlur();
                    if (settingsOpen && settingsCategory != null) {
                        showSettingsCategory(settingsCategory);
                    }
                });
    }

    private void chooseWallpaperBlurRadius() {
        int[] values = {20, 40, 70};
        String[] names = {"Lembut (20)", "Sedang (40)", "Kuat (70)"};
        prettyMenu("Kekuatan blur", null, names,
                new String[]{"○", "◐", "●"}, which -> {
                    prefs.edit().putInt("wallpaperBlurRadius",
                            values[which]).apply();
                    appliedBlurRadius = -1;
                    refreshWallpaperBlur();
                    if (settingsOpen && settingsCategory != null) {
                        showSettingsCategory(settingsCategory);
                    }
                });
    }

    // ---------- v1.33: icon pack eksternal ----------
    // Pack terpasang ditemukan lewat intent tema launcher umum,
    // lalu appfilter.xml-nya diparse (component -> drawable,
    // iconback/iconmask/iconupon/scale untuk aplikasi tak terpetakan).
    private String iconPackPkg() {
        String pkg = prefs.getString("iconPackPkg", "");
        return pkg == null ? "" : pkg;
    }

    private String iconPackLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            CharSequence label = pm.getApplicationLabel(
                    pm.getApplicationInfo(pkg, 0));
            return label == null ? pkg : label.toString();
        } catch (Exception e) {
            return pkg + " (tidak terpasang)";
        }
    }

    private List<String[]> discoverIconPacks() {
        String[] actions = {
                "org.adw.launcher.THEMES",
                "com.gau.go.launcherex.theme",
                "com.anddoes.launcher.THEME",
                "com.teslacoilsw.launcher.THEME",
                "com.novalauncher.THEME",
                "com.dlto.atom.launcher.THEME"};
        PackageManager pm = getPackageManager();
        java.util.Map<String, String> found =
                new java.util.TreeMap<>();
        for (String action : actions) {
            try {
                Intent intent = new Intent(action);
                intent.addCategory(Intent.CATEGORY_DEFAULT);
                for (ResolveInfo ri
                        : pm.queryIntentActivities(intent, 0)) {
                    String pkg = ri.activityInfo.packageName;
                    if (pkg.equals(getPackageName())
                            || found.containsKey(pkg)) continue;
                    try {
                        Resources res = createPackageContext(pkg, 0)
                                .getResources();
                        if (res.getIdentifier("appfilter", "xml", pkg)
                                == 0) continue;
                    } catch (Exception ignored) {
                        continue;
                    }
                    CharSequence label = ri.loadLabel(pm);
                    found.put(pkg, label == null
                            ? pkg : label.toString());
                }
            } catch (Exception ignored) { }
        }
        List<String[]> out = new ArrayList<>();
        for (java.util.Map.Entry<String, String> e : found.entrySet()) {
            out.add(new String[]{e.getKey(), e.getValue()});
        }
        Collections.sort(out, (a, b) -> a[1].compareToIgnoreCase(b[1]));
        return out;
    }

    private void chooseIconPack() {
        toast("Mencari icon pack terpasang…");
        iconExecutor.execute(() -> {
            List<String[]> packs = discoverIconPacks();
            handler.post(() -> {
                List<String> labels = new ArrayList<>();
                labels.add("Mono GrapheneOS"
                        + (iconPackPkg().isEmpty() && monoIcons()
                                ? "  ✓" : ""));
                labels.add("Ikon asli"
                        + (iconPackPkg().isEmpty() && !monoIcons()
                                ? "  ✓" : ""));
                for (String[] pack : packs) {
                    labels.add(pack[1]
                            + (pack[0].equals(iconPackPkg()) ? "  ✓" : ""));
                }
                String title = packs.isEmpty()
                        ? "Tema ikon (tidak ada icon pack terpasang)"
                        : "Tema ikon / icon pack";
                new AlertDialog.Builder(this)
                        .setTitle(title)
                        .setItems(labels.toArray(new String[0]),
                                (d, which) -> {
                                    if (which == 0) {
                                        setIconThemeChoice(true, "");
                                    } else if (which == 1) {
                                        setIconThemeChoice(false, "");
                                    } else {
                                        String[] pack = packs.get(which - 2);
                                        setIconThemeChoice(false, pack[0]);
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

    private void setIconThemeChoice(boolean mono, String packPkg) {
        prefs.edit().putBoolean("monoIcons", mono)
                .putString("iconPackPkg", packPkg).apply();
        applyIconTheme();
        if (!packPkg.isEmpty()) {
            preloadIconPackAsync();
            toast("Icon pack: " + iconPackLabel(packPkg));
        } else {
            toast(mono ? "Tema ikon mono GrapheneOS nyala"
                    : "Tema ikon asli nyala");
        }
    }

    private void preloadIconPackAsync() {
        String pkg = iconPackPkg();
        if (pkg.isEmpty()) return;
        iconExecutor.execute(() -> {
            boolean ok = loadIconPackSync(pkg);
            handler.post(() -> {
                if (ok && pkg.equals(iconPackPkg())) applyIconTheme();
                else if (!ok) {
                    Log.w("MoraLauncher",
                            "icon pack gagal dimuat: " + pkg);
                }
            });
        });
    }

    /** Parse appfilter.xml pack; true bila peta ikon siap. */
    private boolean loadIconPackSync(String pkg) {
        synchronized (iconPackLock) {
            if (pkg.equals(iconPackLoadedPkg) && iconPackMap != null) {
                return true;
            }
            try {
                Resources res = createPackageContext(pkg, 0)
                        .getResources();
                int id = res.getIdentifier("appfilter", "xml", pkg);
                if (id == 0) return false;
                java.util.Map<String, String> map =
                        new java.util.HashMap<>();
                String back = null, mask = null, upon = null;
                float scale = 1f;
                XmlResourceParser parser = res.getXml(id);
                int event = parser.getEventType();
                while (event != XmlResourceParser.END_DOCUMENT) {
                    if (event == XmlResourceParser.START_TAG) {
                        String tag = parser.getName();
                        if ("item".equals(tag)) {
                            String component = parser.getAttributeValue(
                                    null, "component");
                            String drawable = parser.getAttributeValue(
                                    null, "drawable");
                            if (component != null && drawable != null) {
                                String comp = component;
                                int brace = comp.indexOf('{');
                                int close = comp.lastIndexOf('}');
                                if (brace >= 0 && close > brace) {
                                    comp = comp.substring(brace + 1, close);
                                }
                                int slash = comp.indexOf('/');
                                if (slash > 0) {
                                    String cpkg = comp.substring(0, slash);
                                    String cls = comp.substring(slash + 1);
                                    if (cls.startsWith(".")) cls = cpkg + cls;
                                    map.put(cpkg + "/" + cls, drawable);
                                    if (!map.containsKey(cpkg)) {
                                        map.put(cpkg, drawable);
                                    }
                                }
                            }
                        } else if ("iconback".equals(tag)) {
                            back = parser.getAttributeValue(null, "img1");
                        } else if ("iconmask".equals(tag)) {
                            mask = parser.getAttributeValue(null, "img1");
                        } else if ("iconupon".equals(tag)) {
                            upon = parser.getAttributeValue(null, "img1");
                        } else if ("scale".equals(tag)) {
                            String factor = parser.getAttributeValue(
                                    null, "factor");
                            if (factor != null) {
                                try {
                                    scale = Float.parseFloat(factor);
                                } catch (NumberFormatException ignored) { }
                            }
                        }
                    }
                    event = parser.next();
                }
                parser.close();
                iconPackRes = res;
                iconPackMap = map;
                iconPackBack = back;
                iconPackMask = mask;
                iconPackUpon = upon;
                iconPackScale = Math.max(0.4f, Math.min(1f, scale));
                iconPackLoadedPkg = pkg;
                return true;
            } catch (Exception e) {
                Log.w("MoraLauncher", "parse appfilter gagal " + pkg, e);
                return false;
            }
        }
    }

    private Drawable packDrawable(String name) {
        if (name == null || iconPackRes == null) return null;
        try {
            int id = iconPackRes.getIdentifier(name, "drawable",
                    iconPackLoadedPkg);
            return id == 0 ? null : iconPackRes.getDrawable(id, null);
        } catch (Exception e) {
            return null;
        }
    }

    private Bitmap drawDrawableSquare(Drawable d, int size) {
        Bitmap bmp = Bitmap.createBitmap(size, size,
                Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        if (d != null) {
            d.setBounds(0, 0, size, size);
            d.draw(canvas);
        }
        return bmp;
    }

    /** Ikon dari pack eksternal; null = fallback mono/asli. */
    private Bitmap loadPackIcon(AppEntry e) {
        String pkg = iconPackPkg();
        if (pkg.isEmpty()) return null;
        if (!pkg.equals(iconPackLoadedPkg)
                && Looper.myLooper() == Looper.getMainLooper()) {
            // Parse appfilter jangan di thread utama: fallback dulu,
            // preload background yang menyegarkan ikon setelah siap.
            preloadIconPackAsync();
            return null;
        }
        if (!loadIconPackSync(pkg)) return null;
        synchronized (iconPackLock) {
            if (iconPackMap == null) return null;
            String name = iconPackMap.get(e.pkg + "/" + e.cls);
            if (name == null) name = iconPackMap.get(e.pkg);
            int size = 168;
            if (name != null) {
                Drawable d = packDrawable(name);
                if (d != null) return drawDrawableSquare(d, size);
            }
            // Tak terpetakan: iconback + ikon asli diskala + mask/upon.
            Drawable back = packDrawable(iconPackBack);
            if (back == null) return null;
            Bitmap bmp = drawDrawableSquare(back, size);
            Canvas canvas = new Canvas(bmp);
            try {
                Drawable original = getPackageManager()
                        .getApplicationIcon(e.pkg);
                int inner = Math.round(size * iconPackScale);
                int off = (size - inner) / 2;
                original.setBounds(off, off, off + inner, off + inner);
                original.draw(canvas);
            } catch (Exception ignored) { }
            Drawable mask = packDrawable(iconPackMask);
            if (mask != null) {
                Bitmap maskBmp = drawDrawableSquare(mask, size);
                Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                maskPaint.setXfermode(new android.graphics
                        .PorterDuffXfermode(
                                android.graphics.PorterDuff.Mode.DST_IN));
                canvas.drawBitmap(maskBmp, 0, 0, maskPaint);
            }
            Drawable upon = packDrawable(iconPackUpon);
            if (upon != null) {
                upon.setBounds(0, 0, size, size);
                upon.draw(canvas);
            }
            return bmp;
        }
    }

    private void loadAppsAsync() {
        final int gen = iconGen;
        new Thread(() -> {
            List<AppEntry> loaded = queryApps();
            Set<String> warm = csvSet("pinned");
            warm.addAll(csvSet("pinned2"));
            warm.addAll(csvSet("dock"));
            for (Folder f : folders()) warm.addAll(f.pkgs);
            for (AppEntry e : loaded) {
                if ((warm.contains(e.key) || warm.contains(e.pkg))
                        && iconCache.get(e.key) == null) {
                    Bitmap d = loadIconSync(e);
                    // Tema ikon bisa ganti di tengah warm-up: hasil
                    // generasi lama jangan masuk cache tema baru.
                    if (d != null && gen == iconGen) iconCache.put(e.key, d);
                }
            }
            handler.post(() -> {
                allApps.clear();
                allApps.addAll(loaded);
                migrateIdentityKeys(loaded);
                ensureDefaults();
                filterDirty = true;
                applyFilter();
                refreshHome();
            });
            // Panaskan cache ikon semua aplikasi di background supaya
            // scroll drawer langsung mulus 120fps tanpa decode di tengah jalan.
            int warmed = 0;
            for (AppEntry e : loaded) {
                if (gen != iconGen) break; // tema ganti: berhenti, ikon dimuat lazy
                if (iconCache.get(e.key) != null) continue;
                Bitmap d = loadIconSync(e);
                if (d != null && gen == iconGen) iconCache.put(e.key, d);
                if (++warmed % 24 == 0) handler.post(this::scheduleIconRefresh);
            }
            handler.post(this::scheduleIconRefresh);
        }, "mora-load-apps").start();
    }

    private List<AppEntry> queryApps() {
        PackageManager pm = getPackageManager();
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos = pm.queryIntentActivities(intent, 0);
        List<AppEntry> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : infos) {
            String pkg = ri.activityInfo.packageName;
            String cls = ri.activityInfo.name;
            if (pkg.equals(getPackageName())) continue;
            if (!seen.add(pkg + "/" + cls)) continue;
            CharSequence label = ri.loadLabel(pm);
            AppEntry entry = new AppEntry(
                    label == null ? pkg : label.toString(), pkg, cls);
            if (ri.activityInfo.applicationInfo != null) {
                entry.system = (ri.activityInfo.applicationInfo.flags
                        & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
                entry.category = ri.activityInfo.applicationInfo.category;
            }
            out.add(entry);
        }
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    private String resolvePkg(Intent intent) {
        try {
            ResolveInfo ri = getPackageManager().resolveActivity(intent, 0);
            return ri == null ? null : ri.activityInfo.packageName;
        } catch (Exception e) { return null; }
    }

    private void ensureDefaults() {
        if (prefs.contains("pinned")) return;
        List<String> candidates = new ArrayList<>();
        String[] actions = {Intent.ACTION_DIAL};
        for (String a : actions) {
            String p = resolvePkg(new Intent(a));
            if (p != null) candidates.add(p);
        }
        String sms = resolvePkg(new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")));
        if (sms != null) candidates.add(sms);
        String cam = resolvePkg(new Intent("android.media.action.IMAGE_CAPTURE"));
        if (cam != null) candidates.add(cam);
        String browser = resolvePkg(new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")));
        if (browser != null) candidates.add(browser);
        candidates.addAll(Arrays.asList(
                "com.android.settings", "com.google.android.apps.photos",
                "org.lineageos.aperture", "com.android.camera2",
                "com.android.chrome", "org.mozilla.firefox",
                "com.android.vending", "com.google.android.youtube",
                "com.whatsapp", "org.telegram.messenger"));
        java.util.Map<String, String> primary = new java.util.HashMap<>();
        for (AppEntry e : allApps) primary.putIfAbsent(e.pkg, e.key);
        Set<String> pinned = new LinkedHashSet<>();
        for (String c : candidates) {
            String k = primary.get(c);
            if (k != null) pinned.add(k);
        }
        putCsv("pinned", pinned);
        Set<String> dock = new LinkedHashSet<>();
        for (String c : pinned) { dock.add(c); if (dock.size() >= 4) break; }
        putCsv("dock", dock);
    }

    /**
     * v1.39: migrasi data lama kunci paket ke kunci komponen.
     * Idempoten dan hanya menulis bila ada yang berubah, jadi aman
     * dipanggil tiap daftar aplikasi termuat dan sesudah restore
     * backup lama: token pkg lama dipetakan ke ikon launcher
     * pertama paket itu (perilaku entriesFor lama), token yang
     * aplikasinya belum terpasang dibiarkan dan tetap dikenali
     * entriesFor, lalu termigrasi saat aplikasi muncul lagi.
     * Tabrakan digabung: set didedupe, hitungan launch dijumlah,
     * posisi komponen yang sudah ada menang atas hasil migrasi.
     */
    private void migrateIdentityKeys(List<AppEntry> loaded) {
        if (loaded == null || loaded.isEmpty()) return;
        java.util.Map<String, String> primary = new java.util.HashMap<>();
        for (AppEntry e : loaded) primary.putIfAbsent(e.pkg, e.key);
        SharedPreferences.Editor editor = null;
        for (String prefKey : new String[]{"pinned", "pinned2", "dock",
                "hidden"}) {
            Set<String> before = csvSet(prefKey);
            Set<String> after = new LinkedHashSet<>();
            for (String t : before) {
                String mapped = t.indexOf('/') < 0 ? primary.get(t) : null;
                after.add(mapped != null ? mapped : t);
            }
            if (!after.equals(before)) {
                if (editor == null) editor = prefs.edit();
                editor.putString(prefKey, String.join(",", after));
            }
        }
        for (String prefKey : new String[]{"homePos", "homePos2"}) {
            String raw = prefs.getString(prefKey, "");
            if (raw == null || raw.isEmpty()) continue;
            java.util.Map<String, String> after =
                    new java.util.LinkedHashMap<>();
            boolean changed = false;
            // Dua pass: kunci komponen/folder dulu agar posisinya
            // menang atas token paket lama yang termigrasi ke sana.
            for (int pass = 0; pass < 2; pass++) {
                for (String part : raw.split(";", -1)) {
                    int eq = part.lastIndexOf('=');
                    if (eq <= 0) continue;
                    String token = part.substring(0, eq);
                    boolean bare = token.indexOf('/') < 0
                            && !token.startsWith("folder_");
                    if ((pass == 0) == bare) continue;
                    String mapped = bare ? primary.get(token) : null;
                    String next = mapped != null ? mapped : token;
                    if (!next.equals(token)) changed = true;
                    after.putIfAbsent(next, part.substring(eq + 1));
                }
            }
            if (changed) {
                StringBuilder sb = new StringBuilder();
                for (java.util.Map.Entry<String, String> e
                        : after.entrySet()) {
                    if (sb.length() > 0) sb.append(';');
                    sb.append(e.getKey()).append('=').append(e.getValue());
                }
                if (editor == null) editor = prefs.edit();
                editor.putString(prefKey, sb.toString());
            }
        }
        List<Folder> folderList = folders();
        boolean foldersChanged = false;
        for (Folder f : folderList) {
            Set<String> after = new LinkedHashSet<>();
            for (String t : f.pkgs) {
                String mapped = t.indexOf('/') < 0 ? primary.get(t) : null;
                after.add(mapped != null ? mapped : t);
            }
            if (!after.equals(f.pkgs)) {
                f.pkgs.clear();
                f.pkgs.addAll(after);
                foldersChanged = true;
            }
        }
        if (foldersChanged) saveFolders(folderList);
        java.util.Map<String, Integer> counts = launchCounts();
        java.util.Map<String, Integer> afterCounts =
                new java.util.LinkedHashMap<>();
        boolean countsChanged = false;
        for (java.util.Map.Entry<String, Integer> e : counts.entrySet()) {
            String token = e.getKey();
            String mapped = token.indexOf('/') < 0
                    ? primary.get(token) : null;
            String next = mapped != null ? mapped : token;
            if (!next.equals(token)) countsChanged = true;
            afterCounts.merge(next, e.getValue(), Integer::sum);
        }
        if (countsChanged) {
            StringBuilder sb = new StringBuilder();
            for (java.util.Map.Entry<String, Integer> e
                    : afterCounts.entrySet()) {
                if (sb.length() > 0) sb.append(',');
                sb.append(e.getKey()).append('=').append(e.getValue());
            }
            if (editor == null) editor = prefs.edit();
            editor.putString("launchCounts", sb.toString());
            frequentCache = null;
        }
        if (editor != null) editor.apply();
    }

    private List<AppEntry> entriesFor(Set<String> keys) {
        List<AppEntry> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String token : keys) {
            for (AppEntry e : allApps) {
                // Token lama tanpa '/' (aplikasi belum terpasang
                // saat migrasi) cocok ke ikon pertama paketnya.
                boolean match = e.key.equals(token)
                        || (token.indexOf('/') < 0 && e.pkg.equals(token));
                if (match) {
                    if (seen.add(e.key)) out.add(e);
                    break;
                }
            }
        }
        return out;
    }

    /** Ikon Fennec asli di search bar beranda (bukan placeholder). */
    private void updateFennecIcon() {
        if (webSearchIcon == null) return;
        for (AppEntry e : allApps) {
            if (e.pkg.equals("org.mozilla.fennec_fdroid")) {
                Bitmap bmp = iconCache.get(e.key);
                if (bmp == null) {
                    bmp = loadIconSync(e);
                    if (bmp != null) iconCache.put(e.key, bmp);
                }
                if (bmp != null) {
                    webSearchIcon.clearColorFilter();
                    webSearchIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    webSearchIcon.setImageBitmap(bmp);
                }
                return;
            }
        }
    }

    // ---------- Aplikasi sering dipakai ----------
    private java.util.Map<String, Integer> launchCounts() {
        java.util.Map<String, Integer> map = new java.util.HashMap<>();
        String raw = prefs.getString("launchCounts", "");
        if (raw != null && !raw.isEmpty()) {
            for (String part : raw.split(",")) {
                int eq = part.lastIndexOf('=');
                if (eq <= 0) continue;
                try {
                    map.put(part.substring(0, eq),
                            Integer.parseInt(part.substring(eq + 1)));
                } catch (NumberFormatException ignored) { }
            }
        }
        return map;
    }

    private void recordLaunch(String key) {
        frequentCache = null;
        drawerDirty = true;
        java.util.Map<String, Integer> map = launchCounts();
        Integer cur = map.get(key);
        map.put(key, (cur == null ? 0 : cur) + 1);
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Integer> e : map.entrySet()) {
            if (sb.length() > 0) sb.append(',');
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        prefs.edit().putString("launchCounts", sb.toString()).apply();
    }

    /** Ikon paling sering dibuka (min. 2x), urut tersering. */
    private List<String> frequentKeys(int limit) {
        if (frequentCache != null) {
            return frequentCache.size() <= limit ? frequentCache
                    : frequentCache.subList(0, limit);
        }
        List<java.util.Map.Entry<String, Integer>> list =
                new ArrayList<>(launchCounts().entrySet());
        Collections.sort(list, (a, b) -> b.getValue() - a.getValue());
        List<String> out = new ArrayList<>();
        for (java.util.Map.Entry<String, Integer> e : list) {
            if (e.getValue() < 2) break;
            out.add(e.getKey());
            if (out.size() >= 8) break;
        }
        frequentCache = out;
        return out.size() <= limit ? out : out.subList(0, limit);
    }

    private boolean isFrequent(String key) {
        return pref("dockRing", true) && frequentKeys(4).contains(key);
    }

    private void refreshHome() {
        drawerDirty = true;
        if (!drawerOpen) {
            buildDrawerTabs();
            buildCategoryBubbles();
        }
        updatePageDots();
        updateFennecIcon();
        rebuildHomeCanvas();
        refreshDock();
        refreshSuggestions();
    }

    // ---------- Posisi bebas beranda (drag & drop) ----------
    private java.util.Map<String, float[]> homePositions() {
        return homePositions(homePage);
    }

    private java.util.Map<String, float[]> homePositions(int page) {
        java.util.Map<String, float[]> map = new java.util.HashMap<>();
        String raw = prefs.getString(page == 1 ? "homePos2" : "homePos", "");
        if (raw == null || raw.isEmpty()) return map;
        for (String part : raw.split(";")) {
            int eq = part.lastIndexOf('=');
            if (eq <= 0) continue;
            String[] xy = part.substring(eq + 1).split(":");
            if (xy.length != 2) continue;
            try {
                map.put(part.substring(0, eq), new float[]{
                        Float.parseFloat(xy[0]), Float.parseFloat(xy[1])});
            } catch (NumberFormatException ignored) { }
        }
        return map;
    }

    private void saveHomePosition(String key, float xPermille, float yPermille) {
        saveHomePosition(homePage, key, xPermille, yPermille);
    }

    private void saveHomePosition(int page, String key,
                                  float xPermille, float yPermille) {
        java.util.Map<String, float[]> map = homePositions(page);
        map.put(key, new float[]{xPermille, yPermille});
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, float[]> e : map.entrySet()) {
            if (sb.length() > 0) sb.append(';');
            sb.append(e.getKey()).append('=')
                    .append(String.format(Locale.US, "%.1f:%.1f",
                            e.getValue()[0], e.getValue()[1]));
        }
        prefs.edit().putString(page == 1 ? "homePos2" : "homePos",
                sb.toString()).apply();
    }

    private boolean freeDrag() { return pref("freePos", true); }

    private String freeDragLabel() {
        return freeDrag() ? "Drag bebas: Nyala" : "Drag bebas: Mati";
    }

    /** Tombol on/off drag bebas (menu tekan lama + Settings).
     *  Mati: ikon snap ke grid simetris. Nyala: posisi bebas
     *  tersimpan kembali. Transisi dianimasikan dari posisi lama. */
    private void setFreeDrag(boolean on) {
        if (freeDrag() == on) return;
        prefs.edit().putBoolean("freePos", on).apply();
        snapAnimate = true;
        rebuildHomeCanvas();
        toast(on ? "Drag bebas nyala, tekan lama ikon lalu geser"
                : "Drag bebas mati, ikon snap ke grid simetris");
    }


    // ---------- v1.34: halaman kedua + folder aplikasi ----------
    private String pinnedKey(int page) {
        return page == 1 ? "pinned2" : "pinned";
    }

    private void updatePageDots() {
        if (pageDots == null) return;
        for (int i = 0; i < pageDots.getChildCount(); i++) {
            View dot = pageDots.getChildAt(i);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(i == homePage ? accentColor()
                    : Color.argb(110, 255, 255, 255));
            dot.setBackground(bg);
            dot.setAlpha(i == homePage ? 1f : 0.75f);
            dot.setScaleX(i == homePage ? 1.35f : 1f);
            dot.setScaleY(i == homePage ? 1.35f : 1f);
        }
        pageDots.setContentDescription(
                "Halaman beranda " + (homePage + 1) + " dari 2");
    }

    private void setHomePage(int page, boolean animate) {
        page = Math.max(0, Math.min(1, page));
        if (page == homePage || pageAnimating || draggingIcon) return;
        int dir = page > homePage ? 1 : -1;
        homePage = page;
        updatePageDots();
        if (!animate || homeCanvas == null || !pref("drawerAnim", true)) {
            rebuildHomeCanvas();
            return;
        }
        pageAnimating = true;
        homeCanvas.animate().cancel();
        homeCanvas.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        homeCanvas.animate().alpha(0f).translationX(-dir * dp(46))
                .setDuration(120)
                .setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f))
                .withEndAction(() -> {
                    rebuildHomeCanvas();
                    homeCanvas.setTranslationX(dir * dp(46));
                    homeCanvas.animate().alpha(1f).translationX(0f)
                            .setDuration(210)
                            .setInterpolator(new PathInterpolator(
                                    0.05f, 0.7f, 0.1f, 1f))
                            .withEndAction(() -> {
                                pageAnimating = false;
                                homeCanvas.setLayerType(
                                        View.LAYER_TYPE_NONE, null);
                            }).start();
                }).start();
    }

    private List<Folder> folders() {
        List<Folder> out = new ArrayList<>();
        String raw = prefs.getString("folders", "");
        if (raw == null || raw.isEmpty()) return out;
        Set<String> seen = new HashSet<>();
        for (String rec : raw.split(";", -1)) {
            String[] f = rec.split("~", -1);
            if (f.length != 4 || !seen.add(f[0])) continue;
            int page;
            try { page = Integer.parseInt(f[1]); }
            catch (NumberFormatException e) { continue; }
            Folder folder = new Folder(f[0], f[2],
                    Math.max(0, Math.min(1, page)));
            if (!f[3].isEmpty()) {
                for (String pkg : f[3].split(",", -1)) {
                    if (validAppKeyToken(pkg)) folder.pkgs.add(pkg);
                }
            }
            out.add(folder);
        }
        return out;
    }

    private void saveFolders(List<Folder> list) {
        StringBuilder sb = new StringBuilder();
        for (Folder f : list) {
            if (sb.length() > 0) sb.append(';');
            sb.append(f.id).append('~').append(f.page).append('~')
                    .append(sanitizeFolderName(f.name)).append('~')
                    .append(String.join(",", f.pkgs));
        }
        prefs.edit().putString("folders", sb.toString()).apply();
    }

    private static String sanitizeFolderName(String name) {
        if (name == null) return "Folder";
        String clean = name.replaceAll("[~;=\\r\\n]", " ").trim();
        if (clean.isEmpty()) clean = "Folder";
        return clean.length() > 40 ? clean.substring(0, 40).trim() : clean;
    }

    private Folder folderById(String id) {
        for (Folder f : folders()) if (f.id.equals(id)) return f;
        return null;
    }

    private void createFolderDialog(AppEntry include, int page) {
        if (lockDesktop()) { toastLocked(); return; }
        EditText input = new EditText(this);
        input.setHint("Nama folder");
        input.setText(include != null ? "Folder" : "");
        input.setSingleLine(true);
        input.setSelectAllOnFocus(true);
        int pad = dp(20);
        input.setPadding(pad, dp(12), pad, dp(12));
        new AlertDialog.Builder(this)
                .setTitle("Folder baru · halaman " + (page + 1))
                .setView(input)
                .setPositiveButton("Buat", (d, w) -> {
                    List<Folder> list = folders();
                    Folder f = new Folder("f" + System.currentTimeMillis(),
                            sanitizeFolderName(input.getText().toString()),
                            page);
                    if (include != null) f.pkgs.add(include.key);
                    list.add(f);
                    saveFolders(list);
                    if (homePage != page) setHomePage(page, true);
                    else refreshHome();
                    toast("Folder " + f.name + " dibuat");
                    if (include == null) {
                        handler.postDelayed(
                                () -> chooseFolderApps(f.id), 260);
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void chooseFolderForApp(AppEntry e) {
        List<Folder> list = folders();
        String[] labels = new String[list.size() + 1];
        for (int i = 0; i < list.size(); i++) {
            Folder f = list.get(i);
            labels[i] = (f.pkgs.contains(e.key) ? "✓ " : "")
                    + f.name + " · halaman " + (f.page + 1)
                    + " (" + f.pkgs.size() + ")";
        }
        labels[list.size()] = "＋ Folder baru…";
        new AlertDialog.Builder(this)
                .setTitle("Tambah " + e.label + " ke folder")
                .setItems(labels, (d, which) -> {
                    if (which == list.size()) {
                        createFolderDialog(e, homePage);
                        return;
                    }
                    Folder f = list.get(which);
                    if (f.pkgs.contains(e.key)) {
                        toast(e.label + " sudah di folder " + f.name);
                        return;
                    }
                    f.pkgs.add(e.key);
                    saveFolders(list);
                    refreshHome();
                    toast(e.label + " masuk folder " + f.name);
                })
                .show();
    }

    private void chooseFolderApps(String folderId) {
        Folder folder = folderById(folderId);
        if (folder == null || allApps.isEmpty()) return;
        Set<String> hidden = csvSet("hidden");
        List<AppEntry> entries = new ArrayList<>();
        for (AppEntry e : allApps) {
            if (!hidden.contains(e.key)) entries.add(e);
        }
        Collections.sort(entries,
                (a, b) -> a.label.compareToIgnoreCase(b.label));
        String[] labels = new String[entries.size()];
        boolean[] checked = new boolean[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            labels[i] = entries.get(i).label;
            checked[i] = folder.pkgs.contains(entries.get(i).key);
        }
        new AlertDialog.Builder(this)
                .setTitle("Isi folder " + folder.name)
                .setMultiChoiceItems(labels, checked,
                        (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Simpan", (d, w) -> {
                    List<Folder> list = folders();
                    for (Folder f : list) {
                        if (!f.id.equals(folderId)) continue;
                        f.pkgs.clear();
                        for (int i = 0; i < entries.size(); i++) {
                            if (checked[i]) f.pkgs.add(entries.get(i).key);
                        }
                    }
                    saveFolders(list);
                    refreshHome();
                    if (folderOpen && folderId.equals(openFolderId)) {
                        closeFolder(false);
                        openFolder(folderId);
                    }
                    if (settingsOpen && "folders".equals(settingsCategory)) {
                        showSettingsCategory("folders");
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void renameFolderDialog(String folderId) {
        Folder folder = folderById(folderId);
        if (folder == null) return;
        EditText input = new EditText(this);
        input.setText(folder.name);
        input.setSingleLine(true);
        input.setSelectAllOnFocus(true);
        int pad = dp(20);
        input.setPadding(pad, dp(12), pad, dp(12));
        new AlertDialog.Builder(this)
                .setTitle("Ganti nama folder")
                .setView(input)
                .setPositiveButton("Simpan", (d, w) -> {
                    List<Folder> list = folders();
                    for (Folder f : list) {
                        if (f.id.equals(folderId)) {
                            f.name = sanitizeFolderName(
                                    input.getText().toString());
                        }
                    }
                    saveFolders(list);
                    refreshHome();
                    if (folderOpen && folderId.equals(openFolderId)) {
                        closeFolder(false);
                        openFolder(folderId);
                    }
                    if (settingsOpen && "folders".equals(settingsCategory)) {
                        showSettingsCategory("folders");
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void deleteFolderDialog(String folderId) {
        Folder folder = folderById(folderId);
        if (folder == null) return;
        new AlertDialog.Builder(this)
                .setTitle("Hapus folder " + folder.name + "?")
                .setMessage("Aplikasi di dalamnya tidak ikut terhapus.")
                .setPositiveButton("Hapus", (d, w) -> {
                    List<Folder> list = folders();
                    list.removeIf(f -> f.id.equals(folderId));
                    saveFolders(list);
                    if (folderOpen && folderId.equals(openFolderId)) {
                        closeFolder(true);
                    }
                    refreshHome();
                    if (settingsOpen && "folders".equals(settingsCategory)) {
                        showSettingsCategory("folders");
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void folderMenu(String folderId) {
        Folder folder = folderById(folderId);
        if (folder == null) return;
        String[] items = {"Buka folder", "Tambah / atur aplikasi",
                "Ganti nama",
                "Pindah ke halaman " + (folder.page == 0 ? "2" : "1"),
                "Hapus folder"};
        new AlertDialog.Builder(this)
                .setTitle(folder.name + " · " + folder.pkgs.size()
                        + " aplikasi")
                .setItems(items, (d, which) -> {
                    if (which > 0 && lockDesktop()) { toastLocked(); return; }
                    switch (which) {
                        case 0: openFolder(folderId); break;
                        case 1: chooseFolderApps(folderId); break;
                        case 2: renameFolderDialog(folderId); break;
                        case 3: {
                            List<Folder> list = folders();
                            for (Folder f : list) {
                                if (f.id.equals(folderId)) f.page = 1 - f.page;
                            }
                            saveFolders(list);
                            refreshHome();
                            if (settingsOpen
                                    && "folders".equals(settingsCategory)) {
                                showSettingsCategory("folders");
                            }
                            break;
                        }
                        default: deleteFolderDialog(folderId); break;
                    }
                })
                .show();
    }

    private View makeFolderCell(Folder folder) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(dp(2), dp(6), dp(2), dp(6));
        cell.setContentDescription("Folder " + folder.name);

        FrameLayout wrap = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(105, 255, 255, 255));
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), Color.argb(90, 255, 255, 255));
        wrap.setBackground(bg);
        int box = dp(iconDp());
        LinearLayout mini = new LinearLayout(this);
        mini.setOrientation(LinearLayout.VERTICAL);
        mini.setGravity(Gravity.CENTER);
        mini.setPadding(dp(7), dp(7), dp(7), dp(7));
        Set<String> hidden = csvSet("hidden");
        List<AppEntry> inside = new ArrayList<>();
        for (AppEntry e : entriesFor(folder.pkgs)) {
            if (!hidden.contains(e.key)) inside.add(e);
        }
        for (int row = 0; row < 2; row++) {
            LinearLayout rowView = new LinearLayout(this);
            rowView.setOrientation(LinearLayout.HORIZONTAL);
            rowView.setGravity(Gravity.CENTER);
            for (int col = 0; col < 2; col++) {
                int idx = row * 2 + col;
                ImageView iv = new ImageView(this);
                if (idx < inside.size()) {
                    iv.setImageBitmap(iconFor(inside.get(idx)));
                } else {
                    GradientDrawable empty = new GradientDrawable();
                    empty.setShape(GradientDrawable.OVAL);
                    empty.setColor(Color.argb(55, 255, 255, 255));
                    iv.setBackground(empty);
                }
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                        dp(21), dp(21));
                ilp.leftMargin = dp(2);
                ilp.rightMargin = dp(2);
                ilp.topMargin = dp(2);
                ilp.bottomMargin = dp(2);
                rowView.addView(iv, ilp);
            }
            mini.addView(rowView);
        }
        wrap.addView(mini, new FrameLayout.LayoutParams(box, box));
        int badge = 0;
        Set<String> badgePkgs = new HashSet<>();
        for (String token : folder.pkgs) {
            // Badge per paket: dua ikon satu paket jangan dobel.
            if (badgePkgs.add(pkgOfAppKey(token))) {
                badge += badgeCountFor(pkgOfAppKey(token));
            }
        }
        if (badge > 0) {
            TextView dot = text(badgeStyle() == 1 ? ""
                            : badge > 99 ? "99+" : String.valueOf(badge),
                    10, Color.WHITE, true);
            dot.setMinWidth(dp(badgeStyle() == 1 ? 14 : 19));
            dot.setShadowLayer(0, 0, 0, 0);
            dot.setGravity(Gravity.CENTER);
            dot.setPadding(dp(4), 0, dp(4), 0);
            GradientDrawable dg = new GradientDrawable();
            dg.setColor(accentColor());
            dg.setCornerRadius(dp(999));
            dg.setStroke(dp(2), Color.rgb(19, 47, 53));
            dot.setBackground(dg);
            FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(19));
            dlp.gravity = Gravity.TOP | Gravity.END;
            wrap.addView(dot, dlp);
        }
        cell.addView(wrap, new LinearLayout.LayoutParams(box, box));
        if (showLabels()) {
            TextView label = text(folder.name, 11, Color.WHITE, false);
            label.setShadowLayer(0, 0, 0, 0);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(1);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = dp(3);
            cell.addView(label, llp);
        }
        cell.setOnClickListener(v -> openFolder(folder.id));
        cell.setOnLongClickListener(v -> {
            folderMenu(folder.id);
            return true;
        });
        return cell;
    }

    private TextView folderActionChip(String label, Runnable action) {
        TextView chip = text(label, 13, Color.WHITE, true);
        chip.setShadowLayer(0, 0, 0, 0);
        chip.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(70, 255, 255, 255));
        bg.setCornerRadius(dp(999));
        chip.setBackground(bg);
        chip.setPadding(dp(12), dp(9), dp(12), dp(9));
        chip.setOnClickListener(v -> action.run());
        return chip;
    }

    private void openFolder(String folderId) {
        Folder folder = folderById(folderId);
        if (folder == null || rootView == null) return;
        if (folderOpen) closeFolder(false);
        folderOpen = true;
        openFolderId = folderId;
        refreshWallpaperBlur();

        folderOverlay = new FrameLayout(this);
        folderOverlay.setBackgroundColor(Color.argb(120, 0, 0, 0));
        folderOverlay.setOnClickListener(v -> closeFolder(true));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.argb(242, 24, 42, 46));
        cardBg.setCornerRadius(dp(28));
        cardBg.setStroke(dp(1), Color.argb(70, 255, 255, 255));
        card.setBackground(cardBg);
        card.setPadding(dp(20), dp(18), dp(20), dp(16));
        card.setElevation(dp(14));
        card.setOnClickListener(v -> { });

        TextView title = text(folder.name, 21, Color.WHITE, true);
        title.setShadowLayer(0, 0, 0, 0);
        card.addView(title);
        Set<String> hidden = csvSet("hidden");
        List<AppEntry> inside = new ArrayList<>();
        for (AppEntry e : entriesFor(folder.pkgs)) {
            if (!hidden.contains(e.key)) inside.add(e);
        }
        TextView sub = text(inside.size() + " aplikasi · halaman "
                + (folder.page + 1), 12,
                Color.argb(190, 210, 235, 240), false);
        sub.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(2);
        subLp.bottomMargin = dp(12);
        card.addView(sub, subLp);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        if (inside.isEmpty()) {
            TextView empty = text("Folder kosong.\nKetuk Tambah untuk "
                    + "memilih aplikasi.", 14,
                    Color.argb(205, 255, 255, 255), false);
            empty.setShadowLayer(0, 0, 0, 0);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(28), 0, dp(28));
            grid.addView(empty);
        } else {
            int cols = 4;
            for (int row = 0; row * cols < inside.size(); row++) {
                LinearLayout rowView = new LinearLayout(this);
                rowView.setOrientation(LinearLayout.HORIZONTAL);
                for (int col = 0; col < cols; col++) {
                    int idx = row * cols + col;
                    if (idx >= inside.size()) {
                        rowView.addView(new View(this),
                                new LinearLayout.LayoutParams(0, dp(94), 1f));
                        continue;
                    }
                    AppEntry e = inside.get(idx);
                    View cell = makeCell(e, true);
                    cell.setOnClickListener(v -> {
                        closeFolder(true);
                        handler.postDelayed(() -> launch(e, v), 90);
                    });
                    cell.setOnLongClickListener(v -> {
                        new AlertDialog.Builder(this)
                                .setTitle(e.label)
                                .setItems(new String[]{"Buka",
                                        "Keluarkan dari folder",
                                        "App info"}, (d, which) -> {
                                    if (which == 0) {
                                        closeFolder(true);
                                        handler.postDelayed(
                                                () -> launch(e, v), 90);
                                    } else if (which == 1) {
                                        List<Folder> list = folders();
                                        for (Folder f : list) {
                                            if (f.id.equals(folderId)) {
                                                f.pkgs.remove(e.key);
                                            }
                                        }
                                        saveFolders(list);
                                        refreshHome();
                                        closeFolder(false);
                                        openFolder(folderId);
                                    } else {
                                        startActivity(new Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.parse("package:" + e.pkg))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                                    }
                                }).show();
                        return true;
                    });
                    rowView.addView(cell, new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                }
                grid.addView(rowView);
            }
        }
        scroll.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        actLp.topMargin = dp(14);
        TextView add = folderActionChip("＋ Tambah",
                () -> chooseFolderApps(folderId));
        TextView rename = folderActionChip("Ganti nama",
                () -> renameFolderDialog(folderId));
        TextView delete = folderActionChip("Hapus",
                () -> deleteFolderDialog(folderId));
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        chipLp.rightMargin = dp(8);
        actions.addView(add, chipLp);
        LinearLayout.LayoutParams chipLp2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        chipLp2.rightMargin = dp(8);
        actions.addView(rename, chipLp2);
        actions.addView(delete, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(actions, actLp);

        int screenH = getResources().getDisplayMetrics().heightPixels;
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.min(dp(560), (int) (screenH * 0.74f)));
        cardLp.gravity = Gravity.CENTER;
        cardLp.leftMargin = dp(22);
        cardLp.rightMargin = dp(22);
        folderOverlay.addView(card, cardLp);
        rootView.addView(folderOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        folderOverlay.setAlpha(0f);
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        folderOverlay.animate().alpha(1f).setDuration(130).start();
        card.animate().scaleX(1f).scaleY(1f).setDuration(210)
                .setInterpolator(new PathInterpolator(0.05f, 0.7f, 0.1f, 1f))
                .start();
    }

    private void closeFolder(boolean animate) {
        if (!folderOpen) return;
        folderOpen = false;
        openFolderId = null;
        refreshWallpaperBlur();
        final FrameLayout overlay = folderOverlay;
        folderOverlay = null;
        if (overlay == null) return;
        if (!animate) {
            if (rootView != null) rootView.removeView(overlay);
            return;
        }
        overlay.animate().cancel();
        overlay.animate().alpha(0f).setDuration(140)
                .withEndAction(() -> {
                    if (rootView != null) rootView.removeView(overlay);
                }).start();
    }


    // ---------- v1.36: widget Android asli (AppWidgetHost) ----------
    private List<WidgetItem> widgetItems() {
        List<WidgetItem> out = new ArrayList<>();
        String raw = prefs.getString("appWidgets", "");
        if (raw == null || raw.isEmpty()) return out;
        Set<Integer> seen = new HashSet<>();
        for (String rec : raw.split(";", -1)) {
            String[] f = rec.split(":", -1);
            if (f.length != 6) continue;
            try {
                int id = Integer.parseInt(f[0]);
                int page = Integer.parseInt(f[1]);
                float x = Float.parseFloat(f[2]);
                float y = Float.parseFloat(f[3]);
                int w = Integer.parseInt(f[4]);
                int h = Integer.parseInt(f[5]);
                if (id <= 0 || !seen.add(id)
                        || Float.isNaN(x) || Float.isNaN(y)) continue;
                out.add(new WidgetItem(id,
                        Math.max(0, Math.min(1, page)),
                        Math.max(0f, Math.min(1000f, x)),
                        Math.max(0f, Math.min(1000f, y)),
                        Math.max(40, Math.min(600, w)),
                        Math.max(40, Math.min(600, h))));
            } catch (NumberFormatException ignored) { }
        }
        return out;
    }

    private void saveWidgetItems(List<WidgetItem> list) {
        StringBuilder sb = new StringBuilder();
        for (WidgetItem w : list) {
            if (sb.length() > 0) sb.append(';');
            sb.append(w.id).append(':').append(w.page).append(':')
                    .append(String.format(Locale.US, "%.1f:%.1f", w.x, w.y))
                    .append(':').append(w.wDp).append(':').append(w.hDp);
        }
        prefs.edit().putString("appWidgets", sb.toString()).apply();
    }

    private WidgetItem widgetById(int id) {
        for (WidgetItem w : widgetItems()) if (w.id == id) return w;
        return null;
    }

    private String widgetLabel(AppWidgetProviderInfo info) {
        if (info == null) return "Widget";
        try {
            String label = info.loadLabel(getPackageManager());
            if (label != null && !label.trim().isEmpty()) return label;
        } catch (Exception ignored) { }
        return info.provider == null ? "Widget"
                : info.provider.getShortClassName();
    }

    private String widgetAppLabel(String pkg) {
        try {
            return getPackageManager().getApplicationLabel(
                    getPackageManager().getApplicationInfo(pkg, 0))
                    .toString();
        } catch (Exception e) { return pkg; }
    }

    private String widgetItemLabel(WidgetItem item) {
        AppWidgetProviderInfo info = widgetManager == null ? null
                : widgetManager.getAppWidgetInfo(item.id);
        return info == null ? "Widget tidak tersedia"
                : widgetLabel(info);
    }

    /** Pending bind/configure disimpan supaya proses yang mati di
     *  tengah dialog sistem tidak kehilangan ID yang sudah dialokasi.
     *  Pending basi (>10 menit, hasil tidak akan datang lagi) dibersihkan. */
    private void savePendingWidget() {
        prefs.edit().putInt("pendingWidgetId", pendingWidgetId)
                .putInt("pendingWidgetPage", pendingWidgetPage)
                .putBoolean("pendingWidgetExisting", pendingWidgetExisting)
                .putLong("pendingWidgetAt", System.currentTimeMillis())
                .apply();
    }

    private void clearPendingWidget() {
        pendingWidgetId = 0;
        pendingWidgetExisting = false;
        prefs.edit().remove("pendingWidgetId")
                .remove("pendingWidgetPage")
                .remove("pendingWidgetExisting")
                .remove("pendingWidgetAt").apply();
    }

    private void restorePendingWidget() {
        int id = prefs.getInt("pendingWidgetId", 0);
        if (id <= 0) return;
        long at = prefs.getLong("pendingWidgetAt", 0L);
        if (System.currentTimeMillis() - at > 10 * 60 * 1000L) {
            // Pending konfigurasi ulang widget yang sudah terpasang
            // tidak boleh menghapus ID-nya: widget itu masih hidup
            // di beranda, hanya hasil konfigurasinya yang basi.
            boolean existing = prefs.getBoolean(
                    "pendingWidgetExisting", false)
                    || widgetById(id) != null;
            if (!existing) {
                try { widgetHost.deleteAppWidgetId(id); }
                catch (Exception ignored) { }
            }
            clearPendingWidget();
            return;
        }
        pendingWidgetId = id;
        pendingWidgetPage = Math.max(0, Math.min(1,
                prefs.getInt("pendingWidgetPage", 0)));
        pendingWidgetExisting =
                prefs.getBoolean("pendingWidgetExisting", false);
    }

    /** Pending lama yang ditimpa pending baru (user tekan Home di
     *  tengah bind/configure lalu menambah widget lain) harus
     *  dibuang ID-nya, bukan bocor jadi widget yatim di sistem.
     *  Widget yang sudah terpasang tidak pernah dihapus di sini. */
    private void discardPendingWidget() {
        int id = pendingWidgetId;
        boolean existing = pendingWidgetExisting;
        clearPendingWidget();
        if (id > 0 && !existing && widgetById(id) == null) {
            try { widgetHost.deleteAppWidgetId(id); }
            catch (Exception ignored) { }
            widgetViewCache.remove(id);
            widgetSizeCache.remove(id);
        }
    }

    /** Picker widget asli dari semua aplikasi terpasang, bisa dicari.
     *  Hanya kategori home screen; widget lockscreen tidak ditawarkan. */
    private void showWidgetPicker(int page) {
        if (lockDesktop()) { toastLocked(); return; }
        if (widgetManager == null) {
            toast("Widget tidak tersedia di ROM ini");
            return;
        }
        List<AppWidgetProviderInfo> all = new ArrayList<>();
        try {
            for (AppWidgetProviderInfo info
                    : widgetManager.getInstalledProviders()) {
                if ((info.widgetCategory
                        & AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
                        != 0) all.add(info);
            }
        } catch (Exception e) {
            Log.w("MoraLauncher", "getInstalledProviders gagal", e);
            toast("Daftar widget gagal dimuat");
            return;
        }
        // Label dihitung sekali: comparator yang memanggil
        // PackageManager tiap banding membuat picker lambat dibuka.
        java.util.Map<String, String> appLabels = new java.util.HashMap<>();
        java.util.Map<String, String> widgetLabels =
                new java.util.HashMap<>();
        for (AppWidgetProviderInfo info : all) {
            appLabels.put(info.provider.flattenToString(),
                    widgetAppLabel(info.provider.getPackageName()));
            widgetLabels.put(info.provider.flattenToString(),
                    widgetLabel(info));
        }
        Collections.sort(all, (a, b) -> {
            int c = appLabels.get(a.provider.flattenToString())
                    .compareToIgnoreCase(
                            appLabels.get(b.provider.flattenToString()));
            return c != 0 ? c : widgetLabels
                    .get(a.provider.flattenToString())
                    .compareToIgnoreCase(widgetLabels
                            .get(b.provider.flattenToString()));
        });
        java.util.Map<String, Drawable> widgetIcons =
                new java.util.HashMap<>();
        List<AppWidgetProviderInfo> shown = new ArrayList<>(all);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(10), dp(18), dp(6));
        TextView note = sText("Widget asli dari aplikasi terpasang ("
                + all.size() + "). Sistem bisa meminta izin bind "
                + "sekali saat widget ditambah.", 13,
                Color.argb(190, 220, 230, 228), false);
        box.addView(note);
        EditText search = new EditText(this);
        search.setHint("Cari widget…");
        search.setSingleLine(true);
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.topMargin = dp(8);
        box.addView(search, searchLp);
        TextView empty = sText("Tidak ada widget yang cocok.", 14,
                Color.argb(200, 220, 230, 228), false);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, dp(18), 0, dp(18));
        empty.setVisibility(all.isEmpty() ? View.VISIBLE : View.GONE);
        if (all.isEmpty()) {
            empty.setText("Tidak ada widget home screen terpasang "
                    + "di perangkat ini.");
        }
        box.addView(empty);
        android.widget.ListView list = new android.widget.ListView(this);
        list.setDividerHeight(1);
        BaseAdapter adapter = new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int i) { return shown.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View convert, ViewGroup parent) {
                LinearLayout row;
                ImageView icon;
                TextView title, sub;
                if (convert instanceof LinearLayout
                        && convert.getTag() instanceof Object[]) {
                    row = (LinearLayout) convert;
                    Object[] parts = (Object[]) convert.getTag();
                    icon = (ImageView) parts[0];
                    title = (TextView) parts[1];
                    sub = (TextView) parts[2];
                } else {
                    row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(4), dp(10), dp(4), dp(10));
                    icon = new ImageView(MainActivity.this);
                    row.addView(icon, new LinearLayout.LayoutParams(
                            dp(42), dp(42)));
                    LinearLayout texts = new LinearLayout(
                            MainActivity.this);
                    texts.setOrientation(LinearLayout.VERTICAL);
                    title = sText("", 16, Color.WHITE, false);
                    sub = sText("", 13,
                            Color.argb(190, 220, 230, 228), false);
                    texts.addView(title);
                    texts.addView(sub);
                    LinearLayout.LayoutParams tlp =
                            new LinearLayout.LayoutParams(0,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    1f);
                    tlp.leftMargin = dp(12);
                    row.addView(texts, tlp);
                    row.setTag(new Object[]{icon, title, sub});
                }
                // Rebind penuh: baris recycle tidak boleh menunjuk
                // widget sebelumnya.
                AppWidgetProviderInfo info = shown.get(i);
                String key = info.provider.flattenToString();
                title.setText(widgetLabels.get(key));
                sub.setText(appLabels.get(key)
                        + " · min " + info.minWidth + "×"
                        + info.minHeight + "dp");
                Drawable widgetIcon = widgetIcons.get(key);
                if (widgetIcon == null) {
                    try {
                        widgetIcon = info.loadIcon(MainActivity.this,
                                getResources().getDisplayMetrics()
                                        .densityDpi);
                    } catch (Exception e) {
                        widgetIcon = getDrawable(
                                android.R.drawable.sym_def_app_icon);
                    }
                    widgetIcons.put(key, widgetIcon);
                }
                icon.setImageDrawable(widgetIcon);
                row.setContentDescription(title.getText() + ", "
                        + sub.getText());
                return row;
            }
        };
        list.setAdapter(adapter);
        // Tinggi terbatas: daftar scroll di dalam dialog, tidak
        // mendorong search keluar layar.
        box.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(420)));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a,
                    int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b,
                    int c) {
                String q = s.toString().trim().toLowerCase(Locale.ROOT);
                shown.clear();
                for (AppWidgetProviderInfo info : all) {
                    String key = info.provider.flattenToString();
                    if (q.isEmpty()
                            || widgetLabels.get(key)
                                    .toLowerCase(Locale.ROOT).contains(q)
                            || appLabels.get(key)
                                    .toLowerCase(Locale.ROOT).contains(q)) {
                        shown.add(info);
                    }
                }
                empty.setVisibility(shown.isEmpty()
                        ? View.VISIBLE : View.GONE);
                adapter.notifyDataSetChanged();
            }
            public void afterTextChanged(Editable s) { }
        });
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Tambah widget Android · halaman " + (page + 1))
                .setView(box)
                .setNegativeButton("Batal", null)
                .create();
        list.setOnItemClickListener((parent, view, pos, id) -> {
            AppWidgetProviderInfo info = shown.get(pos);
            dialog.dismiss();
            startAddWidget(info, page);
        });
        dialog.show();
    }

    private void startAddWidget(AppWidgetProviderInfo info, int page) {
        if (lockDesktop()) { toastLocked(); return; }
        int id;
        try {
            id = widgetHost.allocateAppWidgetId();
        } catch (Exception e) {
            Log.w("MoraLauncher", "allocateAppWidgetId gagal", e);
            toast("Widget gagal ditambah");
            return;
        }
        discardPendingWidget();
        pendingWidgetId = id;
        pendingWidgetPage = page;
        pendingWidgetExisting = false;
        savePendingWidget();
        boolean bound = false;
        try {
            bound = widgetManager.bindAppWidgetIdIfAllowed(
                    id, info.provider);
        } catch (Exception e) {
            Log.w("MoraLauncher", "bindAppWidgetIdIfAllowed gagal", e);
        }
        if (bound) {
            configureOrFinishWidget();
            return;
        }
        // Belum boleh bind langsung: dialog izin sistem. Hasilnya
        // datang di onActivityResult (data bisa null, tetap sah).
        Intent bind = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND);
        bind.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        bind.putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER,
                info.provider);
        try {
            startActivityForResult(bind, REQ_WIDGET_BIND);
        } catch (Exception e) {
            Log.w("MoraLauncher", "dialog bind widget gagal dibuka", e);
            cancelPendingWidget("Izin widget tidak bisa diminta "
                    + "di ROM ini");
        }
    }

    private void configureOrFinishWidget() {
        AppWidgetProviderInfo info = pendingWidgetId <= 0 ? null
                : widgetManager.getAppWidgetInfo(pendingWidgetId);
        if (info == null) {
            cancelPendingWidget("Widget gagal ditambah");
            return;
        }
        if (info.configure != null) {
            Intent config = new Intent(
                    AppWidgetManager.ACTION_APPWIDGET_CONFIGURE);
            config.setComponent(info.configure);
            config.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                    pendingWidgetId);
            try {
                startActivityForResult(config, REQ_WIDGET_CONFIG);
                return;
            } catch (Exception e) {
                // Aktivitas konfigurasi hilang: widget tetap dipasang
                // dengan bawaan provider, bukan dibuang diam-diam.
                Log.w("MoraLauncher", "konfigurasi widget gagal "
                        + "dibuka, pasang bawaan", e);
            }
        }
        finishAddWidget(info);
    }

    private int[] defaultWidgetSizeDp(AppWidgetProviderInfo info) {
        int w = info.minWidth;
        int h = info.minHeight;
        if (Build.VERSION.SDK_INT >= 31) {
            if (info.targetCellWidth > 0) {
                w = Math.max(w, info.targetCellWidth * 72);
            }
            if (info.targetCellHeight > 0) {
                h = Math.max(h, info.targetCellHeight * 72);
            }
        }
        w = Math.max(72, Math.min(360, w));
        h = Math.max(56, Math.min(420, h));
        return new int[]{w, h};
    }

    private void finishAddWidget(AppWidgetProviderInfo info) {
        int id = pendingWidgetId;
        int page = pendingWidgetPage;
        if (id <= 0) return;
        if (widgetById(id) != null) { clearPendingWidget(); return; }
        int[] size = defaultWidgetSizeDp(info);
        float density = getResources().getDisplayMetrics().density;
        int canvasWDp = homeCanvas != null && homeCanvas.getWidth() > 0
                ? Math.round(homeCanvas.getWidth() / density) : 360;
        int canvasHDp = homeCanvas != null && homeCanvas.getHeight() > 0
                ? Math.round(homeCanvas.getHeight() / density) : 440;
        int wDp = Math.min(size[0], canvasWDp);
        int hDp = Math.min(size[1], canvasHDp);
        // Taruh di bawah baris ikon/folder dan widget halaman ini
        // sebisa mungkin; bila canvas penuh, di atas dan user geser.
        int iconItems = csvSet(pinnedKey(page)).size();
        for (Folder f : folders()) if (f.page == page) iconItems++;
        int rows = (iconItems + Math.max(1, cols()) - 1)
                / Math.max(1, cols());
        int yDp = rows * (showLabels() ? 106 : 90);
        for (WidgetItem w : widgetItems()) {
            if (w.page != page) continue;
            int bottom = Math.round(w.y / 1000f * canvasHDp) + w.hDp + 8;
            yDp = Math.max(yDp, bottom);
        }
        if (yDp + hDp > canvasHDp) yDp = Math.max(0, canvasHDp - hDp);
        float x = Math.max(0f, (canvasWDp - wDp) / 2f)
                / Math.max(1, canvasWDp) * 1000f;
        float y = yDp / (float) Math.max(1, canvasHDp) * 1000f;
        List<WidgetItem> list = widgetItems();
        list.add(new WidgetItem(id, page, x, y, wDp, hDp));
        saveWidgetItems(list);
        clearPendingWidget();
        if (settingsOpen) closeSettings();
        if (homePage != page) setHomePage(page, true);
        else rebuildHomeCanvas();
        toast("Widget " + widgetLabel(info) + " ditambah · "
                + "tekan lama untuk geser/atur");
    }

    private void cancelPendingWidget(String message) {
        int id = pendingWidgetId;
        boolean existing = pendingWidgetExisting;
        clearPendingWidget();
        if (id > 0 && !existing) {
            try { widgetHost.deleteAppWidgetId(id); }
            catch (Exception ignored) { }
            widgetViewCache.remove(id);
            widgetSizeCache.remove(id);
        }
        if (message != null) toast(message);
    }

    private void removeWidget(WidgetItem item) {
        if (pendingWidgetId == item.id) clearPendingWidget();
        List<WidgetItem> list = widgetItems();
        list.removeIf(w -> w.id == item.id);
        saveWidgetItems(list);
        try { widgetHost.deleteAppWidgetId(item.id); }
        catch (Exception ignored) { }
        widgetViewCache.remove(item.id);
        widgetSizeCache.remove(item.id);
        rebuildHomeCanvas();
        if (settingsOpen && "widgets".equals(settingsCategory)) {
            showSettingsCategory("widgets");
        }
        toast("Widget dihapus");
    }

    private void showWidgetMenu(WidgetItem item) {
        if (lockDesktop()) { toastLocked(); return; }
        AppWidgetProviderInfo info =
                widgetManager.getAppWidgetInfo(item.id);
        List<String> labels = new ArrayList<>();
        labels.add("Ubah ukuran (" + item.wDp + "×" + item.hDp + "dp)");
        labels.add("Pindah ke halaman " + (2 - item.page));
        if (info != null && info.configure != null) {
            labels.add("Konfigurasi widget");
        }
        labels.add("Hapus widget");
        new AlertDialog.Builder(this)
                .setTitle(widgetItemLabel(item)
                        + " · halaman " + (item.page + 1))
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    String pick = labels.get(which);
                    if (pick.startsWith("Ubah ukuran")) {
                        chooseWidgetSize(item, info);
                    } else if (pick.startsWith("Pindah")) {
                        List<WidgetItem> list = widgetItems();
                        for (WidgetItem w : list) {
                            if (w.id == item.id) w.page = 1 - w.page;
                        }
                        saveWidgetItems(list);
                        WidgetItem moved = widgetById(item.id);
                        if (moved != null && homePage != moved.page) {
                            setHomePage(moved.page, true);
                        } else rebuildHomeCanvas();
                        toast("Widget pindah halaman");
                    } else if (pick.startsWith("Konfigurasi")) {
                        discardPendingWidget();
                        pendingWidgetId = item.id;
                        pendingWidgetPage = item.page;
                        pendingWidgetExisting = true;
                        savePendingWidget();
                        Intent config = new Intent(AppWidgetManager
                                .ACTION_APPWIDGET_CONFIGURE);
                        config.setComponent(info.configure);
                        config.putExtra(
                                AppWidgetManager.EXTRA_APPWIDGET_ID,
                                item.id);
                        try {
                            startActivityForResult(config,
                                    REQ_WIDGET_CONFIG);
                        } catch (Exception e) {
                            cancelPendingWidget(
                                    "Konfigurasi widget tidak bisa dibuka");
                        }
                    } else {
                        new AlertDialog.Builder(this)
                                .setTitle("Hapus widget "
                                        + widgetItemLabel(item) + "?")
                                .setMessage("Widget lepas dari beranda. "
                                        + "Data di aplikasi asalnya "
                                        + "tidak dihapus.")
                                .setPositiveButton("Hapus",
                                        (dd, ww) -> removeWidget(item))
                                .setNegativeButton("Batal", null)
                                .show();
                    }
                })
                .show();
    }

    private void chooseWidgetSize(WidgetItem item,
            AppWidgetProviderInfo info) {
        if (info == null) {
            toast("Widget tidak tersedia, hanya bisa dihapus");
            return;
        }
        boolean canW = (info.resizeMode
                & AppWidgetProviderInfo.RESIZE_HORIZONTAL) != 0;
        boolean canH = (info.resizeMode
                & AppWidgetProviderInfo.RESIZE_VERTICAL) != 0;
        if (!canW && !canH) {
            toast("Widget ini tidak mendukung ubah ukuran");
            return;
        }
        int[][] presets = {{150, 72}, {150, 150}, {320, 72},
                {320, 150}, {320, 230}, {320, 310}, {230, 150}};
        List<int[]> options = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (int[] preset : presets) {
            // Dimensi yang tidak boleh di-resize tidak disentuh
            // sama sekali, termasuk oleh minWidth/minHeight.
            int w = canW ? Math.max(preset[0], info.minWidth)
                    : item.wDp;
            int h = canH ? Math.max(preset[1], info.minHeight)
                    : item.hDp;
            if (Build.VERSION.SDK_INT >= 31) {
                if (canW && info.minResizeWidth > 0) {
                    w = Math.max(w, info.minResizeWidth);
                }
                if (canH && info.minResizeHeight > 0) {
                    h = Math.max(h, info.minResizeHeight);
                }
                // Batas maksimum provider diterapkan terakhir supaya
                // hasil tidak pernah melanggarnya.
                if (canW && info.maxResizeWidth > 0) {
                    w = Math.min(w, info.maxResizeWidth);
                }
                if (canH && info.maxResizeHeight > 0) {
                    h = Math.min(h, info.maxResizeHeight);
                }
            }
            boolean dup = false;
            for (int[] o : options) {
                if (o[0] == w && o[1] == h) dup = true;
            }
            if (dup) continue;
            options.add(new int[]{w, h});
            labels.add(w + "×" + h + "dp"
                    + (w == item.wDp && h == item.hDp ? " · sekarang" : ""));
        }
        new AlertDialog.Builder(this)
                .setTitle("Ukuran widget " + widgetLabel(info))
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    int[] size = options.get(which);
                    List<WidgetItem> list = widgetItems();
                    for (WidgetItem w : list) {
                        if (w.id == item.id) {
                            w.wDp = size[0];
                            w.hDp = size[1];
                        }
                    }
                    saveWidgetItems(list);
                    widgetSizeCache.remove(item.id);
                    rebuildHomeCanvas();
                })
                .show();
    }

    /** Wrapper widget: ketuk diteruskan ke widget asli; tekan lama
     *  lalu geser memindah, tekan lama tanpa geser membuka menu.
     *  Sentuhan di widget tidak memicu swipe drawer/halaman, jadi
     *  widget yang bisa scroll tetap bekerja. */
    private class WidgetWrapper extends FrameLayout {
        WidgetItem item;
        private float downRawX, downRawY;
        private int startLeft, startTop;
        private boolean longFired = false;
        private boolean dragging = false;
        private final Runnable longRunnable = () -> {
            if (lockDesktop()) return;
            longFired = true;
            draggingWidget = true;
            performHapticFeedback(
                    android.view.HapticFeedbackConstants.LONG_PRESS);
            GradientDrawable outline = new GradientDrawable();
            outline.setColor(Color.TRANSPARENT);
            outline.setCornerRadius(dp(18));
            outline.setStroke(dp(2), accentColor());
            setForeground(outline);
            setElevation(dp(10));
            setScaleX(1.02f);
            setScaleY(1.02f);
        };

        WidgetWrapper(WidgetItem item) {
            super(MainActivity.this);
            this.item = item;
            setClipChildren(false);
            setClipToPadding(false);
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawX = ev.getRawX();
                    downRawY = ev.getRawY();
                    FrameLayout.LayoutParams lp =
                            (FrameLayout.LayoutParams) getLayoutParams();
                    startLeft = lp == null ? 0 : lp.leftMargin;
                    startTop = lp == null ? 0 : lp.topMargin;
                    longFired = false;
                    dragging = false;
                    handler.removeCallbacks(longRunnable);
                    if (!lockDesktop()) {
                        handler.postDelayed(longRunnable, 550);
                    }
                    return false;
                case MotionEvent.ACTION_MOVE:
                    float dist = (float) Math.hypot(
                            ev.getRawX() - downRawX,
                            ev.getRawY() - downRawY);
                    if (longFired) return true;
                    if (dist > dp(16)) {
                        handler.removeCallbacks(longRunnable);
                    }
                    return false;
                case MotionEvent.ACTION_POINTER_DOWN:
                    handler.removeCallbacks(longRunnable);
                    if (dragging) restorePosition();
                    longFired = false;
                    dragging = false;
                    draggingWidget = false;
                    clearDragVisual();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(longRunnable);
                    return longFired;
                default:
                    return false;
            }
        }

        private void restorePosition() {
            FrameLayout.LayoutParams lp =
                    (FrameLayout.LayoutParams) getLayoutParams();
            if (lp == null) return;
            lp.leftMargin = startLeft;
            lp.topMargin = startTop;
            setLayoutParams(lp);
        }

        private void clearDragVisual() {
            setForeground(null);
            setElevation(0f);
            setScaleX(1f);
            setScaleY(1f);
        }

        @Override protected void onDetachedFromWindow() {
            // Wrapper dilepas di tengah sentuhan (rebuild/ganti
            // halaman): runnable tekan lama jangan menembak di
            // view yatim dan mengunci draggingWidget selamanya.
            handler.removeCallbacks(longRunnable);
            if (longFired || dragging) {
                longFired = false;
                dragging = false;
                draggingWidget = false;
                clearDragVisual();
            }
            super.onDetachedFromWindow();
        }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    // Hanya sampai sini bila widget/placeholder tidak
                    // mengonsumsi DOWN (area non-klik). Konsumsi
                    // supaya MOVE/UP tetap datang dan tekan lama
                    // untuk menu/geser bekerja di seluruh permukaan.
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    if (!longFired) return false;
                    float dx = ev.getRawX() - downRawX;
                    float dy = ev.getRawY() - downRawY;
                    if (Math.hypot(dx, dy) > dp(8)) dragging = true;
                    FrameLayout.LayoutParams lp =
                            (FrameLayout.LayoutParams) getLayoutParams();
                    if (lp != null && homeCanvas != null) {
                        lp.leftMargin = Math.max(0, Math.min(
                                Math.round(startLeft + dx),
                                Math.max(0, homeCanvas.getWidth()
                                        - lp.width)));
                        lp.topMargin = Math.max(0, Math.min(
                                Math.round(startTop + dy),
                                Math.max(0, homeCanvas.getHeight()
                                        - lp.height)));
                        setLayoutParams(lp);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    handler.removeCallbacks(longRunnable);
                    boolean wasLong = longFired;
                    boolean wasDragging = dragging;
                    longFired = false;
                    dragging = false;
                    draggingWidget = false;
                    clearDragVisual();
                    if (!wasLong) return false;
                    if (wasDragging && homeCanvas != null
                            && homeCanvas.getWidth() > 0
                            && homeCanvas.getHeight() > 0) {
                        FrameLayout.LayoutParams lp =
                                (FrameLayout.LayoutParams) getLayoutParams();
                        List<WidgetItem> list = widgetItems();
                        for (WidgetItem w : list) {
                            if (w.id == item.id) {
                                w.x = lp.leftMargin * 1000f
                                        / homeCanvas.getWidth();
                                w.y = lp.topMargin * 1000f
                                        / homeCanvas.getHeight();
                                item = w;
                            }
                        }
                        saveWidgetItems(list);
                        rebuildHomeCanvas();
                    } else if (!wasDragging) {
                        WidgetItem fresh = widgetById(item.id);
                        if (fresh != null) showWidgetMenu(fresh);
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(longRunnable);
                    if (dragging) restorePosition();
                    longFired = false;
                    dragging = false;
                    draggingWidget = false;
                    clearDragVisual();
                    return true;
                default:
                    return longFired;
            }
        }
    }

    /** View widget untuk canvas. HostView di-cache per ID supaya
     *  rebuild canvas (badge, ganti halaman) tidak membuat ulang
     *  RemoteViews dan widget tidak flicker/kehilangan keadaan. */
    private View makeWidgetView(WidgetItem item, int wPx, int hPx) {
        WidgetWrapper wrapper = new WidgetWrapper(item);
        wrapper.setTag(item);
        wrapper.setContentDescription("Widget " + widgetItemLabel(item));
        AppWidgetProviderInfo info =
                widgetManager.getAppWidgetInfo(item.id);
        if (info == null) {
            // HostView lama dibuang (ID dipertahankan): bila aplikasi
            // dipasang lagi, view dibuat ulang dari provider baru,
            // bukan RemoteViews basi dari sebelum dicopot.
            widgetViewCache.remove(item.id);
            widgetSizeCache.remove(item.id);
            // Provider dicopot/nonaktif: keadaan jujur, bukan kosong
            // diam-diam. ID dipertahankan sampai user menghapus,
            // supaya widget kembali bila aplikasinya dipasang lagi.
            TextView placeholder = text("Widget tidak tersedia\n"
                    + "Aplikasi widget mungkin dicopot/nonaktif.\n"
                    + "Tekan lama untuk hapus.", 14,
                    Color.argb(225, 255, 255, 255), false);
            placeholder.setGravity(Gravity.CENTER);
            placeholder.setBackground(glass(90, 20));
            placeholder.setPadding(dp(16), dp(16), dp(16), dp(16));
            wrapper.addView(placeholder, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            return wrapper;
        }
        AppWidgetHostView hostView = widgetViewCache.get(item.id);
        if (hostView != null) {
            AppWidgetProviderInfo current = hostView.getAppWidgetInfo();
            if (current == null || current.provider == null
                    || !current.provider.equals(info.provider)) {
                // Provider di balik ID ini berubah (pasang ulang/
                // update): ikat ulang, jangan tampilkan yang lama.
                try {
                    hostView.setAppWidget(item.id, info);
                    widgetSizeCache.remove(item.id);
                } catch (Exception e) {
                    Log.w("MoraLauncher", "setAppWidget gagal", e);
                    widgetViewCache.remove(item.id);
                    hostView = null;
                }
            }
        }
        if (hostView == null) {
            try {
                hostView = widgetHost.createView(this, item.id, info);
                hostView.setAppWidget(item.id, info);
            } catch (Exception e) {
                // Provider rusak tidak boleh crash-loop launcher
                // tiap rebuild canvas: placeholder jujur saja.
                Log.w("MoraLauncher", "createView widget gagal", e);
                TextView failed = text("Widget gagal dimuat\n"
                        + "Tekan lama untuk hapus.", 14,
                        Color.argb(225, 255, 255, 255), false);
                failed.setGravity(Gravity.CENTER);
                failed.setBackground(glass(90, 20));
                failed.setPadding(dp(16), dp(16), dp(16), dp(16));
                wrapper.addView(failed, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
                return wrapper;
            }
            widgetViewCache.put(item.id, hostView);
        }
        if (hostView.getParent() instanceof ViewGroup) {
            ((ViewGroup) hostView.getParent()).removeView(hostView);
        }
        wrapper.addView(hostView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        float density = getResources().getDisplayMetrics().density;
        int wDp = Math.max(1, Math.round(wPx / density));
        int hDp = Math.max(1, Math.round(hPx / density));
        String sizeKey = wDp + "x" + hDp;
        if (!sizeKey.equals(widgetSizeCache.get(item.id))) {
            widgetSizeCache.put(item.id, sizeKey);
            try {
                Bundle options = new Bundle();
                options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,
                        wDp);
                options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,
                        wDp);
                options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,
                        hDp);
                options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
                        hDp);
                hostView.updateAppWidgetSize(options, wDp, hDp, wDp, hDp);
            } catch (Exception e) {
                Log.w("MoraLauncher", "updateAppWidgetSize gagal", e);
            }
        }
        return wrapper;
    }

    private boolean hitsWidget(MotionEvent ev) {
        if (homeCanvas == null) return false;
        int[] loc = new int[2];
        for (int i = 0; i < homeCanvas.getChildCount(); i++) {
            View child = homeCanvas.getChildAt(i);
            if (!(child.getTag() instanceof WidgetItem)) continue;
            child.getLocationOnScreen(loc);
            float x = ev.getRawX(), y = ev.getRawY();
            if (x >= loc[0] && x < loc[0] + child.getWidth()
                    && y >= loc[1] && y < loc[1] + child.getHeight()) {
                return true;
            }
        }
        return false;
    }

    private void rebuildHomeCanvas() {
        if (homeCanvas == null || draggingIcon || draggingWidget) return;
        if (widgetTouchActive) {
            // Rebuild (mis. badge notifikasi) di tengah sentuhan
            // widget melepas wrapper dari jari: ketuk hilang dan
            // tekan lama bisa nyangkut. Tunda sampai sentuhan lepas.
            if (!widgetRebuildDeferred) {
                widgetRebuildDeferred = true;
                handler.postDelayed(() -> {
                    widgetRebuildDeferred = false;
                    rebuildHomeCanvas();
                }, 800);
            }
            return;
        }
        if (homeCanvas.getWidth() == 0) {
            homeCanvas.post(this::rebuildHomeCanvas);
            return;
        }
        // Posisi lama per paket untuk animasi snap saat toggle.
        java.util.Map<String, int[]> oldPos = new java.util.HashMap<>();
        if (snapAnimate) {
            for (int i = 0; i < homeCanvas.getChildCount(); i++) {
                View child = homeCanvas.getChildAt(i);
                Object tag = child.getTag();
                if (tag instanceof Holder && ((Holder) tag).entry != null) {
                    FrameLayout.LayoutParams olp = (FrameLayout.LayoutParams)
                            child.getLayoutParams();
                    oldPos.put(((Holder) tag).entry.key,
                            new int[]{olp.leftMargin, olp.topMargin});
                }
            }
        }
        homeCanvas.removeAllViews();
        Set<String> hidden = csvSet("hidden");
        List<AppEntry> pinned = new ArrayList<>();
        for (AppEntry e : entriesFor(csvSet(pinnedKey(homePage)))) {
            if (!hidden.contains(e.key)) pinned.add(e);
        }
        List<Folder> pageFolders = new ArrayList<>();
        for (Folder f : folders()) {
            if (f.page == homePage) pageFolders.add(f);
        }
        List<WidgetItem> pageWidgets = new ArrayList<>();
        for (WidgetItem w : widgetItems()) {
            if (w.page == homePage) pageWidgets.add(w);
        }
        int totalItems = pinned.size() + pageFolders.size();
        if (totalItems == 0 && pageWidgets.isEmpty() && homePage == 1) {
            TextView empty = text("Halaman 2 kosong\n\n"
                    + "Tekan lama aplikasi lalu Pin ke halaman 2,\n"
                    + "atau tekan lama area kosong untuk folder/widget baru.\n\n"
                    + "Ketuk di sini untuk membuka daftar aplikasi.",
                    15, Color.argb(225, 255, 255, 255), false);
            empty.setGravity(Gravity.CENTER);
            empty.setBackground(glass(80, 24));
            empty.setPadding(dp(22), dp(24), dp(22), dp(24));
            empty.setOnClickListener(v -> openDrawer(false));
            FrameLayout.LayoutParams elp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.gravity = Gravity.CENTER;
            elp.leftMargin = dp(12);
            elp.rightMargin = dp(12);
            homeCanvas.addView(empty, elp);
            snapAnimate = false;
            return;
        }
        boolean free = freeDrag();
        java.util.Map<String, float[]> pos = free
                ? homePositions(homePage) : new java.util.HashMap<>();
        int canvasW = homeCanvas.getWidth();
        int canvasH = Math.max(homeCanvas.getHeight(), dp(200));
        int cellW = dp(78);
        int cellH = dp(showLabels() ? 94 : 78);
        int cols = Math.max(1, cols());
        // Grid simetris: tiap kolom sama lebar, sel di tengah
        // kolomnya, baris terakhir yang tidak penuh dipusatkan
        // sebagai grup. Margin kiri/kanan selalu sama (v1.21).
        int slotW = canvasW / cols;
        for (int i = 0; i < pinned.size(); i++) {
            AppEntry e = pinned.get(i);
            View cell = makeCell(e, true);
            float[] saved = pos.get(e.key);
            int x, y;
            if (saved != null) {
                x = Math.round(saved[0] / 1000f * canvasW);
                y = Math.round(saved[1] / 1000f * canvasH);
            } else {
                int col = i % cols;
                int row = i / cols;
                int rowItems = Math.min(cols, totalItems - row * cols);
                int rowStart = (canvasW - rowItems * slotW) / 2;
                x = rowStart + col * slotW + (slotW - cellW) / 2;
                y = row * (cellH + dp(12));
            }
            x = Math.max(0, Math.min(x, Math.max(0, canvasW - cellW)));
            y = Math.max(0, Math.min(y, Math.max(0, canvasH - cellH)));
            FrameLayout.LayoutParams lp =
                    new FrameLayout.LayoutParams(cellW, cellH);
            lp.leftMargin = x;
            lp.topMargin = y;
            // Nudge hanya mode bebas; mode grid harus tetap simetris.
            if (free) nudgeIfStacked(cell, lp);
            attachHomeDrag(cell, e);
            homeCanvas.addView(cell, lp);
            int[] old = oldPos.get(e.key);
            if (snapAnimate && old != null
                    && (old[0] != lp.leftMargin || old[1] != lp.topMargin)) {
                cell.setTranslationX(old[0] - lp.leftMargin);
                cell.setTranslationY(old[1] - lp.topMargin);
                cell.animate().translationX(0f).translationY(0f)
                        .setDuration(280)
                        .setInterpolator(new PathInterpolator(
                                0.05f, 0.7f, 0.1f, 1f))
                        .start();
            }
        }
        // Folder sesudah aplikasi di grid halaman ini.
        for (int fi = 0; fi < pageFolders.size(); fi++) {
            Folder folder = pageFolders.get(fi);
            int i = pinned.size() + fi;
            View cell = makeFolderCell(folder);
            float[] saved = pos.get("folder_" + folder.id);
            int x, y;
            if (saved != null) {
                x = Math.round(saved[0] / 1000f * canvasW);
                y = Math.round(saved[1] / 1000f * canvasH);
            } else {
                int col = i % cols;
                int row = i / cols;
                int rowItems = Math.min(cols, totalItems - row * cols);
                int rowStart = (canvasW - rowItems * slotW) / 2;
                x = rowStart + col * slotW + (slotW - cellW) / 2;
                y = row * (cellH + dp(12));
            }
            x = Math.max(0, Math.min(x, Math.max(0, canvasW - cellW)));
            y = Math.max(0, Math.min(y, Math.max(0, canvasH - cellH)));
            FrameLayout.LayoutParams lp =
                    new FrameLayout.LayoutParams(cellW, cellH);
            lp.leftMargin = x;
            lp.topMargin = y;
            if (free) nudgeIfStacked(cell, lp);
            homeCanvas.addView(cell, lp);
        }
        // Widget Android asli di atas ikon/folder supaya ketuknya
        // tidak tertutup; posisi bebas per halaman, di-clamp canvas.
        for (WidgetItem item : pageWidgets) {
            int wPx = Math.min(dp(item.wDp), canvasW);
            int hPx = Math.min(dp(item.hDp), canvasH);
            int x = Math.round(item.x / 1000f * canvasW);
            int y = Math.round(item.y / 1000f * canvasH);
            x = Math.max(0, Math.min(x, Math.max(0, canvasW - wPx)));
            y = Math.max(0, Math.min(y, Math.max(0, canvasH - hPx)));
            FrameLayout.LayoutParams lp =
                    new FrameLayout.LayoutParams(wPx, hPx);
            lp.leftMargin = x;
            lp.topMargin = y;
            homeCanvas.addView(makeWidgetView(item, wPx, hPx), lp);
        }
        snapAnimate = false;
    }

    /**
     * Ikon yang bertumpuk persis (drop tepat di ikon lain, posisi
     * tersimpan sama, atau pin melebihi kapasitas canvas sampai
     * ter-clamp ke titik yang sama) digeser ke offset bebas terdekat
     * supaya tetap bisa diketuk. Pencarian cincin grid sederhana.
     */
    private void nudgeIfStacked(View cell, FrameLayout.LayoutParams lp) {
        if (homeCanvas == null) return;
        int maxX = Math.max(0, homeCanvas.getWidth() - lp.width);
        int maxY = Math.max(0, homeCanvas.getHeight() - lp.height);
        if (!stackedAt(cell, lp.leftMargin, lp.topMargin)) return;
        int step = dp(18);
        for (int ring = 1; ring <= 12; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dy = -ring; dy <= ring; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != ring) continue;
                    int nx = lp.leftMargin + dx * step;
                    int ny = lp.topMargin + dy * step;
                    if (nx < 0 || ny < 0 || nx > maxX || ny > maxY) continue;
                    if (!stackedAt(cell, nx, ny)) {
                        lp.leftMargin = nx;
                        lp.topMargin = ny;
                        return;
                    }
                }
            }
        }
    }

    private boolean stackedAt(View self, int x, int y) {
        int threshold = dp(30);
        for (int i = 0; i < homeCanvas.getChildCount(); i++) {
            View other = homeCanvas.getChildAt(i);
            if (other == self) continue;
            FrameLayout.LayoutParams olp =
                    (FrameLayout.LayoutParams) other.getLayoutParams();
            if (Math.abs(olp.leftMargin - x) < threshold
                    && Math.abs(olp.topMargin - y) < threshold) return true;
        }
        return false;
    }

    /** Grid titik simetris yang muncul saat drag ikon (v1.22). */
    private class DragGridView extends View {
        private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        DragGridView(Context c) {
            super(c);
            dot.setColor(Color.argb(110, 255, 255, 255));
        }
        @Override protected void onDraw(Canvas canvas) {
            int cols = Math.max(1, cols());
            int slotW = getWidth() / cols;
            int cellH = dp(showLabels() ? 94 : 78);
            int rowH = cellH + dp(12);
            float r = dp(3);
            for (int row = 0; row * rowH < getHeight(); row++) {
                for (int col = 0; col < cols; col++) {
                    float cx = col * slotW + slotW / 2f;
                    float cy = row * rowH + dp(39);
                    canvas.drawCircle(cx, cy, r, dot);
                }
            }
        }
    }

    private TextView dragZone(String label) {
        TextView t = text(label, 14, Color.WHITE, true);
        t.setShadowLayer(0, 0, 0, 0);
        t.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(225, 43, 47, 49));
        bg.setCornerRadius(dp(999));
        bg.setStroke(dp(1), Color.argb(90, 255, 255, 255));
        t.setBackground(bg);
        t.setPadding(dp(14), dp(12), dp(14), dp(12));
        return t;
    }

    private void styleDragZone(TextView zone, boolean hot, boolean danger) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(hot ? (danger ? Color.rgb(198, 40, 40)
                : Color.rgb(0, 121, 107))
                : Color.argb(225, 43, 47, 49));
        bg.setCornerRadius(dp(999));
        bg.setStroke(dp(1), Color.argb(hot ? 200 : 90, 255, 255, 255));
        zone.setBackground(bg);
        zone.animate().scaleX(hot ? 1.08f : 1f).scaleY(hot ? 1.08f : 1f)
                .setDuration(130)
                .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                .start();
    }

    /** Overlay drag ala video: grid titik + zona Lepas/Copot di atas,
     *  masuk fade + slide, transform GPU saja (120fps). */
    private void showDragOverlay() {
        if (rootView == null || dragOverlay != null) return;
        dragHoverZone = 0;
        dragOverlay = new FrameLayout(this);
        dragOverlay.setAlpha(0f);
        if (homeCanvas != null) {
            int[] loc = new int[2];
            homeCanvas.getLocationOnScreen(loc);
            DragGridView grid = new DragGridView(this);
            FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(
                    homeCanvas.getWidth(), homeCanvas.getHeight());
            glp.leftMargin = loc[0];
            glp.topMargin = loc[1];
            dragOverlay.addView(grid, glp);
            for (int i = 0; i < homeCanvas.getChildCount(); i++) {
                View child = homeCanvas.getChildAt(i);
                if (child != dragView) child.animate().alpha(0.82f)
                        .setDuration(150).start();
            }
        }
        LinearLayout zones = new LinearLayout(this);
        zones.setOrientation(LinearLayout.HORIZONTAL);
        zones.setGravity(Gravity.CENTER);
        dragRemoveZone = dragZone("✕  Remove");
        dragUninstallZone = dragZone("🗑  Uninstall");
        LinearLayout.LayoutParams zlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        zlp.rightMargin = dp(10);
        zones.addView(dragRemoveZone, zlp);
        zones.addView(dragUninstallZone, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        FrameLayout.LayoutParams zonesLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        zonesLp.leftMargin = dp(18);
        zonesLp.rightMargin = dp(18);
        zonesLp.topMargin = statusInset + dp(14);
        dragOverlay.addView(zones, zonesLp);
        zones.setTranslationY(-dp(18));
        zones.animate().translationY(0f).setDuration(220)
                .setInterpolator(new android.view.animation
                        .OvershootInterpolator(1.05f)).start();
        rootView.addView(dragOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        dragOverlay.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        dragOverlay.animate().alpha(1f).setDuration(160).start();
    }

    private void hideDragOverlay() {
        if (homeCanvas != null) {
            for (int i = 0; i < homeCanvas.getChildCount(); i++) {
                homeCanvas.getChildAt(i).animate().alpha(1f)
                        .setDuration(150).start();
            }
        }
        final FrameLayout overlay = dragOverlay;
        dragOverlay = null;
        dragRemoveZone = null;
        dragUninstallZone = null;
        dragHoverZone = 0;
        if (overlay == null) return;
        overlay.animate().cancel();
        overlay.animate().alpha(0f).setDuration(140)
                .withEndAction(() -> {
                    if (rootView != null) rootView.removeView(overlay);
                }).start();
    }

    private boolean zoneHit(TextView zone, float rawX, float rawY) {
        if (zone == null) return false;
        int[] loc = new int[2];
        zone.getLocationOnScreen(loc);
        // Pad kecil saja: gap antar-zona 10dp, pad 10dp membuat
        // celah tengah kena dua zona dan Copot menang (v1.23).
        int pad = dp(4);
        return rawX >= loc[0] - pad && rawX <= loc[0] + zone.getWidth() + pad
                && rawY >= loc[1] - pad
                && rawY <= loc[1] + zone.getHeight() + pad;
    }

    private void updateDragHover(float rawX, float rawY, View cell) {
        int zone = zoneHit(dragUninstallZone, rawX, rawY) ? 2
                : zoneHit(dragRemoveZone, rawX, rawY) ? 1 : 0;
        if (zone == dragHoverZone) return;
        dragHoverZone = zone;
        if (dragRemoveZone != null)
            styleDragZone(dragRemoveZone, zone == 1, false);
        if (dragUninstallZone != null)
            styleDragZone(dragUninstallZone, zone == 2, true);
        if (zone != 0) cell.performHapticFeedback(
                android.view.HapticFeedbackConstants.CLOCK_TICK);
    }

    /** Magnet grid ringan: dekat titik grid simetris, ikon menempel. */
    private int magnetSnap(int value, int canvasSize, int cellSize,
                           boolean horizontal) {
        int cols = Math.max(1, cols());
        // Slot vertikal ikut tinggi baris grid: label mati baris
        // 90dp, bukan 106dp, supaya magnet sejajar titik grid.
        int slot = horizontal ? canvasSize / cols
                : dp(showLabels() ? 106 : 90);
        if (slot <= 0) return value;
        int best = value;
        int bestDist = dp(18);
        for (int i = 0; i < (horizontal ? cols : 12); i++) {
            int target = horizontal
                    ? i * slot + (slot - cellSize) / 2
                    : i * slot;
            int dist = Math.abs(target - value);
            if (dist < bestDist) { bestDist = dist; best = target; }
        }
        // Sel lebih lebar dari slot (5-6 kolom): target tepi bisa
        // negatif/melebihi canvas. Jepit supaya ikon tidak keluar
        // canvas dan tidak lompat setelah restart (rebuild clamp).
        return Math.max(0, Math.min(best,
                Math.max(0, canvasSize - cellSize)));
    }

    /** Tekan lama ikon beranda = drag bebas; lepas tanpa geser = menu.
     *  Posisi bebas mati: tekan lama tetap membuka menu aplikasi. */
    private void attachHomeDrag(View cell, AppEntry e) {
        final int dragPage = homePage;
        final float[] downRaw = new float[2];
        final boolean[] dragStarted = {false};
        final boolean[] longPressed = {false};
        final boolean[] swallowUp = {false};
        final int[] origMargin = new int[2];
        // Batalkan drag dengan aman: ikon balik ke posisi awal,
        // overlay hilang, UP berikutnya ditelan (bukan launch/menu).
        final Runnable cancelDrag = () -> {
            if (!dragStarted[0]) return;
            dragStarted[0] = false;
            swallowUp[0] = true;
            draggingIcon = false;
            dragView = null;
            dragEntry = null;
            dragCancelAction = null;
            hideDragOverlay();
            FrameLayout.LayoutParams lp =
                    (FrameLayout.LayoutParams) cell.getLayoutParams();
            lp.leftMargin = origMargin[0];
            lp.topMargin = origMargin[1];
            cell.setLayoutParams(lp);
            cell.setElevation(0f);
            cell.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(170)
                    .setInterpolator(new PathInterpolator(
                            0.05f, 0.7f, 0.1f, 1f))
                    .withEndAction(() -> cell.setLayerType(
                            View.LAYER_TYPE_NONE, null))
                    .start();
        };
        final Runnable startDrag = () -> {
            // Sel sudah dilepas rebuild / drag lain aktif: jangan
            // mulai drag di view yatim, overlay bisa nyangkut.
            if (cell.getParent() == null || draggingIcon) return;
            longPressed[0] = true;
            if (lockDesktop() || !pref("freePos", true)) {
                cell.performHapticFeedback(
                        android.view.HapticFeedbackConstants.LONG_PRESS);
                return;
            }
            dragStarted[0] = true;
            draggingIcon = true;
            dragView = cell;
            dragEntry = e;
            dragCancelAction = cancelDrag;
            cell.bringToFront();
            cell.setElevation(dp(12));
            cell.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            cell.animate().scaleX(1.15f).scaleY(1.15f).setDuration(170)
                    .setInterpolator(new android.view.animation
                            .OvershootInterpolator(1.6f)).start();
            showDragOverlay();
            cell.performHapticFeedback(
                    android.view.HapticFeedbackConstants.LONG_PRESS);
            if (homeCanvas != null && homeCanvas.getParent() != null) {
                homeCanvas.getParent().requestDisallowInterceptTouchEvent(true);
            }
        };
        cell.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    // Jari kedua di ikon lain saat drag aktif: abaikan,
                    // jangan jadwalkan drag kedua yang menimpa state.
                    if (draggingIcon) return true;
                    downRaw[0] = ev.getRawX();
                    downRaw[1] = ev.getRawY();
                    dragStarted[0] = false;
                    longPressed[0] = false;
                    swallowUp[0] = false;
                    FrameLayout.LayoutParams lp0 =
                            (FrameLayout.LayoutParams) cell.getLayoutParams();
                    origMargin[0] = lp0.leftMargin;
                    origMargin[1] = lp0.topMargin;
                    dragOffX = ev.getRawX() - lp0.leftMargin;
                    dragOffY = ev.getRawY() - lp0.topMargin;
                    handler.postDelayed(startDrag, 420);
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_POINTER_UP:
                    // Jari kedua menyentuh / jari utama lepas duluan:
                    // akhiri drag, jangan stuck (overlay + gesture mati).
                    if (swallowUp[0]) { swallowUp[0] = false; return true; }
                    if (dragStarted[0]) cancelDrag.run();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float moved = Math.max(Math.abs(ev.getRawX() - downRaw[0]),
                            Math.abs(ev.getRawY() - downRaw[1]));
                    if (!dragStarted[0] && moved > dp(10)) {
                        handler.removeCallbacks(startDrag);
                    }
                    if (dragStarted[0] && homeCanvas != null) {
                        FrameLayout.LayoutParams lp =
                                (FrameLayout.LayoutParams) cell.getLayoutParams();
                        int maxX = Math.max(0, homeCanvas.getWidth() - lp.width);
                        int maxY = Math.max(0, homeCanvas.getHeight() - lp.height);
                        int nx = Math.max(0, Math.min(maxX,
                                Math.round(ev.getRawX() - dragOffX)));
                        int ny = Math.max(0, Math.min(maxY,
                                Math.round(ev.getRawY() - dragOffY)));
                        lp.leftMargin = magnetSnap(nx,
                                homeCanvas.getWidth(), lp.width, true);
                        lp.topMargin = magnetSnap(ny,
                                homeCanvas.getHeight(), lp.height, false);
                        cell.setLayoutParams(lp);
                        updateDragHover(ev.getRawX(), ev.getRawY(), cell);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(startDrag);
                    if (swallowUp[0]) { swallowUp[0] = false; return true; }
                    float totalMoved = Math.max(
                            Math.abs(ev.getRawX() - downRaw[0]),
                            Math.abs(ev.getRawY() - downRaw[1]));
                    if (dragStarted[0]) {
                        // Zona diputuskan dari posisi lepas jari, bukan
                        // hover MOVE terakhir: flick keluar lalu lepas
                        // tidak boleh memicu Lepas/Copot (v1.23).
                        int dropZone = ev.getActionMasked()
                                != MotionEvent.ACTION_UP ? 0
                                : zoneHit(dragUninstallZone,
                                        ev.getRawX(), ev.getRawY()) ? 2
                                : zoneHit(dragRemoveZone,
                                        ev.getRawX(), ev.getRawY()) ? 1 : 0;
                        draggingIcon = false;
                        dragView = null;
                        dragEntry = null;
                        dragCancelAction = null;
                        hideDragOverlay();
                        cell.setElevation(0f);
                        cell.animate().scaleX(1f).scaleY(1f)
                                .setDuration(170)
                                .setInterpolator(new PathInterpolator(
                                        0.05f, 0.7f, 0.1f, 1f))
                                .withEndAction(() -> cell.setLayerType(
                                        View.LAYER_TYPE_NONE, null))
                                .start();
                        if (dropZone == 1) {
                            // Drop ke zona Remove: unpin + Undo ala video.
                            float[] oldPos = homePositions(dragPage).get(e.key);
                            Set<String> pinned = csvSet(pinnedKey(dragPage));
                            pinned.remove(e.key);
                            putCsv(pinnedKey(dragPage), pinned);
                            showUndoRemove(e, oldPos, dragPage);
                            cell.animate().alpha(0f).scaleX(0.6f)
                                    .scaleY(0.6f).setDuration(180)
                                    .withEndAction(this::refreshHome)
                                    .start();
                            // Snackbar Undo menggantikan toast.
                        } else if (dropZone == 2) {
                            // Drop ke zona Copot: uninstall sistem.
                            // Ikon dikembalikan dulu: kalau user batal
                            // di dialog sistem, ikon tidak tertinggal
                            // di tepi atas canvas (v1.23).
                            FrameLayout.LayoutParams lp =
                                    (FrameLayout.LayoutParams)
                                            cell.getLayoutParams();
                            lp.leftMargin = origMargin[0];
                            lp.topMargin = origMargin[1];
                            cell.setLayoutParams(lp);
                            try {
                                startActivity(new Intent(
                                        Intent.ACTION_DELETE,
                                        Uri.parse("package:" + e.pkg))
                                        .addFlags(Intent
                                                .FLAG_ACTIVITY_NEW_TASK));
                            } catch (Exception ex) {
                                toast("Tidak bisa mencopot " + e.label);
                            }
                        } else {
                            FrameLayout.LayoutParams lp =
                                    (FrameLayout.LayoutParams)
                                            cell.getLayoutParams();
                            if (totalMoved >= dp(12)) {
                                nudgeIfStacked(cell, lp);
                                cell.setLayoutParams(lp);
                            }
                            if (homeCanvas != null
                                    && homeCanvas.getWidth() > 0
                                    && homeCanvas.getHeight() > 0) {
                                saveHomePosition(dragPage, e.key,
                                        lp.leftMargin * 1000f
                                                / homeCanvas.getWidth(),
                                        lp.topMargin * 1000f
                                                / homeCanvas.getHeight());
                            }
                            if (totalMoved < dp(12)
                                    && ev.getActionMasked()
                                            == MotionEvent.ACTION_UP) {
                                showAppMenu(e, cell);
                            }
                        }
                    } else if (ev.getActionMasked() == MotionEvent.ACTION_UP
                            && totalMoved < dp(12)) {
                        AppEntry cur = cell instanceof IconCellView
                                ? ((IconCellView) cell).entry : e;
                        if (cur != null) {
                            if (longPressed[0]) showAppMenu(cur, cell);
                            else launch(cur, cell);
                        }
                    }
                    return true;
                default:
                    return true;
            }
        });
        cell.setOnClickListener(null);
        cell.setOnLongClickListener(null);
    }

    // ---------- Gestur khusus ----------
    private void performGestureAction(String action) {
        if (action == null) action = "none";
        switch (action) {
            case "sleep": doubleTapSleep(); break;
            case "drawer": openDrawer(false); break;
            case "search": openDrawer(true); break;
            case "notifications": expandNotifications(); break;
            case "settings": openSettings(); break;
            case "stats": openStats(); break;
            case "hidden": showHidden(); break;
            default: break;
        }
    }

    private String gestureActionLabel(String action) {
        if (action == null) return "Tidak ada";
        switch (action) {
            case "sleep": return "Tidur";
            case "drawer": return "App drawer";
            case "search": return "Pencarian aplikasi";
            case "notifications": return "Panel notifikasi";
            case "settings": return "Pengaturan launcher";
            case "stats": return "Statistik";
            case "hidden": return "Aplikasi tersembunyi";
            default: return "Tidak ada";
        }
    }

    private void chooseGestureAction(String title, String key, String def) {
        String[] actions = {"none", "sleep", "drawer", "search",
                "notifications", "settings", "stats", "hidden"};
        String[] labels = new String[actions.length];
        String current = prefs.getString(key, def);
        for (int i = 0; i < actions.length; i++) {
            labels[i] = gestureActionLabel(actions[i])
                    + (actions[i].equals(current) ? "  ✓" : "");
        }
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(labels, (d, which) -> {
                    prefs.edit().putString(key, actions[which]).apply();
                    showSettingsCategory("gestures");
                }).show();
    }

    // ---------- Pencarian pintar ----------
    private String normalizeSearch(String s) {
        String nativeNorm = NativeCore.normalize(s);
        if (nativeNorm != null) return nativeNorm;
        String n = java.text.Normalizer.normalize(s == null ? "" : s,
                java.text.Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).trim();
    }

    private boolean isSubsequence(String q, String target) {
        int i = 0;
        for (int j = 0; j < target.length() && i < q.length(); j++) {
            if (target.charAt(j) == q.charAt(i)) i++;
        }
        return i == q.length();
    }

    private int searchScore(AppEntry e, String q,
                            java.util.Map<String, Integer> counts,
                            Set<String> pinned, Set<String> dock) {
        int nativeScore = NativeCore.searchScore(e.label, e.pkg, q,
                counts.getOrDefault(e.key, 0),
                pinned.contains(e.key), dock.contains(e.key));
        if (nativeScore != Integer.MIN_VALUE) return nativeScore;
        String label = normalizeSearch(e.label);
        String pkg = normalizeSearch(e.pkg);
        String compact = label.replaceAll("[^a-z0-9]", "");
        int score = -1;
        if (label.equals(q)) score = 1000;
        else if (label.startsWith(q)) score = 900;
        else {
            for (String word : label.split("[^a-z0-9]+")) {
                if (word.startsWith(q)) { score = Math.max(score, 800); break; }
            }
            StringBuilder initials = new StringBuilder();
            for (String word : label.split("[^a-z0-9]+")) {
                if (!word.isEmpty()) initials.append(word.charAt(0));
            }
            if (initials.toString().startsWith(q)) score = Math.max(score, 750);
            if (label.contains(q)) score = Math.max(score, 650);
            if (compact.contains(q.replace(" ", ""))) score = Math.max(score, 600);
            if (q.length() >= 2 && isSubsequence(q.replace(" ", ""), compact)) {
                score = Math.max(score, 450);
            }
            if (pkg.contains(q)) score = Math.max(score, 350);
        }
        // Alias yang sering diketik.
        String[][] aliases = {
                {"wa", "whatsapp"}, {"ig", "instagram"}, {"tt", "tiktok"},
                {"yt", "youtube"}, {"fb", "facebook"}, {"tele", "telegram"},
                {"tele", "nagram"}, {"x", "twitter"}, {"browser", "fennec"},
                {"kamera", "camera"}, {"pengaturan", "settings"},
                {"galeri", "gallery"}, {"musik", "music"},
                {"file", "files"}, {"jam", "clock"}, {"kalender", "calendar"}};
        for (String[] a : aliases) {
            if (q.equals(a[0]) && (label.contains(a[1]) || pkg.contains(a[1]))) {
                score = Math.max(score, 850);
            }
        }
        if (score < 0) return -1;
        score += Math.min(60, counts.getOrDefault(e.key, 0) * 4);
        if (pinned.contains(e.key)) score += 25;
        if (dock.contains(e.key)) score += 20;
        return score;
    }

    /** Baris saran drawer: aplikasi tersering dulu, lalu pin/dock. */
    private void refreshSuggestions() {
        if (suggestionsRow == null) return;
        suggestionsRow.removeAllViews();
        Set<String> hidden = csvSet("hidden");
        List<AppEntry> picks = new ArrayList<>();
        Set<String> used = new HashSet<>();
        List<AppEntry> pool = new ArrayList<>(
                entriesFor(new LinkedHashSet<>(frequentKeys(8))));
        pool.addAll(entriesFor(csvSet("pinned")));
        pool.addAll(entriesFor(csvSet("pinned2")));
        pool.addAll(entriesFor(csvSet("dock")));
        pool.addAll(allApps);
        for (AppEntry e : pool) {
            if (hidden.contains(e.key) || !used.add(e.key)) continue;
            picks.add(e);
            if (picks.size() >= 4) break;
        }
        for (AppEntry e : picks) {
            suggestionsRow.addView(makeIconCell(e, drawerIconDp()),
                    new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
    }

    /**
     * Dock efektif: mulai dari pin manual, lalu aplikasi tersering
     * (min. 2x dibuka) yang belum di dock menggantikan ikon dock
     * paling jarang dipakai, hanya bila hitungannya benar-benar
     * lebih tinggi (tidak churn saat seri). Pin manual di prefs
     * tidak ditimpa, jadi mematikan dock otomatis mengembalikan
     * dock manual persis seperti semula.
     */
    private List<String> effectiveDockPkgs() {
        int dockMax = prefs.getInt("dockMax", 4);
        Set<String> hidden = csvSet("hidden");
        Set<String> installed = new HashSet<>();
        for (AppEntry e : allApps) installed.add(e.key);
        List<String> dock = new ArrayList<>();
        for (String pkg : csvSet("dock")) {
            boolean present = installed.contains(pkg)
                    || (pkg.indexOf('/') < 0 && entriesFor(
                            new LinkedHashSet<>(Arrays.asList(pkg)))
                            .size() == 1);
            if (present && !hidden.contains(pkg)
                    && !dock.contains(pkg)) dock.add(pkg);
            if (dock.size() >= dockMax) break;
        }
        if (!pref("dockAuto", true)) return dock;
        java.util.Map<String, Integer> counts = launchCounts();
        for (String cand : frequentKeys(8)) {
            if (dock.contains(cand) || hidden.contains(cand)
                    || !installed.contains(cand)) continue;
            int candCount = counts.getOrDefault(cand, 0);
            if (dock.size() < dockMax) {
                dock.add(cand);
                continue;
            }
            int leastIdx = -1;
            int leastCount = Integer.MAX_VALUE;
            for (int i = 0; i < dock.size(); i++) {
                int c = counts.getOrDefault(dock.get(i), 0);
                if (c <= leastCount) {
                    leastCount = c;
                    leastIdx = i;
                }
            }
            if (leastIdx >= 0 && candCount > leastCount) {
                dock.set(leastIdx, cand);
            }
        }
        return dock;
    }

    private void refreshDock() {
        dockRow.removeAllViews();
        List<AppEntry> dock = entriesFor(
                new LinkedHashSet<>(effectiveDockPkgs()));
        for (AppEntry e : dock) {
            dockRow.addView(makeCell(e, false, 0, true),
                    new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
    }

    private void refreshAdapters() {
        if (drawerAdapter != null) drawerAdapter.notifyDataSetChanged();
        refreshHome();
    }

    /** Update badge/ring saja, tanpa rebuild dock/saran (120fps). */
    private void refreshBadges() {
        if (drawerOpen) {
            // Invalidate sel terlihat saja: notifyDataSetChanged saat
            // scroll drawer = rebind semua sel = jank.
            if (drawerGrid != null) {
                for (int i = 0; i < drawerGrid.getChildCount(); i++) {
                    View child = drawerGrid.getChildAt(i);
                    if (child instanceof IconCellView) {
                        IconCellView ic = (IconCellView) child;
                        if (ic.entry != null) {
                            ic.badgeCount = badgeCountFor(ic.entry.pkg);
                        }
                    }
                    child.invalidate();
                }
            }
        } else {
            rebuildHomeCanvas();
        }
        rebindDockInPlace();
        if (suggestionsRow != null) {
            for (int i = 0; i < suggestionsRow.getChildCount(); i++) {
                suggestionsRow.getChildAt(i).invalidate();
            }
        }
    }

    private void rebindDockInPlace() {
        if (dockRow == null) return;
        for (int i = 0; i < dockRow.getChildCount(); i++) {
            View cell = dockRow.getChildAt(i);
            Object tag = cell.getTag();
            if (tag instanceof Holder && ((Holder) tag).entry != null) {
                bindCell(cell, ((Holder) tag).entry, false, 0);
            }
        }
    }

    private void applyFilter() {
        if (!filterDirty && drawerAdapter != null) return;
        filterDirty = false;
        String q = normalizeSearch(searchBox == null ? ""
                : searchBox.getText().toString());
        Set<String> hidden = csvSet("hidden");
        filtered.clear();
        if (q.isEmpty()) {
            int tab = pref("drawerTabs", true) ? drawerTab : 0;
            java.util.Map<String, Integer> counts = launchCounts();
            for (AppEntry e : allApps) {
                if (hidden.contains(e.key)) continue;
                if (tab == 1) {
                    if (counts.getOrDefault(e.key, 0) > 0) filtered.add(e);
                } else if (tab == 0 || drawerCategory(e) == tab) {
                    filtered.add(e);
                }
            }
            if (tab >= 1) {
                // Urutan pintar ala Smart Launcher: yang sering
                // dipakai naik dulu di dalam kategori.
                Collections.sort(filtered, (a, b) -> {
                    int byCount = counts.getOrDefault(b.key, 0)
                            - counts.getOrDefault(a.key, 0);
                    return byCount != 0 ? byCount
                            : a.label.compareToIgnoreCase(b.label);
                });
            }
        } else if (pref("smartSearch", true)) {
            // Pencarian pintar: awalan kata, inisial, fuzzy subsequence,
            // alias (wa/ig/tt/yt), lalu aplikasi tersering/pin naik.
            java.util.Map<String, Integer> counts = launchCounts();
            Set<String> pinned = csvSet("pinned");
            pinned.addAll(csvSet("pinned2"));
            Set<String> dock = csvSet("dock");
            List<AppEntry> scored = new ArrayList<>();
            java.util.Map<String, Integer> scores = new java.util.HashMap<>();
            for (AppEntry e : allApps) {
                if (hidden.contains(e.key)) continue;
                int score = searchScore(e, q, counts, pinned, dock);
                if (score >= 0) {
                    scored.add(e);
                    scores.put(e.key, score);
                }
            }
            Collections.sort(scored, (a, b) -> {
                int byScore = scores.getOrDefault(b.key, 0)
                        - scores.getOrDefault(a.key, 0);
                return byScore != 0 ? byScore
                        : a.label.compareToIgnoreCase(b.label);
            });
            filtered.addAll(scored);
        } else {
            for (AppEntry e : allApps) {
                if (hidden.contains(e.key)) continue;
                if (normalizeSearch(e.label).contains(q)
                        || normalizeSearch(e.pkg).contains(q)) filtered.add(e);
            }
        }
        if (drawerAdapter != null) drawerAdapter.notifyDataSetChanged();
        updateDrawerGridHeight();
        if (suggestionsRow != null) {
            boolean searching = !q.isEmpty();
            boolean tabAll = !pref("drawerTabs", true) || drawerTab == 0;
            suggestionsRow.setVisibility(!searching && tabAll
                    && pref("suggestions", true)
                    ? View.VISIBLE : View.GONE);
            allAppsLabel.setVisibility(searching ? View.GONE : View.VISIBLE);
            if (!searching) {
                allAppsLabel.setText(tabAll ? "All apps"
                        : drawerTabName(drawerTab) + " · "
                                + filtered.size() + " aplikasi");
            }
        }
        if (drawerTabsScroll != null) {
            drawerTabsScroll.setVisibility(q.isEmpty()
                    && pref("drawerTabs", true)
                    ? View.VISIBLE : View.GONE);
        }
        if (emptySearchLabel != null) {
            boolean empty = filtered.isEmpty()
                    && (!q.isEmpty() || drawerTab != 0);
            emptySearchLabel.setVisibility(empty ? View.VISIBLE : View.GONE);
            if (empty) {
                emptySearchLabel.setText(!q.isEmpty()
                        ? "Tidak ada aplikasi untuk \"" + q + "\""
                        : drawerTab == 1
                                ? "Belum ada aplikasi yang sering dipakai"
                                : "Tidak ada aplikasi di tab "
                                        + drawerTabName(drawerTab));
            }
        }
        updateWebSuggestions();
    }

    // ---------- Drawer search: web suggestions + keyboard ----------
    private void showKeyboard() {
        if (searchBox == null) return;
        searchBox.requestFocus();
        handler.postDelayed(() -> {
            InputMethodManager imm = (InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null && drawerOpen) {
                imm.showSoftInput(searchBox, InputMethodManager.SHOW_IMPLICIT);
            }
        }, pref("drawerAnim", true) ? 180 : 0);
    }

    private boolean searchActive() {
        return searchBox != null && (searchBox.hasFocus()
                || !searchBox.getText().toString().trim().isEmpty());
    }

    /** Batalkan pencarian: keyboard turun, query bersih, drawer tetap terbuka. */
    private void cancelSearch() {
        hideKeyboard();
        if (searchBox != null && !searchBox.getText().toString().isEmpty()) {
            searchBox.setText("");
        }
        filterDirty = true;
        applyFilter();
        if (drawerScroll != null) drawerScroll.scrollTo(0, 0);
    }

    private void hideKeyboard() {
        handler.removeCallbacks(suggestRunnable);
        suggestToken++;
        handler.removeCallbacks(localSearchRunnable);
        localSearchToken++;
        if (localSearchBox != null) {
            localSearchBox.setVisibility(View.GONE);
            localSearchBox.removeAllViews();
        }
        if (searchBox == null) return;
        InputMethodManager imm = (InputMethodManager)
                getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(searchBox.getWindowToken(), 0);
        }
        searchBox.clearFocus();
    }

    private String searchQueryUrl(String q) {
        String base = prefs.getString("searchUrl", "https://duckduckgo.com/");
        String enc = Uri.encode(q);
        if (base.contains("google")) return "https://www.google.com/search?q=" + enc;
        if (base.contains("bing")) return "https://www.bing.com/search?q=" + enc;
        return "https://duckduckgo.com/?q=" + enc;
    }

    private void openWebQuery(String q) {
        String fennec = "org.mozilla.fennec_fdroid";
        Intent[] tries = new Intent[3];
        tries[0] = new Intent(Intent.ACTION_WEB_SEARCH);
        tries[0].setPackage(fennec);
        tries[0].putExtra(android.app.SearchManager.QUERY, q);
        tries[1] = new Intent(Intent.ACTION_VIEW, Uri.parse(searchQueryUrl(q)));
        tries[1].setPackage(fennec);
        tries[2] = new Intent(Intent.ACTION_VIEW, Uri.parse(searchQueryUrl(q)));
        for (Intent intent : tries) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                hideKeyboard();
                closeDrawer();
                return;
            } catch (Exception ignored) { }
        }
        Toast.makeText(this, "Tidak bisa membuka pencarian web",
                Toast.LENGTH_SHORT).show();
    }

    private View suggestionRow(String label, boolean exact) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(11), dp(14), dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(120, 10, 30, 36));
        bg.setCornerRadius(dp(16));
        row.setBackground(bg);
        TextView icon = text(exact ? "⌕" : "↗", 17,
                Color.rgb(143, 216, 232), true);
        icon.setShadowLayer(0, 0, 0, 0);
        row.addView(icon, new LinearLayout.LayoutParams(dp(30),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView t = text(label, 15, Color.WHITE, exact);
        t.setShadowLayer(0, 0, 0, 0);
        t.setMaxLines(1);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private void renderSuggestions(String query, List<String> suggestions) {
        if (webSuggestBox == null) return;
        webSuggestBox.removeAllViews();
        if (query.isEmpty() || !drawerOpen) {
            webSuggestBox.setVisibility(View.GONE);
            return;
        }
        webSuggestBox.setVisibility(View.VISIBLE);
        View exact = suggestionRow("Cari \"" + query + "\" di web", true);
        exact.setOnClickListener(v -> openWebQuery(query));
        webSuggestBox.addView(exact, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        int shown = 0;
        for (String sug : suggestions) {
            if (sug == null || sug.equalsIgnoreCase(query) || shown >= 4) continue;
            final String term = sug;
            View row = suggestionRow(term, false);
            row.setOnClickListener(v -> openWebQuery(term));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(6);
            webSuggestBox.addView(row, lp);
            shown++;
        }
    }

    private void updateWebSuggestions() {
        if (webSuggestBox == null || searchBox == null) return;
        String q = searchBox.getText().toString().trim();
        handler.removeCallbacks(suggestRunnable);
        suggestToken++;
        if (q.isEmpty() || !drawerOpen) {
            webSuggestBox.setVisibility(View.GONE);
            webSuggestBox.removeAllViews();
            handler.removeCallbacks(localSearchRunnable);
            localSearchToken++;
            if (localSearchBox != null) {
                localSearchBox.setVisibility(View.GONE);
                localSearchBox.removeAllViews();
            }
            return;
        }
        // Baris "cari di web" langsung tampil; saran menyusul dari jaringan.
        renderSuggestions(q, Collections.emptyList());
        updateLocalSearch(q);
        if (pref("webSuggestions", true) && q.length() >= 2) {
            handler.postDelayed(suggestRunnable, 250);
        }
    }


    // ---------- Pencarian kontak + file (v1.28) ----------
    private boolean hasPerm(String perm) {
        return checkSelfPermission(perm)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestSearchPerms(boolean contacts) {
        if (contacts) {
            requestPermissions(
                    new String[]{Manifest.permission.READ_CONTACTS}, 1281);
        } else {
            requestPermissions(new String[]{
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_AUDIO}, 1282);
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions,
                grantResults);
        if (requestCode == 1281 || requestCode == 1282) {
            filterDirty = true;
            applyFilter();
        }
        if (requestCode == 1331) {
            if (hasPerm(Manifest.permission.ACCESS_COARSE_LOCATION)) {
                refreshWeather(true);
            } else {
                toast("Cuaca butuh izin lokasi kasar");
                refreshGlanceNow();
            }
            if (settingsOpen && "glance".equals(settingsCategory)) {
                showSettingsCategory("glance");
            }
        }
    }

    private void updateLocalSearch(String q) {
        handler.removeCallbacks(localSearchRunnable);
        localSearchToken++;
        if (localSearchBox == null) return;
        boolean wantContacts = pref("searchContacts", true);
        boolean wantFiles = pref("searchFiles", true);
        if (q.length() < 2 || (!wantContacts && !wantFiles
                && smartSearchResult(q) == null)) {
            localSearchBox.setVisibility(View.GONE);
            localSearchBox.removeAllViews();
            return;
        }
        renderLocalSearch(q, null, null);
        handler.postDelayed(localSearchRunnable, 250);
    }

    private View localRow(String glyph, String title, String subtitle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(120, 10, 30, 36));
        bg.setCornerRadius(dp(16));
        row.setBackground(bg);
        TextView icon = text(glyph, 16, Color.rgb(143, 216, 232), true);
        icon.setShadowLayer(0, 0, 0, 0);
        icon.setGravity(Gravity.CENTER);
        row.addView(icon, new LinearLayout.LayoutParams(dp(30),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = text(title, 15, Color.WHITE, false);
        t.setShadowLayer(0, 0, 0, 0);
        t.setMaxLines(1);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView st = text(subtitle, 12,
                    Color.argb(180, 220, 240, 242), false);
            st.setShadowLayer(0, 0, 0, 0);
            st.setMaxLines(1);
            st.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(st);
        }
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = dp(6);
        row.addView(texts, textsLp);
        return row;
    }

    private void addLocalRow(View row) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        if (localSearchBox.getChildCount() > 0) lp.topMargin = dp(6);
        localSearchBox.addView(row, lp);
    }

    /** contacts/files null = masih memuat / belum izin. */
    private void renderLocalSearch(String q,
            List<String[]> contacts, List<String[]> files) {
        if (localSearchBox == null) return;
        localSearchBox.removeAllViews();
        boolean any = false;
        String smart = smartSearchResult(q);
        if (smart != null) {
            View row = localRow("=", smart,
                    "Smart Search · ketuk untuk menyalin hasil");
            row.setOnClickListener(v -> {
                android.content.ClipboardManager cm =
                        (android.content.ClipboardManager)
                                getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(android.content.ClipData
                            .newPlainText("Mora Smart Search", smart));
                    toast("Hasil disalin: " + smart);
                }
            });
            addLocalRow(row);
            any = true;
        }
        if (pref("searchContacts", true)) {
            if (!hasPerm(Manifest.permission.READ_CONTACTS)) {
                View row = localRow("◎", "Izinkan kontak",
                        "Supaya kontak ikut muncul di pencarian");
                row.setOnClickListener(v -> requestSearchPerms(true));
                addLocalRow(row);
                any = true;
            } else if (contacts != null) {
                for (String[] c : contacts) {
                    final String id = c[0];
                    View row = localRow("◎", c[1], c[2]);
                    row.setOnClickListener(v -> {
                        try {
                            Uri uri = ContentUris.withAppendedId(
                                    ContactsContract.Contacts.CONTENT_URI,
                                    Long.parseLong(id));
                            startActivity(new Intent(Intent.ACTION_VIEW, uri)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                            hideKeyboard();
                            closeDrawer();
                        } catch (Exception ex) {
                            toast("Tidak bisa membuka kontak");
                        }
                    });
                    addLocalRow(row);
                    any = true;
                }
            }
        }
        if (pref("searchFiles", true)) {
            boolean mediaOk = hasPerm(Manifest.permission.READ_MEDIA_IMAGES)
                    || hasPerm(Manifest.permission.READ_MEDIA_VIDEO)
                    || hasPerm(Manifest.permission.READ_MEDIA_AUDIO);
            if (!mediaOk) {
                View row = localRow("▤", "Izinkan file",
                        "Supaya foto, video, audio & unduhan ikut dicari");
                row.setOnClickListener(v -> requestSearchPerms(false));
                addLocalRow(row);
                any = true;
            } else if (files != null) {
                for (String[] f : files) {
                    final String uriStr = f[0];
                    final String mime = f[3];
                    View row = localRow("▤", f[1], f[2]);
                    row.setOnClickListener(v -> {
                        try {
                            Intent intent = new Intent(Intent.ACTION_VIEW);
                            intent.setDataAndType(Uri.parse(uriStr),
                                    mime == null || mime.isEmpty()
                                            ? "*/*" : mime);
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                    | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            startActivity(intent);
                            hideKeyboard();
                            closeDrawer();
                        } catch (Exception ex) {
                            toast("Tidak ada aplikasi untuk file ini");
                        }
                    });
                    addLocalRow(row);
                    any = true;
                }
            }
        }
        localSearchBox.setVisibility(any ? View.VISIBLE : View.GONE);
    }

    private static String likeArg(String q) {
        return "%" + q.replace("\\", "\\\\").replace("%", "\\%")
                .replace("_", "\\_") + "%";
    }

    private void fetchLocalSearch() {
        final String q = searchBox == null ? ""
                : searchBox.getText().toString().trim();
        if (q.length() < 2 || !drawerOpen) return;
        final int token = ++localSearchToken;
        searchExecutor.execute(() -> {
            List<String[]> contacts = new ArrayList<>();
            List<String[]> files = new ArrayList<>();
            if (pref("searchContacts", true)
                    && hasPerm(Manifest.permission.READ_CONTACTS)) {
                Uri phoneUri = ContactsContract.CommonDataKinds.Phone
                        .CONTENT_URI.buildUpon().appendQueryParameter(
                                ContactsContract.LIMIT_PARAM_KEY, "20")
                        .build();
                try (Cursor cur = getContentResolver().query(
                        phoneUri,
                        new String[]{
                                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                                ContactsContract.CommonDataKinds.Phone.NUMBER},
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                                + " LIKE ? ESCAPE '\\'",
                        new String[]{likeArg(q)},
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                                + " ASC")) {
                    Set<String> seen = new HashSet<>();
                    while (cur != null && cur.moveToNext()
                            && contacts.size() < 5) {
                        String id = cur.getString(0);
                        if (id == null || !seen.add(id)) continue;
                        contacts.add(new String[]{id,
                                cur.getString(1), cur.getString(2)});
                    }
                } catch (Exception ignored) { }
            }
            if (pref("searchFiles", true)) {
                Uri[] collections = {
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI};
                String[] kinds = {"Foto", "Video", "Audio", "Unduhan"};
                Set<String> seenFiles = new HashSet<>();
                for (int i = 0; i < collections.length
                        && files.size() < 6; i++) {
                    // LIMIT di sortOrder ditolak MediaProvider Android 11+
                    // ("Invalid token LIMIT", targetSdk 34) dan dulu
                    // tertelan catch, jadi hasil file selalu kosong.
                    android.os.Bundle args = new android.os.Bundle();
                    args.putString(
                            android.content.ContentResolver
                                    .QUERY_ARG_SQL_SELECTION,
                            MediaStore.MediaColumns.DISPLAY_NAME
                                    + " LIKE ? ESCAPE '\\'");
                    args.putStringArray(
                            android.content.ContentResolver
                                    .QUERY_ARG_SQL_SELECTION_ARGS,
                            new String[]{likeArg(q)});
                    args.putStringArray(
                            android.content.ContentResolver
                                    .QUERY_ARG_SORT_COLUMNS,
                            new String[]{MediaStore.MediaColumns
                                    .DATE_MODIFIED});
                    args.putInt(android.content.ContentResolver
                                    .QUERY_ARG_SORT_DIRECTION,
                            android.content.ContentResolver
                                    .QUERY_SORT_DIRECTION_DESCENDING);
                    args.putInt(android.content.ContentResolver
                            .QUERY_ARG_LIMIT, 6);
                    try (Cursor cur = getContentResolver().query(
                            collections[i],
                            new String[]{MediaStore.MediaColumns._ID,
                                    MediaStore.MediaColumns.DISPLAY_NAME,
                                    MediaStore.MediaColumns.SIZE,
                                    MediaStore.MediaColumns.MIME_TYPE},
                            args, null)) {
                        while (cur != null && cur.moveToNext()
                                && files.size() < 6) {
                            long size = cur.getLong(2);
                            if (!seenFiles.add(cur.getString(1)
                                    + "|" + size)) continue;
                            String sub = kinds[i] + " · "
                                    + (size >= 1048576
                                            ? String.format(Locale.US,
                                                    "%.1f MB", size / 1048576f)
                                            : Math.max(1, size / 1024) + " KB");
                            files.add(new String[]{
                                    ContentUris.withAppendedId(
                                            collections[i],
                                            cur.getLong(0)).toString(),
                                    cur.getString(1), sub, cur.getString(3)});
                        }
                    } catch (Exception ignored) { }
                }
            }
            handler.post(() -> {
                if (token == localSearchToken && drawerOpen
                        && q.equals(searchBox.getText().toString().trim())) {
                    renderLocalSearch(q, contacts, files);
                }
            });
        });
    }

    private void fetchWebSuggestions() {
        final String q = searchBox == null ? ""
                : searchBox.getText().toString().trim();
        if (q.length() < 2 || !drawerOpen) return;
        final int token = ++suggestToken;
        iconExecutor.execute(() -> {
            List<String> out = new ArrayList<>();
            try {
                java.net.URL url = new java.net.URL(
                        "https://duckduckgo.com/ac/?type=list&q=" + Uri.encode(q));
                java.net.HttpURLConnection conn =
                        (java.net.HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(2500);
                conn.setReadTimeout(2500);
                conn.setRequestProperty("User-Agent", "MoraLauncher/1.8");
                StringBuilder sb = new StringBuilder();
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(conn.getInputStream(),
                                java.nio.charset.StandardCharsets.UTF_8))) {
                    char[] buf = new char[2048];
                    int n;
                    while ((n = reader.read(buf)) > 0) sb.append(buf, 0, n);
                }
                org.json.JSONArray root = new org.json.JSONArray(sb.toString());
                if (root.length() > 1) {
                    org.json.JSONArray arr = root.getJSONArray(1);
                    for (int i = 0; i < arr.length() && out.size() < 5; i++) {
                        out.add(arr.optString(i));
                    }
                }
            } catch (Exception ignored) { }
            handler.post(() -> {
                if (token == suggestToken && drawerOpen
                        && q.equals(searchBox.getText().toString().trim())) {
                    renderSuggestions(q, out);
                }
            });
        });
    }

    /**
     * Semua ikon dinormalkan jadi bitmap lingkaran penuh yang sama:
     * adaptive icon, ikon kotak, dan ikon transparan semua tampil bulat
     * konsisten seperti Lawnchair. Ukuran tetap 168px, cukup tajam untuk
     * ikon 72dp di panel sweet2 dan murah di GPU.
     */
    private Bitmap makeCircular(Drawable d) {
        int size = 168;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        Path clip = new Path();
        clip.addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW);
        canvas.clipPath(clip);
        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setColor(Color.rgb(40, 56, 60));
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, bgPaint);
        if (d != null) {
            int iw = Math.max(1, d.getIntrinsicWidth());
            int ih = Math.max(1, d.getIntrinsicHeight());
            float scale = Math.max((float) size / iw, (float) size / ih);
            int w = Math.round(iw * scale);
            int h = Math.round(ih * scale);
            int left = (size - w) / 2;
            int top = (size - h) / 2;
            d.setBounds(left, top, left + w, top + h);
            d.draw(canvas);
        }
        return bmp;
    }

    private boolean monoIcons() { return pref("monoIcons", true); }

    private String iconThemeLabel() {
        String pack = iconPackPkg();
        if (!pack.isEmpty()) return "Tema ikon: " + iconPackLabel(pack);
        return monoIcons() ? "Tema ikon: Mono GrapheneOS" : "Tema ikon: Asli";
    }

    /** Terapkan tema ikon sekarang juga di semua permukaan. */
    private void applyIconTheme() {
        iconGen++;
        iconCache.evictAll();
        placeholderIcon = null;
        synchronized (pendingIcons) { pendingIcons.clear(); }
        rebuildHomeCanvas();
        if (drawerAdapter != null) drawerAdapter.notifyDataSetChanged();
        refreshHome(); // dock + saran + ikon Fennec
    }

    private void setMonoIcons(boolean on) {
        if (monoIcons() == on && iconPackPkg().isEmpty()) return;
        setIconThemeChoice(on, "");
    }


    // ---------- v1.35: gabungan konsep Lawnchair + Nova Pro ----------
    // Bentuk ikon (Lawnchair icon shape), tab kategori drawer +
    // kunci desktop + gaya badge + gestur cubit/dua jari (Nova).
    // Konsep saja: tidak ada kode Lawnchair/Nova yang disalin.

    private static final String[] DRAWER_TABS = {
            "Semua", "Sering", "Sosial", "Media", "Game", "Sistem",
            "Lainnya"};

    private String drawerTabName(int tab) {
        return DRAWER_TABS[Math.max(0, Math.min(DRAWER_TABS.length - 1, tab))];
    }

    private void buildDrawerTabs() {
        if (drawerTabsRow == null) return;
        drawerTabsRow.removeAllViews();
        // v1.38: hitung semua tab dalam satu pass. Sebelumnya loop
        // per tab mem-parse csvSet + launchCounts 7x dan memindai
        // semua aplikasi 7x tiap refreshHome di sweet2.
        int[] tabCounts = new int[DRAWER_TABS.length];
        if (!allApps.isEmpty()) {
            Set<String> hidden = csvSet("hidden");
            java.util.Map<String, Integer> counts = launchCounts();
            for (AppEntry e : allApps) {
                if (hidden.contains(e.key)) continue;
                tabCounts[0]++;
                if (counts.getOrDefault(e.key, 0) > 0) tabCounts[1]++;
                int cat = drawerCategory(e);
                if (cat >= 2 && cat < tabCounts.length) tabCounts[cat]++;
            }
        }
        for (int i = 0; i < DRAWER_TABS.length; i++) {
            final int tab = i;
            int count = tabCounts[i];
            TextView chip = text(DRAWER_TABS[i]
                    + (allApps.isEmpty() ? "" : " " + count),
                    14, Color.WHITE, tab == drawerTab);
            chip.setShadowLayer(0, 0, 0, 0);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(16), dp(9), dp(16), dp(9));
            chip.setMinHeight(dp(44));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(999));
            bg.setColor(tab == drawerTab ? accentColor()
                    : Color.argb(48, 255, 255, 255));
            chip.setBackground(bg);
            chip.setContentDescription("Tab drawer " + DRAWER_TABS[i]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            chip.setOnClickListener(v -> {
                if (drawerTab == tab) return;
                drawerTab = tab;
                buildDrawerTabs();
                filterDirty = true;
                applyFilter();
                if (drawerScroll != null) drawerScroll.scrollTo(0, 0);
            });
            drawerTabsRow.addView(chip, lp);
        }
    }

    private static boolean hasAny(String hay, String... needles) {
        for (String n : needles) if (hay.contains(n)) return true;
        return false;
    }

    /** Kategori tab drawer: ApplicationInfo.category dulu, lalu
     *  kata kunci paket/label, aplikasi sistem, sisanya Lainnya. */
    private int drawerCategory(AppEntry e) {
        // v1.38: kategori di-cache per entri; pkg/label tidak
        // berubah selama entri hidup, jadi tidak perlu concat +
        // lowercase + puluhan hasAny tiap refresh/search.
        if (e.drawerCat >= 0) return e.drawerCat;
        int cat = computeDrawerCategory(e);
        e.drawerCat = cat;
        return cat;
    }

    private int computeDrawerCategory(AppEntry e) {
        String hay = (e.pkg + " " + e.label).toLowerCase(Locale.ROOT);
        if (e.category == 0 || hasAny(hay, "game", "chess", "pokedaisy",
                "sgame", "tencent.ig", "roblox", "minecraft", "genshin",
                "pubg", "mobilelegends", "freefire", "com.fct.")) return 4;
        if (e.category == 4 || hasAny(hay, "whatsapp", "telegram",
                "nagram", "instagram", "facebook", "katana", "twitter",
                "discord", "signal", "messenger", "trill", "tiktok",
                "reddit", "snapchat", "wechat", "com.tencent.mm",
                "fedilab", "mastodon", "threads", "line.android")) return 2;
        if (e.category == 1 || e.category == 2 || e.category == 3
                || e.category == 5 || hasAny(hay, "youtube", "newpipe",
                "spotify", "music", "camera", "aperture", "gallery",
                "photos", "aves", "video", "player", "netflix", "twitch",
                "vlc", "podcast", "audio", "equalizer", "maxmpz")) return 3;
        if (e.system) return 5;
        return 6;
    }


    private void buildCategoryBubbles() {
        if (categoryBubblesRow == null || categoryBubblesScroll == null) {
            return;
        }
        boolean show = pref("smartBubbles", false) && !allApps.isEmpty();
        categoryBubblesScroll.setVisibility(show ? View.VISIBLE : View.GONE);
        categoryBubblesRow.removeAllViews();
        if (!show) return;
        Set<String> hidden = csvSet("hidden");
        String[] glyphs = {"", "", "◐", "▸", "✦", "⚙", "▦"};
        // v1.38: satu pass untuk semua kategori (sebelumnya 5x).
        int[] catCounts = new int[DRAWER_TABS.length];
        for (AppEntry e : allApps) {
            if (hidden.contains(e.key)) continue;
            int cat = drawerCategory(e);
            if (cat >= 2 && cat < catCounts.length) catCounts[cat]++;
        }
        for (int tab = 2; tab <= 6; tab++) {
            int count = catCounts[tab];
            if (count == 0) continue;
            final int target = tab;
            TextView chip = text(glyphs[tab] + " " + DRAWER_TABS[tab]
                    + " " + count, 14, Color.WHITE, false);
            chip.setShadowLayer(0, 0, 0, 0);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(16), dp(9), dp(16), dp(9));
            chip.setMinHeight(dp(44));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(999));
            bg.setColor(Color.argb(90, 10, 30, 36));
            bg.setStroke(dp(1), accentColor());
            chip.setBackground(bg);
            chip.setContentDescription("Kategori " + DRAWER_TABS[tab]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            chip.setOnClickListener(v -> {
                drawerTab = target;
                buildDrawerTabs();
                filterDirty = true;
                openDrawer(false);
            });
            categoryBubblesRow.addView(chip, lp);
        }
    }

    // Smart Search ala Smart Launcher: kalkulator + konverter
    // satuan langsung di pencarian drawer, ketuk hasil untuk salin.
    private String smartSearchResult(String raw) {
        if (!pref("smartCalc", true) || raw == null) return null;
        String q = raw.trim().toLowerCase(Locale.ROOT);
        if (q.length() < 3) return null;
        String converted = convertUnits(q);
        if (converted != null) return converted;
        if (!q.matches("[0-9+\\-*/x×÷%^()., ]+")) return null;
        if (!q.matches(".*[0-9].*") || !q.matches(".*[+\\-*/x×÷%^].*")) {
            return null;
        }
        try {
            String expr = q.replace(',', '.').replace('×', '*')
                    .replace('÷', '/').replace('x', '*').replace(" ", "");
            int[] pos = {0};
            double value = parseExpr(expr, pos);
            if (pos[0] != expr.length() || Double.isNaN(value)
                    || Double.isInfinite(value)) return null;
            return formatSmartNumber(value);
        } catch (Exception e) {
            return null;
        }
    }

    private static String formatSmartNumber(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9 && Math.abs(v) < 1e15) {
            return String.format(Locale.US, "%,.0f", v).replace(',', '.');
        }
        String out = String.format(Locale.US, "%.6f", v);
        out = out.replaceAll("0+$", "").replaceAll("\\.$", "");
        return out.replace('.', ',');
    }

    private double parseExpr(String s, int[] pos) {
        double v = parseTerm(s, pos);
        while (pos[0] < s.length()
                && (s.charAt(pos[0]) == '+' || s.charAt(pos[0]) == '-')) {
            char op = s.charAt(pos[0]++);
            double rhs = parseTerm(s, pos);
            v = op == '+' ? v + rhs : v - rhs;
        }
        return v;
    }

    private double parseTerm(String s, int[] pos) {
        double v = parseFactor(s, pos);
        while (pos[0] < s.length()
                && (s.charAt(pos[0]) == '*' || s.charAt(pos[0]) == '/')) {
            char op = s.charAt(pos[0]++);
            double rhs = parseFactor(s, pos);
            v = op == '*' ? v * rhs : v / rhs;
        }
        return v;
    }

    private double parseFactor(String s, int[] pos) {
        double v = parsePrimary(s, pos);
        if (pos[0] < s.length() && s.charAt(pos[0]) == '^') {
            pos[0]++;
            v = Math.pow(v, parseFactor(s, pos));
        }
        return v;
    }

    private double parsePrimary(String s, int[] pos) {
        if (pos[0] >= s.length()) throw new IllegalArgumentException();
        char c = s.charAt(pos[0]);
        double v;
        if (c == '(') {
            pos[0]++;
            v = parseExpr(s, pos);
            if (pos[0] >= s.length() || s.charAt(pos[0]) != ')') {
                throw new IllegalArgumentException();
            }
            pos[0]++;
        } else if (c == '-') {
            pos[0]++;
            v = -parsePrimary(s, pos);
        } else if (c == '+') {
            pos[0]++;
            v = parsePrimary(s, pos);
        } else {
            int start = pos[0];
            while (pos[0] < s.length()
                    && (Character.isDigit(s.charAt(pos[0]))
                            || s.charAt(pos[0]) == '.')) pos[0]++;
            if (start == pos[0]) throw new IllegalArgumentException();
            v = Double.parseDouble(s.substring(start, pos[0]));
        }
        if (pos[0] < s.length() && s.charAt(pos[0]) == '%') {
            pos[0]++;
            v /= 100.0;
        }
        return v;
    }

    private String convertUnits(String q) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "^(-?[0-9]+(?:[.,][0-9]+)?)\\s*([a-z°/]+)\\s*"
                        + "(?:ke|to|->|=)\\s*([a-z°/]+)$").matcher(q);
        if (!m.matches()) return null;
        double value = Double.parseDouble(m.group(1).replace(',', '.'));
        String from = m.group(2), to = m.group(3);
        // Suhu khusus (bukan skala linear sederhana).
        if (isTempUnit(from) && isTempUnit(to)) {
            double celsius = from.startsWith("f") ? (value - 32) * 5.0 / 9.0
                    : from.startsWith("k") ? value - 273.15 : value;
            double out = to.startsWith("f") ? celsius * 9.0 / 5.0 + 32
                    : to.startsWith("k") ? celsius + 273.15 : celsius;
            return formatSmartNumber(out) + " " + to;
        }
        java.util.Map<String, Double> units = new java.util.HashMap<>();
        // Panjang (meter), berat (gram), data (byte), kecepatan (km/jam)
        units.put("mm", 0.001); units.put("cm", 0.01);
        units.put("m", 1.0); units.put("km", 1000.0);
        units.put("inci", 0.0254); units.put("inch", 0.0254);
        units.put("in", 0.0254); units.put("kaki", 0.3048);
        units.put("ft", 0.3048); units.put("yard", 0.9144);
        units.put("mil", 1609.344); units.put("mi", 1609.344);
        units.put("mg", 0.001); units.put("g", 1.0);
        units.put("kg", 1000.0); units.put("ton", 1_000_000.0);
        units.put("pon", 453.592); units.put("lb", 453.592);
        units.put("ons", 100.0);
        units.put("b", 1.0); units.put("kb", 1024.0);
        units.put("mb", 1024.0 * 1024); units.put("gb", 1024.0 * 1024 * 1024);
        units.put("tb", 1024.0 * 1024 * 1024 * 1024);
        units.put("kmh", 1.0); units.put("mph", 1.609344);
        Double f = units.get(from), t = units.get(to);
        if (f == null || t == null) return null;
        // Hanya konversi dalam jenis yang sama (panjang/berat/
        // data/kecepatan); meter ke kg ditolak, bukan hasil ngawur.
        if (!unitGroup(from).equals(unitGroup(to))) return null;
        return formatSmartNumber(value * f / t) + " " + to;
    }

    private static String unitGroup(String u) {
        switch (u) {
            case "mm": case "cm": case "m": case "km": case "inci":
            case "inch": case "in": case "kaki": case "ft":
            case "yard": case "mil": case "mi":
                return "panjang";
            case "mg": case "g": case "kg": case "ton": case "pon":
            case "lb": case "ons":
                return "berat";
            case "b": case "kb": case "mb": case "gb": case "tb":
                return "data";
            case "kmh": case "mph":
                return "kecepatan";
            default:
                return "?";
        }
    }

    private static boolean isTempUnit(String u) {
        return u.equals("c") || u.equals("°c") || u.equals("f")
                || u.equals("°f") || u.equals("k");
    }

    private boolean lockDesktop() { return pref("lockDesktop", false); }

    private void toastLocked() {
        toast("Desktop terkunci · buka di menu tekan lama / Settings");
    }

    /** 0 angka, 1 titik saja, 2 mati (toggle dots tetap master). */
    private int badgeStyle() {
        return Math.max(0, Math.min(2, prefs.getInt("badgeStyle", 0)));
    }

    private int badgeCountFor(String pkg) {
        if (!pref("dots", true) || badgeStyle() == 2) return 0;
        return DotService.countFor(pkg);
    }

    private String badgeStyleName() {
        return badgeStyle() == 1 ? "Titik saja"
                : badgeStyle() == 2 ? "Mati" : "Angka";
    }

    private void chooseBadgeStyle() {
        String[] names = {"Angka", "Titik saja", "Mati"};
        String[] labels = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            labels[i] = names[i] + (i == badgeStyle() ? "  ✓" : "");
        }
        new AlertDialog.Builder(this).setTitle("Gaya badge notifikasi")
                .setItems(labels, (d, which) -> {
                    prefs.edit().putInt("badgeStyle", which).apply();
                    refreshBadges();
                    refreshHome();
                    if (settingsOpen) showSettingsCategory(settingsCategory);
                }).show();
    }

    private int iconShape() {
        return Math.max(0, Math.min(5, prefs.getInt("iconShape", 0)));
    }

    private String iconShapeName() {
        switch (iconShape()) {
            case 1: return "Squircle";
            case 2: return "Kotak membulat";
            case 3: return "Tetes";
            case 4: return "Segi enam";
            case 5: return "Kotak";
            default: return "Bulat";
        }
    }

    private void chooseIconShape() {
        String[] names = {"Bulat", "Squircle", "Kotak membulat",
                "Tetes", "Segi enam", "Kotak"};
        String[] labels = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            labels[i] = names[i] + (i == iconShape() ? "  ✓" : "");
        }
        new AlertDialog.Builder(this).setTitle("Bentuk ikon")
                .setItems(labels, (d, which) -> {
                    prefs.edit().putInt("iconShape", which).apply();
                    applyIconTheme();
                    if (settingsOpen) showSettingsCategory(settingsCategory);
                }).show();
    }

    private Path iconShapePath(int shape, float size) {
        Path path = new Path();
        float r = size / 2f;
        switch (shape) {
            case 1: { // squircle: superellipse
                for (int i = 0; i <= 72; i++) {
                    double a = Math.PI * 2.0 * i / 72.0;
                    double c = Math.cos(a), sn = Math.sin(a);
                    float x = r + (float) (r * Math.signum(c)
                            * Math.pow(Math.abs(c), 0.55));
                    float y = r + (float) (r * Math.signum(sn)
                            * Math.pow(Math.abs(sn), 0.55));
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                path.close();
                break;
            }
            case 2:
                path.addRoundRect(new RectF(0, 0, size, size),
                        size * 0.22f, size * 0.22f, Path.Direction.CW);
                break;
            case 3: { // tetes: tiga sudut bulat, kanan bawah kecil
                float big = size * 0.5f, small = size * 0.12f;
                path.addRoundRect(new RectF(0, 0, size, size),
                        new float[]{big, big, big, big, small, small,
                                big, big}, Path.Direction.CW);
                break;
            }
            case 4: { // segi enam
                for (int i = 0; i < 6; i++) {
                    double a = Math.PI / 3.0 * i - Math.PI / 2.0;
                    float x = r + (float) (r * Math.cos(a));
                    float y = r + (float) (r * Math.sin(a));
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                path.close();
                break;
            }
            case 5:
                path.addRoundRect(new RectF(0, 0, size, size),
                        size * 0.07f, size * 0.07f, Path.Direction.CW);
                break;
            default:
                path.addCircle(r, r, r, Path.Direction.CW);
                break;
        }
        return path;
    }

    /** Terapkan bentuk ikon ke bitmap tema apa pun (mono/asli/pack).
     *  Sumber dibesarkan sedikit supaya sudut bentuk terisi penuh. */
    private Bitmap shapedIcon(Bitmap src) {
        int shape = iconShape();
        if (src == null || shape == 0) return src;
        int size = 192;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.clipPath(iconShapePath(shape, size));
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(Color.rgb(40, 56, 60));
        canvas.drawRect(0, 0, size, size, bg);
        float inset = -size * 0.09f;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG
                | Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(src, null,
                new RectF(inset, inset, size - inset, size - inset), paint);
        return out;
    }

    private Bitmap loadIconSync(AppEntry e) {
        // Icon pack eksternal menang bila dipilih; gagal/tak
        // terpetakan jatuh ke mono/asli, tidak pernah ikon kosong.
        Bitmap packIcon = loadPackIcon(e);
        if (packIcon != null) return shapedIcon(packIcon);
        // Ikon mono GrapheneOS untuk semua aplikasi (default nyala,
        // bisa dimatikan di Settings > General).
        if (monoIcons()) return shapedIcon(MonoIcons.render(e.pkg, e.label));
        try {
            // Ikon per activity: aplikasi dua ikon bisa beda ikon.
            Drawable icon;
            try {
                icon = getPackageManager().getActivityIcon(
                        new ComponentName(e.pkg, e.cls));
            } catch (Exception noActivityIcon) {
                icon = getPackageManager().getApplicationIcon(e.pkg);
            }
            return shapedIcon(makeCircular(icon));
        } catch (Exception ex) { return null; }
    }

    /** Ikon dimuat di background: bind sel tidak lagi blokir thread utama. */
    private Bitmap iconFor(AppEntry e) {
        Bitmap bmp = iconCache.get(e.key);
        if (bmp != null) return bmp;
        if (pendingIcons.add(e.key)) {
            final int gen = iconGen;
            iconExecutor.execute(() -> {
                Bitmap loaded = loadIconSync(e);
                handler.post(() -> {
                    pendingIcons.remove(e.key);
                    if (gen != iconGen) return; // tema sudah ganti
                    if (loaded != null) iconCache.put(e.key, loaded);
                    scheduleIconRefresh();
                });
            });
        }
        if (placeholderIcon == null) {
            placeholderIcon = shapedIcon(monoIcons() && iconPackPkg().isEmpty()
                    ? MonoIcons.render("", "")
                    : makeCircular(getDrawable(android.R.drawable.sym_def_app_icon)));
        }
        return placeholderIcon;
    }

    private void scheduleIconRefresh() {
        if (iconRefreshScheduled) return;
        iconRefreshScheduled = true;
        handler.postDelayed(() -> {
            iconRefreshScheduled = false;
            // Hanya permukaan yang terlihat; yang lain bind ulang
            // saat ditampilkan lagi (finishSettle/openDrawer).
            if (drawerOpen) {
                if (drawerGrid != null) {
                    for (int i = 0; i < drawerGrid.getChildCount(); i++) {
                        drawerGrid.getChildAt(i).invalidate();
                    }
                }
                if (suggestionsRow != null) {
                    for (int i = 0; i < suggestionsRow.getChildCount(); i++) {
                        suggestionsRow.getChildAt(i).invalidate();
                    }
                }
            } else {
                rebuildHomeCanvas();
                rebindDockInPlace();
            }
            updateFennecIcon();
        }, 120);
    }

    /** Sel ikon ringan khusus drawer/saran: satu View, gambar bitmap saja. */
    private class IconCellView extends View {
        AppEntry entry;
        int iconSizeDp = 64;
        int badgeCount = 0;
        int badgeColor = 0;
        boolean dragAttached = false;
        boolean showDrawerLabel = false;
        private Bitmap cachedIcon;
        private int cachedGen = -1;
        private int sizePx;
        private int topPx;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG
                | Paint.FILTER_BITMAP_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint badgeBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF iconRect = new RectF();
        private final RectF badgeRect = new RectF();
        private final RectF badgeStrokeRect = new RectF();

        IconCellView(Context c) { super(c); }

        void bind(AppEntry e, int sizeDp) {
            entry = e;
            iconSizeDp = sizeDp;
            badgeCount = badgeCountFor(e.pkg);
            badgeColor = accentColor();
            cachedIcon = null;
            cachedGen = -1;
            // Sel recycle bisa masih berskala feedback tekan/tekan lama
            // (animasi batal saat detach/launch): reset supaya ikon
            // aplikasi berikutnya tidak tampil mengecil/membesar.
            animate().cancel();
            setScaleX(1f);
            setScaleY(1f);
            sizePx = dp(sizeDp);
            topPx = dp(6);
            setContentDescription(e.label);
            invalidate();
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec);
            int h = dp(iconSizeDp + (showDrawerLabel ? 34 : 12));
            setMeasuredDimension(w, h);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (entry == null) return;
            int size = sizePx > 0 ? sizePx : dp(iconSizeDp);
            int left = (getWidth() - size) / 2;
            int top = topPx > 0 ? topPx : dp(6);
            iconRect.set(left, top, left + size, top + size);
            // Bitmap di-cache di sel: onDraw scroll tidak lagi lookup
            // LruCache sinkron per sel per frame. Gen berubah saat
            // tema ikon diganti, cache lama dibuang.
            if (cachedIcon == null || cachedGen != iconGen) {
                cachedIcon = iconFor(entry);
                cachedGen = iconGen;
                // Placeholder jangan di-cache permanen: ikon asli
                // dimuat background lalu sel di-invalidate.
                if (cachedIcon == placeholderIcon) cachedGen = -1;
            }
            canvas.drawBitmap(cachedIcon, null, iconRect, paint);
            if (showDrawerLabel && entry.label != null) {
                dotPaint.setColor(Color.WHITE);
                dotPaint.setTextSize(dp(11));
                dotPaint.setTypeface(Typeface.DEFAULT);
                dotPaint.setTextAlign(Paint.Align.CENTER);
                String name = entry.label;
                float maxW = Math.max(dp(40), getWidth() - dp(6));
                while (name.length() > 1
                        && dotPaint.measureText(name) > maxW) {
                    name = name.substring(0, name.length() - 1);
                }
                if (!name.equals(entry.label)) name = name + "…";
                canvas.drawText(name, getWidth() / 2f,
                        top + size + dp(20), dotPaint);
            }
            int count = badgeCount;
            if (count > 0) {
                // Badge angka seperti Lawnchair, di semua aplikasi.
                String label = badgeStyle() == 1 ? ""
                        : count > 99 ? "99+" : String.valueOf(count);
                dotPaint.setColor(Color.WHITE);
                dotPaint.setTextSize(dp(11));
                dotPaint.setTypeface(Typeface.DEFAULT_BOLD);
                dotPaint.setTextAlign(Paint.Align.CENTER);
                float textW = dotPaint.measureText(label);
                float badgeH = dp(badgeStyle() == 1 ? 14 : 20);
                float badgeW = Math.max(badgeH, textW + dp(10));
                float right = left + size + dp(4);
                float badgeTop = top - dp(2);
                badgeRect.set(right - badgeW, badgeTop,
                        right, badgeTop + badgeH);
                RectF badge = badgeRect;
                dotStroke.setColor(Color.rgb(19, 47, 53));
                badgeStrokeRect.set(badge.left - dp(2), badge.top - dp(2),
                        badge.right + dp(2), badge.bottom + dp(2));
                canvas.drawRoundRect(badgeStrokeRect, dp(999), dp(999), dotStroke);
                badgeBg.setColor(badgeColor);
                canvas.drawRoundRect(badge, dp(999), dp(999), badgeBg);
                Paint.FontMetrics fm = dotPaint.getFontMetrics();
                float baseline = badge.centerY() - (fm.ascent + fm.descent) / 2f;
                canvas.drawText(label, badge.centerX(), baseline, dotPaint);
            }
        }
    }

    private View makeIconCell(AppEntry e, int sizeDp) {
        IconCellView cell = new IconCellView(this);
        cell.bind(e, sizeDp);
        cell.setOnClickListener(v -> launch(e, v));
        attachDrawerDrag(cell, e);
        return cell;
    }

    /** Tinggi grid drawer = isi penuh; yang scroll ScrollView di luarnya. */
    private void updateDrawerGridHeight() {
        if (drawerGrid == null) return;
        int cols = Math.max(1, drawerCols());
        int rows = (filtered.size() + cols - 1) / cols;
        int cellH = drawerIconDp() + (pref("drawerLabels", false) ? 34 : 12);
        // Hitung dalam px, bukan dp: dp(74)+dp(26) membulat ke atas
        // per baris, sedangkan dp(rows*100) tidak, selisihnya menumpuk
        // ~10dp di 28 baris dan baris terakhir ter-clip GridView
        // (penyebab ikon bawah kepotong yang tersisa). +10dp aman.
        ViewGroup.LayoutParams lp = drawerGrid.getLayoutParams();
        int heightPx = rows == 0 ? 0
                : rows * dp(cellH) + (rows - 1) * dp(26) + dp(10);
        if (lp.height != heightPx) {
            lp.height = heightPx;
            drawerGrid.setLayoutParams(lp);
        }
    }

    private void applyDrawerLayout() {
        drawerGrid.setNumColumns(drawerCols());
        drawerAdapter.iconSizeDp = drawerIconDp();
        drawerAdapter.notifyDataSetChanged();
        updateDrawerGridHeight();
        refreshSuggestions();
    }

    private static class Holder {
        AppEntry entry;
        ImageView icon;
        TextView label;
        TextView dot;
        View ring;
        boolean showRing;
    }

    private View createCell() {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(dp(2), dp(6), dp(2), dp(6));

        Holder h = new Holder();
        FrameLayout iconWrap = new FrameLayout(this);
        // Ring aksen untuk aplikasi tersering di dock.
        h.ring = new View(this);
        GradientDrawable ringBg = new GradientDrawable();
        ringBg.setShape(GradientDrawable.OVAL);
        ringBg.setColor(Color.TRANSPARENT);
        ringBg.setStroke(dp(2), accentColor());
        h.ring.setBackground(ringBg);
        h.ring.setVisibility(View.GONE);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(
                dp(iconDp() + 10), dp(iconDp() + 10));
        rlp.gravity = Gravity.CENTER;
        iconWrap.addView(h.ring, rlp);
        h.icon = new ImageView(this);
        int size = dp(iconDp());
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(size, size);
        ilp.gravity = Gravity.CENTER;
        iconWrap.addView(h.icon, ilp);
        // Badge angka notifikasi, bukan dot polos.
        h.dot = new TextView(this);
        h.dot.setTextColor(Color.WHITE);
        h.dot.setTextSize(10);
        h.dot.setTypeface(Typeface.DEFAULT_BOLD);
        h.dot.setGravity(Gravity.CENTER);
        h.dot.setPadding(dp(4), 0, dp(4), 0);
        GradientDrawable dg = new GradientDrawable();
        dg.setColor(accentColor());
        dg.setCornerRadius(dp(999));
        dg.setStroke(dp(2), Color.rgb(19, 47, 53));
        h.dot.setBackground(dg);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(19));
        dlp.gravity = Gravity.TOP | Gravity.END;
        iconWrap.addView(h.dot, dlp);
        cell.addView(iconWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        h.label = text("", 11, Color.WHITE, false);
        h.label.setShadowLayer(0, 0, 0, 0); // shadow per label = lag di grid
        h.label.setGravity(Gravity.CENTER);
        h.label.setMaxLines(1);
        h.label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = dp(3);
        cell.addView(h.label, llp);

        cell.setTag(h);
        cell.setOnClickListener(v -> { if (h.entry != null) launch(h.entry, v); });
        cell.setOnLongClickListener(v -> {
            if (h.entry == null) return false;
            showAppMenu(h.entry, v);
            return true;
        });
        return cell;
    }

    private void bindCell(View cell, AppEntry e, boolean withLabel, int iconSizeDp) {
        Holder h = (Holder) cell.getTag();
        h.entry = e;
        int size = dp(iconSizeDp > 0 ? iconSizeDp : iconDp());
        ViewGroup.LayoutParams lp = h.icon.getLayoutParams();
        if (lp.width != size || lp.height != size) {
            lp.width = size;
            lp.height = size;
            h.icon.setLayoutParams(lp);
        }
        h.icon.setImageBitmap(iconFor(e));
        int ringSize = size + dp(10);
        ViewGroup.LayoutParams rlp = h.ring.getLayoutParams();
        if (rlp.width != ringSize || rlp.height != ringSize) {
            rlp.width = ringSize;
            rlp.height = ringSize;
            h.ring.setLayoutParams(rlp);
        }
        h.ring.setVisibility(h.showRing && isFrequent(e.key)
                ? View.VISIBLE : View.GONE);
        int count = badgeCountFor(e.pkg);
        if (count > 0) {
            h.dot.setText(badgeStyle() == 1 ? ""
                    : count > 99 ? "99+" : String.valueOf(count));
            h.dot.setMinWidth(dp(badgeStyle() == 1 ? 14 : 19));
            h.dot.setVisibility(View.VISIBLE);
        } else {
            h.dot.setVisibility(View.GONE);
        }
        if (withLabel && showLabels()) {
            h.label.setText(e.label);
            h.label.setVisibility(View.VISIBLE);
        } else {
            h.label.setVisibility(View.GONE);
        }
    }

    private View makeCell(AppEntry e, boolean withLabel) {
        return makeCell(e, withLabel, 0);
    }

    private View makeCell(AppEntry e, boolean withLabel, int iconSizeDp) {
        return makeCell(e, withLabel, iconSizeDp, false);
    }

    private View makeCell(AppEntry e, boolean withLabel, int iconSizeDp,
                          boolean dockRing) {
        View cell = createCell();
        ((Holder) cell.getTag()).showRing = dockRing;
        bindCell(cell, e, withLabel, iconSizeDp);
        return cell;
    }

    private class AppAdapter extends BaseAdapter {
        private List<AppEntry> items;
        private final boolean withLabel;
        private int iconSizeDp;
        AppAdapter(List<AppEntry> items, boolean withLabel, int iconSizeDp) {
            this.items = items;
            this.withLabel = withLabel;
            this.iconSizeDp = iconSizeDp;
        }
        void setItems(List<AppEntry> next) { items = next; notifyDataSetChanged(); }
        public int getCount() { return items.size(); }
        public Object getItem(int i) { return items.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View convert, ViewGroup parent) {
            if (!withLabel) {
                IconCellView cell = convert instanceof IconCellView
                        ? (IconCellView) convert : new IconCellView(MainActivity.this);
                final AppEntry e = items.get(i);
                cell.showDrawerLabel = pref("drawerLabels", false);
                cell.bind(e, iconSizeDp > 0 ? iconSizeDp : drawerIconDp());
                attachDrawerDrag(cell, e);
                return cell;
            }
            View cell = convert != null && !(convert instanceof IconCellView)
                    ? convert : createCell(); // recycle
            bindCell(cell, items.get(i), withLabel, iconSizeDp);
            return cell;
        }
    }

    private void launch(AppEntry e, View from) {
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            intent.setComponent(new ComponentName(e.pkg, e.cls));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            Bundle opts = null;
            if (from != null && Build.VERSION.SDK_INT >= 23) {
                opts = ActivityOptions.makeScaleUpAnimation(
                        from, 0, 0, from.getWidth(), from.getHeight()).toBundle();
            }
            startActivity(intent, opts);
            recordLaunch(e.key);
            closeDrawer();
        } catch (Exception ex) {
            Toast.makeText(this, "Tidak bisa membuka " + e.label, Toast.LENGTH_SHORT).show();
        }
    }

    private interface MenuChoice { void pick(int which); }

    /** Menu bawah membulat dark-teal, sederhana dan rapi. */
    private void prettyMenu(String title, String subtitle, String[] items,
                            String[] icons, MenuChoice cb) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(22, 52, 58));
        bg.setCornerRadius(dp(28));
        bg.setStroke(dp(1), Color.argb(60, 255, 255, 255));
        card.setBackground(bg);
        card.setPadding(dp(20), dp(18), dp(20), dp(12));

        TextView t = text(title, 19, Color.WHITE, true);
        t.setShadowLayer(0, 0, 0, 0);
        card.addView(t);
        if (subtitle != null) {
            TextView sub = text(subtitle, 12, Color.argb(190, 210, 235, 240), false);
            sub.setShadowLayer(0, 0, 0, 0);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(2);
            subLp.bottomMargin = dp(8);
            card.addView(sub, subLp);
        }

        AlertDialog dialog = new AlertDialog.Builder(this).setView(card).create();
        for (int i = 0; i < items.length; i++) {
            final int which = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(6), dp(11), dp(6), dp(11));

            TextView badge = text(icons != null && i < icons.length ? icons[i] : "•",
                    15, Color.rgb(143, 216, 232), true);
            badge.setShadowLayer(0, 0, 0, 0);
            badge.setGravity(Gravity.CENTER);
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setShape(GradientDrawable.OVAL);
            badgeBg.setColor(Color.argb(70, 143, 216, 232));
            badge.setBackground(badgeBg);
            row.addView(badge, new LinearLayout.LayoutParams(dp(38), dp(38)));

            TextView label = text(items[i], 16, Color.WHITE, false);
            label.setShadowLayer(0, 0, 0, 0);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            labelLp.leftMargin = dp(14);
            row.addView(label, labelLp);

            TextView chevron = text("›", 20, Color.argb(160, 255, 255, 255), false);
            chevron.setShadowLayer(0, 0, 0, 0);
            row.addView(chevron);

            row.setOnClickListener(v -> {
                dialog.dismiss();
                cb.pick(which);
            });
            card.addView(row);
            if (i < items.length - 1) {
                View divider = new View(this);
                divider.setBackgroundColor(Color.argb(28, 255, 255, 255));
                LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
                divLp.leftMargin = dp(58);
                card.addView(divider, divLp);
            }
        }

        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    Color.TRANSPARENT));
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = getResources().getDisplayMetrics().widthPixels - dp(28);
            lp.gravity = Gravity.BOTTOM;
            lp.y = dp(16);
            w.setAttributes(lp);
        }
    }

    private void showAppMenu(AppEntry e) { showAppMenu(e, null); }

    /** Menu aplikasi anchored ala video Lawnchair: segmented gelap
     *  muncul dari ikon yang ditekan lama, bukan dialog bawah. */
    private void showAppMenu(AppEntry e, View anchor) {
        if (appMenuOpen || rootView == null || e == null) return;
        appMenuOpen = true;
        refreshWallpaperBlur();
        Set<String> pinned = csvSet("pinned");
        Set<String> pinned2 = csvSet("pinned2");
        Set<String> dock = csvSet("dock");
        boolean hidden = csvSet("hidden").contains(e.key);
        String[] items = {
                "App info",
                pinned.contains(e.key)
                        ? "Remove dari halaman 1" : "Pin ke halaman 1",
                pinned2.contains(e.key)
                        ? "Remove dari halaman 2" : "Pin ke halaman 2",
                "Tambah ke folder",
                dock.contains(e.key) ? "Lepas dari dock" : "Pin ke dock",
                hidden ? "Tampilkan aplikasi" : "Sembunyikan aplikasi",
                "Uninstall",
                "Customize · " + iconThemeLabel().replace("Tema ikon: ", "")
        };
        String[] icons = {"ⓘ", pinned.contains(e.key) ? "✕" : "＋",
                pinned2.contains(e.key) ? "✕" : "＋", "▭",
                "▦", "◐", "🗑", "✎"};
        // Shortcut aplikasi (dinamis/statis) dari LauncherApps,
        // hanya bila Mora Launcher launcher bawaan (izin host).
        List<ShortcutInfo> shortcuts = appShortcuts(e.pkg);

        appMenuOverlay = new FrameLayout(this);
        appMenuOverlay.setBackgroundColor(Color.argb(28, 0, 0, 0));
        appMenuOverlay.setAlpha(0f);
        appMenuOverlay.setOnClickListener(v -> closeAppMenu());

        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        // Satu kartu utuh: celah antar baris tidak lagi tembus
        // memperlihatkan ikon di belakangnya.
        GradientDrawable menuBg = new GradientDrawable();
        menuBg.setColor(Color.rgb(43, 47, 49));
        menuBg.setCornerRadius(dp(20));
        menu.setBackground(menuBg);
        menu.setClipToOutline(true);
        menu.setElevation(dp(12));
        int menuW = dp(238);
        int shortcutRows = 0;
        for (ShortcutInfo sc : shortcuts) {
            if (shortcutRows >= 4) break;
            CharSequence labelCs = sc.getShortLabel();
            if (labelCs == null || labelCs.length() == 0) continue;
            LinearLayout srow = new LinearLayout(this);
            srow.setOrientation(LinearLayout.HORIZONTAL);
            srow.setGravity(Gravity.CENTER_VERTICAL);
            srow.setPadding(dp(16), 0, dp(16), 0);
            ImageView sic = new ImageView(this);
            try {
                LauncherApps la = (LauncherApps)
                        getSystemService(Context.LAUNCHER_APPS_SERVICE);
                Drawable d = la == null ? null
                        : la.getShortcutIconDrawable(sc, 0);
                if (d != null) sic.setImageDrawable(d);
            } catch (Exception ignored) { }
            srow.addView(sic, new LinearLayout.LayoutParams(
                    dp(26), dp(26)));
            TextView slabel = text(labelCs.toString(), 15,
                    Color.WHITE, false);
            slabel.setShadowLayer(0, 0, 0, 0);
            slabel.setMaxLines(1);
            slabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slabelLp =
                    new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            slabelLp.leftMargin = dp(10);
            srow.addView(slabel, slabelLp);
            final ShortcutInfo fsc = sc;
            srow.setOnClickListener(v -> {
                closeAppMenu();
                handler.postDelayed(() -> startShortcut(fsc), 90);
            });
            if (shortcutRows > 0) {
                View div = new View(this);
                div.setBackgroundColor(Color.argb(26, 255, 255, 255));
                LinearLayout.LayoutParams divLp =
                        new LinearLayout.LayoutParams(menuW - dp(32), 1);
                divLp.leftMargin = dp(16);
                menu.addView(div, divLp);
            }
            menu.addView(srow, new LinearLayout.LayoutParams(
                    menuW, dp(48)));
            srow.setAlpha(0f);
            srow.animate().alpha(1f)
                    .setStartDelay(9L * shortcutRows).setDuration(130)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
            shortcutRows++;
        }
        for (int i = 0; i < items.length; i++) {
            final int which = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), 0, dp(16), 0);
            TextView ic = text(icons[i], 15,
                    Color.argb(230, 255, 255, 255), false);
            ic.setShadowLayer(0, 0, 0, 0);
            ic.setGravity(Gravity.CENTER);
            row.addView(ic, new LinearLayout.LayoutParams(dp(26),
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView label = text(items[i], 15, Color.WHITE, false);
            label.setShadowLayer(0, 0, 0, 0);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            labelLp.leftMargin = dp(10);
            row.addView(label, labelLp);
            row.setOnClickListener(v -> {
                if (which == 7) {
                    closeAppMenu();
                    handler.postDelayed(this::chooseIconPack, 90);
                } else {
                    closeAppMenu();
                    handler.postDelayed(() -> appMenuPick(e, which), 90);
                }
            });
            if (i > 0 || shortcutRows > 0) {
                View div = new View(this);
                div.setBackgroundColor(Color.argb(26, 255, 255, 255));
                LinearLayout.LayoutParams divLp =
                        new LinearLayout.LayoutParams(menuW - dp(32), 1);
                divLp.leftMargin = dp(16);
                menu.addView(div, divLp);
            }
            menu.addView(row, new LinearLayout.LayoutParams(menuW, dp(52)));
            row.setAlpha(0f);
            row.animate().alpha(1f)
                    .setStartDelay(9L * i).setDuration(130)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
        }

        int menuH = shortcutRows * dp(48) + items.length * dp(52)
                + shortcutRows + items.length - 1;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        float anchorX = downX, anchorY = downY;
        int anchorH = dp(64);
        if (anchor != null) {
            int[] loc = new int[2];
            anchor.getLocationOnScreen(loc);
            anchorX = loc[0] + anchor.getWidth() / 2f;
            anchorY = loc[1];
            anchorH = anchor.getHeight();
        }
        int left = Math.round(Math.max(dp(14),
                Math.min(anchorX - menuW / 2f, screenW - menuW - dp(14))));
        boolean below = anchorY + anchorH + menuH + dp(20)
                < screenH - navInset;
        int top = Math.round(below ? anchorY + anchorH + dp(8)
                : Math.max(statusInset + dp(12), anchorY - menuH - dp(8)));
        FrameLayout.LayoutParams menuLp =
                new FrameLayout.LayoutParams(menuW, menuH);
        menuLp.leftMargin = left;
        menuLp.topMargin = top;
        appMenuOverlay.addView(menu, menuLp);
        rootView.addView(appMenuOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        menu.setPivotX(Math.max(0, Math.min(menuW, anchorX - left)));
        menu.setPivotY(below ? 0 : menuH);
        menu.setScaleX(0.9f);
        menu.setScaleY(0.9f);
        menu.setAlpha(0f);
        menu.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        appMenuOverlay.animate().alpha(1f).setDuration(110).start();
        menu.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(190)
                .setInterpolator(new PathInterpolator(0.05f, 0.7f, 0.1f, 1f))
                .withEndAction(() -> menu.setLayerType(
                        View.LAYER_TYPE_NONE, null))
                .start();
    }


    private List<ShortcutInfo> appShortcuts(String pkg) {
        List<ShortcutInfo> out = new ArrayList<>();
        try {
            LauncherApps la = (LauncherApps)
                    getSystemService(Context.LAUNCHER_APPS_SERVICE);
            if (la == null || !la.hasShortcutHostPermission()) return out;
            LauncherApps.ShortcutQuery query =
                    new LauncherApps.ShortcutQuery();
            query.setPackage(pkg);
            query.setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                            | LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                            | LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
            List<ShortcutInfo> found = la.getShortcuts(query,
                    android.os.Process.myUserHandle());
            if (found != null) {
                Collections.sort(found, (a, b) ->
                        Integer.compare(a.getRank(), b.getRank()));
                out.addAll(found);
            }
        } catch (Exception ignored) { }
        return out;
    }

    private void startShortcut(ShortcutInfo sc) {
        try {
            LauncherApps la = (LauncherApps)
                    getSystemService(Context.LAUNCHER_APPS_SERVICE);
            if (la == null) return;
            la.startShortcut(sc, null, null);
            String launchKey = sc.getPackage();
            for (AppEntry entry : allApps) {
                if (entry.pkg.equals(launchKey)) {
                    launchKey = entry.key;
                    break;
                }
            }
            recordLaunch(launchKey);
            hideKeyboard();
            closeDrawer();
        } catch (Exception ex) {
            toast("Shortcut tidak bisa dibuka");
        }
    }

    private void closeAppMenu() {
        if (!appMenuOpen) return;
        appMenuOpen = false;
        refreshWallpaperBlur();
        final FrameLayout overlay = appMenuOverlay;
        appMenuOverlay = null;
        if (overlay == null) return;
        View menu = overlay.getChildCount() > 0 ? overlay.getChildAt(0) : null;
        overlay.animate().cancel();
        overlay.animate().alpha(0f).setDuration(120).start();
        if (menu != null) {
            menu.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            menu.animate().cancel();
            menu.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f)
                    .setDuration(140)
                    .setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f))
                    .withEndAction(() -> {
                        if (rootView != null) rootView.removeView(overlay);
                    })
                    .start();
        } else if (rootView != null) {
            rootView.removeView(overlay);
        }
    }

    private void appMenuPick(AppEntry e, int which) {
        if (lockDesktop() && which >= 1 && which <= 6) {
            toastLocked();
            return;
        }
        Set<String> dock = csvSet("dock");
        switch (which) {
            case 0:
                startActivity(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + e.pkg))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                break;
            case 1:
            case 2: {
                int page = which - 1;
                Set<String> pinned = csvSet(pinnedKey(page));
                if (pinned.contains(e.key)) {
                    float[] oldPos = homePositions(page).get(e.key);
                    pinned.remove(e.key);
                    putCsv(pinnedKey(page), pinned);
                    refreshHome();
                    showUndoRemove(e, oldPos, page);
                } else {
                    pinned.add(e.key);
                    putCsv(pinnedKey(page), pinned);
                    refreshHome();
                    toast(e.label + " dipin ke halaman " + (page + 1));
                }
                break;
            }
            case 3:
                chooseFolderForApp(e);
                break;
            case 4:
                if (dock.contains(e.key)) dock.remove(e.key);
                else {
                    int max = prefs.getInt("dockMax", 4);
                    while (dock.size() >= max) {
                        dock.remove(dock.iterator().next());
                    }
                    dock.add(e.key);
                }
                putCsv("dock", dock);
                refreshHome();
                break;
            case 5: {
                Set<String> hidden = csvSet("hidden");
                if (hidden.contains(e.key)) hidden.remove(e.key);
                else hidden.add(e.key);
                putCsv("hidden", hidden);
                filterDirty = true;
                applyFilter();
                refreshHome();
                toast(hidden.contains(e.key)
                        ? e.label + " disembunyikan"
                        : e.label + " ditampilkan lagi");
                break;
            }
            case 6:
                try {
                    startActivity(new Intent(Intent.ACTION_DELETE,
                            Uri.parse("package:" + e.pkg))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception ex) {
                    toast("Tidak bisa mencopot " + e.label);
                }
                break;
            default:
                break;
        }
    }

    /** Snackbar "Item removed · Undo" ala video. */
    private void showUndoRemove(AppEntry e, float[] oldPos) {
        showUndoRemove(e, oldPos, homePage);
    }

    private void showUndoRemove(AppEntry e, float[] oldPos, int page) {
        if (rootView == null) return;
        hideUndoBar(false);
        undoBar = new LinearLayout(this);
        undoBar.setOrientation(LinearLayout.HORIZONTAL);
        undoBar.setGravity(Gravity.CENTER_VERTICAL);
        undoBar.setPadding(dp(18), dp(12), dp(10), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(232, 238, 238));
        bg.setCornerRadius(dp(999));
        undoBar.setBackground(bg);
        undoBar.setElevation(dp(8));
        TextView msg = text("Item removed", 14, Color.rgb(30, 40, 42), false);
        msg.setShadowLayer(0, 0, 0, 0);
        undoBar.addView(msg, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView undo = text("Undo", 14, Color.rgb(0, 105, 92), true);
        undo.setShadowLayer(0, 0, 0, 0);
        undo.setPadding(dp(14), dp(6), dp(14), dp(6));
        undo.setOnClickListener(v -> {
            Set<String> pinned = csvSet(pinnedKey(page));
            pinned.add(e.key);
            putCsv(pinnedKey(page), pinned);
            if (oldPos != null) {
                saveHomePosition(page, e.key, oldPos[0], oldPos[1]);
            }
            refreshHome();
            hideUndoBar(true);
        });
        undoBar.addView(undo);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM;
        lp.leftMargin = dp(18);
        lp.rightMargin = dp(18);
        lp.bottomMargin = Math.max(navInset, dp(16)) + dp(72);
        rootView.addView(undoBar, lp);
        undoBar.setAlpha(0f);
        undoBar.setTranslationY(dp(18));
        undoBar.animate().alpha(1f).translationY(0f).setDuration(200)
                .setInterpolator(new PathInterpolator(0.05f, 0.7f, 0.1f, 1f))
                .start();
        undoDismissRunnable = () -> hideUndoBar(true);
        handler.postDelayed(undoDismissRunnable, 4200);
    }

    private void hideUndoBar(boolean animate) {
        if (undoDismissRunnable != null) {
            handler.removeCallbacks(undoDismissRunnable);
            undoDismissRunnable = null;
        }
        final LinearLayout bar = undoBar;
        undoBar = null;
        if (bar == null) return;
        if (!animate) {
            if (rootView != null) rootView.removeView(bar);
            return;
        }
        bar.animate().alpha(0f).translationY(dp(14)).setDuration(160)
                .withEndAction(() -> {
                    if (rootView != null) rootView.removeView(bar);
                }).start();
    }

    /** Tekan lama ikon drawer/saran: lepas = menu anchored,
     *  geser = drag ke beranda ala video (workspace preview). */
    private void attachDrawerDrag(View cell, AppEntry e) {
        // Pasang listener sekali per sel recycle; entry dibaca dari
        // sel saat sentuh, bukan ditangkap closure. Bind drawer saat
        // scroll tidak lagi alokasi listener + array per sel.
        if (cell instanceof IconCellView) {
            IconCellView ic = (IconCellView) cell;
            if (ic.dragAttached) return;
            ic.dragAttached = true;
        }
        final float[] downRaw = new float[2];
        final boolean[] longPressed = {false};
        final boolean[] external = {false};
        final Runnable startLong = () -> {
            if (cell.getParent() == null || draggingIcon) return;
            longPressed[0] = true;
            cell.performHapticFeedback(
                    android.view.HapticFeedbackConstants.LONG_PRESS);
            cell.animate().scaleX(1.12f).scaleY(1.12f).setDuration(150)
                    .setInterpolator(new PathInterpolator(
                            0.05f, 0.7f, 0.1f, 1f)).start();
            if (cell.getParent() != null) {
                cell.getParent().requestDisallowInterceptTouchEvent(true);
            }
        };
        cell.setOnClickListener(null);
        cell.setOnLongClickListener(null);
        cell.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (draggingIcon) return true;
                    downRaw[0] = ev.getRawX();
                    downRaw[1] = ev.getRawY();
                    longPressed[0] = false;
                    external[0] = false;
                    cell.animate().scaleX(0.93f).scaleY(0.93f)
                            .setDuration(90)
                            .setInterpolator(new PathInterpolator(
                                    0.2f, 0f, 0f, 1f)).start();
                    handler.postDelayed(startLong, 420);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float moved = Math.max(
                            Math.abs(ev.getRawX() - downRaw[0]),
                            Math.abs(ev.getRawY() - downRaw[1]));
                    if (!longPressed[0] && moved > dp(10)) {
                        handler.removeCallbacks(startLong);
                        cell.animate().scaleX(1f).scaleY(1f)
                                .setDuration(120).start();
                    }
                    if (longPressed[0] && !external[0] && moved > dp(18)
                            && !lockDesktop()) {
                        external[0] = true;
                        AppEntry cur = cell instanceof IconCellView
                                ? ((IconCellView) cell).entry : e;
                        if (cur != null) startExternalDrag(cur,
                                ev.getRawX(), ev.getRawY());
                    }
                    if (external[0]) {
                        updateExternalDrag(ev.getRawX(), ev.getRawY());
                    }
                    return true;
                }
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_POINTER_UP:
                    handler.removeCallbacks(startLong);
                    if (external[0]) {
                        finishExternalDrag(ev.getRawX(), ev.getRawY(), false);
                        external[0] = false;
                    }
                    cell.animate().scaleX(1f).scaleY(1f)
                            .setDuration(140).start();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(startLong);
                    float totalMoved = Math.max(
                            Math.abs(ev.getRawX() - downRaw[0]),
                            Math.abs(ev.getRawY() - downRaw[1]));
                    cell.animate().scaleX(1f).scaleY(1f)
                            .setDuration(140).start();
                    if (external[0]) {
                        finishExternalDrag(ev.getRawX(), ev.getRawY(),
                                ev.getActionMasked() == MotionEvent.ACTION_UP);
                        external[0] = false;
                    } else if (ev.getActionMasked() == MotionEvent.ACTION_UP
                            && totalMoved < dp(12)) {
                        // Entry dibaca dari sel sekarang, bukan closure
                        // e: sel recycle sudah bind aplikasi lain, e lama
                        // membuat ketuk/tekan lama membuka aplikasi salah.
                        AppEntry cur = cell instanceof IconCellView
                                ? ((IconCellView) cell).entry : e;
                        if (cur != null) {
                            if (longPressed[0]) showAppMenu(cur, cell);
                            else launch(cur, cell);
                        }
                    }
                    return true;
                default:
                    return true;
            }
        });
    }

    private void startExternalDrag(AppEntry e, float rawX, float rawY) {
        if (rootView == null || externalDragOverlay != null) return;
        externalDragEntry = e;
        draggingIcon = true;
        dragEntry = e;
        dragCancelAction = () -> finishExternalDrag(rawX, rawY, false);
        externalHoverZone = 0;
        closeDrawer();
        hideKeyboard();

        externalDragOverlay = new FrameLayout(this);
        externalDragOverlay.setAlpha(0f);
        // Outline workspace preview ala video.
        View workspace = new View(this);
        GradientDrawable wsBg = new GradientDrawable();
        wsBg.setColor(Color.argb(36, 255, 255, 255));
        wsBg.setCornerRadius(dp(28));
        wsBg.setStroke(dp(1), Color.argb(120, 255, 255, 255));
        workspace.setBackground(wsBg);
        FrameLayout.LayoutParams wsLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        wsLp.leftMargin = dp(14);
        wsLp.rightMargin = dp(14);
        wsLp.topMargin = statusInset + dp(64);
        wsLp.bottomMargin = Math.max(navInset, dp(16)) + dp(92);
        externalDragOverlay.addView(workspace, wsLp);

        externalPlaceholder = new View(this);
        GradientDrawable phBg = new GradientDrawable();
        phBg.setColor(Color.argb(30, 255, 255, 255));
        phBg.setCornerRadius(dp(18));
        phBg.setStroke(dp(1), Color.argb(150, 255, 255, 255));
        externalPlaceholder.setBackground(phBg);
        externalPlaceholder.setVisibility(View.INVISIBLE);
        externalDragOverlay.addView(externalPlaceholder,
                new FrameLayout.LayoutParams(dp(78),
                        dp(showLabels() ? 94 : 78)));

        LinearLayout zones = new LinearLayout(this);
        zones.setOrientation(LinearLayout.HORIZONTAL);
        zones.setGravity(Gravity.CENTER);
        externalCancelZone = dragZone("✕  Cancel");
        externalUninstallZone = dragZone("🗑  Uninstall");
        LinearLayout.LayoutParams zlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        zlp.rightMargin = dp(10);
        zones.addView(externalCancelZone, zlp);
        zones.addView(externalUninstallZone, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        FrameLayout.LayoutParams zonesLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        zonesLp.leftMargin = dp(18);
        zonesLp.rightMargin = dp(18);
        zonesLp.topMargin = statusInset + dp(14);
        externalDragOverlay.addView(zones, zonesLp);
        zones.setTranslationY(-dp(18));
        zones.animate().translationY(0f).setDuration(210)
                .setInterpolator(new PathInterpolator(
                        0.05f, 0.7f, 0.1f, 1f)).start();

        externalDragIcon = new ImageView(this);
        externalDragIcon.setImageBitmap(iconFor(e));
        externalDragIcon.setElevation(dp(14));
        externalDragOverlay.addView(externalDragIcon,
                new FrameLayout.LayoutParams(dp(64), dp(64)));
        rootView.addView(externalDragOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        externalDragOverlay.animate().alpha(1f).setDuration(150).start();
        if (home != null) {
            home.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            home.animate().cancel();
            home.animate().scaleX(0.9f).scaleY(0.9f).alpha(0.92f)
                    .setDuration(210)
                    .setInterpolator(new PathInterpolator(
                            0.05f, 0.7f, 0.1f, 1f)).start();
        }
        updateExternalDrag(rawX, rawY);
    }

    private void updateExternalDrag(float rawX, float rawY) {
        if (externalDragOverlay == null) return;
        if (externalDragIcon != null) {
            externalDragIcon.setTranslationX(rawX - dp(32));
            externalDragIcon.setTranslationY(rawY - dp(32));
            externalDragIcon.setScaleX(1.12f);
            externalDragIcon.setScaleY(1.12f);
        }
        int zone = zoneHit(externalUninstallZone, rawX, rawY) ? 2
                : zoneHit(externalCancelZone, rawX, rawY) ? 1 : 0;
        if (zone != externalHoverZone) {
            externalHoverZone = zone;
            if (externalCancelZone != null) {
                styleDragZone(externalCancelZone, zone == 1, false);
            }
            if (externalUninstallZone != null) {
                styleDragZone(externalUninstallZone, zone == 2, true);
            }
            if (zone != 0 && externalDragIcon != null) {
                externalDragIcon.performHapticFeedback(
                        android.view.HapticFeedbackConstants.CLOCK_TICK);
            }
        }
        // Placeholder sel grid di posisi target.
        if (externalPlaceholder != null && homeCanvas != null
                && homeCanvas.getWidth() > 0) {
            int[] loc = new int[2];
            homeCanvas.getLocationOnScreen(loc);
            float relX = rawX - loc[0];
            float relY = rawY - loc[1];
            boolean inside = relX >= -dp(20) && relY >= -dp(20)
                    && relX <= homeCanvas.getWidth() + dp(20)
                    && relY <= homeCanvas.getHeight() + dp(20);
            externalPlaceholder.setVisibility(
                    inside && zone == 0 ? View.VISIBLE : View.INVISIBLE);
            if (inside) {
                int cols = Math.max(1, cols());
                int slotW = homeCanvas.getWidth() / cols;
                int cellW = dp(78);
                int cellH = dp(showLabels() ? 94 : 78);
                int rowH = cellH + dp(12);
                int col = Math.max(0, Math.min(cols - 1,
                        (int) (relX / Math.max(1, slotW))));
                int row = Math.max(0, (int) (relY / Math.max(1, rowH)));
                int px = loc[0] + col * slotW + (slotW - cellW) / 2;
                int py = loc[1] + row * rowH;
                externalPlaceholder.setTranslationX(px);
                externalPlaceholder.setTranslationY(py);
            }
        }
    }

    private void finishExternalDrag(float rawX, float rawY, boolean drop) {
        AppEntry e = externalDragEntry;
        int zone = drop
                ? (zoneHit(externalUninstallZone, rawX, rawY) ? 2
                        : zoneHit(externalCancelZone, rawX, rawY) ? 1 : 0)
                : 0;
        final FrameLayout overlay = externalDragOverlay;
        externalDragOverlay = null;
        externalDragIcon = null;
        externalPlaceholder = null;
        externalCancelZone = null;
        externalUninstallZone = null;
        externalDragEntry = null;
        externalHoverZone = 0;
        draggingIcon = false;
        dragEntry = null;
        dragCancelAction = null;
        if (overlay != null) {
            overlay.animate().alpha(0f).setDuration(140)
                    .withEndAction(() -> {
                        if (rootView != null) rootView.removeView(overlay);
                    }).start();
        }
        if (home != null) {
            home.animate().cancel();
            home.animate().scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(190)
                    .setInterpolator(new PathInterpolator(
                            0.05f, 0.7f, 0.1f, 1f))
                    .withEndAction(() -> home.setLayerType(
                            View.LAYER_TYPE_NONE, null))
                    .start();
        }
        if (!drop || e == null || zone == 1) return;
        if (zone == 2) {
            try {
                startActivity(new Intent(Intent.ACTION_DELETE,
                        Uri.parse("package:" + e.pkg))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception ex) {
                toast("Tidak bisa mencopot " + e.label);
            }
            return;
        }
        if (homeCanvas != null && homeCanvas.getWidth() > 0
                && homeCanvas.getHeight() > 0) {
            int[] loc = new int[2];
            homeCanvas.getLocationOnScreen(loc);
            float relX = rawX - loc[0] - dp(39);
            float relY = rawY - loc[1] - dp(39);
            boolean inside = relX >= -dp(60) && relY >= -dp(60)
                    && relX <= homeCanvas.getWidth()
                    && relY <= homeCanvas.getHeight();
            if (inside) {
                Set<String> pinned = csvSet(pinnedKey(homePage));
                pinned.add(e.key);
                putCsv(pinnedKey(homePage), pinned);
                int cols = Math.max(1, cols());
                int slotW = homeCanvas.getWidth() / cols;
                int cellW = dp(78);
                int cellH = dp(showLabels() ? 94 : 78);
                int rowH = cellH + dp(12);
                int col = Math.max(0, Math.min(cols - 1,
                        Math.round((relX + dp(39)) / Math.max(1, slotW) - 0.5f)));
                int row = Math.max(0,
                        Math.round((relY + dp(39)) / Math.max(1, rowH) - 0.5f));
                int px = col * slotW + (slotW - cellW) / 2;
                int py = row * rowH;
                px = Math.max(0, Math.min(px,
                        Math.max(0, homeCanvas.getWidth() - cellW)));
                py = Math.max(0, Math.min(py,
                        Math.max(0, homeCanvas.getHeight() - cellH)));
                saveHomePosition(homePage, e.key,
                        px * 1000f / homeCanvas.getWidth(),
                        py * 1000f / homeCanvas.getHeight());
                refreshHome();
                toast(e.label + " ditambah ke halaman " + (homePage + 1));
            }
        }
    }

    /**
     * Menu tekan lama v1.38: ringkas, bukan daftar 12 baris.
     * Header + chip kunci, 4 tile cepat (Wallpaper, Widget,
     * Folder, Aplikasi), lalu 4 baris (Tampilan, Tersembunyi,
     * Halaman, Pengaturan). Tema ikon, style jam, drag bebas,
     * dan dot notifikasi pindah ke submenu Tampilan, jadi semua
     * fungsi lama tetap ada tapi menu cuma +-366dp, bukan 624dp.
     * View + animator jauh lebih sedikit: satu animasi kartu,
     * tanpa stagger per baris, ringan di 120Hz sweet2.
     * Bug lama diperbaiki: kunci desktop dulu langsung toggle
     * saat menu dibuka; sekarang hanya saat chip diketuk.
     */
    private void showHomeMenu() {
        if (homeMenuOpen || rootView == null) return;
        homeMenuOpen = true;
        refreshWallpaperBlur();

        homeMenuOverlay = new FrameLayout(this);
        homeMenuOverlay.setBackgroundColor(Color.argb(64, 0, 0, 0));
        homeMenuOverlay.setAlpha(0f);
        homeMenuOverlay.setOnClickListener(v -> closeHomeMenu());

        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int menuW = Math.min(dp(300), screenW - dp(28));

        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable menuBg = new GradientDrawable();
        menuBg.setColor(Color.rgb(34, 40, 44));
        menuBg.setCornerRadius(dp(24));
        menuBg.setStroke(dp(1), Color.argb(36, 255, 255, 255));
        menu.setBackground(menuBg);
        menu.setClipToOutline(true);
        menu.setElevation(dp(12));
        menu.setPadding(dp(14), dp(12), dp(14), dp(10));

        // Header: judul + halaman, chip kunci di kanan.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("Beranda", 17, Color.WHITE, true);
        title.setShadowLayer(0, 0, 0, 0);
        titleBox.addView(title);
        TextView sub = text("Halaman " + (homePage + 1)
                + " · " + clockStyleName(), 12,
                Color.argb(170, 255, 255, 255), false);
        sub.setShadowLayer(0, 0, 0, 0);
        titleBox.addView(sub);
        header.addView(titleBox, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView lockChip = text("", 12, Color.WHITE, true);
        lockChip.setShadowLayer(0, 0, 0, 0);
        lockChip.setGravity(Gravity.CENTER);
        lockChip.setPadding(dp(12), dp(8), dp(12), dp(8));
        lockChip.setMinHeight(dp(44));
        updateLockChip(lockChip);
        lockChip.setContentDescription("Kunci desktop");
        lockChip.setOnClickListener(v -> {
            prefs.edit().putBoolean("lockDesktop", !lockDesktop()).apply();
            updateLockChip(lockChip);
            toast(lockDesktop() ? "Desktop terkunci"
                    : "Desktop dibuka");
        });
        header.addView(lockChip);
        menu.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // 4 tile cepat.
        LinearLayout tiles = new LinearLayout(this);
        tiles.setOrientation(LinearLayout.HORIZONTAL);
        String[] tileIcons = {"▦", "⊞", "▭", "⠿"};
        String[] tileLabels = {"Wallpaper", "Widget", "Folder",
                "Aplikasi"};
        int[] tilePick = {0, 9, 8, 1};
        for (int i = 0; i < tileLabels.length; i++) {
            final int which = tilePick[i];
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(4), dp(10), dp(4), dp(8));
            tile.setBackground(menuRipple(Color.argb(30, 255, 255, 255),
                    16));
            tile.setContentDescription(tileLabels[i]);
            TextView ic = text(tileIcons[i], 20, accentColor(), true);
            ic.setShadowLayer(0, 0, 0, 0);
            ic.setGravity(Gravity.CENTER);
            tile.addView(ic);
            TextView lb = text(tileLabels[i], 11, Color.WHITE, false);
            lb.setShadowLayer(0, 0, 0, 0);
            lb.setGravity(Gravity.CENTER);
            lb.setMaxLines(1);
            LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lbLp.topMargin = dp(4);
            tile.addView(lb, lbLp);
            tile.setOnClickListener(v -> {
                closeHomeMenu();
                handler.postDelayed(() -> homeMenuPick(which), 100);
            });
            LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(
                    0, dp(72), 1f);
            if (i > 0) tileLp.leftMargin = dp(8);
            tiles.addView(tile, tileLp);
        }
        LinearLayout.LayoutParams tilesLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tilesLp.topMargin = dp(10);
        menu.addView(tiles, tilesLp);

        // 4 baris utama.
        String themeShort = iconThemeLabel()
                .replace("Tema ikon: ", "");
        menu.addView(menuRow("◐", "Tampilan",
                themeShort + " · " + clockStyleName(), v -> {
                    closeHomeMenu();
                    handler.postDelayed(this::showAppearanceMenu, 100);
                }));
        menu.addView(menuRow("◑", "Aplikasi tersembunyi", null, v -> {
            closeHomeMenu();
            handler.postDelayed(() -> homeMenuPick(5), 100);
        }));
        menu.addView(menuRow("▦",
                homePage == 0 ? "Halaman kedua" : "Halaman pertama",
                null, v -> {
                    closeHomeMenu();
                    handler.postDelayed(() -> homeMenuPick(10), 100);
                }));
        menu.addView(menuRow("⌂", "Pengaturan", null, v -> {
            closeHomeMenu();
            handler.postDelayed(() -> homeMenuPick(6), 100);
        }));

        // Ukur tinggi asli supaya posisi tidak meleset.
        menu.measure(View.MeasureSpec.makeMeasureSpec(menuW,
                        View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,
                        View.MeasureSpec.UNSPECIFIED));
        int menuH = menu.getMeasuredHeight();
        int left = Math.round(Math.max(dp(14),
                Math.min(downX - menuW / 2f, screenW - menuW - dp(14))));
        boolean below = downY + menuH + dp(28) < screenH - navInset;
        int top = Math.round(below ? downY + dp(14)
                : Math.max(statusInset + dp(14), downY - menuH - dp(14)));
        // Jepit juga bila menu lebih tinggi dari ruang di atas.
        top = Math.max(statusInset + dp(8),
                Math.min(top, Math.max(statusInset + dp(8),
                        screenH - navInset - menuH - dp(8))));
        FrameLayout.LayoutParams menuLp =
                new FrameLayout.LayoutParams(menuW, menuH);
        menuLp.leftMargin = left;
        menuLp.topMargin = top;
        homeMenuOverlay.addView(menu, menuLp);
        rootView.addView(homeMenuOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        menu.setPivotX(Math.max(0, Math.min(menuW, downX - left)));
        menu.setPivotY(below ? 0 : menuH);
        menu.setScaleX(0.92f);
        menu.setScaleY(0.92f);
        menu.setAlpha(0f);
        menu.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        homeMenuOverlay.animate().cancel();
        homeMenuOverlay.animate().alpha(1f).setDuration(110).start();
        menu.animate().cancel();
        menu.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(180)
                .setInterpolator(new PathInterpolator(0.05f, 0.7f, 0.1f, 1f))
                .withEndAction(() -> menu.setLayerType(
                        View.LAYER_TYPE_NONE, null))
                .start();
        if (home != null) {
            home.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            home.animate().cancel();
            home.animate().scaleX(0.975f).scaleY(0.975f).alpha(0.9f)
                    .setDuration(170)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
        }
    }

    private void updateLockChip(TextView chip) {
        boolean locked = lockDesktop();
        chip.setText(locked ? "⚿ Terkunci" : "⚿ Kunci");
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(999));
        bg.setColor(locked ? accentColor()
                : Color.argb(36, 255, 255, 255));
        chip.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.argb(70, 255, 255, 255)),
                bg, null));
        chip.setTextColor(Color.WHITE);
    }

    private RippleDrawable menuRipple(int color, float radiusDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radiusDp));
        return new RippleDrawable(
                ColorStateList.valueOf(Color.argb(60, 255, 255, 255)),
                bg, null);
    }

    /** Satu baris menu ringkas: badge ikon, label, nilai, chevron. */
    private View menuRow(String icon, String label, String value,
                         View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), 0, dp(8), 0);
        row.setBackground(menuRipple(Color.TRANSPARENT, 14));
        row.setContentDescription(label);
        TextView badge = text(icon, 15, accentColor(), true);
        badge.setShadowLayer(0, 0, 0, 0);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(Color.argb(34, 255, 255, 255));
        badge.setBackground(badgeBg);
        row.addView(badge, new LinearLayout.LayoutParams(dp(34), dp(34)));
        TextView lb = text(label, 15, Color.WHITE, false);
        lb.setShadowLayer(0, 0, 0, 0);
        lb.setMaxLines(1);
        lb.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lbLp.leftMargin = dp(12);
        row.addView(lb, lbLp);
        if (value != null) {
            TextView val = text(value, 12,
                    Color.argb(165, 255, 255, 255), false);
            val.setShadowLayer(0, 0, 0, 0);
            val.setMaxLines(1);
            val.setEllipsize(android.text.TextUtils.TruncateAt.END);
            val.setGravity(Gravity.END);
            LinearLayout.LayoutParams valLp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            valLp.leftMargin = dp(8);
            row.addView(val, valLp);
        }
        TextView chev = text("›", 18, Color.argb(150, 255, 255, 255),
                false);
        chev.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams chevLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        chevLp.leftMargin = dp(6);
        row.addView(chev, chevLp);
        row.setOnClickListener(click);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        rowLp.topMargin = dp(2);
        row.setLayoutParams(rowLp);
        return row;
    }

    /** Submenu Tampilan: fungsi lama yang jarang dipakai. */
    private void showAppearanceMenu() {
        String[] items = {iconThemeLabel(),
                "Style jam · " + clockStyleName(),
                freeDragLabel(), "Dot notifikasi"};
        String[] icons = {"◐", "◷", "✥", "●"};
        prettyMenu("Tampilan", "Tema, jam, dan perilaku beranda",
                items, icons, which -> {
                    if (which == 0) chooseIconPack();
                    else if (which == 1) chooseClockStyle();
                    else if (which == 2) setFreeDrag(!freeDrag());
                    else homeMenuPick(7);
                });
    }

    private void closeHomeMenu() {
        if (!homeMenuOpen) return;
        homeMenuOpen = false;
        refreshWallpaperBlur();
        final FrameLayout overlay = homeMenuOverlay;
        homeMenuOverlay = null;
        if (home != null) {
            home.animate().cancel();
            home.animate().scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(170)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .withEndAction(() -> home.setLayerType(
                            View.LAYER_TYPE_NONE, null))
                    .start();
        }
        if (overlay == null) return;
        View menu = overlay.getChildCount() > 0 ? overlay.getChildAt(0) : null;
        overlay.animate().cancel();
        overlay.animate().alpha(0f).setDuration(140).start();
        if (menu != null) {
            menu.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            menu.animate().cancel();
            menu.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f)
                    .setDuration(150)
                    .setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f))
                    .withEndAction(() -> {
                        if (rootView != null) rootView.removeView(overlay);
                    })
                    .start();
        } else if (rootView != null) {
            rootView.removeView(overlay);
        }
    }

    private void homeMenuPick(int which) {
        switch (which) {
            case 0:
                try {
                    startActivity(Intent.createChooser(
                            new Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper"));
                } catch (Exception ex) {
                    Toast.makeText(this, "Wallpaper tidak tersedia",
                            Toast.LENGTH_SHORT).show();
                }
                break;
            case 1: openDrawer(false); break;
            case 2: chooseIconPack(); break;
            case 3: setFreeDrag(!freeDrag()); break;
            case 4: chooseClockStyle(); break;
            case 5: showHidden(); break;
            case 6: openSettings(); break;
            case 7:
                startActivity(new Intent(
                        "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                break;
            case 8: createFolderDialog(null, homePage); break;
            case 9: showWidgetPicker(homePage); break;
            case 10: setHomePage(1 - homePage, true); break;
        }
    }

    /** Kelola aplikasi tersembunyi: centang = sembunyi dari drawer,
     *  beranda, dock, saran, dan pencarian. */
    private void showHidden() {
        if (allApps.isEmpty()) {
            toast("Daftar aplikasi belum termuat");
            return;
        }
        // Satu baris per ikon launcher (v1.39): aplikasi dua ikon
        // bisa disembunyikan per ikon.
        List<AppEntry> entries = new ArrayList<>(allApps);
        Collections.sort(entries,
                (a, b) -> a.label.compareToIgnoreCase(b.label));
        Set<String> hidden = csvSet("hidden");
        String[] labels = new String[entries.size()];
        boolean[] checked = new boolean[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            labels[i] = entries.get(i).label;
            checked[i] = hidden.contains(entries.get(i).key);
        }
        new AlertDialog.Builder(this)
                .setTitle("Aplikasi tersembunyi (" + hidden.size() + ")")
                .setMultiChoiceItems(labels, checked,
                        (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Simpan", (d, w) -> {
                    Set<String> next = new LinkedHashSet<>();
                    for (int i = 0; i < entries.size(); i++) {
                        if (checked[i]) next.add(entries.get(i).key);
                    }
                    putCsv("hidden", next);
                    filterDirty = true;
                    applyFilter();
                    refreshHome();
                    toast(next.size() + " aplikasi disembunyikan");
                    if (settingsOpen && "drawer".equals(settingsCategory)) {
                        showSettingsCategory("drawer");
                    }
                })
                .setNegativeButton("Batal", null)
                .setNeutralButton("Tampilkan semua", (d, w) -> {
                    putCsv("hidden", new LinkedHashSet<>());
                    filterDirty = true;
                    applyFilter();
                    refreshHome();
                    toast("Semua aplikasi ditampilkan");
                })
                .show();
    }

    // ---------- Settings ala Lawnchair ----------
    private void openSettings() {
        settingsOpen = true;
        refreshWallpaperBlur();
        settingsPage.setVisibility(View.VISIBLE);
        showSettingsList();
    }

    private void closeSettings() {
        settingsOpen = false;
        refreshWallpaperBlur();
        settingsCategory = null;
        settingsPage.setVisibility(View.GONE);
        refreshHome();
        tickClock();
    }

    private TextView sText(String s, float sp, int color, boolean bold) {
        TextView t = text(s, sp, color, bold);
        t.setShadowLayer(0, 0, 0, 0);
        return t;
    }

    private LinearLayout settingCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(28, 33, 32));
        bg.setCornerRadius(dp(18));
        card.setBackground(bg);
        card.setPadding(dp(18), dp(6), dp(18), dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(4);
        settingsContent.addView(card, lp);
        return card;
    }

    private void categoryRow(String icon, String title, String subtitle, String category) {
        LinearLayout card = settingCard();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(14), 0, dp(14));
        TextView ic = sText(icon, 20, Color.argb(220, 255, 255, 255), false);
        ic.setGravity(Gravity.CENTER);
        row.addView(ic, new LinearLayout.LayoutParams(dp(44),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(sText(title, 18, Color.WHITE, false));
        texts.addView(sText(subtitle, 14, Color.argb(190, 220, 230, 228), false));
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(v -> showSettingsCategory(category));
        card.addView(row);
    }

    private void showSettingsList() {
        settingsCategory = null;
        settingsContent.removeAllViews();
        TextView title = sText("Settings", 34, Color.WHITE, false);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.bottomMargin = dp(18);
        settingsContent.addView(title, titleLp);
        categoryRow("✦", "Sweet2 Tweaks", "Preset optimal Redmi Note 12 Pro 4G", "sweet2");
        categoryRow("⬢", "Ekosistem Mora", "Root KazeSU · modul Mora", "ecosystem");
        categoryRow("⚙", "General", "Colors, icon packs, notification dots", "general");
        categoryRow("⌂", "Home screen", "Style jam, grid, icons", "home");
        categoryRow("◉", "At a Glance", "Style jam, what to show", "glance");
        categoryRow("☆", "Dock", "Search bar, icon count", "dock");
        categoryRow("▦", "App drawer", "Tab kategori, hidden apps, icons", "drawer");
        categoryRow("⌕", "Search bar", "Web suggestions, global search", "search");
        categoryRow("▭", "Folders", "Folder aplikasi halaman 1 & 2", "folders");
        categoryRow("▦", "Widgets", "Widget Android asli halaman 1 & 2", "widgets");
        categoryRow("∿", "Gestures", "Taps, swipes, cubit, dua jari", "gestures");
        categoryRow("↺", "Backup and restore", "Save current setup, restore backups", "backup");
        categoryRow("ⓘ", "About", "Mora Launcher", "about");
    }

    private void settingsHeader(String title) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = sText("‹", 34, Color.WHITE, false);
        back.setPadding(0, 0, dp(14), 0);
        back.setOnClickListener(v -> showSettingsList());
        header.addView(back);
        header.addView(sText(title, 26, Color.WHITE, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        settingsContent.addView(header, lp);
    }

    private interface RowAction { void run(); }

    private void valueRow(LinearLayout card, String title, String value, RowAction action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(14), 0, dp(14));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(sText(title, 16, Color.WHITE, false));
        if (value != null) texts.addView(sText(value, 13,
                Color.argb(190, 220, 230, 228), false));
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(sText("›", 20, Color.argb(150, 255, 255, 255), false));
        if (action != null) row.setOnClickListener(v -> action.run());
        card.addView(row);
    }

    private void toggleRow(LinearLayout card, String title, String subtitle,
                           String key, boolean def, RowAction after) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(sText(title, 16, Color.WHITE, false));
        if (subtitle != null) texts.addView(sText(subtitle, 13,
                Color.argb(190, 220, 230, 228), false));
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setChecked(pref(key, def));
        sw.setOnCheckedChangeListener((b, checked) -> {
            prefs.edit().putBoolean(key, checked).apply();
            if (after != null) after.run();
        });
        row.addView(sw);
        card.addView(row);
    }

    private void showSettingsCategory(String category) {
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
                        "hz120", true, this::applyRefreshRate);
                toggleRow(card, "Animasi drawer", "Matikan untuk rasa paling ringan",
                        "drawerAnim", true, null);
                toggleRow(card, "Mode hemat", "60Hz + animasi drawer mati",
                        "batterySaver", false, () -> {
                            boolean saver = pref("batterySaver", false);
                            prefs.edit().putBoolean("hz120", !saver)
                                    .putBoolean("drawerAnim", !saver).apply();
                            applyRefreshRate();
                            showSettingsCategory("sweet2");
                        });
                valueRow(card, "Bersihkan cache ikon", iconCache.size() + " ikon tersimpan",
                        () -> {
                            iconCache.evictAll();
                            refreshAdapters();
                            showSettingsCategory("sweet2");
                        });
                valueRow(card, "Muat ulang daftar aplikasi", allApps.size() + " aplikasi",
                        () -> { loadAppsAsync(); toast("Memuat ulang aplikasi"); });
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
                            refreshAmbientColor();
                            refreshHome();
                            showSettingsCategory("general");
                        });
                toggleRow(card, "Label ikon", "Nama aplikasi di beranda",
                        "labels", true, this::refreshAdapters);
                toggleRow(card, "Notification dots + angka",
                        "Badge jumlah notifikasi di semua aplikasi",
                        "dots", true, this::refreshAdapters);
                valueRow(card, "Gaya badge", badgeStyleName()
                                + " · angka / titik saja / mati",
                        this::chooseBadgeStyle);
                valueRow(card, "Bentuk ikon", iconShapeName()
                                + " · ala Lawnchair",
                        this::chooseIconShape);
                valueRow(card, "Akses notification dots", "Aktifkan akses listener",
                        () -> startActivity(new Intent(
                                "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")));
                toggleRow(card, "Tema ikon GrapheneOS",
                        "Nyala: semua aplikasi mono hitam-putih. Mati: ikon asli",
                        "monoIcons", true, () -> {
                            prefs.edit().remove("iconPackPkg").apply();
                            applyIconTheme();
                            showSettingsCategory("general");
                        });
                valueRow(card, "Icon pack eksternal",
                        iconPackPkg().isEmpty()
                                ? "Mono/asli · ketuk untuk pilih pack terpasang"
                                : iconPackLabel(iconPackPkg()),
                        this::chooseIconPack);
                valueRow(card, "Wallpaper blur", wallpaperBlurLabel()
                                + (crossBlurEnabled() ? ""
                                        : " · blur sistem nonaktif di ROM"),
                        this::chooseWallpaperBlur);
                valueRow(card, "Kekuatan blur",
                        String.valueOf(prefs.getInt(
                                "wallpaperBlurRadius", 40)),
                        this::chooseWallpaperBlurRadius);
                break;
            }
            case "home": {
                settingsHeader("Home screen");
                LinearLayout card = settingCard();
                valueRow(card, "Style jam", clockStyleName()
                                + " · Default tetap tampilan sekarang",
                        this::chooseClockStyle);
                valueRow(card, "Kolom grid", String.valueOf(cols()),
                        () -> chooseInt("Kolom grid", new int[]{4, 5, 6}, cols(), v -> {
                            prefs.edit().putInt("cols", v).apply();
                            refreshHome(); showSettingsCategory("home");
                        }));
                valueRow(card, "Ukuran ikon", iconDp() + "dp",
                        () -> chooseInt("Ukuran ikon (dp)", new int[]{48, 56, 64}, iconDp(), v -> {
                            prefs.edit().putInt("iconDp", v).apply();
                            refreshAdapters(); showSettingsCategory("home");
                        }));
                toggleRow(card, "Label ikon", null, "labels", true, this::refreshAdapters);
                toggleRow(card, "Tema ikon GrapheneOS",
                        "Nyala: mono hitam-putih. Mati: ikon asli",
                        "monoIcons", true, () -> {
                            prefs.edit().remove("iconPackPkg").apply();
                            applyIconTheme();
                            showSettingsCategory("home");
                        });
                valueRow(card, "Icon pack eksternal",
                        iconPackPkg().isEmpty()
                                ? "Mono/asli · ketuk untuk pilih pack terpasang"
                                : iconPackLabel(iconPackPkg()),
                        this::chooseIconPack);
                valueRow(card, "Wallpaper blur", wallpaperBlurLabel(),
                        this::chooseWallpaperBlur);
                valueRow(card, "Bentuk ikon", iconShapeName()
                                + " · bulat/squircle/tetes/segi enam",
                        this::chooseIconShape);
                toggleRow(card, "Gelembung kategori Smart",
                        "Chip Sosial/Media/Game/Sistem/Lainnya di "
                                + "beranda, ketuk membuka kategorinya",
                        "smartBubbles", false, this::buildCategoryBubbles);
                toggleRow(card, "Kunci desktop",
                        "Layout tidak bisa diubah: drag, pin, folder, "
                                + "dock & uninstall dari menu dikunci",
                        "lockDesktop", false, null);
                toggleRow(card, "Drag bebas ikon (on/off)",
                        "Nyala: tekan lama lalu geser ke mana pun. "
                                + "Mati: ikon snap ke grid simetris",
                        "freePos", true, () -> {
                            snapAnimate = true;
                            rebuildHomeCanvas();
                        });
                valueRow(card, "Atur ulang posisi ikon",
                        "Kembali ke susunan grid", () -> {
                            prefs.edit().remove("homePos")
                                    .remove("homePos2").apply();
                            rebuildHomeCanvas();
                            toast("Posisi ikon diatur ulang");
                        });
                valueRow(card, "Halaman beranda",
                        "Halaman " + (homePage + 1) + " dari 2 · geser kiri "
                                + "ke halaman 2, sekali lagi ke Statistik",
                        () -> {
                            setHomePage(1 - homePage, true);
                            showSettingsCategory("home");
                        });
                valueRow(card, "Folder baru",
                        "Di halaman " + (homePage + 1),
                        () -> createFolderDialog(null, homePage));
                valueRow(card, "Reset beranda & dock", null, () -> {
                    for (WidgetItem w : widgetItems()) {
                        try { widgetHost.deleteAppWidgetId(w.id); }
                        catch (Exception ignored) { }
                    }
                    widgetViewCache.clear();
                    widgetSizeCache.clear();
                    // Pending bind/configure ikut reset: hasil dialog
                    // lama tidak boleh memasang widget sesudah reset.
                    discardPendingWidget();
                    prefs.edit().remove("appWidgets")
                            .remove("pinned").remove("pinned2")
                            .remove("dock").remove("homePos")
                            .remove("homePos2").remove("folders").apply();
                    homePage = 0;
                    updatePageDots();
                    ensureDefaults(); refreshHome(); toast("Beranda direset");
                });
                break;
            }
            case "glance": {
                settingsHeader("At a Glance");
                LinearLayout card = settingCard();
                valueRow(card, "Style jam", clockStyleName()
                                + " · Default tetap tampilan sekarang",
                        this::chooseClockStyle);
                toggleRow(card, "Tampilkan kartu At a Glance", null,
                        "glanceShow", true, this::applyGlanceVisibility);
                toggleRow(card, "Baterai", null, "glanceBattery", true, this::tickClock);
                toggleRow(card, "Sisa storage", null, "glanceStorage", true, this::tickClock);
                toggleRow(card, "Widget cuaca",
                        "Cuaca real Open-Meteo + jam di kartu At a Glance",
                        "widgetWeather", true, () -> {
                            refreshGlanceNow();
                            if (pref("widgetWeather", true)) {
                                if (!hasPerm(Manifest.permission
                                        .ACCESS_COARSE_LOCATION)) {
                                    requestWeatherPerm();
                                } else {
                                    refreshWeather(true);
                                }
                            }
                            showSettingsCategory("glance");
                        });
                valueRow(card, "Perbarui cuaca sekarang",
                        weatherStatusLabel(),
                        () -> {
                            refreshWeather(true);
                            showSettingsCategory("glance");
                        });
                break;
            }
            case "dock": {
                settingsHeader("Dock");
                LinearLayout card = settingCard();
                toggleRow(card, "Search bar Fennec", "Di bawah dock",
                        "dockSearch", true, this::applyDockSearchVisibility);
                toggleRow(card, "Dock otomatis tersering",
                        "Aplikasi tersering menggantikan yang paling jarang dipakai",
                        "dockAuto", true, this::refreshDock);
                toggleRow(card, "Ring aplikasi sering dipakai",
                        "Lingkaran aksen di ikon dock tersering",
                        "dockRing", true, this::refreshDock);
                valueRow(card, "Jumlah ikon dock",
                        String.valueOf(prefs.getInt("dockMax", 4)),
                        () -> chooseInt("Jumlah ikon dock", new int[]{3, 4, 5},
                                prefs.getInt("dockMax", 4), v -> {
                                    prefs.edit().putInt("dockMax", v).apply();
                                    refreshDock(); showSettingsCategory("dock");
                                }));
                break;
            }
            case "drawer": {
                settingsHeader("App drawer");
                LinearLayout card = settingCard();
                valueRow(card, "Aplikasi tersembunyi",
                        csvSet("hidden").size()
                                + " disembunyikan · ketuk untuk kelola",
                        this::showHidden);
                valueRow(card, "Kolom drawer", String.valueOf(drawerCols()),
                        () -> chooseInt("Kolom drawer", new int[]{4, 5}, drawerCols(), v -> {
                            prefs.edit().putInt("drawerCols", v).apply();
                            applyDrawerLayout();
                            showSettingsCategory("drawer");
                        }));
                valueRow(card, "Ukuran ikon drawer", drawerIconDp() + "dp",
                        () -> chooseInt("Ukuran ikon drawer", new int[]{56, 62, 64, 72},
                                drawerIconDp(), v -> {
                                    prefs.edit().putInt("drawerIconDp", v).apply();
                                    applyDrawerLayout();
                                    showSettingsCategory("drawer");
                                }));
                toggleRow(card, "Baris saran", "4 ikon di atas All apps",
                        "suggestions", true, null);
                toggleRow(card, "Tab kategori drawer",
                        "Semua/Sering/Sosial/Media/Game/Sistem/Lainnya "
                                + "ala Nova",
                        "drawerTabs", true, () -> {
                            filterDirty = true;
                            applyFilter();
                        });
                toggleRow(card, "Label ikon drawer",
                        "Nama aplikasi di bawah ikon drawer ala Nova",
                        "drawerLabels", false, this::applyDrawerLayout);
                break;
            }
            case "search": {
                settingsHeader("Search bar");
                LinearLayout card = settingCard();
                toggleRow(card, "Search bar Fennec", "Di bawah dock",
                        "dockSearch", true, this::applyDockSearchVisibility);
                toggleRow(card, "Smart Search kalkulator & konverter",
                        "Ketik 12*8 atau 10 km ke mil di drawer",
                        "smartCalc", true, null);
                toggleRow(card, "Pencarian pintar",
                        "Alias wa/ig/tt, inisial, fuzzy, aplikasi tersering naik",
                        "smartSearch", true, () -> {
                            filterDirty = true; applyFilter();
                        });
                toggleRow(card, "Web suggestions",
                        "Saran pencarian web di drawer (DuckDuckGo)",
                        "webSuggestions", true, null);
                toggleRow(card, "Cari kontak",
                        "Kontak ikut muncul saat mencari di drawer",
                        "searchContacts", true, () -> {
                            if (pref("searchContacts", true)
                                    && !hasPerm(
                                            Manifest.permission.READ_CONTACTS)) {
                                requestSearchPerms(true);
                            }
                        });
                toggleRow(card, "Cari file",
                        "Foto, video, audio & unduhan ikut dicari",
                        "searchFiles", true, () -> {
                            if (pref("searchFiles", true)
                                    && !hasPerm(Manifest.permission
                                            .READ_MEDIA_IMAGES)) {
                                requestSearchPerms(false);
                            }
                        });
                valueRow(card, "Mesin pencari", searchEngineName(), this::chooseSearchEngine);
                valueRow(card, "Cari aplikasi", "Buka drawer dengan pencarian",
                        () -> { closeSettings(); openDrawer(true); });
                break;
            }
            case "widgets": {
                settingsHeader("Widgets");
                LinearLayout card = settingCard();
                valueRow(card, "Tambah widget Android",
                        "Di halaman " + (homePage + 1)
                                + " · widget asli aplikasi terpasang",
                        () -> showWidgetPicker(homePage));
                valueRow(card, "Tambah di halaman "
                                + (2 - homePage), null,
                        () -> showWidgetPicker(1 - homePage));
                List<WidgetItem> widgets = widgetItems();
                if (widgets.isEmpty()) {
                    valueRow(card, "Belum ada widget",
                            "Tekan lama area kosong beranda lalu "
                                    + "pilih Widget Android", null);
                } else {
                    for (WidgetItem w : widgets) {
                        valueRow(card, widgetItemLabel(w),
                                "Halaman " + (w.page + 1) + " · "
                                        + w.wDp + "×" + w.hDp
                                        + "dp · ketuk untuk atur/hapus",
                                () -> showWidgetMenu(w));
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
                valueRow(card, "Folder baru",
                        "Di halaman " + (homePage + 1)
                                + " · atau tekan lama aplikasi",
                        () -> createFolderDialog(null, homePage));
                List<Folder> folderList = folders();
                if (folderList.isEmpty()) {
                    valueRow(card, "Belum ada folder",
                            "Buat folder lalu pilih aplikasinya", null);
                }
                for (Folder f : folderList) {
                    final String fid = f.id;
                    valueRow(card, f.name,
                            f.pkgs.size() + " aplikasi · halaman "
                                    + (f.page + 1)
                                    + " · ketuk untuk kelola",
                            () -> folderMenu(fid));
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
                        gestureActionLabel(prefs.getString(
                                "gestureDoubleTapAction", "sleep")),
                        () -> chooseGestureAction("Aksi ketuk dua kali",
                                "gestureDoubleTapAction", "sleep"));
                toggleRow(card, "Geser kanan", "Aksi dari beranda",
                        "gestureSwipeRight", true, null);
                valueRow(card, "Aksi geser kanan",
                        gestureActionLabel(prefs.getString(
                                "gestureSwipeRightAction", "none")),
                        () -> chooseGestureAction("Aksi geser kanan",
                                "gestureSwipeRightAction", "none"));
                valueRow(card, "Aksi geser kiri",
                        gestureActionLabel(prefs.getString(
                                "gestureSwipeLeftAction", "stats")),
                        () -> chooseGestureAction("Aksi geser kiri",
                                "gestureSwipeLeftAction", "stats"));
                valueRow(card, "Cubit masuk (pinch in)",
                        gestureActionLabel(prefs.getString(
                                "gesturePinchInAction", "settings")),
                        () -> chooseGestureAction("Cubit masuk",
                                "gesturePinchInAction", "settings"));
                valueRow(card, "Cubit keluar (pinch out)",
                        gestureActionLabel(prefs.getString(
                                "gesturePinchOutAction", "drawer")),
                        () -> chooseGestureAction("Cubit keluar",
                                "gesturePinchOutAction", "drawer"));
                valueRow(card, "Dua jari geser bawah",
                        gestureActionLabel(prefs.getString(
                                "gestureTwoDownAction", "notifications")),
                        () -> chooseGestureAction("Dua jari geser bawah",
                                "gestureTwoDownAction", "notifications"));
                valueRow(card, "Dua jari geser atas",
                        gestureActionLabel(prefs.getString(
                                "gestureTwoUpAction", "search")),
                        () -> chooseGestureAction("Dua jari geser atas",
                                "gestureTwoUpAction", "search"));
                toggleRow(card, "Tekan lama beranda", "Menu Mora Launcher",
                        "gestureLongPress", true, null);
                valueRow(card, "Durasi tekan lama",
                        prefs.getInt("longPressMs", 450) + "ms",
                        () -> chooseInt("Durasi tekan lama (ms)",
                                new int[]{400, 650, 1000},
                                prefs.getInt("longPressMs", 450), v -> {
                                    prefs.edit().putInt("longPressMs", v).apply();
                                    showSettingsCategory("gestures");
                                }));
                break;
            }
            case "backup": {
                settingsHeader("Backup and restore");
                LinearLayout card = settingCard();
                valueRow(card, "Backup layout + pengaturan",
                        csvSet("pinned").size() + " pin halaman 1 · "
                                + csvSet("pinned2").size()
                                + " pin halaman 2 · "
                                + folders().size() + " folder · "
                                + csvSet("dock").size() + " dock · "
                                + csvSet("hidden").size() + " tersembunyi · "
                                + "posisi ikon, tema, gestur ikut tersimpan",
                        this::exportSettings);
                valueRow(card, "Restore layout + pengaturan",
                        "Pilih file backup Mora Launcher", this::importSettings);
                break;
            }
            default: {
                settingsHeader("About");
                LinearLayout card = settingCard();
                valueRow(card, "Mora Launcher", "v1.38 · dibuat oleh Mora", null);
                valueRow(card, "Opening intro",
                        "Putar lagi animasi pembuka", this::showOpeningIntro);
                valueRow(card, "Native core", NativeCore.version()
                        + " · pencarian, ikon, statistik, backup", null);
                valueRow(card, "Perangkat", "Redmi Note 12 Pro 4G (sweet2)", null);
                valueRow(card, "Jadikan launcher bawaan", null, () -> {
                    try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); }
                    catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
                });
                break;
            }
        }
    }


    // ---------- Ekosistem Mora: root KazeSU + modul ----------
    private interface RootCallback { void done(boolean ok, String out); }

    private void runRoot(String cmd, RootCallback cb) {
        new Thread(() -> {
            StringBuilder out = new StringBuilder();
            boolean ok = false;
            try {
                Process proc = new ProcessBuilder("su", "-c", cmd)
                        .redirectErrorStream(true).start();
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(proc.getInputStream()))) {
                    String line;
                    while ((line = br.readLine()) != null) out.append(line).append('\n');
                }
                ok = proc.waitFor() == 0;
            } catch (Exception e) {
                out.append(String.valueOf(e.getMessage()));
            }
            boolean fOk = ok;
            String fOut = out.toString();
            handler.post(() -> cb.done(fOk, fOut));
        }, "mora-root").start();
    }

    private void requestRootEcosystem() {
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
                toast("Root aktif, " + moraModules.size() + " modul Mora");
            } else {
                rootStatus = "Root ditolak/tidak tersedia · cek izin di KazeSU";
                toast("Akses root ditolak");
            }
            if (settingsOpen && "ecosystem".equals(settingsCategory)) {
                showSettingsCategory("ecosystem");
            }
        });
    }

    private void moduleRow(LinearLayout card, String[] m) {
        String id = m[0].trim(), name = m[1].trim(), ver = m[2].trim();
        boolean disabled = "1".equals(m[4].trim());
        boolean remove = "1".equals(m[5].trim());
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(sText(name.isEmpty() ? id : name, 16, Color.WHITE, false));
        texts.addView(sText(id + (ver.isEmpty() ? "" : " · " + ver)
                        + (remove ? " · akan dihapus saat reboot"
                        : disabled ? " · nonaktif" : " · aktif"),
                13, Color.argb(190, 220, 230, 228), false));
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setChecked(!disabled && !remove);
        sw.setEnabled(!remove);
        sw.setOnCheckedChangeListener((b, checked) -> toggleModule(id, checked));
        row.addView(sw);
        card.addView(row);
    }

    private void toggleModule(String id, boolean enable) {
        if (!id.matches("[A-Za-z0-9_.-]+")) { toast("ID modul tidak valid"); return; }
        String cmd = enable
                ? "rm -f /data/adb/modules/" + id + "/disable"
                : "touch /data/adb/modules/" + id + "/disable";
        runRoot(cmd, (ok, out) -> {
            toast(ok ? (enable ? "Modul diaktifkan, reboot untuk menerapkan"
                    : "Modul dinonaktifkan, reboot untuk menerapkan")
                    : "Gagal mengubah modul");
            requestRootEcosystem();
        });
    }

    private void openKazeSu() {
        Intent i = getPackageManager().getLaunchIntentForPackage("com.kazesu.manager");
        if (i != null) startActivity(i);
        else toast("KazeSU Manager tidak ditemukan");
    }

    private void confirmRebootRoot() {
        new AlertDialog.Builder(this)
                .setTitle("Reboot perangkat?")
                .setMessage("Perubahan modul Mora diterapkan setelah reboot.")
                .setPositiveButton("Reboot", (d, w) ->
                        runRoot("reboot", (ok, out) -> {
                            if (!ok) toast("Reboot gagal, cek izin root");
                        }))
                .setNegativeButton("Batal", null)
                .show();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private String accentName() {
        if (pref("ambientAccent", false) && ambientColor != 0) {
            return "Ambient wallpaper";
        }
        int a = accentColor();
        if (a == Color.rgb(143, 216, 232)) return "Cyan";
        if (a == Color.rgb(64, 200, 180)) return "Teal";
        if (a == Color.rgb(255, 200, 90)) return "Emas";
        return "Pink";
    }

    private void chooseAccent() {
        String[] names = {"Pink", "Cyan", "Teal", "Emas"};
        int[] colors = {Color.rgb(255, 92, 138), Color.rgb(143, 216, 232),
                Color.rgb(64, 200, 180), Color.rgb(255, 200, 90)};
        prettyMenu("Warna aksen", null, names,
                new String[]{"●", "●", "●", "●"}, which -> {
                    prefs.edit().putInt("accent", colors[which])
                            .putBoolean("ambientAccent", false).apply();
                    ambientColor = 0;
                    refreshAdapters();
                    showSettingsCategory("general");
                });
    }

    private String searchEngineName() {
        String url = prefs.getString("searchUrl", "https://duckduckgo.com/");
        if (url.contains("google")) return "Google";
        if (url.contains("bing")) return "Bing";
        return "DuckDuckGo";
    }

    private void chooseSearchEngine() {
        String[] names = {"DuckDuckGo", "Google", "Bing"};
        String[] urls = {"https://duckduckgo.com/", "https://www.google.com/",
                "https://www.bing.com/"};
        prettyMenu("Mesin pencari", null, names,
                new String[]{"⌕", "⌕", "⌕"}, which -> {
                    prefs.edit().putString("searchUrl", urls[which]).apply();
                    showSettingsCategory("search");
                });
    }

    private void applyGlanceVisibility() {
        lastGlanceMs = 0L;
        if (glanceView != null) {
            glanceView.setVisibility(pref("glanceShow", true) ? View.VISIBLE : View.GONE);
        }
    }

    private void applyDockSearchVisibility() {
        if (webSearchBar != null) {
            webSearchBar.setVisibility(pref("dockSearch", true) ? View.VISIBLE : View.GONE);
        }
    }

    private void applySweet2Preset() {
        prefs.edit()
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
        applyRefreshRate();
        applyGlanceVisibility();
        applyDockSearchVisibility();
        refreshAdapters();
        toast("Preset optimal sweet2 diterapkan");
        showSettingsCategory("sweet2");
    }

    // ---------- Backup/restore: whitelist kunci + tipe + default ----------
    // Satu-satunya kunci yang ditulis backup dan diterima restore.
    // Format per baris: kunci=<b|i|s>:nilai. Restore menolak seluruh
    // file (atomik, tanpa apply sebagian) bila header hilang atau ada
    // baris tidak dikenal / salah tipe / nilai tidak valid, supaya
    // file teks sembarangan tidak bisa merusak prefs (crash-loop
    // ClassCastException saat launch berikutnya).
    private static final String BACKUP_HEADER = "# Mora Launcher backup";
    private static final String[][] BACKUP_KEYS = {
            // {kunci, tipe, default}
            {"pinned", "s", ""}, {"pinned2", "s", ""},
            {"dock", "s", ""}, {"hidden", "s", ""},
            {"homePos", "s", ""}, {"homePos2", "s", ""},
            {"folders", "s", ""}, {"launchCounts", "s", ""},
            {"searchUrl", "s", "https://duckduckgo.com/"},
            {"gestureDoubleTapAction", "s", "sleep"},
            {"iconPackPkg", "s", ""},
            {"gestureSwipeRightAction", "s", "none"},
            {"gestureSwipeLeftAction", "s", "stats"},
            {"gesturePinchInAction", "s", "settings"},
            {"gesturePinchOutAction", "s", "drawer"},
            {"gestureTwoDownAction", "s", "notifications"},
            {"gestureTwoUpAction", "s", "search"},
            {"cols", "i", "5"}, {"iconDp", "i", "56"},
            {"drawerCols", "i", "4"}, {"drawerIconDp", "i", "62"},
            {"dockMax", "i", "4"}, {"longPressMs", "i", "450"},
            {"clockStyle", "i", "0"},
            {"iconShape", "i", "0"}, {"badgeStyle", "i", "0"},
            {"wallpaperBlurMode", "i", "1"},
            {"wallpaperBlurRadius", "i", "40"},
            {"accent", "i", "-41846"}, // Color.rgb(255, 92, 138)
            {"hz120", "b", "true"}, {"drawerAnim", "b", "true"},
            {"batterySaver", "b", "false"}, {"labels", "b", "true"},
            {"dots", "b", "true"}, {"monoIcons", "b", "true"},
            {"freePos", "b", "true"}, {"glanceShow", "b", "true"},
            {"glanceBattery", "b", "true"}, {"glanceStorage", "b", "true"},
            {"dockSearch", "b", "true"}, {"dockAuto", "b", "true"},
            {"dockRing", "b", "true"}, {"dockButton", "b", "false"},
            {"suggestions", "b", "true"}, {"smartSearch", "b", "true"},
            {"webSuggestions", "b", "true"}, {"drawerGrid", "b", "true"},
            {"searchContacts", "b", "true"}, {"searchFiles", "b", "true"},
            {"widgetWeather", "b", "true"},
            {"gestureSwipeUp", "b", "true"}, {"gestureSwipeDown", "b", "true"},
            {"gestureDoubleTap", "b", "true"},
            {"gestureSwipeRight", "b", "true"},
            {"gestureLongPress", "b", "true"},
            {"lockDesktop", "b", "false"},
            {"ambientAccent", "b", "false"},
            {"smartBubbles", "b", "false"},
            {"smartCalc", "b", "true"},
            {"drawerTabs", "b", "true"},
            {"drawerLabels", "b", "false"},
    };

    /** Rentang wajar nilai int backup; null = bebas (warna aksen). */
    private static int[] backupIntRange(String key) {
        switch (key) {
            case "cols": case "drawerCols": return new int[]{3, 8};
            case "iconDp": case "drawerIconDp": return new int[]{32, 96};
            case "dockMax": return new int[]{1, 8};
            case "longPressMs": return new int[]{200, 2000};
            case "clockStyle": return new int[]{0, 8};
            case "iconShape": return new int[]{0, 5};
            case "badgeStyle": return new int[]{0, 2};
            case "wallpaperBlurMode": return new int[]{0, 2};
            case "wallpaperBlurRadius": return new int[]{0, 100};
            default: return null;
        }
    }

    private static int clampBackupInt(String key, int v) {
        int[] r = backupIntRange(key);
        return r == null ? v : Math.max(r[0], Math.min(r[1], v));
    }

    /**
     * Buang pref whitelist yang tipenya salah (sisa restore rusak
     * versi lama) dan clamp int di luar rentang, sebelum UI membaca
     * prefs. Tanpa ini satu nilai salah tipe = crash tiap launch.
     */
    private void sanitizePrefs() {
        SharedPreferences.Editor editor = null;
        java.util.Map<String, ?> all = prefs.getAll();
        for (String[] spec : BACKUP_KEYS) {
            Object v = all.get(spec[0]);
            if (v == null) continue;
            boolean ok = ("b".equals(spec[1]) && v instanceof Boolean)
                    || ("i".equals(spec[1]) && v instanceof Integer)
                    || ("s".equals(spec[1]) && v instanceof String);
            if (!ok) {
                if (editor == null) editor = prefs.edit();
                editor.remove(spec[0]);
            } else if (v instanceof Integer) {
                int clamped = clampBackupInt(spec[0], (Integer) v);
                if (clamped != (Integer) v) {
                    if (editor == null) editor = prefs.edit();
                    editor.putInt(spec[0], clamped);
                }
            }
        }
        if (editor != null) editor.apply();
    }

    private static boolean validPkgToken(String t) {
        return t.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*");
    }

    /**
     * Validasi satu nilai string backup. Mengembalikan nilai yang
     * boleh disimpan (homePos di-clamp 0..1000), atau null bila
     * tidak valid sehingga seluruh file ditolak.
     */
    private static String validateBackupString(String key, String value) {
        if (value.length() > 65536) return null;
        switch (key) {
            case "pinned": case "pinned2": case "dock": case "hidden": {
                if (value.isEmpty()) return value;
                for (String t : value.split(",", -1)) {
                    if (!validAppKeyToken(t)) return null;
                }
                return value;
            }
            case "homePos": case "homePos2": {
                if (value.isEmpty()) return value;
                StringBuilder out = new StringBuilder();
                for (String part : value.split(";", -1)) {
                    int eq = part.lastIndexOf('=');
                    if (eq <= 0 || !validAppKeyToken(part.substring(0, eq))) return null;
                    String[] xy = part.substring(eq + 1).split(":", -1);
                    if (xy.length != 2) return null;
                    try {
                        float x = Float.parseFloat(xy[0]);
                        float y = Float.parseFloat(xy[1]);
                        if (Float.isNaN(x) || Float.isNaN(y)
                                || Float.isInfinite(x) || Float.isInfinite(y)) return null;
                        x = Math.max(0f, Math.min(1000f, x));
                        y = Math.max(0f, Math.min(1000f, y));
                        if (out.length() > 0) out.append(';');
                        out.append(part, 0, eq + 1)
                                .append(String.format(Locale.US, "%.1f:%.1f", x, y));
                    } catch (NumberFormatException e) { return null; }
                }
                return out.toString();
            }
            case "folders": {
                if (value.isEmpty()) return value;
                String[] records = value.split(";", -1);
                if (records.length > 64) return null;
                Set<String> ids = new HashSet<>();
                for (String rec : records) {
                    String[] f = rec.split("~", -1);
                    if (f.length != 4) return null;
                    if (!f[0].matches("[A-Za-z0-9_]{1,32}")
                            || !ids.add(f[0])) return null;
                    if (!"0".equals(f[1]) && !"1".equals(f[1])) return null;
                    if (f[2].isEmpty() || f[2].length() > 40
                            || f[2].contains("=")) return null;
                    for (int i = 0; i < f[2].length(); i++) {
                        if (Character.isISOControl(f[2].charAt(i))) {
                            return null;
                        }
                    }
                    if (!f[3].isEmpty()) {
                        String[] pkgs = f[3].split(",", -1);
                        if (pkgs.length > 256) return null;
                        for (String t : pkgs) {
                            if (!validAppKeyToken(t)) return null;
                        }
                    }
                }
                return value;
            }
            case "launchCounts": {
                if (value.isEmpty()) return value;
                for (String part : value.split(",", -1)) {
                    int eq = part.lastIndexOf('=');
                    if (eq <= 0 || !validAppKeyToken(part.substring(0, eq))) return null;
                    try {
                        int n = Integer.parseInt(part.substring(eq + 1));
                        if (n < 0 || n > 1000000) return null;
                    } catch (NumberFormatException e) { return null; }
                }
                return value;
            }
            case "iconPackPkg":
                return value.isEmpty() || validPkgToken(value)
                        ? value : null;
            case "searchUrl":
                return (value.startsWith("https://") || value.startsWith("http://"))
                        && value.length() <= 512 ? value : null;
            case "gestureDoubleTapAction":
            case "gestureSwipeRightAction":
            case "gestureSwipeLeftAction":
            case "gesturePinchInAction":
            case "gesturePinchOutAction":
            case "gestureTwoDownAction":
            case "gestureTwoUpAction":
                switch (value) {
                    case "none": case "sleep": case "drawer": case "search":
                    case "notifications": case "settings": case "stats":
                    case "hidden":
                        return value;
                    default: return null;
                }
            default:
                return null;
        }
    }

    private void exportSettings() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "mora-launcher-layout-backup.txt");
        try { startActivityForResult(intent, 41); }
        catch (Exception e) { toast("Tidak bisa membuka penyimpanan"); }
    }

    private void importSettings() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        try { startActivityForResult(intent, 42); }
        catch (Exception e) { toast("Tidak bisa membuka file"); }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // Bind/configure widget: data sering null walau RESULT_OK,
        // jadi ditangani sebelum guard file backup di bawah.
        if (requestCode == REQ_WIDGET_BIND) {
            if (pendingWidgetId <= 0) return;
            if (resultCode == RESULT_OK) {
                configureOrFinishWidget();
            } else {
                cancelPendingWidget("Penambahan widget dibatalkan");
            }
            return;
        }
        if (requestCode == REQ_WIDGET_CONFIG) {
            if (pendingWidgetId <= 0) return;
            if (pendingWidgetExisting) {
                clearPendingWidget();
                rebuildHomeCanvas();
                if (resultCode == RESULT_OK) {
                    toast("Konfigurasi widget disimpan");
                }
            } else if (resultCode == RESULT_OK) {
                AppWidgetProviderInfo info = widgetManager
                        .getAppWidgetInfo(pendingWidgetId);
                if (info != null) finishAddWidget(info);
                else cancelPendingWidget("Widget gagal ditambah");
            } else {
                cancelPendingWidget("Penambahan widget dibatalkan");
            }
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        try {
            if (requestCode == 41) {
                StringBuilder sb = new StringBuilder();
                sb.append("# Mora Launcher backup v2: layout + pengaturan\n");
                sb.append("# Berisi pin beranda, posisi bebas ikon, dock, ")
                        .append("aplikasi tersembunyi, tema, dan gestur.\n");
                // Semua kunci whitelist selalu ditulis (termasuk kosong/
                // default) supaya restore benar-benar memulihkan keadaan
                // saat backup, bukan merge dengan keadaan sekarang.
                for (String[] spec : BACKUP_KEYS) {
                    Object v;
                    try {
                        if ("b".equals(spec[1])) {
                            v = prefs.getBoolean(spec[0],
                                    Boolean.parseBoolean(spec[2]));
                        } else if ("i".equals(spec[1])) {
                            v = clampBackupInt(spec[0], prefs.getInt(spec[0],
                                    Integer.parseInt(spec[2])));
                        } else {
                            v = prefs.getString(spec[0], spec[2]);
                            if (v == null) v = spec[2];
                        }
                    } catch (ClassCastException e) {
                        v = spec[2]; // pref rusak: ekspor default-nya
                    }
                    sb.append(spec[0]).append('=').append(spec[1])
                            .append(':').append(v).append('\n');
                }
                try (java.io.OutputStream out =
                             getContentResolver().openOutputStream(data.getData())) {
                    out.write(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                toast("Backup layout + pengaturan tersimpan");
            } else if (requestCode == 42) {
                // Parse + validasi SELURUH file dulu; satu baris tidak
                // valid = file ditolak, prefs tidak disentuh sama sekali.
                java.util.Map<String, String[]> specByKey = new java.util.HashMap<>();
                for (String[] spec : BACKUP_KEYS) specByKey.put(spec[0], spec);
                java.util.Map<String, Object> parsed = new java.util.LinkedHashMap<>();
                boolean headerSeen = false;
                String invalid = null;
                // Baca seluruh file (dibatasi), lalu validasi di Rust
                // bila native tersedia; parser Java di bawah tetap jadi
                // fallback dengan aturan yang sama persis.
                String backupContent = null;
                try (java.io.BufferedReader fileReader =
                        new java.io.BufferedReader(
                                new java.io.InputStreamReader(
                                        getContentResolver()
                                                .openInputStream(data.getData()),
                                        java.nio.charset.StandardCharsets.UTF_8))) {
                    StringBuilder content = new StringBuilder();
                    char[] buf = new char[8192];
                    int n;
                    while ((n = fileReader.read(buf)) > 0) {
                        content.append(buf, 0, n);
                        if (content.length() > 8_000_000) {
                            invalid = "file terlalu besar";
                            break;
                        }
                    }
                    if (invalid == null) backupContent = content.toString();
                }
                String nativeResult = backupContent == null ? null
                        : NativeCore.validateBackup(backupContent);
                boolean nativeHandled = nativeResult != null;
                if (nativeHandled) {
                    headerSeen = true;
                    if (nativeResult.startsWith("ERR:")) {
                        invalid = nativeResult.substring(4);
                    } else if (nativeResult.startsWith("OK")) {
                        for (String entry : nativeResult.split("\n", -1)) {
                            int eq = entry.indexOf('=');
                            if (eq < 2 || entry.length() < eq + 3) continue;
                            String key = entry.substring(0, eq);
                            String[] spec = specByKey.get(key);
                            if (spec == null) continue;
                            String value = entry.substring(eq + 3);
                            if ("b".equals(spec[1])) {
                                parsed.put(key, Boolean.parseBoolean(value));
                            } else if ("i".equals(spec[1])) {
                                parsed.put(key, clampBackupInt(key,
                                        Integer.parseInt(value.trim())));
                            } else {
                                parsed.put(key, value);
                            }
                        }
                    } else {
                        invalid = "hasil validasi native tidak dikenal";
                    }
                }
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.StringReader(
                                nativeHandled || backupContent == null
                                        ? "" : backupContent))) {
                    String line;
                    int lines = 0;
                    while ((line = reader.readLine()) != null) {
                        if (++lines > 10000) { invalid = "file terlalu besar"; break; }
                        String trimmed = line.trim();
                        if (trimmed.isEmpty()) continue;
                        if (!headerSeen) {
                            if (trimmed.startsWith(BACKUP_HEADER)) {
                                headerSeen = true;
                                continue;
                            }
                            invalid = "header backup Mora Launcher tidak ditemukan";
                            break;
                        }
                        if (trimmed.startsWith("#")) continue;
                        int eq = line.indexOf('=');
                        if (eq < 2 || line.length() < eq + 3
                                || line.charAt(eq + 2) != ':') {
                            invalid = "baris tidak valid: " + trimmed;
                            break;
                        }
                        String key = line.substring(0, eq);
                        String[] spec = specByKey.get(key);
                        if (spec == null) {
                            invalid = "kunci tidak dikenal: " + key;
                            break;
                        }
                        if (parsed.containsKey(key)) {
                            invalid = "kunci dobel: " + key;
                            break;
                        }
                        if (line.charAt(eq + 1) != spec[1].charAt(0)) {
                            invalid = "tipe salah untuk " + key;
                            break;
                        }
                        String value = line.substring(eq + 3);
                        if ("b".equals(spec[1])) {
                            if (!"true".equals(value) && !"false".equals(value)) {
                                invalid = "nilai boolean tidak valid untuk " + key;
                                break;
                            }
                            parsed.put(key, Boolean.parseBoolean(value));
                        } else if ("i".equals(spec[1])) {
                            try {
                                parsed.put(key, clampBackupInt(key,
                                        Integer.parseInt(value.trim())));
                            } catch (NumberFormatException e) {
                                invalid = "nilai angka tidak valid untuk " + key;
                                break;
                            }
                        } else {
                            String checked = validateBackupString(key, value);
                            if (checked == null) {
                                invalid = "nilai tidak valid untuk " + key;
                                break;
                            }
                            parsed.put(key, checked);
                        }
                    }
                }
                if (!headerSeen && invalid == null) {
                    invalid = "header backup Mora Launcher tidak ditemukan";
                }
                if (invalid != null) {
                    toast("Restore gagal, file tidak valid: " + invalid);
                    return;
                }
                // Restore penuh, bukan merge: kunci whitelist yang tidak
                // ada di file kembali ke default (dihapus), bukan
                // mempertahankan nilai sekarang.
                SharedPreferences.Editor editor = prefs.edit();
                for (String[] spec : BACKUP_KEYS) editor.remove(spec[0]);
                for (java.util.Map.Entry<String, Object> e : parsed.entrySet()) {
                    Object v = e.getValue();
                    if (v instanceof Boolean) editor.putBoolean(e.getKey(), (Boolean) v);
                    else if (v instanceof Integer) editor.putInt(e.getKey(), (Integer) v);
                    else editor.putString(e.getKey(), (String) v);
                }
                // pinned kosong eksplisit: backup lama tanpa pin jangan
                // memicu ensureDefaults() mengisi pin bawaan lagi.
                if (!parsed.containsKey("pinned")) editor.putString("pinned", "");
                if (!editor.commit()) {
                    toast("Restore gagal: tidak bisa menyimpan pengaturan");
                    return;
                }
                frequentCache = null;
                // Backup lama kunci paket dimigrasi sekarang juga;
                // bila daftar aplikasi belum termuat, loadAppsAsync
                // memigrasi saat daftar tiba.
                migrateIdentityKeys(allApps);
                drawerTab = 0;
                refreshAmbientColor();
                buildDrawerTabs();
                buildCategoryBubbles();
                filterDirty = true;
                homePage = 0;
                if (folderOpen) closeFolder(false);
                updatePageDots();
                applyRefreshRate();
                appliedClockStyle = -1;
                applyClockStyle();
                applyGlanceVisibility();
                applyDockSearchVisibility();
                applySurfaceTranslucency();
                appliedBlurRadius = -1;
                refreshWallpaperBlur();
                applyIconTheme();
                preloadIconPackAsync();
                refreshGlanceNow();
                maybeRefreshWeather();
                refreshAdapters();
                toast("Layout + pengaturan dipulihkan");
                showSettingsList();
            }
        } catch (Exception e) {
            toast("Gagal: " + e.getMessage());
        }
    }

    private interface IntChoice { void pick(int v); }
    private void chooseInt(String title, int[] values, int current, IntChoice cb) {
        String[] labels = new String[values.length];
        for (int i = 0; i < values.length; i++)
            labels[i] = values[i] + (values[i] == current ? "  ✓" : "");
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(labels, (d, which) -> cb.pick(values[which])).show();
    }

    private int drawerTravel() {
        int h = home != null && home.getHeight() > 0 ? home.getHeight()
                : getResources().getDisplayMetrics().heightPixels;
        return h;
    }

    /** Progress drawer 0 (tertutup) .. 1 (terbuka penuh). */
    private float drawerProgress() {
        int travel = Math.max(1, drawerTravel());
        float p = 1f - drawer.getTranslationY() / travel;
        return Math.max(0f, Math.min(1f, p));
    }

    /** Efek Lawnchair selama drawer bergerak: home mengecil + memudar. */
    private void applyDrawerProgress() {
        float p = drawerProgress();
        if (Math.abs(p - lastDrawerProgress) < 0.0015f) return;
        lastDrawerProgress = p;
        if (home != null) {
            float scale = 1f - 0.035f * p;
            home.setScaleX(scale);
            home.setScaleY(scale);
            home.setAlpha(1f - 0.18f * p);
        }
        // Tanpa alpha drawer: layer besar full-screen mahal di 120Hz.
        refreshWallpaperBlur();
    }

    private void prepareDrawerOpen() {
        // Rebuild saran/layout hanya bila data berubah, supaya frame
        // pertama animasi/drag tidak hitch di 120Hz.
        if (drawerDirty) {
            applyDrawerLayout();
            drawerDirty = false;
        }
        suggestionsRow.setVisibility(pref("suggestions", true)
                && (!pref("drawerTabs", true) || drawerTab == 0)
                && searchBox.getText().toString().isEmpty() ? View.VISIBLE : View.GONE);
        applyFilter();
        if (drawerScroll != null) drawerScroll.scrollTo(0, 0);
        drawer.setVisibility(View.VISIBLE);
        if (home != null) home.setLayerType(View.LAYER_TYPE_HARDWARE, null);
    }

    /**
     * Settle drawer ke terbuka/tertutup seperti Lawnchair: durasi
     * mengikuti sisa jarak + kecepatan lemparan jari, kurva emphasized
     * (cepat di awal, melambat halus di akhir), transform GPU saja.
     */
    private void settleDrawer(boolean open, float velocity) {
        drawerDragging = false;
        drawerOpen = open;
        final int gen = ++drawerAnimGen;
        drawerSettling = true;
        float target = open ? 0f : drawerTravel();
        float distance = Math.abs(target - drawer.getTranslationY());
        if (!pref("drawerAnim", true) || distance < 1f) {
            drawer.animate().cancel();
            drawer.setTranslationY(target);
            applyDrawerProgress();
            drawerSettling = false;
            finishSettle(open);
            return;
        }
        float speed = Math.max(1.4f, Math.abs(velocity)); // px/ms
        long duration = (long) Math.max(150,
                Math.min(320, distance / speed));
        drawer.animate().cancel();
        if (home != null) home.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        drawer.animate().translationY(target)
                .setDuration(duration)
                .setInterpolator(new PathInterpolator(0.05f, 0.7f, 0.1f, 1f))
                .setUpdateListener(a -> applyDrawerProgress())
                .withEndAction(() -> {
                    if (gen == drawerAnimGen && !drawerDragging) {
                        drawerSettling = false;
                        finishSettle(open);
                    }
                })
                .start();
    }

    private void finishSettle(boolean open) {
        drawerOpen = open;
        refreshWallpaperBlur();
        lastDrawerProgress = -1f;
        if (home != null && !homeMenuOpen) home.setLayerType(View.LAYER_TYPE_NONE, null);
        if (open) {
            drawer.setTranslationY(0f);
            drawer.setAlpha(1f);
            applyDrawerProgress();
        } else {
            drawer.setVisibility(View.GONE);
            drawer.setTranslationY(0f);
            drawer.setAlpha(1f);
            if (home != null) {
                home.setScaleX(1f);
                home.setScaleY(1f);
                home.setAlpha(1f);
            }
            if (!searchBox.getText().toString().isEmpty()) searchBox.setText("");
            rebuildHomeCanvas();
            rebindDockInPlace();
            tickClock();
        }
    }

    private void openDrawer(boolean focusSearch) {
        refreshWallpaperBlur();
        if (drawerOpen && !drawerDragging && !drawerSettling) return;
        boolean wasGone = drawer.getVisibility() != View.VISIBLE;
        drawerOpen = true;
        refreshWallpaperBlur();
        if (wasGone) prepareDrawerOpen();
        if (pref("drawerAnim", true)) {
            if (wasGone) drawer.setTranslationY(drawerTravel());
            applyDrawerProgress();
            settleDrawer(true, 3.2f);
        } else {
            drawer.setTranslationY(0f);
            applyDrawerProgress();
            finishSettle(true);
        }
        if (focusSearch) showKeyboard();
    }

    private void closeDrawer() {
        if (drawer.getVisibility() != View.VISIBLE) {
            drawerOpen = false;
            drawerDragging = false;
            return;
        }
        hideKeyboard();
        if (webSuggestBox != null) webSuggestBox.setVisibility(View.GONE);
        if (localSearchBox != null) localSearchBox.setVisibility(View.GONE);
        settleDrawer(false, 3.6f);
    }

    /** Mulai drag drawer mengikuti jari dari posisi saat ini. */
    private void beginDrawerDrag(float dy) {
        drawerAnimGen++;
        drawerSettling = false;
        drawer.animate().cancel();
        drawerDragWasOpen = drawer.getVisibility() == View.VISIBLE
                && drawerProgress() > 0.85f;
        if (drawer.getVisibility() != View.VISIBLE) {
            prepareDrawerOpen();
            drawer.setTranslationY(drawerTravel());
        }
        drawerOpen = true;
        drawerDragging = true;
        dragStartDy = dy;
        dragBaseTranslation = drawer.getTranslationY();
        applyDrawerProgress();
    }

    private void dragDrawerTo(float dy) {
        float t = dragBaseTranslation + (dy - dragStartDy);
        t = Math.max(0f, Math.min(drawerTravel(), t));
        drawer.setTranslationY(t);
        applyDrawerProgress();
    }

    private boolean drawerAtTop() {
        return drawerScroll == null || drawerScroll.getScrollY() <= 0;
    }

    /**
     * Swipe vertikal dideteksi di level Activity, jadi jalan dari mana pun
     * (grid beranda, dock, latar). Ambang 56dp + dominan vertikal supaya
     * ketuk dan scroll drawer tidak ikut terpicu.
     */
    private boolean hitsAppCell(MotionEvent ev) {
        int[] loc = new int[2];
        if (webSearchBar != null) {
            webSearchBar.getLocationOnScreen(loc);
            float x = ev.getRawX(), y = ev.getRawY();
            if (x >= loc[0] && x < loc[0] + webSearchBar.getWidth()
                    && y >= loc[1] && y < loc[1] + webSearchBar.getHeight()) return true;
        }
        // Baris saran hanya ada di drawer: koordinat lamanya jangan
        // memblokir tekan lama beranda saat drawer tertutup.
        ViewGroup[] groups = drawerOpen
                ? new ViewGroup[]{homeCanvas, dockRow, suggestionsRow}
                : new ViewGroup[]{homeCanvas, dockRow};
        for (ViewGroup g : groups) {
            if (g == null || g.getVisibility() != View.VISIBLE) continue;
            for (int i = 0; i < g.getChildCount(); i++) {
                View child = g.getChildAt(i);
                child.getLocationOnScreen(loc);
                float x = ev.getRawX(), y = ev.getRawY();
                if (x >= loc[0] && x < loc[0] + child.getWidth()
                        && y >= loc[1] && y < loc[1] + child.getHeight()) return true;
            }
        }
        return false;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        // Intro di atas segalanya: sentuhan hanya untuk skip,
        // tidak boleh memicu swipe/long-press beranda di belakangnya.
        if (introOpen) return super.dispatchTouchEvent(ev);
        // Jari kedua saat drag ikon: batalkan drag dengan aman dan
        // telan sentuhannya, supaya tidak mengetuk ikon lain /
        // meninggalkan overlay + draggingIcon nyangkut (v1.23).
        if (draggingIcon && ev.getActionMasked()
                == MotionEvent.ACTION_POINTER_DOWN) {
            if (dragCancelAction != null) dragCancelAction.run();
            swipeHandled = true;
            handler.removeCallbacks(longPressRunnable);
            return true;
        }
        if (settingsOpen || homeMenuOpen || appMenuOpen || folderOpen
                || draggingIcon) {
            return super.dispatchTouchEvent(ev);
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // Pemulihan: drag lama yang UP-nya hilang (gesture sistem)
                // jangan sampai mengunci swipe berikutnya.
                if (statsDragging) {
                    settleStats(statsProgress() > 0.35f, 2.2f);
                }
                if (drawerDragging) {
                    settleDrawer(drawerProgress() > 0.35f, 2.2f);
                }
                widgetTouchActive = !drawerOpen && !statsOpen
                        && hitsWidget(ev);
                downX = ev.getX();
                downY = ev.getY();
                lastTouchY = ev.getY();
                lastTouchX = ev.getX();
                lastTouchTime = ev.getEventTime();
                velocityY = 0f;
                velocityX = 0f;
                swipeHandled = false;
                longPressFired = false;
                handler.removeCallbacks(longPressRunnable);
                // Input tanpa buffering: drag terasa 1:1 di 120Hz.
                if (drawerOpen && drawer != null) drawer.requestUnbufferedDispatch(ev);
                else if (statsOpen && statsPage != null) statsPage.requestUnbufferedDispatch(ev);
                else if (home != null) home.requestUnbufferedDispatch(ev);
                if (!drawerOpen && !statsOpen && !settingsOpen && pref("gestureLongPress", true)
                        && !hitsAppCell(ev)) {
                    handler.postDelayed(longPressRunnable,
                            prefs.getInt("longPressMs", 450));
                }
                break;
            case MotionEvent.ACTION_MOVE: {
                // Sentuhan mulai di widget: widget yang punya gestur
                // (scroll/ketuk/geser tekan lama), bukan drawer/halaman.
                if (widgetTouchActive) break;
                if (multiActive && ev.getPointerCount() >= 2) {
                    if (!multiFired) {
                        float span = (float) Math.hypot(
                                ev.getX(0) - ev.getX(1),
                                ev.getY(0) - ev.getY(1));
                        float centroidY = (ev.getY(0) + ev.getY(1)) / 2f;
                        float ratio = multiSpan0 > 1f
                                ? span / multiSpan0 : 1f;
                        String action = null;
                        if (ratio < 0.72f) {
                            action = prefs.getString(
                                    "gesturePinchInAction", "settings");
                        } else if (ratio > 1.38f) {
                            action = prefs.getString(
                                    "gesturePinchOutAction", "drawer");
                        } else if (centroidY - multiCentroidY0 > dp(56)) {
                            action = prefs.getString(
                                    "gestureTwoDownAction", "notifications");
                        } else if (multiCentroidY0 - centroidY > dp(56)) {
                            action = prefs.getString(
                                    "gestureTwoUpAction", "search");
                        }
                        if (action != null) {
                            multiFired = true;
                            swipeHandled = true;
                            handler.removeCallbacks(longPressRunnable);
                            sendCancel(ev);
                            performGestureAction(action);
                        }
                    }
                    return true;
                }
                float dx = ev.getX() - downX;
                float dy = ev.getY() - downY;
                long dt = Math.max(1L, ev.getEventTime() - lastTouchTime);
                float instVel = (ev.getY() - lastTouchY) / dt;
                velocityY = velocityY * 0.65f + instVel * 0.35f;
                float instVelX = (ev.getX() - lastTouchX) / dt;
                velocityX = velocityX * 0.65f + instVelX * 0.35f;
                lastTouchY = ev.getY();
                lastTouchX = ev.getX();
                lastTouchTime = ev.getEventTime();
                if (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8)) {
                    handler.removeCallbacks(longPressRunnable);
                }
                if (longPressFired) return true;
                if (statsDragging) {
                    dragStatsTo(dx);
                    return true;
                }
                if (drawerDragging) {
                    dragDrawerTo(dy);
                    return true;
                }
                if (swipeHandled) return true;
                // Geser kiri dari beranda = halaman statistik,
                // geser kanan di statistik = kembali, mengikuti jari.
                boolean horizontal = Math.abs(dx) > Math.abs(dy) * 1.2f;
                // Halaman 2 -> geser kanan kembali halaman 1.
                if (horizontal && !drawerOpen && !statsOpen
                        && homePage == 1 && dx > dp(56)) {
                    setHomePage(0, true);
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                // Halaman 1 -> geser kiri halaman 2 dulu; dari
                // halaman 2 geser kiri lagi baru Statistik.
                if (horizontal && !drawerOpen && !statsOpen
                        && homePage == 0 && dx < -dp(56)
                        && "stats".equals(prefs.getString(
                                "gestureSwipeLeftAction", "stats"))) {
                    setHomePage(1, true);
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                // Geser kanan dari beranda: aksi pilihan user
                // (default pencarian aplikasi).
                if (horizontal && !drawerOpen && !statsOpen && dx > dp(56)
                        && pref("gestureSwipeRight", true)) {
                    performGestureAction(prefs.getString(
                            "gestureSwipeRightAction", "none"));
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                // Geser kiri selain Statistik: tunggu ambang, lalu aksi.
                if (horizontal && !drawerOpen && !statsOpen && dx < -dp(56)
                        && !"stats".equals(prefs.getString(
                                "gestureSwipeLeftAction", "stats"))) {
                    performGestureAction(prefs.getString(
                            "gestureSwipeLeftAction", "stats"));
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                if (horizontal && !drawerOpen && pref("drawerAnim", true)) {
                    if (!statsOpen && homePage == 1 && dx < -dp(10)
                            && "stats".equals(prefs.getString(
                                    "gestureSwipeLeftAction", "stats"))) {
                        beginStatsDrag(dx);
                        dragStatsTo(dx);
                        swipeHandled = true;
                        sendCancel(ev);
                        return true;
                    }
                    if (statsOpen && dx > dp(10)) {
                        beginStatsDrag(dx);
                        dragStatsTo(dx);
                        swipeHandled = true;
                        sendCancel(ev);
                        return true;
                    }
                }
                if (horizontal && !drawerOpen && !pref("drawerAnim", true)
                        && Math.abs(dx) > dp(56)) {
                    if (!statsOpen && dx < 0) {
                        if (homePage == 0 && "stats".equals(prefs.getString(
                                "gestureSwipeLeftAction", "stats"))) {
                            setHomePage(1, true);
                        } else {
                            openStats();
                        }
                    }
                    else if (statsOpen && dx > 0) closeStats();
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                boolean vertical = Math.abs(dy) > Math.abs(dx) * 1.15f;
                if (!vertical) break;
                // Buka drawer: drag mengikuti jari sejak slop kecil,
                // seperti Lawnchair, bukan menunggu ambang besar.
                if (!drawerOpen && !statsOpen && dy < -dp(10)
                        && pref("gestureSwipeUp", true)
                        && pref("drawerAnim", true)) {
                    beginDrawerDrag(dy);
                    dragDrawerTo(dy);
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                if (!drawerOpen && !statsOpen && dy < -dp(48)
                        && pref("gestureSwipeUp", true)) {
                    openDrawer(false);
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                // Tutup drawer: tarik ke bawah saat di paling atas.
                // Tarikan kecil lalu lepas = kembali terbuka (settle),
                // jadi tidak sensitif seperti keluhan sebelumnya.
                if (drawerOpen && dy > dp(10) && drawerAtTop()
                        && pref("drawerAnim", true)) {
                    if (searchActive()) {
                        if (dy > dp(24)) {
                            cancelSearch();
                            swipeHandled = true;
                            sendCancel(ev);
                            return true;
                        }
                    } else {
                        beginDrawerDrag(dy);
                        dragDrawerTo(dy);
                        swipeHandled = true;
                        sendCancel(ev);
                        return true;
                    }
                }
                if (!drawerOpen && !statsOpen && dy > dp(48)
                        && pref("gestureSwipeDown", true)
                        && downY < home.getHeight() * 0.4f) {
                    expandNotifications();
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                break;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                if (widgetTouchActive) break;
                // Jari kedua: akhiri drag dengan settle, jangan stuck.
                handler.removeCallbacks(longPressRunnable);
                if (!drawerOpen && !statsOpen
                        && ev.getPointerCount() >= 2) {
                    // Gestur cubit / dua jari ala Nova di beranda.
                    multiActive = true;
                    multiFired = false;
                    multiSpan0 = (float) Math.hypot(
                            ev.getX(0) - ev.getX(1),
                            ev.getY(0) - ev.getY(1));
                    multiCentroidY0 = (ev.getY(0) + ev.getY(1)) / 2f;
                    return true;
                }
                if (statsDragging) {
                    settleStats(statsProgress()
                            > (statsDragWasOpen ? 0.65f : 0.28f), 2.2f);
                    swipeHandled = false;
                    return true;
                }
                if (drawerDragging) {
                    settleDrawer(drawerProgress()
                            > (drawerDragWasOpen ? 0.65f : 0.28f), 2.2f);
                    swipeHandled = false;
                    return true;
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (multiActive) {
                    multiActive = false;
                    if (multiFired) {
                        multiFired = false;
                        swipeHandled = false;
                        return true;
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (widgetTouchActive) {
                    widgetTouchActive = false;
                    handler.removeCallbacks(longPressRunnable);
                    break;
                }
                multiActive = false;
                multiFired = false;
                handler.removeCallbacks(longPressRunnable);
                boolean cancelled =
                        ev.getActionMasked() == MotionEvent.ACTION_CANCEL;
                // Jari berhenti sebelum lepas: kecepatan lama tidak
                // boleh melempar halaman sendiri.
                if (cancelled
                        || ev.getEventTime() - lastTouchTime > 90L) {
                    velocityX = 0f;
                    velocityY = 0f;
                }
                if (statsDragging) {
                    boolean open;
                    if (velocityX < -0.35f) open = true;
                    else if (velocityX > 0.35f) open = false;
                    else open = statsProgress()
                            > (statsDragWasOpen ? 0.65f : 0.28f);
                    settleStats(open, Math.abs(velocityX) + 1.2f);
                    swipeHandled = false;
                    longPressFired = false;
                    return true;
                }
                if (drawerDragging) {
                    // Keputusan dari kecepatan lemparan + progress,
                    // sama seperti fling Lawnchair.
                    boolean open;
                    if (velocityY < -0.35f) open = true;
                    else if (velocityY > 0.35f) open = false;
                    else open = drawerProgress()
                            > (drawerDragWasOpen ? 0.65f : 0.28f);
                    if (!open) {
                        hideKeyboard();
                        if (webSuggestBox != null) {
                            webSuggestBox.setVisibility(View.GONE);
                        }
                    }
                    settleDrawer(open, Math.abs(velocityY) + 1.2f);
                    swipeHandled = false;
                    longPressFired = false;
                    return true;
                }
                if (swipeHandled || longPressFired) {
                    swipeHandled = false;
                    longPressFired = false;
                    return true;
                }
                break;
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private void sendCancel(MotionEvent ev) {
        MotionEvent cancel = MotionEvent.obtain(ev);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        super.dispatchTouchEvent(cancel);
        cancel.recycle();
    }

    private void openFennecSearch() {
        String fennec = "org.mozilla.fennec_fdroid";
        Intent[] tries = new Intent[3];
        tries[0] = new Intent(Intent.ACTION_WEB_SEARCH);
        tries[0].setPackage(fennec);
        tries[0].putExtra(android.app.SearchManager.QUERY, "");
        tries[1] = new Intent(Intent.ACTION_VIEW, Uri.parse(prefs.getString("searchUrl", "https://duckduckgo.com/")));
        tries[1].setPackage(fennec);
        tries[2] = getPackageManager().getLaunchIntentForPackage(fennec);
        for (Intent intent : tries) {
            if (intent == null) continue;
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                return;
            } catch (Exception ignored) { }
        }
        Toast.makeText(this, "Fennec F-Droid tidak terpasang", Toast.LENGTH_SHORT).show();
    }

    private void expandNotifications() {
        try {
            Object sb = getSystemService("statusbar");
            sb.getClass().getMethod("expandNotificationsPanel").invoke(sb);
        } catch (Exception e) {
            Toast.makeText(this, "Panel notifikasi tidak bisa dibuka dari sini",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void doubleTapSleep() {
        try {
            Object pm = getSystemService(POWER_SERVICE);
            pm.getClass().getMethod("goToSleep", long.class)
                    .invoke(pm, System.currentTimeMillis());
        } catch (Exception e) {
            // ROM menolak API sistem: bila root launcher sudah pernah
            // diizinkan (Ekosistem Mora / clear cache), pakai keyevent
            // sleep lewat root. Tanpa root jangan memunculkan prompt
            // tiba-tiba hanya karena ketuk dua kali.
            if (rootGranted) {
                runRoot("input keyevent 223", (ok, out) -> {
                    if (!ok) {
                        Toast.makeText(this,
                                "Ketuk dua kali untuk tidur gagal",
                                Toast.LENGTH_SHORT).show();
                    }
                });
            } else {
                Toast.makeText(this,
                        "Ketuk dua kali untuk tidur butuh izin sistem/root di ROM ini",
                        Toast.LENGTH_SHORT).show();
            }
        }
    }


    private void registerPkgReceiver() {
        pkgReceiver = new BroadcastReceiver() {
            public void onReceive(Context c, Intent i) {
                String removed = i.getData() == null ? null
                        : i.getData().getSchemeSpecificPart();
                if (removed != null && removed.equals(iconPackPkg())
                        && Intent.ACTION_PACKAGE_REMOVED.equals(
                                i.getAction())) {
                    prefs.edit().remove("iconPackPkg").apply();
                    synchronized (iconPackLock) {
                        iconPackLoadedPkg = null;
                        iconPackMap = null;
                        iconPackRes = null;
                    }
                    toast("Icon pack dicopot, kembali ke tema ikon");
                }
                iconCache.evictAll();
                loadAppsAsync();
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(pkgReceiver, f);
    }

    @Override protected void onPause() {
        activityResumed = false;
        handler.removeCallbacks(tickRunnable);
        // Host widget berhenti mendengar update saat launcher tidak
        // terlihat; hidup lagi di onResume.
        try { if (widgetHost != null) widgetHost.stopListening(); }
        catch (Exception ignored) { }
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        activityResumed = true;
        try { if (widgetHost != null) widgetHost.startListening(); }
        catch (Exception e) {
            Log.w("MoraLauncher", "widgetHost.startListening gagal", e);
        }
        // Drag yang UP-nya hilang (telepon masuk, power, gesture
        // sistem) jangan mengunci overlay/gesture selamanya.
        if (draggingIcon && dragCancelAction != null) {
            dragCancelAction.run();
        }
        // Sama untuk drag widget: UP hilang (power/telepon masuk)
        // jangan mengunci rebuild canvas selamanya.
        widgetTouchActive = false;
        if (draggingWidget) {
            draggingWidget = false;
            rebuildHomeCanvas();
        }
        applyRefreshRate();
        refreshWallpaperBlur();
        refreshAmbientColor();
        maybeRefreshWeather();
        tickClock();
        if (!allApps.isEmpty() && !drawerOpen) {
            refreshBadges();
            if (pref("dockAuto", true)) {
                refreshDock();
                refreshSuggestions();
            }
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (introOpen) finishOpeningIntro(true);
        if (appMenuOpen) closeAppMenu();
        if (homeMenuOpen) closeHomeMenu();
        if (folderOpen) closeFolder(false);
        if (homePage != 0) {
            homePage = 0;
            updatePageDots();
            rebuildHomeCanvas();
        }
        closeStats();
        closeDrawer();
        // Tekan Home dari drawer/statistik: segarkan jam sekarang,
        // jangan tunggu tick terjadwal (detik Mono bisa basi).
        // Settle async juga tick di finishSettle/finishStatsSettle;
        // aman karena tickClock removeCallbacks dulu.
        tickClock();
    }

    @Override public void onBackPressed() {
        if (introOpen) finishOpeningIntro(true);
        else if (folderOpen) closeFolder(true);
        else if (appMenuOpen) closeAppMenu();
        else if (homeMenuOpen) closeHomeMenu();
        else if (settingsOpen) {
            if (settingsCategory != null) showSettingsList();
            else closeSettings();
        } else if (statsOpen) closeStats();
        else if (drawerOpen && searchActive()) cancelSearch();
        else if (drawerOpen) closeDrawer();
        else if (homePage == 1) setHomePage(0, true);
    }

    // v1.38: lepas cache ikon saat sistem menekan memori supaya
    // launcher tidak ikut dibunuh di sweet2; ikon dimuat ulang
    // async saat dibutuhkan lagi.
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_COMPLETE) {
            iconCache.evictAll();
        } else if (level >= TRIM_MEMORY_UI_HIDDEN) {
            iconCache.trimToSize(12 * 1024);
        }
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        iconCache.evictAll();
    }

    @Override protected void onDestroy() {
        try { if (widgetHost != null) widgetHost.stopListening(); }
        catch (Exception ignored) { }
        handler.removeCallbacksAndMessages(null);
        if (pkgReceiver != null) {
            try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) { }
        }
        DotService.listener = null;
        super.onDestroy();
    }
}
