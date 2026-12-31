package com.mora.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.WallpaperManager;
import android.app.ActivityOptions;
import android.animation.ValueAnimator;
import android.Manifest;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.CancellationSignal;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentUris;
import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.database.Cursor;
import android.os.UserHandle;
import android.provider.ContactsContract;
import android.provider.DocumentsContract;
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
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Outline;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.Trace;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Display;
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
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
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
import java.io.FileOutputStream;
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
public class MainActivity extends Activity
        implements BackupManager.Host, SettingsScreens.Host,
        WidgetController.Host, DrawerController.Host,
        GestureController.Host, AdvancedStats.Host,
        GlanceMediaCard.Host {

    static class AppEntry {
        // label = nama tampil (custom bila ada), origLabel = nama
        // asli sistem (tetap dicari + dasar kategori/glyph mono).
        String label, origLabel, pkg, cls;
        // Kustomisasi per aplikasi (v1.51): "", orig, mono, pack,
        // gallery. Kosong = ikut tema ikon global.
        String iconSource = "";
        String iconPackCustom = "";
        // Naik tiap kustomisasi ikon aplikasi ini berubah: cache
        // sel drawer + hasil load background lama tidak dipakai.
        volatile int iconVersion = 0;
        // v1.39 (Fase 0.1): identitas per ikon launcher, bukan per
        // paket. Format pkg/class#userId; userId selalu 0 untuk
        // sekarang, disiapkan agar kelak siap work profile.
        // Pin/dock/folder/hidden/posisi/cache/hitungan memakai key;
        // pkg tetap untuk hal per paket (badge, info, copot,
        // shortcut, glyph mono, kata kunci kategori).
        final String key;
        boolean system;
        // T.2 (v1.65): firstInstallTime paket + hasil penanda
        // aplikasi baru dihitung sekali saat queryApps (background),
        // bind/onDraw drawer tidak membaca prefs/parse apa pun.
        long firstInstallMs = 0L;
        boolean newApp = false;
        int category = -1; // ApplicationInfo.category (API 26+)
        int drawerCat = -1; // cache kategori tab drawer (v1.38)
        // v1.77: hasil normalisasi pencarian di-cache per entri;
        // applyFilter per ketikan tidak menormalisasi ulang
        // label/paket semua aplikasi di UI thread.
        String normLabel, normOrig, normPkg, normLabelSrc;
        int searchScoreTmp;
        AppEntry(String l, String p, String c) {
            label = l; origLabel = l; pkg = p; cls = c; key = appKey(p, c);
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

    /**
     * Bentuk kanonis token identitas. Validator backup menerima
     * bentuk pendek pkg/.Class, pkg/Class, dan userId berawalan
     * nol (pkg/Class#00), tetapi AppEntry.key selalu
     * pkg/class.penuh#userId: tanpa normalisasi token bentuk
     * pendek lolos restore namun tidak pernah cocok dengan ikon
     * mana pun (pin/dock/folder/hidden/posisi/hitungan diam-diam
     * tidak teraplikasi). Token lama tanpa '/' dipetakan ke ikon
     * pertama paketnya; token tidak valid dibiarkan apa adanya.
     */
    static String normalizeAppKeyToken(String token,
            java.util.Map<String, String> primary) {
        if (token == null) return null;
        int slash = token.indexOf('/');
        if (slash < 0) {
            String mapped = primary.get(token);
            return mapped != null ? mapped : token;
        }
        if (!BackupManager.validAppKeyToken(token)) return token;
        String pkg = token.substring(0, slash);
        String rest = token.substring(slash + 1);
        String user = "0";
        int hash = rest.indexOf('#');
        if (hash >= 0) {
            user = rest.substring(hash + 1);
            rest = rest.substring(0, hash);
            int i = 0;
            while (i < user.length() - 1 && user.charAt(i) == '0') i++;
            user = user.substring(i);
        }
        String cls = rest.startsWith(".") ? pkg + rest : rest;
        return pkg + "/" + cls + "#" + user;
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

    private SharedPreferences prefs;
    private BackupManager backupManager;
    private SettingsScreens settingsScreens;
    private WidgetController widgetController;
    private DrawerController drawerController;
    private GestureController gestureController;
    private final List<AppEntry> allApps = new ArrayList<>();
    private final List<AppEntry> filtered = new ArrayList<>();
    // v1.96: indeks identitas/paket dibangun sekali tiap daftar
    // aplikasi berubah. entriesFor lama O(kunci x semua aplikasi)
    // dipanggil rebuild beranda, dock, folder, dan saran drawer.
    private final java.util.Map<String, AppEntry> appByKey =
            new java.util.HashMap<>();
    private final java.util.Map<String, AppEntry> appByPkgFirst =
            new java.util.HashMap<>();
    // v1.78: cache ikon 16MB (dari 24MB). Data HP v1.77: 112
    // buffer HARDWARE 168px = 14MB hanya untuk ikon yang jarang
    // terlihat. 16MB cukup untuk pin/dock/folder + layar drawer
    // pertama; sisanya dimuat ulang async saat sel di-bind.
    private final LruCache<String, Bitmap> iconCache =
            new LruCache<String, Bitmap>(12 * 1024) {
                @Override protected int sizeOf(String key, Bitmap bmp) {
                    // Bitmap HARDWARE (v1.77): getByteCount bisa 0,
                    // hitung manual supaya batas 24MB tetap nyata.
                    int bytes = bmp.getConfig() == Bitmap.Config.HARDWARE
                            ? bmp.getWidth() * bmp.getHeight() * 4
                            : bmp.getByteCount();
                    return Math.max(1, bytes / 1024);
                }
            };
    private final Handler handler = new Handler(Looper.getMainLooper());
    // Callback predictive back (API 33+); tipe Object supaya class
    // ini tetap bisa dimuat di API < 33 yang belum punya tipenya.
    private Object backCallback;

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
    private LinearLayout home, dockRow;
    private LinearLayout pageDots;
    private TextView homeSearchPill;
    private int pendingHomePage = -1;
    // v2.3 optimasi: interpolator animasi dipakai ulang,
    // bukan alokasi PathInterpolator tiap animasi.
    private static final android.view.animation.Interpolator
            INTERP_SMOOTH = new android.view.animation.PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
    private static final android.view.animation.Interpolator
            INTERP_STD = new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f);
    private static final android.view.animation.Interpolator
            INTERP_IN = new android.view.animation.PathInterpolator(0.4f, 0f, 1f, 1f);
    // v3.0: decelerate juga dipakai ulang, bukan alokasi
    // tiap animasi menu/folder/intro.
    private static final android.view.animation.Interpolator
            INTERP_DECEL = new DecelerateInterpolator();
    private static final android.view.animation.Interpolator
            INTERP_DECEL_15 = new DecelerateInterpolator(1.5f);
    private static final android.view.animation.Interpolator
            INTERP_DECEL_16 = new DecelerateInterpolator(1.6f);
    private boolean canvasRebuildDeferred = false;
    private boolean dockRebindDeferred = false;
    private int homePage = 0; // 0-based, maks homePages()-1 (1..8)
    private TiltPages tiltPages;
    private boolean pageAnimating = false;
    private FrameLayout folderOverlay;
    private boolean folderOpen = false;
    private String openFolderId = null;
    private LinearLayout webSearchBar;
    private ImageView webSearchIcon;
    // v2.5: ikon Fennec asli tidak boleh ditimpa tint
    // aksen Material 3 sesudah bitmap terpasang.
    private boolean fennecIconLoaded = false;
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
    private AppAdapter drawerAdapter;
    private int statusInset = 0;
    private int navInset = 0;
    private int leftInset = 0;
    private int rightInset = 0;
    private int imeInset = 0;
    private BroadcastReceiver pkgReceiver;
    private boolean refreshScheduled = false;
    private boolean iconRefreshScheduled = false;
    // v1.79: kunci ikon yang baru selesai dimuat; refresh hanya
    // menyentuh sel kunci itu, bukan invalidate/rebind semua sel
    // tiap batch 120ms (spike slow UI thread saat scroll drawer).
    private final Set<String> dirtyIconKeys = new HashSet<>();
    private List<String> frequentCache = null;
    // v1.77 formatter jam di-cache (tick Mono tiap detik tidak
    // lagi alokasi 6 SimpleDateFormat + Locale + Calendar).
    private static final Locale LOCALE_ID = new Locale("id", "ID");
    private static final SimpleDateFormat FMT_HOUR =
            new SimpleDateFormat("HH", Locale.US);
    private static final SimpleDateFormat FMT_MIN =
            new SimpleDateFormat("mm", Locale.US);
    private static final SimpleDateFormat FMT_SEC =
            new SimpleDateFormat("ss", Locale.US);
    private static final SimpleDateFormat FMT_FULL_DATE =
            new SimpleDateFormat("EEEE, d MMMM", LOCALE_ID);
    private static final SimpleDateFormat FMT_DAY =
            new SimpleDateFormat("EEEE", LOCALE_ID);
    private static final SimpleDateFormat FMT_DATE_ONLY =
            new SimpleDateFormat("d MMMM", LOCALE_ID);
    private static final SimpleDateFormat FMT_MONO_DATE =
            new SimpleDateFormat("EEE  yyyy-MM-dd", LOCALE_ID);
    private final Date tickDate = new Date();
    private final Calendar tickCalendar = Calendar.getInstance();
    // v1.77 cache parse prefs: csvSet/launchCounts dipanggil di
    // jalur filter/bind; parse ulang string yang sama = alokasi.
    private final java.util.Map<String, String> csvCacheRaw =
            new java.util.HashMap<>();
    private final java.util.Map<String, Set<String>> csvCacheVal =
            new java.util.HashMap<>();
    private String launchCountsRaw = null;
    private java.util.Map<String, Integer> launchCountsVal = null;
    // v3.7: signature permukaan yang sudah terpasang. Resume
    // berulang (Home dari aplikasi lain) tidak lagi membuat
    // ulang sel dock/saran/badge bila tidak ada yang berubah.
    private String dockSignature = null;
    private int badgeSignature = Integer.MIN_VALUE;
    private int cachedFontStyle = -1;
    private boolean iconWarmScheduled = false;
    private final Runnable iconWarmRunnable = () -> {
        iconWarmScheduled = false;
        if (!activityResumed || allApps.isEmpty()
                || drawerController.isOpen()) return;
        int warm = Math.min(40, allApps.size());
        for (int i = 0; i < warm; i++) {
            AppEntry e = allApps.get(i);
            if (iconCache.get(e.key) == null) iconFor(e);
        }
    };
    private final int[] touchLoc = new int[2];
    private long topCellEventTime = -1L;
    private float topCellX, topCellY;
    private View topCellCache = null;
    // Halaman statistik (geser kiri dari beranda)
    private LinearLayout statsPage, statsContent;
    private boolean statsOpen = false;
    private boolean statsDragging = false;
    private boolean statsDragWasOpen = false;
    private boolean statsSettling = false;
    private int statsAnimGen = 0;
    private float dragStartDx = 0f;
    private float dragBaseTranslationX = 0f;
    private long prevCpuTotal = -1L;
    private long prevCpuIdle = -1L;
    private final Runnable statsRunnable = this::statsTick;
    // Kartu sistem lanjutan (N2, v1.83): hanya dibuat bila
    // toggle statsAdvanced menyala saat halaman dibangun;
    // toggle mati = null, tanpa kerja/alokasi tambahan.
    private AdvancedStats advancedStats = null;
    private boolean statsAdvancedBuilt = false;
    // Kartu media At a Glance (N1, v1.84): hanya dibuat bila
    // toggle glanceMedia menyala; mati = null, tanpa listener/
    // alokasi tambahan, beranda identik sebelumnya.
    private GlanceMediaCard glanceMediaCard = null;
    // v1.98: palet frosted Monet, hanya dibuat saat toggle
    // frostedMonet menyala; null = mati, kartu persis v1.97.
    private FrostedMonet.Palette frostedPalette = null;
    private TextView clearCacheButton, clearCacheStatus;
    private FrameLayout introOverlay;
    private boolean introOpen = false;
    private final Runnable introFinishRunnable = () -> finishOpeningIntro(false);
    private boolean clearCacheRunning = false;
    private Bitmap placeholderIcon;
    // Naik tiap ganti tema ikon: hasil load background tema lama dibuang,
    // tidak mengotori cache tema baru.
    private volatile int iconGen = 0;
    private final Set<String> pendingIcons =
            Collections.synchronizedSet(new HashSet<>());
    private final ExecutorService iconExecutor = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "mora-icons");
        t.setDaemon(true);
        return t;
    });
    private final Runnable tickRunnable = this::tickClockInternal;
    // v1.33: widget cuaca, blur wallpaper, icon pack eksternal.
    private GradientDrawable statsBgRef;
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
    // Wallpaper terjadwal (T.5, v1.68): scan folder SAF + decode
    // + setBitmap di thread sendiri; tanpa WorkManager/service/
    // timer, jatuh tempo hanya dicek saat foreground (onResume).
    private static final int REQ_WALLPAPER_FOLDER = 44;
    private final ExecutorService wallpaperExecutor =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "mora-wallpaper");
                t.setDaemon(true);
                return t;
            });
    private volatile boolean wallpaperBusy = false;
    // Percobaan otomatis terakhir (in-memory): folder rusak/
    // izin hilang tidak di-scan ulang tiap onResume.
    private volatile long wallpaperAttemptMs = 0L;
    private final Object iconPackLock = new Object();
    // Cache appfilter PER paket (maks 4): pack global dan pack
    // per aplikasi (v1.51) tidak lagi saling menimpa satu slot
    // bersama, yang membuat ikon tertukar antar-pack.
    private static class IconPackData {
        String pkg;
        Resources res;
        java.util.Map<String, String> map;
        String back, mask, upon;
        float scale = 1f;
    }
    private final java.util.Map<String, IconPackData> iconPacks =
            new java.util.LinkedHashMap<String, IconPackData>(
                    8, 0.75f, true);
    // Ikon yang gagal dimuat: jangan retry tiap refresh 120ms.
    // Catat waktu gagal, coba lagi sesudah 60 detik / tema,
    // kustomisasi, atau paket berubah.
    private final java.util.Map<String, Long> iconFailAt =
            Collections.synchronizedMap(new java.util.HashMap<>());
    private boolean iconRecentlyFailed(String key) {
        Long at = iconFailAt.get(key);
        return at != null
                && System.currentTimeMillis() - at < 60_000L;
    }
    /** Bangunkan retry ikon gagal sesudah negative cache lewat. */
    private void scheduleIconRetry() {
        if (iconRetryScheduled) return;
        iconRetryScheduled = true;
        handler.postDelayed(() -> {
            iconRetryScheduled = false;
            scheduleIconRefresh();
        }, 60_500L);
    }
    // Naik tiap kustomisasi per aplikasi berubah dan tiap reload
    // daftar aplikasi dimulai: hasil async lama (rename di tengah
    // reload, reload lama selesai belakangan) tidak menimpa baru.
    private volatile int appCustomGen = 0;
    private volatile int loadAppsGen = 0;
    // Cache parse pref appCustom (v1.51): parse sekali per nilai
    // pref, bukan per ikon yang dimuat.
    private final Object appCustomLock = new Object();
    private String appCustomRaw = null;
    private java.util.Map<String, CoreLogic.AppCustom> appCustomCache = null;
    // Cache parse pref iconGestures (Fase 2.4, v1.59): dibaca
    // tiap sentuh turun + bind sel, parse sekali per nilai pref.
    private String iconGesturesRaw = null;
    private java.util.Map<String, CoreLogic.IconGesture>
            iconGesturesCache = null;
    private static final int REQ_CUSTOM_GALLERY = 43;
    // Cache resolve shortcut terpin (v1.52): rebuild canvas saat
    // badge berubah tidak query LauncherApps per sel terus;
    // segar lagi maks 60 detik / saat paket berubah.
    // Diakses main thread (sel) + background sync shortcut.
    private final java.util.Map<String, ShortcutInfo>
            shortcutResolveCache = Collections.synchronizedMap(
                    new java.util.HashMap<>());
    private volatile long shortcutResolveAt = 0L;
    private volatile int pinnedShortcutGen = 0;
    private final java.util.Map<String, Long> iconPackFailAt =
            Collections.synchronizedMap(new java.util.HashMap<>());
    private boolean iconRetryScheduled = false;
    // Kunci aplikasi tersembunyi (Fase 3.2, v1.62): waktu
    // autentikasi terakhir (sesi 30 detik, CoreLogic), prompt
    // sedang tampil, dialog daftar tersembunyi yang terbuka
    // (ditutup saat onPause), dan cache paket badge tersembunyi.
    private long hiddenAuthAtMs = 0L;
    private boolean hiddenAuthInFlight = false;
    private AlertDialog hiddenDialog = null;
    private String hiddenBadgeRaw = null;
    private final Set<String> hiddenBadgePkgs = new HashSet<>();

    private int homeColsInternal() { return prefs.getInt("cols", 5); }
    private int homeIconDp() { return prefs.getInt("iconDp", 56); }
    private boolean showLabelsInternal() { return prefs.getBoolean("labels", true); }
    private boolean drawerAsGrid() { return prefs.getBoolean("drawerController.grid()", true); }
    private int drawerColumnCount() { return prefs.getInt("drawerCols", 4); }
    private int drawerIconSizeDp() { return prefs.getInt("drawerIconDp", 62); }
    private int ambientColor = 0;
    private int currentAccentColor() {
        if (prefInternal("ambientAccent", false) && ambientColor != 0) {
            return ambientColor;
        }
        return prefs.getInt("accent", Color.rgb(255, 92, 138));
    }

    // Pastel warna-warni ring dock + badge (v1.88): biru,
    // pink, mint, kuning, lavender, peach. Teks badge gelap
    // supaya tetap terbaca di atas pastel.
    private static final int[] PASTEL = {
            Color.rgb(147, 197, 253), Color.rgb(249, 168, 212),
            Color.rgb(110, 231, 183), Color.rgb(253, 224, 71),
            Color.rgb(196, 181, 253), Color.rgb(253, 186, 116)};
    private static int pastelAt(int index) {
        return PASTEL[Math.floorMod(index, PASTEL.length)];
    }
    private static int pastelFor(String key) {
        return pastelAt(key == null ? 0 : key.hashCode());
    }

    /** Aksen ambient ala Smart Launcher: warna utama wallpaper
     *  (WallpaperColors, tanpa izin), kecerahan dijepit supaya
     *  tetap terbaca sebagai aksen di UI gelap/terang. */
    private void refreshAmbientColorInternal() {
        if (!prefInternal("ambientAccent", false)) { ambientColor = 0; return; }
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
                    updatePageDotsInternal();
                    drawerController.buildDrawerTabs();
                    drawerController.buildCategoryBubbles();
                    refreshBadgeViews();
                }
            }
        } catch (Exception ignored) { }
    }
    // ---------- Wallpaper terjadwal (T.5, v1.68) ----------
    // Folder gambar dipilih lewat SAF (izin baca persisten),
    // interval dicek hanya saat launcher masuk foreground
    // (onResume): tanpa WorkManager, tanpa service jalan terus,
    // tanpa timer. Gambar digilir urut nama dari folder
    // (termasuk subfolder maks 3 tingkat, maks 500 gambar),
    // di-decode downsample di background sesuai ukuran layar,
    // lalu WallpaperManager untuk layar utama + kunci. Warna
    // ambient mengikuti wallpaper baru lewat
    // refreshAmbientColorInternal sesudah berhasil.

    private String wallpaperFolderUri() {
        String s = prefs.getString("wallpaperFolder", "");
        return s == null ? "" : s;
    }

    /** Label folder untuk Settings, mis. Pictures/Wallpaper. */
    private String wallpaperFolderLabelInternal() {
        String uri = wallpaperFolderUri();
        if (uri.isEmpty()) {
            return "Belum dipilih · ketuk untuk pilih folder gambar";
        }
        try {
            String docId = DocumentsContract.getTreeDocumentId(
                    Uri.parse(uri));
            int colon = docId.indexOf(':');
            String path = colon >= 0 ? docId.substring(colon + 1)
                    : docId;
            if (path.isEmpty()) path = docId;
            return path + " · ketuk untuk ganti folder";
        } catch (Exception e) {
            return "Folder tersimpan · ketuk untuk pilih ulang";
        }
    }

    private String wallpaperStatusLabelInternal() {
        long last = CoreLogic.parseWallpaperLastMs(
                prefs.getString("wallpaperLastMs", "0"));
        if (last <= 0L) return "Belum pernah diganti dari folder ini";
        String when = new SimpleDateFormat("d MMM yyyy HH:mm",
                new Locale("id", "ID")).format(new Date(last));
        return "Terakhir diganti " + when;
    }

    private void pickWallpaperFolderInternal() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_WALLPAPER_FOLDER);
        } catch (Exception e) {
            toast("Tidak bisa membuka pemilih folder");
        }
    }

    /** Hasil picker folder wallpaper; true bila request ini. */
    private boolean handleWallpaperFolderResult(int requestCode,
            int resultCode, Intent data) {
        if (requestCode != REQ_WALLPAPER_FOLDER) return false;
        if (resultCode != RESULT_OK || data == null
                || data.getData() == null) {
            return true; // batal: folder lama tidak berubah
        }
        final Uri tree = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception e) {
            toast("Izin folder tidak bisa disimpan, pilih folder lain");
            return true;
        }
        // Folder baru: giliran mulai dari gambar pertama lagi.
        prefs.edit().putString("wallpaperFolder", tree.toString())
                .putString("wallpaperLastUri", "")
                .putString("wallpaperLastMs", "0").apply();
        wallpaperAttemptMs = 0L;
        if (settingsScreens.isOpen()) {
            settingsScreens.showSettingsCategory("general");
        }
        if (prefInternal("wallpaperAuto", false)) {
            // Auto nyala: langsung terapkan gambar pertama supaya
            // hasil pilihan folder langsung terlihat.
            changeWallpaperInternal(true);
        } else {
            toast("Folder wallpaper tersimpan");
        }
        return true;
    }

    /** Toggle auto diubah dari Settings. */
    private void onWallpaperAutoToggledInternal() {
        if (!prefInternal("wallpaperAuto", false)) return;
        if (wallpaperFolderUri().isEmpty()) {
            toast("Pilih folder wallpaper dulu");
            return;
        }
        maybeChangeWallpaperOnForeground();
    }

    /**
     * Cek jatuh tempo saat foreground. Diam saja bila belum
     * waktunya / folder belum dipilih; kegagalan otomatis tidak
     * di-toast dan tidak diulang lebih sering dari 10 menit.
     */
    private void maybeChangeWallpaperOnForeground() {
        if (!prefInternal("wallpaperAuto", false)) return;
        if (wallpaperFolderUri().isEmpty() || wallpaperBusy) return;
        long now = System.currentTimeMillis();
        long last = CoreLogic.parseWallpaperLastMs(
                prefs.getString("wallpaperLastMs", "0"));
        int interval = CoreLogic.clampWallpaperIntervalH(
                prefs.getInt("wallpaperIntervalH", 24));
        if (!CoreLogic.wallpaperDue(last, now, interval)) return;
        if (now - wallpaperAttemptMs < 10 * 60_000L) return;
        changeWallpaperInternal(false);
    }

    /** Ganti sekarang (manual dari Settings / folder baru). */
    private void changeWallpaperNowInternal() {
        if (wallpaperFolderUri().isEmpty()) {
            toast("Pilih folder wallpaper dulu");
            return;
        }
        changeWallpaperInternal(true);
    }

    private void changeWallpaperInternal(boolean manual) {
        if (wallpaperBusy) {
            if (manual) toast("Wallpaper sedang diganti…");
            return;
        }
        final String folder = wallpaperFolderUri();
        if (folder.isEmpty()) return;
        wallpaperBusy = true;
        wallpaperAttemptMs = System.currentTimeMillis();
        if (manual) toast("Mengganti wallpaper…");
        wallpaperExecutor.execute(() -> {
            String result;
            try {
                result = applyNextWallpaper(folder);
            } catch (SecurityException e) {
                Log.w("MoraLauncher", "wallpaper folder izin hilang", e);
                result = "Folder wallpaper tidak bisa diakses, "
                        + "pilih folder lagi";
            } catch (OutOfMemoryError e) {
                Log.w("MoraLauncher", "wallpaper OOM", e);
                result = "Gambar wallpaper terlalu besar";
            } catch (Exception e) {
                Log.w("MoraLauncher", "wallpaper gagal", e);
                result = "Wallpaper gagal diganti";
            }
            final String message = result;
            final boolean ok = message != null
                    && message.startsWith("OK:");
            handler.post(() -> {
                wallpaperBusy = false;
                if (ok) {
                    // Ambient mengikuti wallpaper baru.
                    refreshAmbientColorInternal();
                    if (manual) {
                        toast("Wallpaper diganti: "
                                + message.substring(3));
                    }
                    if (settingsScreens.isOpen()
                            && "general".equals(
                                    settingsScreens.category())) {
                        settingsScreens.showSettingsCategory("general");
                    }
                } else if (manual) {
                    toast(message == null
                            ? "Wallpaper gagal diganti" : message);
                }
            });
        });
    }

    /**
     * Scan folder, pilih gambar berikutnya, decode downsample,
     * pasang. Mengembalikan "OK:<nama>" atau pesan gagal jujur.
     * Jalan di wallpaperExecutor saja.
     */
    private String applyNextWallpaper(String folderUri)
            throws Exception {
        Uri tree = Uri.parse(folderUri);
        List<String[]> images = new ArrayList<>(); // {uri, nama}
        scanWallpaperFolder(tree,
                DocumentsContract.getTreeDocumentId(tree), 0,
                images, new HashSet<>());
        if (images.isEmpty()) {
            return "Tidak ada gambar di folder wallpaper";
        }
        Collections.sort(images, (a, b) -> {
            int byName = a[1].toLowerCase(Locale.ROOT)
                    .compareTo(b[1].toLowerCase(Locale.ROOT));
            return byName != 0 ? byName : a[0].compareTo(b[0]);
        });
        List<String> uris = new ArrayList<>(images.size());
        for (String[] img : images) uris.add(img[0]);
        String next = CoreLogic.pickNextWallpaper(uris,
                prefs.getString("wallpaperLastUri", ""));
        String name = "";
        for (String[] img : images) {
            if (img[0].equals(next)) { name = img[1]; break; }
        }
        Bitmap bmp = decodeWallpaperBitmap(Uri.parse(next));
        if (bmp == null) return "Gambar wallpaper tidak bisa dibaca";
        try {
            WallpaperManager wm = WallpaperManager.getInstance(this);
            int wantW = Math.max(1, wm.getDesiredMinimumWidth());
            int wantH = Math.max(1, wm.getDesiredMinimumHeight());
            Rect crop = centerCropRect(bmp.getWidth(),
                    bmp.getHeight(), wantW, wantH);
            wm.setBitmap(bmp, crop, true,
                    WallpaperManager.FLAG_SYSTEM
                            | WallpaperManager.FLAG_LOCK);
        } finally {
            bmp.recycle();
        }
        prefs.edit()
                .putString("wallpaperLastMs",
                        String.valueOf(System.currentTimeMillis()))
                .putString("wallpaperLastUri", next)
                .apply();
        return "OK:" + name;
    }

    /** Rekursi folder SAF maks 3 tingkat / 500 gambar. */
    private void scanWallpaperFolder(Uri tree, String parentDocId,
            int depth, List<String[]> out, Set<String> visited) {
        if (depth > 3 || out.size() >= 500
                || !visited.add(parentDocId)) {
            return;
        }
        Uri children = DocumentsContract
                .buildChildDocumentsUriUsingTree(tree, parentDocId);
        String[] cols = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE};
        try (Cursor c = getContentResolver().query(children, cols,
                null, null, null)) {
            if (c == null) return;
            List<String> subFolders = new ArrayList<>();
            while (c.moveToNext() && out.size() < 500) {
                String docId = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                if (docId == null || mime == null) continue;
                if (DocumentsContract.Document.MIME_TYPE_DIR
                        .equals(mime)) {
                    subFolders.add(docId);
                } else if (mime.startsWith("image/")) {
                    Uri doc = DocumentsContract
                            .buildDocumentUriUsingTree(tree, docId);
                    out.add(new String[]{doc.toString(),
                            name == null ? docId : name});
                }
            }
            for (String sub : subFolders) {
                scanWallpaperFolder(tree, sub, depth + 1, out,
                        visited);
            }
        }
    }

    /**
     * Decode terkecil yang masih menutupi ukuran wallpaper
     * yang diinginkan sistem: downsample pangkat dua dari
     * bounds, dibatasi sisi maks 4096 dan total 8 megapiksel
     * supaya panorama/screenshot panjang tidak OOM. Orientasi
     * EXIF dihormati seperti ikon galeri.
     */
    private Bitmap decodeWallpaperBitmap(Uri uri) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        WallpaperManager wm = WallpaperManager.getInstance(this);
        int wantW = Math.max(1, wm.getDesiredMinimumWidth());
        int wantH = Math.max(1, wm.getDesiredMinimumHeight());
        int sample = 1;
        while (true) {
            int w = bounds.outWidth / (sample * 2);
            int h = bounds.outHeight / (sample * 2);
            boolean stillCovers = w >= wantW && h >= wantH;
            boolean tooBig = Math.max(w, h) > 4096
                    || (long) w * h > 8_000_000L;
            if (!stillCovers && !tooBig) break;
            if (w <= 0 || h <= 0) break;
            sample *= 2;
            if (sample > 64) break;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        Bitmap decoded;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            decoded = BitmapFactory.decodeStream(in, null, opts);
        }
        if (decoded == null) return null;
        return applyExifOrientation(uri, decoded);
    }

    /** Crop tengah sesuai rasio ukuran wallpaper diinginkan. */
    private Rect centerCropRect(int bmpW, int bmpH,
            int wantW, int wantH) {
        if (bmpW <= 0 || bmpH <= 0 || wantW <= 0 || wantH <= 0) {
            return null;
        }
        float wantRatio = (float) wantW / wantH;
        float bmpRatio = (float) bmpW / bmpH;
        int cropW = bmpW, cropH = bmpH;
        if (bmpRatio > wantRatio) {
            cropW = Math.max(1, Math.round(bmpH * wantRatio));
        } else {
            cropH = Math.max(1, Math.round(bmpW / wantRatio));
        }
        int left = (bmpW - cropW) / 2;
        int top = (bmpH - cropH) / 2;
        return new Rect(left, top, left + cropW, top + cropH);
    }

    private boolean prefInternal(String k, boolean def) { return prefs.getBoolean(k, def); }
    // v1.73: density di-cache sekali. dpInternal dipanggil
    // ratusan kali di jalur gambar/scroll; getResources()+
    // getDisplayMetrics() per panggilan adalah sampah frame
    // di 120Hz sweet2.
    private float cachedDensity = 0f;
    private java.lang.reflect.Method setFrameRateMethod;
    // v3.0: nilai refresh terakhir yang sudah diterapkan;
    // resume berulang tidak lagi setAttributes/setFrameRate
    // (relayout window) bila tidak ada yang berubah.
    private int appliedRefreshKey = Integer.MIN_VALUE;
    private int dpInternal(float v) {
        if (cachedDensity == 0f) {
            cachedDensity = getResources()
                    .getDisplayMetrics().density;
        }
        return Math.round(v * cachedDensity);
    }

    private Set<String> csvSetInternal(String key) {
        String raw = prefs.getString(key, "");
        if (raw == null) raw = "";
        synchronized (csvCacheVal) {
            if (raw.equals(csvCacheRaw.get(key))) {
                // Salinan: pemanggil boleh memutasi set-nya.
                return new LinkedHashSet<>(csvCacheVal.get(key));
            }
        }
        Set<String> out = new LinkedHashSet<>();
        if (!raw.isEmpty()) out.addAll(Arrays.asList(raw.split(",")));
        synchronized (csvCacheVal) {
            csvCacheRaw.put(key, raw);
            csvCacheVal.put(key, new LinkedHashSet<>(out));
        }
        return out;
    }
    private void putCsv(String key, Set<String> set) {
        prefs.edit().putString(key, String.join(",", set)).apply();
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("mora_launcher", MODE_PRIVATE);
        backupManager = new BackupManager(this);
        settingsScreens = new SettingsScreens(this);
        widgetController = new WidgetController(this);
        drawerController = new DrawerController(this);
        gestureController = new GestureController(this);
        tiltPages = new TiltPages(this, new TiltPages.Host() {
            @Override public boolean tiltEnabled() {
                return prefInternal("tiltPages", false);
            }
            @Override public void tiltPage(int dir) {
                if (drawerController.isOpen() || statsOpen
                        || folderOpen || homeMenuOpen
                        || appMenuOpen || draggingIcon) return;
                int target = homePage + dir;
                if (target >= 0
                        && target < homePagesInternal()) {
                    setHomePageInternal(target, true);
                }
            }
        });
        registerBackCallback();
        backupManager.sanitizePrefs();
        migratePageKeys();
        cleanupRemovedRecentData();
        migrateV123();
        migrateV126();
        applyEdgeToEdge();
        applyRefreshRateInternal();
        buildUi();
        // v2.3 backup pending: restore yang commit tapi proses
        // mati sebelum refresh UI diterapkan penuh di startup.
        if (prefs.getBoolean("backupRestorePending", false)) {
            prefs.edit().remove("backupRestorePending").commit();
            onBackupRestoredInternal(false);
        }
        applyGlanceVisibilityInternal();
        applyDockSearchVisibilityInternal();
        updateSurfaceTranslucency();
        updateWallpaperBlur();
        loadAppsAsyncInternal();
        // v1.77 startup: kerja non-kritis (ambient wallpaper,
        // gelembung kategori, preload icon pack, cuaca) ditunda
        // sampai sesudah frame pertama lewat IdleHandler, supaya
        // cold start tidak berebut frame dengan decode/parse.
        Looper.myQueue().addIdleHandler(() -> {
            if (!isFinishing() && !isDestroyed()) {
                refreshAmbientColorInternal();
                drawerController.buildCategoryBubbles();
                preloadIconPackAsync();
                maybeRefreshWeather();
            }
            return false;
        });
        registerPkgReceiver();
        DotService.listener = () -> {
            if (refreshScheduled) return;
            refreshScheduled = true;
            handler.postDelayed(() -> {
                refreshScheduled = false;
                refreshBadgeViews();
            }, 400);
        };
        tickClockInternal();
        showOpeningIntroIfFirstLaunch();
        // Permintaan pin shortcut dari aplikasi lain (Fase 1.3):
        // dialog konfirmasi di atas beranda/intro.
        handlePinShortcutIntent(getIntent());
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
        showOpeningIntroInternal();
    }

    private TextView introText(String value, float sp, int color,
            boolean bold) {
        TextView t = makeText(value, sp, color, bold);
        t.setShadowLayer(0, 0, 0, 0);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private void introEnter(View v, long delay, float fromY) {
        v.setAlpha(0f);
        v.setTranslationY(dpInternal(fromY));
        v.animate().alpha(1f).translationY(0f)
                .setStartDelay(delay).setDuration(520)
                .setInterpolator(INTERP_DECEL_16).start();
    }

    /** Rekreasi native preview intro: ikon anime + ring/glow,
     *  judul Mora LAUNCHER, tagline, lalu fade ke beranda.
     *  Transform/alpha saja, ringan di 120Hz; ketuk = skip. */
    private void showOpeningIntroInternal() {
        if (introOpen || rootView == null) return;
        introOpen = true;
        gestureController.cancelLongPress();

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
            int size = dpInternal(2f + random.nextFloat() * 2.5f);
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
                    .translationY(-dpInternal(10 + random.nextInt(18)))
                    .setStartDelay(random.nextInt(900))
                    .setDuration(1600 + random.nextInt(900))
                    .setInterpolator(INTERP_DECEL)
                    .start();
        }

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams columnLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        columnLp.leftMargin = dpInternal(32);
        columnLp.rightMargin = dpInternal(32);
        overlay.addView(column, columnLp);

        FrameLayout iconWrap = new FrameLayout(this);
        View glow = new View(this);
        GradientDrawable glowBg = new GradientDrawable();
        glowBg.setShape(GradientDrawable.OVAL);
        glowBg.setColor(Color.argb(70, 255, 143, 181));
        glow.setBackground(glowBg);
        iconWrap.addView(glow, new FrameLayout.LayoutParams(dpInternal(164), dpInternal(164),
                Gravity.CENTER));
        View ring = new View(this);
        GradientDrawable ringBg = new GradientDrawable();
        ringBg.setShape(GradientDrawable.OVAL);
        ringBg.setColor(Color.TRANSPARENT);
        ringBg.setStroke(dpInternal(2), Color.argb(190, 255, 143, 181));
        ring.setBackground(ringBg);
        iconWrap.addView(ring, new FrameLayout.LayoutParams(dpInternal(150), dpInternal(150),
                Gravity.CENTER));
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_launcher);
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        icon.setClipToOutline(true);
        icon.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                        dpInternal(30));
            }
        });
        iconWrap.addView(icon, new FrameLayout.LayoutParams(dpInternal(132), dpInternal(132),
                Gravity.CENTER));
        column.addView(iconWrap, new LinearLayout.LayoutParams(dpInternal(176), dpInternal(176)));

        TextView title = introText("Mora", 54, Color.WHITE, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dpInternal(22);
        column.addView(title, titleLp);

        TextView subtitle = introText("LAUNCHER", 20,
                Color.rgb(143, 232, 222), true);
        subtitle.setLetterSpacing(0.42f);
        column.addView(subtitle);

        View divider = new View(this);
        GradientDrawable dividerBg = new GradientDrawable();
        dividerBg.setColor(Color.rgb(255, 92, 138));
        dividerBg.setCornerRadius(dpInternal(999));
        divider.setBackground(dividerBg);
        LinearLayout.LayoutParams dividerLp =
                new LinearLayout.LayoutParams(dpInternal(84), dpInternal(4));
        dividerLp.gravity = Gravity.CENTER_HORIZONTAL;
        dividerLp.topMargin = dpInternal(18);
        dividerLp.bottomMargin = dpInternal(18);
        column.addView(divider, dividerLp);

        TextView tagline = introText("Ringan  \u2022  Smooth  \u2022  120Hz",
                17, Color.argb(235, 255, 255, 255), false);
        column.addView(tagline);
        TextView author = introText("dibuat oleh Mora", 14,
                Color.argb(190, 210, 240, 240), false);
        LinearLayout.LayoutParams authorLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        authorLp.topMargin = dpInternal(6);
        column.addView(author, authorLp);

        LinearLayout dots = new LinearLayout(this);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dotsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        dotsLp.gravity = Gravity.CENTER_HORIZONTAL;
        dotsLp.topMargin = dpInternal(28);
        column.addView(dots, dotsLp);
        for (int i = 0; i < 3; i++) {
            View dot = new View(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(Color.rgb(255, 92, 138));
            dot.setBackground(dotBg);
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(dpInternal(9), dpInternal(9));
            lp.leftMargin = dpInternal(5);
            lp.rightMargin = dpInternal(5);
            dots.addView(dot, lp);
            dot.animate().translationY(-dpInternal(7)).setStartDelay(500 + i * 160L)
                    .setDuration(420)
                    .setInterpolator(INTERP_DECEL)
                    .withEndAction(() -> dot.animate().translationY(0f)
                            .setDuration(420)
                            .setInterpolator(INTERP_DECEL)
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
                .setInterpolator(INTERP_DECEL).start();
        glow.setScaleX(0.8f);
        glow.setScaleY(0.8f);
        glow.animate().scaleX(1.08f).scaleY(1.08f).alpha(0.45f)
                .setStartDelay(120).setDuration(1100)
                .setInterpolator(INTERP_DECEL).start();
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
                    .setInterpolator(INTERP_DECEL_15).start();
        }
        overlay.animate().alpha(0f).scaleX(1.035f).scaleY(1.035f)
                .setDuration(skipped ? 200 : 440)
                .setInterpolator(INTERP_DECEL_15)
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
        // v2.6: mode gelap/terang sistem berubah di tengah
        // jalan (configChanges uiMode ditangani sendiri):
        // palet Material 3 dibaca ulang, jangan tertinggal
        // surface putih/teks pudar dari mode sebelumnya.
        frostedPalette = null;
        applyFrostedMonetCards(true);
        // Rotasi mengubah koordinat canvas: akhiri mode resize
        // (ukuran yang sudah dilepas tersimpan) sebelum rebuild.
        if (widgetController != null) widgetController.finishResize();
        if (homeCanvas == null) return;
        homeCanvas.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                    int ol, int ot, int orr, int ob) {
                v.removeOnLayoutChangeListener(this);
                rebuildHomeCanvasInternal();
            }
        });
        homeCanvas.requestLayout();
        homeCanvas.post(this::rebuildHomeCanvasInternal);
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
                w.setNavigationBarContrastEnforced(false);
            }
            if (Build.VERSION.SDK_INT >= 35) {
                // compileSdk 35 (Fase 0.4): scrim kontras status bar
                // juga dimatikan, edge-to-edge wajib di target 35 dan
                // wallpaper harus tembus tanpa strip gelap.
                w.setStatusBarContrastEnforced(false);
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
        // Kiri/kanan ikut inset cutout/nav samping (landscape), isi
        // tidak masuk area poni kamera; potret nilainya 0.
        int left = leftInset + dpInternal(18);
        int right = rightInset + dpInternal(18);
        if (home != null) {
            home.setPadding(left, statusInset + dpInternal(44), right,
                    bottom + dpInternal(14));
        }
        if (drawerController.drawerView() != null) {
            // Background teal tetap penuh sampai bawah (di belakang
            // gesture bar), area scroll berhenti di atasnya. Tambahan
            // 28dp + fallback gesture 24dp: inset gesture bar di
            // sebagian ROM bernilai 0/kecil, tanpa ini baris ikon
            // paling bawah kepotong di tepi layar (v1.20).
            int gesture = imeInset > 0 ? bottom
                    : Math.max(bottom, dpInternal(20));
            drawerController.drawerView().setPadding(leftInset + dpInternal(14),
                    statusInset + dpInternal(10), rightInset + dpInternal(14),
                    gesture + dpInternal(20));
        }
        if (statsContent != null) {
            statsContent.setPadding(left, statusInset + dpInternal(28), right,
                    bottom + dpInternal(24));
        }
        if (settingsScreens.content() != null) {
            settingsScreens.content().setPadding(left, statusInset + dpInternal(48), right,
                    bottom + dpInternal(28));
        }
    }

    /** sweet2 panel is 120Hz: ask SurfaceFlinger for the 120Hz mode. */
    private void applyRefreshRateInternal() {
        try {
            Window w = getWindow();
            boolean want120 = prefs.getBoolean("hz120", true);
            int modeId = 0;
            if (want120) {
                Display display = getWindowManager().getDefaultDisplay();
                Display.Mode current = display.getMode();
                float bestRate = 118.9f;
                for (Display.Mode m : display.getSupportedModes()) {
                    if (m.getPhysicalWidth() == current.getPhysicalWidth()
                            && m.getPhysicalHeight() == current.getPhysicalHeight()
                            && m.getRefreshRate() > bestRate) {
                        bestRate = m.getRefreshRate();
                        modeId = m.getModeId();
                    }
                }
            }
            int refreshKey = (want120 ? 1 : 0) * 100000 + modeId;
            if (refreshKey == appliedRefreshKey) return;
            appliedRefreshKey = refreshKey;
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.preferredRefreshRate = want120 ? 120f : 0f;
            lp.preferredDisplayModeId = modeId;
            w.setAttributes(lp);
            try {
                // API 35+: minta frame rate 120 eksplisit ke
                // compositor. Method reflection di-cache:
                // applyRefreshRate bisa dipanggil tiap resume.
                if (setFrameRateMethod == null) {
                    setFrameRateMethod = w.getDecorView().getClass()
                            .getMethod("setFrameRate",
                                    float.class, int.class);
                }
                setFrameRateMethod.invoke(w.getDecorView(),
                        want120 ? 120f : 60f, 1);
            } catch (Exception ignored) { }
        } catch (Exception ignored) { }
    }

    private GradientDrawable glassInternal(int alpha, float radiusDp) {
        // v1.98: semua permukaan glass lewat sini (kartu
        // cuaca/media/search/dock/widget/dll). Toggle
        // frostedMonet nyala = frosted Monet konsisten;
        // mati = persis warna lama.
        if (frostedOn()) {
            if (frostedPalette == null) {
                frostedPalette = FrostedMonet.from(this, glassStyle(), prefs);
            }
            // v2.0 kartu home milky terbaca: skala alpha
            // tidak lagi turun sampai bening.
            return frostedBg(dpInternal(radiusDp),
                    Math.max(0.95f, Math.min(1.2f,
                            alpha / 100f)));
        }
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.argb(alpha, 18, 16, 28));
        g.setCornerRadius(dpInternal(radiusDp));
        g.setStroke(dpInternal(1), Color.argb(70, 255, 255, 255));
        return g;
    }

    /** v2.0: drawable frosted milky + backdrop blur
     *  wallpaper ter-cache. Intensitas dari pref
     *  frostedIntensity (0 Ringan/1 Sedang/2 Kuat). */
    private GradientDrawable frostedBg(float radiusPx,
            float alphaScale) {
        if (frostedPalette == null) {
            frostedPalette = FrostedMonet.from(this, glassStyle(), prefs);
        }
        android.util.DisplayMetrics dm = getResources()
                .getDisplayMetrics();
        return FrostedMonet.drawable(frostedPalette, radiusPx,
                dpInternal(1), alphaScale,
                FrostedMonet.clampIntensity(prefs.getInt(
                        "frostedIntensity",
                        FrostedMonet.INTENSITY_DEFAULT)),
                FrostedMonet.backdrop(this, glassStyle()),
                dm.widthPixels, dm.heightPixels);
    }

    /**
     * Latar permukaan glass yang dulu bikin drawable sendiri
     * (menu, popup folder, kartu Settings/Statistik, bar
     * Fennec, sel folder): frosted Monet lebih pekat saat
     * toggle nyala, warna persis lama saat mati.
     */
    public GradientDrawable surfaceBg(int color, float radiusDp) {
        return surfaceBg(color, radiusDp,
                Color.argb(70, 255, 255, 255));
    }

    public GradientDrawable surfaceBg(int color, float radiusDp,
            int strokeColor) {
        return surfaceBgPx(color, dpInternal(radiusDp),
                strokeColor);
    }

    private GradientDrawable surfaceBgPx(int color,
            float radiusPx, int strokeColor) {
        if (frostedOn()) {
            if (frostedPalette == null) {
                frostedPalette = FrostedMonet.from(this, glassStyle(), prefs);
            }
            // v2.0 popup/menu/folder jauh lebih opaque:
            // teks belakang tidak terbaca menembus.
            return frostedBg(radiusPx, 1.6f);
        }
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        if (strokeColor != 0) {
            g.setStroke(dpInternal(1), strokeColor);
        }
        return g;
    }

    /** v2.1 kaca es putih: teks di permukaan frosted
     *  gelap kontras; toggle mati = putih persis lama. */
    private boolean frostedOn() {
        // Migrasi v2.4 dulu: default Material 3 biasa.
        FrostedMonet.resolveStyle(prefs);
        return prefInternal("frostedMonet", true);
    }
    /** v2.4 gaya permukaan: 2 Material 3 biasa default,
     *  0 Monet transparan, 1 frosted putih. */
    int glassStyle() {
        return FrostedMonet.resolveStyle(prefs);
    }
    public void onGlassStyleChanged() {
        frostedPalette = null;
        applyFrostedMonetCards(true);
        refreshDockViews();
        invalidateStatsPageIfToggleChanged();
    }
    private int frostedText() {
        if (!frostedOn()) return Color.WHITE;
        if (frostedPalette == null) frostedPalette = FrostedMonet.from(this, glassStyle(), prefs);
        return frostedPalette.text;
    }
    private int frostedSub() {
        if (!frostedOn()) return Color.argb(190, 210, 235, 240);
        if (frostedPalette == null) frostedPalette = FrostedMonet.from(this, glassStyle(), prefs);
        return frostedPalette.subText;
    }
    private int frostedTitle() {
        if (!frostedOn()) return Color.rgb(143, 216, 232);
        if (frostedPalette == null) frostedPalette = FrostedMonet.from(this, glassStyle(), prefs);
        return frostedPalette.accent;
    }
    private boolean material3On() {
        return frostedOn()
                && (FrostedMonet.solidStyle(glassStyle())
                || glassStyle()
                        == FrostedMonet.STYLE_GLASS_DARK);
    }
    private FrostedMonet.Palette materialPalette() {
        if (!material3On()) return null;
        if (frostedPalette == null) {
            frostedPalette = FrostedMonet.from(this, glassStyle(), prefs);
        }
        return frostedPalette;
    }
    private int frostedDivider() {
        FrostedMonet.Palette mp = materialPalette();
        if (mp != null) return mp.outlineVariant;
        if (!frostedOn()) return Color.argb(36, 255, 255, 255);
        // Divider mengikuti luminansi teks permukaan:
        // surface terang = garis gelap, gelap = garis putih.
        int t = frostedText();
        return FrostedMonet.luminance(t) < 0.35
                ? Color.argb(36, 20, 28, 36)
                : Color.argb(36, 255, 255, 255);
    }

    /** v2.2 gaya font: 0 SF Pro user (default),
     *  1 Sistem Bersih, 2 Lama. Pref ikut backup. */
    int fontStyle() {
        // v3.7: bind sel drawer/beranda memanggil ini berulang;
        // nilai hanya berubah lewat Settings/restore, keduanya
        // mengosongkan cache ini.
        if (cachedFontStyle < 0) {
            MoraType.init(this);
            cachedFontStyle = MoraType.clampStyle(
                    prefs.getInt("fontStyle", 0));
        }
        return cachedFontStyle;
    }

    private TextView makeText(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        MoraType.apply(t, sp, bold, fontStyle());
        // v2.2 bayangan teks lebih lembut, tidak kotor
        // di atas frosted putih.
        t.setShadowLayer(dpInternal(1.5f), 0, dpInternal(0.7f),
                Color.argb(110, 0, 0, 0));
        return t;
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        rootView = root;
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                // systemBars + displayCutout: target 35 edge-to-edge
                // wajib, poni kamera di samping (landscape) juga harus
                // dihindari isi, bukan cuma status/gesture bar.
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars()
                                | WindowInsets.Type.displayCutout());
                statusInset = bars.top;
                navInset = bars.bottom;
                leftInset = bars.left;
                rightInset = bars.right;
                imeInset = insets.getInsets(WindowInsets.Type.ime()).bottom;
            } else {
                statusInset = insets.getSystemWindowInsetTop();
                navInset = insets.getSystemWindowInsetBottom();
                leftInset = insets.getSystemWindowInsetLeft();
                rightInset = insets.getSystemWindowInsetRight();
                imeInset = 0;
            }
            applyInsets();
            return insets;
        });

        home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setPadding(dpInternal(18), dpInternal(44), dpInternal(18), dpInternal(14));

        // Style jam bisa diganti di Settings > Home screen / At a
        // Glance atau menu tekan lama. Default (0) persis tampilan
        // lama; style lain hanya mengganti isi container ini.
        clockContainer = new LinearLayout(this);
        clockContainer.setOrientation(LinearLayout.VERTICAL);
        clockContainer.setContentDescription("Jam dan tanggal. "
                + "Ketuk untuk membuka aplikasi jam. "
                + "Tekan lama untuk pengaturan launcher.");
        // v3.2: seluruh area widget jam (termasuk Kartu Pastel)
        // diketuk membuka aplikasi jam default sistem; tekan lama
        // tetap pengaturan launcher. Listener di container bertahan
        // saat style jam dibangun ulang, tampilan tidak berubah.
        clockContainer.setClickable(true);
        clockContainer.setFocusable(true);
        clockContainer.setOnClickListener(v ->
                ClockAppLauncher.open(this, v));
        clockContainer.setOnLongClickListener(v -> {
            v.performHapticFeedback(
                    android.view.HapticFeedbackConstants.LONG_PRESS);
            settingsScreens.openSettings();
            return true;
        });
        home.addView(clockContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        applyClockStyle();

        glanceView = makeText("", 13, Color.argb(220, 255, 255, 255), false);
        glanceView.setBackground(glassInternal(90, 20));
        glanceView.setPadding(dpInternal(14), dpInternal(10), dpInternal(14), dpInternal(10));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gp.topMargin = dpInternal(12);
        home.addView(glanceView, gp);
        glanceView.setContentDescription("Widget jam dan cuaca Mora");
        glanceView.setOnClickListener(v -> {
            if (prefInternal("widgetWeather", true)
                    && !drawerController.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) {
                requestWeatherPermission();
            } else if (prefInternal("widgetWeather", true)
                    && (weatherError != null || weatherStale())) {
                refreshWeatherInternal(true);
                toast("Memperbarui cuaca…");
            } else {
                settingsScreens.openSettings();
            }
        });
        glanceView.setOnLongClickListener(v -> {
            settingsScreens.openSettings();
            return true;
        });

        // Kartu media (N1, v1.84) di bawah kartu At a Glance,
        // hanya bila toggle-nya menyala.
        syncGlanceMediaCard();

        TextView searchPill = makeText("  Cari aplikasi…", 15, Color.argb(210, 255, 255, 255), false);
        homeSearchPill = searchPill;
        searchPill.setBackground(glassInternal(110, 28));
        searchPill.setPadding(dpInternal(16), dpInternal(12), dpInternal(16), dpInternal(12));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dpInternal(14);
        home.addView(searchPill, sp);
        searchPill.setOnClickListener(v -> drawerController.openDrawer(true));
        applyFrostedMonetCards();

        // Canvas posisi bebas: ikon beranda bisa di-drag ke mana pun
        // (tekan lama lalu geser), posisi tersimpan per aplikasi.
        homeCanvas = new FrameLayout(this);
        homeCanvas.setClipChildren(false);
        homeCanvas.setClipToPadding(false);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        fp.topMargin = dpInternal(10);
        home.addView(homeCanvas, fp);

        drawerController.attachCategoryBubbles(home);

        // Indikator halaman dinamis (Fase 2.1): titik per halaman,
        // ketuk untuk pindah; tombol + di halaman terakhir.
        pageDots = new LinearLayout(this);
        pageDots.setOrientation(LinearLayout.HORIZONTAL);
        pageDots.setGravity(Gravity.CENTER);
        pageDots.setContentDescription("Halaman beranda");
        home.addView(pageDots, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        updatePageDotsInternal();

        dockRow = new LinearLayout(this);
        dockRow.setOrientation(LinearLayout.HORIZONTAL);
        dockRow.setGravity(Gravity.CENTER);
        dockRow.setBackground(glassInternal(120, 30));
        dockRow.setPadding(dpInternal(8), dpInternal(8), dpInternal(8), dpInternal(8));
        home.addView(dockRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Search bar di bawah dock seperti screenshot kanan: pill gelap,
        // ikon Fennec di kiri, ketuk = pencarian Fennec F-Droid.
        webSearchBar = new LinearLayout(this);
        webSearchBar.setOrientation(LinearLayout.HORIZONTAL);
        webSearchBar.setGravity(Gravity.CENTER_VERTICAL);
        webSearchBar.setBackground(surfaceBg(
                Color.argb(238, 26, 31, 33), 999, 0));
        webSearchBar.setPadding(dpInternal(18), dpInternal(12), dpInternal(18), dpInternal(12));
        webSearchBar.setContentDescription("Cari di Fennec");
        webSearchIcon = new ImageView(this);
        webSearchIcon.setImageResource(android.R.drawable.ic_menu_search);
        webSearchIcon.clearColorFilter();
        webSearchBar.addView(webSearchIcon, new LinearLayout.LayoutParams(dpInternal(30), dpInternal(30)));
        TextView webLabel = makeText("Cari di Fennec", 15, frostedText(), false);
        webLabel.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams webLabelLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        webLabelLp.leftMargin = dpInternal(14);
        webSearchBar.addView(webLabel, webLabelLp);
        webSearchBar.setOnClickListener(v -> openFennecSearch());
        LinearLayout.LayoutParams webLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        webLp.topMargin = dpInternal(10);
        home.addView(webSearchBar, webLp);

        root.addView(home, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        drawerController.attachDrawer(root);

        // Swipe drawer/notifikasi ditangani di dispatchTouchEvent supaya
        // tetap jalan walau swipe mulai di atas grid/dock (sebelumnya
        // listener hanya di latar beranda, jadi ketutup grid = tidak bisa).
        gestureController.attachDoubleTap(home);

        // v1.78: halaman Statistik lazy, dibangun saat pertama
        // dibuka (ensureStatsPage), bukan di cold start.

        LinearLayout settingsPage = new LinearLayout(this);
        settingsPage.setOrientation(LinearLayout.VERTICAL);
        settingsPage.setBackgroundColor(Color.rgb(13, 21, 18));
        settingsPage.setVisibility(View.GONE);
        ScrollView settingsScroll = new ScrollView(this);
        LinearLayout settingsContent = new LinearLayout(this);
        settingsContent.setOrientation(LinearLayout.VERTICAL);
        settingsContent.setPadding(dpInternal(18), dpInternal(48), dpInternal(18), dpInternal(28));
        settingsScroll.addView(settingsContent);
        settingsPage.addView(settingsScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        settingsScreens.attach(settingsPage, settingsContent);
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
    // v1.97: alat ukur frame, dibuat hanya bila toggle menyala.
    private FramePerfMeter perfMeter = null;
    private boolean perfMeterBuilt = false;
    private boolean statsFrostedBuilt = false;
    private int statsGlassStyleBuilt = -1;
    private int statsThemeBuilt = -1;
    private TextView perfMeterText = null;

    private StatCard makeStatCard(LinearLayout parent, String title) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(surfaceBg(Color.rgb(22, 52, 58), 24,
                Color.argb(45, 255, 255, 255)));
        card.setPadding(dpInternal(18), dpInternal(16), dpInternal(18), dpInternal(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dpInternal(12);
        parent.addView(card, lp);

        TextView t = makeText(title, 12, frostedTitle(), true);
        t.setShadowLayer(0, 0, 0, 0);
        MoraType.label(t, fontStyle());
        if (fontStyle() == MoraType.OLD) t.setLetterSpacing(0.12f);
        card.addView(t);

        StatCard sc = new StatCard();
        sc.value = makeText("-", 30, frostedText(), true);
        sc.value.setShadowLayer(0, 0, 0, 0);
        MoraType.tabular(sc.value, fontStyle());
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = dpInternal(4);
        card.addView(sc.value, vlp);

        sc.detail = makeText("", 13, frostedSub(), false);
        sc.detail.setShadowLayer(0, 0, 0, 0);
        card.addView(sc.detail);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(Color.argb(70, 0, 0, 0));
        barBg.setCornerRadius(dpInternal(999));
        bar.setBackground(barBg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dpInternal(6));
        blp.topMargin = dpInternal(12);
        sc.barFill = new View(this);
        GradientDrawable fillBg = new GradientDrawable();
        fillBg.setColor(currentAccentColor());
        fillBg.setCornerRadius(dpInternal(999));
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

    /** Bangun halaman Statistik sekali, saat pertama dibuka. */
    private void ensureStatsPage() {
        if (statsPage != null || rootView == null) return;
        buildStatsPage(rootView);
        // Sisipkan di bawah Settings supaya urutan lapisan sama
        // seperti sebelumnya (home < drawer < statistik < settings).
        View settings = settingsScreens == null ? null
                : settingsScreens.page();
        if (settings != null && settings.getParent() == rootView) {
            rootView.removeView(statsPage);
            rootView.addView(statsPage,
                    rootView.indexOfChild(settings),
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
        }
        applyInsets();
    }

    private void buildStatsPage(FrameLayout root) {
        statsFrostedBuilt = frostedOn();
        statsGlassStyleBuilt = glassStyle();
        statsThemeBuilt = FrostedMonet.clampTheme(
                prefs.getInt("materialTheme",
                        FrostedMonet.THEME_LIGHT));
        statsPage = new LinearLayout(this);
        statsPage.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable statsBg = new GradientDrawable();
        statsBgRef = statsBg;
        statsBg.setColor(prefInternal("statsBlackBg", true)
                ? Color.BLACK : Color.rgb(19, 47, 53));
        float r = dpInternal(28);
        statsBg.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
        statsPage.setBackground(statsBg);
        statsPage.setElevation(dpInternal(16));
        statsPage.setVisibility(View.GONE);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        statsContent = new LinearLayout(this);
        statsContent.setOrientation(LinearLayout.VERTICAL);
        statsContent.setPadding(dpInternal(18), dpInternal(28), dpInternal(18), dpInternal(24));
        scroll.addView(statsContent);
        statsPage.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        TextView title = makeText("Statistik", 30, Color.WHITE, true);
        title.setShadowLayer(0, 0, 0, 0);
        statsContent.addView(title);
        TextView sub = makeText("Geser kanan untuk kembali · update tiap detik",
                13, Color.argb(180, 210, 235, 240), false);
        sub.setShadowLayer(0, 0, 0, 0);
        statsContent.addView(sub);

        cpuCard = makeStatCard(statsContent, "CPU");
        gpuCard = makeStatCard(statsContent, "GPU");
        tempCard = makeStatCard(statsContent, "SUHU");
        ramCard = makeStatCard(statsContent, "RAM");
        storageCard = makeStatCard(statsContent, "MEMORY / STORAGE");
        // N2: kartu lanjutan hanya bila toggle menyala.
        statsAdvancedBuilt = prefInternal("statsAdvanced", false);
        if (statsAdvancedBuilt) {
            advancedStats = new AdvancedStats(this);
            advancedStats.attach(statsContent);
        }
        perfMeterBuilt = prefInternal("perfMeter", false);
        if (perfMeterBuilt) buildPerfMeterCard(statsContent);
        buildClearCacheCard(statsContent);
        buildColorDiagCard(statsContent);

        TextView foot = makeText(Build.MODEL + " · Android " + Build.VERSION.RELEASE
                + " · geser kiri dari beranda untuk membuka halaman ini",
                12, Color.argb(150, 210, 235, 240), false);
        foot.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dpInternal(16);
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
        if (cpuCard == null) return;
        updateCpuStat();
        updateGpuStat();
        updateTempStat();
        updateRamStat();
        updateStorageStat();
        // N2: ikut statsTick yang sama, tanpa timer baru.
        if (advancedStats != null) advancedStats.update();
        if (perfMeterText != null && perfMeter != null) {
            perfMeterText.setText(perfMeter.summary());
        }
    }

    /**
     * Toggle/restore mengubah statsAdvanced sesudah halaman
     * Statistik terlanjur dibangun: buang halaman supaya
     * dibangun ulang sesuai toggle saat next dibuka. Bila
     * keadaan kartu sudah sesuai toggle, tidak disentuh.
     */
    private void invalidateStatsPageIfToggleChanged() {
        if (statsPage == null) return;
        if (statsAdvancedBuilt
                == prefInternal("statsAdvanced", false)
                && perfMeterBuilt
                == prefInternal("perfMeter", false)
                && statsFrostedBuilt
                == frostedOn()
                && statsGlassStyleBuilt
                == glassStyle()
                && statsThemeBuilt
                == FrostedMonet.clampTheme(prefs.getInt(
                        "materialTheme",
                        FrostedMonet.THEME_LIGHT))) return;
        handler.removeCallbacks(statsRunnable);
        statsAnimGen++;
        statsOpen = false;
        statsDragging = false;
        statsSettling = false;
        if (statsPage.getParent() == rootView) {
            rootView.removeView(statsPage);
        }
        statsPage = null;
        statsContent = null;
        cpuCard = gpuCard = tempCard = ramCard = storageCard = null;
        clearCacheButton = null;
        clearCacheStatus = null;
        advancedStats = null;
        statsAdvancedBuilt = false;
        perfMeterBuilt = false;
        perfMeterText = null;
        if (home != null && !drawerController.isOpen()) {
            home.setScaleX(1f);
            home.setScaleY(1f);
            home.setAlpha(1f);
            home.setTranslationX(0f);
        }
        updateWallpaperBlur();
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


    /** Kartu alat ukur frame (v1.97), hanya bila toggle menyala. */
    private void buildPerfMeterCard(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(surfaceBg(Color.rgb(22, 52, 58), 24,
                Color.argb(45, 255, 255, 255)));
        card.setPadding(dpInternal(18), dpInternal(16),
                dpInternal(18), dpInternal(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dpInternal(12);
        parent.addView(card, lp);
        TextView title = makeText("PERFORMA FRAME", 12,
                frostedTitle(), true);
        title.setShadowLayer(0, 0, 0, 0);
        title.setLetterSpacing(0.12f);
        card.addView(title);
        perfMeterText = makeText(perfMeter == null
                ? "Belum ada frame terukur." : perfMeter.summary(),
                14, frostedText(), false);
        perfMeterText.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dpInternal(8);
        card.addView(perfMeterText, tlp);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dpInternal(48));
        rlp.topMargin = dpInternal(12);
        card.addView(row, rlp);
        TextView reset = perfMeterButton("Reset / hapus data");
        reset.setOnClickListener(v -> {
            if (perfMeter != null) perfMeter.reset();
            if (perfMeterText != null) {
                perfMeterText.setText(perfMeter == null
                        ? "Belum ada frame terukur."
                        : perfMeter.summary());
            }
        });
        row.addView(reset, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        TextView copy = perfMeterButton("Salin hasil");
        copy.setOnClickListener(v -> {
            String text = perfMeter == null
                    ? "Belum ada frame terukur."
                    : perfMeter.summary();
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager)
                            getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData
                        .newPlainText("Mora Launcher performa", text));
                toast("Hasil performa disalin");
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        clp.leftMargin = dpInternal(10);
        row.addView(copy, clp);
    }

    private TextView perfMeterButton(String label) {
        TextView b = makeText(label, 14, Color.WHITE, true);
        b.setShadowLayer(0, 0, 0, 0);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dpInternal(48));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(currentAccentColor());
        bg.setCornerRadius(dpInternal(16));
        b.setBackground(bg);
        return b;
    }

    /** Toggle ukur frame: nyala+terlihat = callback jalan. */
    @Override public void onPerfMeterToggled() {
        syncPerfMeter();
        invalidateStatsPageIfToggleChanged();
    }

    @Override public void onDrawerBlackBgToggled() {
        updateSurfaceTranslucency();
        appliedBlurRadius = -1;
        updateWallpaperBlur();
    }

    @Override public void onStatsBlackBgToggled() {
        updateSurfaceTranslucency();
        appliedBlurRadius = -1;
        updateWallpaperBlur();
    }

    @Override public void onFrostedMonetToggled() {
        frostedPalette = null;
        applyFrostedMonetCards(true);
    }

    @Override public void onTiltToggled() {
        if (tiltPages != null) tiltPages.sync(activityResumed);
    }

    @Override public void deleteEmptyPage(int page) {
        confirmDeleteEmptyPage(page);
    }

    /** v2.2 gaya font berubah: bangun ulang jam, kartu,
     *  dock, canvas, Statistik supaya tipografi baru
     *  langsung terlihat tanpa restart launcher. */
    @Override public void onFontStyleChanged() {
        cachedFontStyle = -1;
        dockSignature = null;
        appliedClockStyle = -1;
        applyClockStyle();
        applyFrostedMonetCards(true);
        refreshDockViews();
        invalidateStatsPageIfToggleChanged();
    }

    /**
     * v1.98: frosted Monet hanya untuk kartu cuaca/status,
     * kartu media, dan bar Cari aplikasi. Dipanggil saat
     * toggle berubah, resume (wallpaper/tema sistem bisa
     * berubah), dan restore. Mati = latar/warna/teks persis
     * v1.97, tanpa kerja tambahan di jalur lain.
     */
    private void applyFrostedMonetCards() {
        applyFrostedMonetCards(false);
    }

    private void applyFrostedMonetCards(boolean rebuild) {
        boolean on = frostedOn();
        FrostedMonet.Palette next = on
                ? FrostedMonet.from(this, glassStyle(), prefs) : null;
        // v3.0: resume dengan gaya solid/kaca gelap dan
        // palet sama tidak membuat ulang drawable semua
        // kartu (frame pertama sesudah Home lebih ringan).
        // Gaya frosted/monet tetap rebuild: backdrop
        // wallpaper bisa berubah saat background.
        if (!rebuild && on && next != null
                && next.sameAs(frostedPalette)
                && (FrostedMonet.solidStyle(next.style)
                        || next.style
                                == FrostedMonet.STYLE_GLASS_DARK)
                && glanceView != null
                && glanceView.getBackground() != null) {
            return;
        }
        frostedPalette = next;
        if (glanceView != null) {
            if (on) {
                glanceView.setBackground(
                        frostedBg(dpInternal(20), 1f));
                glanceView.setElevation(dpInternal(2.5f));
                glanceView.setTextColor(frostedPalette.text);
            } else {
                glanceView.setBackground(glassInternal(90, 20));
                glanceView.setElevation(0f);
                glanceView.setTextColor(
                        Color.argb(220, 255, 255, 255));
            }
        }
        if (homeSearchPill != null) {
            if (on) {
                homeSearchPill.setBackground(
                        frostedBg(dpInternal(28), 1f));
                homeSearchPill.setElevation(dpInternal(2.5f));
                homeSearchPill.setTextColor(
                        frostedPalette.text);
                homeSearchPill.setText("\u2315  Cari aplikasi\u2026");
            } else {
                homeSearchPill.setBackground(
                        glassInternal(110, 28));
                homeSearchPill.setElevation(0f);
                homeSearchPill.setTextColor(
                        Color.argb(210, 255, 255, 255));
                homeSearchPill.setText("  Cari aplikasi\u2026");
            }
        }
        if (glanceMediaCard != null) {
            glanceMediaCard.refreshStyle();
        }
        // Dock + bar Fennec: permukaan glass beranda lain.
        if (dockRow != null) {
            dockRow.setBackground(glassInternal(120, 30));
            dockRow.setElevation(on ? dpInternal(2.5f) : 0f);
        }
        if (webSearchBar != null) {
            webSearchBar.setBackground(surfaceBg(
                    Color.argb(238, 26, 31, 33), 999, 0));
            webSearchBar.setElevation(on ? dpInternal(2.5f) : 0f);
            if (webSearchIcon != null) {
                // Ikon browser asli tampil apa adanya;
                // tint aksen hanya untuk glyph search
                // placeholder sebelum ikon Fennec siap.
                if (fennecIconLoaded) {
                    webSearchIcon.clearColorFilter();
                } else {
                    webSearchIcon.setColorFilter(frostedTitle());
                }
                updateFennecIcon();
            }
            if (webSearchBar.getChildCount() > 1
                    && webSearchBar.getChildAt(1)
                            instanceof TextView) {
                ((TextView) webSearchBar.getChildAt(1))
                        .setTextColor(frostedText());
            }
        }
        if (drawerController != null) {
            drawerController.refreshFrosted();
        }
        if (rebuild) {
            // Sel folder/chip kategori/kartu Statistik yang
            // sudah terbuat dibangun ulang sesuai toggle;
            // hanya saat toggle/restore, bukan tiap resume.
            invalidateStatsPageIfToggleChanged();
            if (home != null) {
                drawerController.buildCategoryBubbles();
                rebuildHomeCanvasInternal();
                refreshDockViews();
            }
        }
    }

    // GlanceMediaCard.Host v1.98: null = frosted mati.
    @Override public FrostedMonet.Palette frostedPalette() {
        return frostedOn()
                ? frostedPalette : null;
    }

    @Override public int mediaAccentColor() {
        FrostedMonet.Palette p = frostedPalette();
        return p != null ? p.accent : currentAccentColor();
    }

    private void syncPerfMeter() {
        if (!prefInternal("perfMeter", false)) {
            if (perfMeter != null) perfMeter.stop();
        if (tiltPages != null) tiltPages.sync(false);
            return;
        }
        if (perfMeter == null) perfMeter = new FramePerfMeter();
        if (activityResumed) perfMeter.start();
    }

    private void buildClearCacheCard(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(surfaceBg(Color.rgb(22, 52, 58), 24,
                Color.argb(45, 255, 255, 255)));
        card.setPadding(dpInternal(18), dpInternal(16), dpInternal(18), dpInternal(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dpInternal(12);
        parent.addView(card, lp);

        TextView title = makeText("CACHE", 12, frostedTitle(), true);
        title.setShadowLayer(0, 0, 0, 0);
        title.setLetterSpacing(0.12f);
        card.addView(title);

        clearCacheStatus = makeText(
                "Cache semua aplikasi · root KazeSU · data/login aman",
                13, frostedSub(), false);
        clearCacheStatus.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dpInternal(6);
        card.addView(clearCacheStatus, slp);

        FrostedMonet.Palette cachePalette = materialPalette();
        clearCacheButton = makeText("Clear cache semua aplikasi", 15,
                cachePalette != null
                        ? cachePalette.onPrimaryContainer
                        : Color.WHITE, true);
        clearCacheButton.setShadowLayer(0, 0, 0, 0);
        clearCacheButton.setGravity(Gravity.CENTER);
        clearCacheButton.setMinHeight(dpInternal(52));
        GradientDrawable buttonBg = new GradientDrawable();
        buttonBg.setColor(cachePalette != null
                ? cachePalette.primaryContainer
                : currentAccentColor());
        buttonBg.setCornerRadius(dpInternal(999));
        clearCacheButton.setBackground(buttonBg);
        clearCacheButton.setOnClickListener(v -> confirmClearCache());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dpInternal(52));
        blp.topMargin = dpInternal(14);
        card.addView(clearCacheButton, blp);
    }

    /** v2.8 diagnostik warna: gaya/tema/sumber/hex
     *  palet aktif + salin, supaya verdict berbasis data. */
    private void buildColorDiagCard(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(surfaceBg(Color.rgb(22, 52, 58), 24,
                Color.argb(45, 255, 255, 255)));
        card.setPadding(dpInternal(18), dpInternal(16),
                dpInternal(18), dpInternal(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dpInternal(12);
        parent.addView(card, lp);
        TextView title = makeText("DIAGNOSTIK WARNA", 12,
                frostedTitle(), true);
        title.setShadowLayer(0, 0, 0, 0);
        title.setLetterSpacing(0.12f);
        card.addView(title);
        String diag = FrostedMonet.diagnostic(
                frostedOn() ? FrostedMonet.from(this,
                        glassStyle(), prefs) : null,
                glassStyle(),
                FrostedMonet.clampTheme(prefs.getInt(
                        "materialTheme",
                        FrostedMonet.THEME_LIGHT)),
                frostedOn());
        TextView body = makeText(diag, 13, frostedText(),
                false);
        body.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dpInternal(8);
        card.addView(body, blp);
        TextView copy = perfMeterButton(
                "Salin diagnostik warna");
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dpInternal(48));
        clp.topMargin = dpInternal(12);
        copy.setOnClickListener(v -> {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager)
                            getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData
                        .newPlainText(
                                "Mora Launcher diagnostik warna",
                                diag));
                toast("Diagnostik warna disalin");
            }
        });
        card.addView(copy, clp);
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
        settingsScreens.runRoot(script, (ok, out) -> {
            clearCacheRunning = false;
            boolean rootOk = out.contains("uid=0");
            settingsScreens.setRootGranted(rootOk);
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

    private float statsProgressInternal() {
        if (statsPage == null) return 0f;
        float p = 1f - statsPage.getTranslationX() / statsTravel();
        return Math.max(0f, Math.min(1f, p));
    }

    private void applyStatsProgress() {
        float p = statsProgressInternal();
        if (home != null && !drawerController.isOpen()) {
            float scale = 1f - 0.04f * p;
            home.setScaleX(scale);
            home.setScaleY(scale);
            home.setAlpha(1f - 0.25f * p);
            home.setTranslationX(-dpInternal(24) * p);
        }
    }

    private void settleStatsInternal(boolean open, float velocity) {
        if (statsPage == null) { statsOpen = false; return; }
        statsDragging = false;
        statsOpen = open;
        final int gen = ++statsAnimGen;
        statsSettling = true;
        float target = open ? 0f : statsTravel();
        float distance = Math.abs(target - statsPage.getTranslationX());
        handler.removeCallbacks(statsRunnable);
        if (!prefInternal("drawerAnim", true) || distance < 1f) {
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
                .setInterpolator(INTERP_SMOOTH)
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
        updateWallpaperBlur();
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
            if (home != null && !drawerController.isOpen()) {
                home.setScaleX(1f);
                home.setScaleY(1f);
                home.setAlpha(1f);
                home.setTranslationX(0f);
            }
            tickClockInternal();
        }
    }

    private void openStatsInternal() {
        ensureStatsPage();
        updateWallpaperBlur();
        if (statsOpen && !statsDragging && !statsSettling) return;
        boolean wasGone = statsPage.getVisibility() != View.VISIBLE;
        statsOpen = true;
        updateWallpaperBlur();
        statsPage.setVisibility(View.VISIBLE);
        if (wasGone) statsPage.setTranslationX(statsTravel());
        applyStatsProgress();
        settleStatsInternal(true, 3.2f);
    }

    private void closeStatsInternal() {
        if (statsPage == null
                || statsPage.getVisibility() != View.VISIBLE) {
            statsOpen = false;
            statsDragging = false;
            return;
        }
        settleStatsInternal(false, 3.6f);
    }

    private void beginStatsDragInternal(float dx) {
        ensureStatsPage();
        statsAnimGen++;
        statsSettling = false;
        statsPage.animate().cancel();
        handler.removeCallbacks(statsRunnable);
        statsDragWasOpen = statsPage.getVisibility() == View.VISIBLE
                && statsProgressInternal() > 0.85f;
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

    private void dragStatsToInternal(float dx) {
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

    private int currentClockStyle() {
        return Math.max(0, Math.min(CLOCK_STYLE_NAMES.length - 1,
                prefs.getInt("clockStyle", 0)));
    }

    private String currentClockStyleName() {
        return CLOCK_STYLE_NAMES[currentClockStyle()];
    }


    private void applyClockStyleChoice(int style) {
        int next = Math.max(0, Math.min(CLOCK_STYLE_NAMES.length - 1, style));
        if (currentClockStyle() == next && appliedClockStyle == next) return;
        prefs.edit().putInt("clockStyle", next).apply();
        applyClockStyle();
        if (homeCanvas != null) homeCanvas.post(this::rebuildHomeCanvasInternal);
        toast("Style jam: " + CLOCK_STYLE_NAMES[next]);
    }

    private TextView clockText(float sp, int color, Typeface typeface) {
        TextView t = makeText("", sp, color, false);
        // v2.2 Sistem Bersih: jam/tanggal/chip memakai
        // semibold/medium sistem + angka tabular, kecuali
        // style jam yang memang serif/mono/outline khas.
        if (fontStyle() != MoraType.OLD
                && typeface != Typeface.SERIF
                && typeface != Typeface.MONOSPACE) {
            // SF Pro hanya Regular: jam/tanggal fake
            // bold, chip Regular; Sistem: semibold/medium.
            MoraType.apply(t, sp, sp >= 15, fontStyle());
            t.setLetterSpacing(sp >= 28 ? -0.02f : 0f);
            MoraType.tabular(t, fontStyle());
        } else {
            t.setTypeface(typeface);
        }
        t.setIncludeFontPadding(false);
        return t;
    }

    private LinearLayout.LayoutParams clockLp(int width, int height,
            int gravity, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height);
        lp.gravity = gravity;
        lp.setMargins(dpInternal(left), dpInternal(top), dpInternal(right), dpInternal(bottom));
        return lp;
    }

    private View clockDivider(int widthDp, int color) {
        View divider = new View(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dpInternal(2));
        divider.setBackground(bg);
        divider.setLayoutParams(clockLp(dpInternal(widthDp), dpInternal(3),
                Gravity.START, 0, 8, 0, 0));
        return divider;
    }

    private TextView clockChip(int bgColor, int textColor) {
        TextView chip = clockText(12, textColor,
                Typeface.create("sans-serif-medium", Typeface.NORMAL));
        chip.setShadowLayer(0, 0, 0, 0);
        chip.setPadding(dpInternal(10), dpInternal(4), dpInternal(10), dpInternal(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dpInternal(999));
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
            float radius = size / 2f - dpInternal(4);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(dpInternal(1.5f));
            paint.setColor(Color.argb(210, 255, 255, 255));
            canvas.drawCircle(cx, cy, radius, paint);
            for (int i = 0; i < 12; i++) {
                double angle = Math.toRadians(i * 30 - 90);
                float inner = radius - dpInternal(i % 3 == 0 ? 10 : 6);
                canvas.drawLine(
                        cx + (float) Math.cos(angle) * inner,
                        cy + (float) Math.sin(angle) * inner,
                        cx + (float) Math.cos(angle) * (radius - dpInternal(3)),
                        cy + (float) Math.sin(angle) * (radius - dpInternal(3)),
                        paint);
            }
            double minuteAngle = Math.toRadians(minute * 6 - 90);
            double hourAngle = Math.toRadians(
                    (hour % 12) * 30 + minute * 0.5 - 90);
            paint.setColor(Color.rgb(143, 216, 232));
            paint.setStrokeWidth(dpInternal(3));
            canvas.drawLine(cx, cy,
                    cx + (float) Math.cos(minuteAngle) * radius * 0.68f,
                    cy + (float) Math.sin(minuteAngle) * radius * 0.68f,
                    paint);
            paint.setColor(Color.WHITE);
            paint.setStrokeWidth(dpInternal(4));
            canvas.drawLine(cx, cy,
                    cx + (float) Math.cos(hourAngle) * radius * 0.48f,
                    cy + (float) Math.sin(hourAngle) * radius * 0.48f,
                    paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(255, 92, 138));
            canvas.drawCircle(cx, cy, dpInternal(4), paint);
        }
    }

    private void applyClockStyle() {
        if (clockContainer == null) return;
        int style = currentClockStyle();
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
                clockContainer.addView(clockDivider(44, currentAccentColor()));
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
                clockExtraView.setLineSpacing(dpInternal(3), 1f);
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
                dividerLp.topMargin = dpInternal(6);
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
                        new LinearLayout.LayoutParams(dpInternal(132), dpInternal(132)));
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
                clockExtraView.setLineSpacing(dpInternal(3), 1f);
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
                clockView.getPaint().setStrokeWidth(dpInternal(1.4f));
                clockMinuteView = clockText(62, cyan, bold);
                clockMinuteView.setShadowLayer(0, 0, 0, 0);
                clockMinuteView.getPaint().setStyle(Paint.Style.STROKE);
                clockMinuteView.getPaint().setStrokeWidth(dpInternal(1.4f));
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
                cardBg.setCornerRadius(dpInternal(32));
                cardBg.setStroke(dpInternal(1), Color.argb(90, 255, 180, 205));
                card.setBackground(cardBg);
                card.setPadding(dpInternal(18), dpInternal(16), dpInternal(18), dpInternal(16));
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
                    plusLp.setMargins(dpInternal(16), dpInternal(8), dpInternal(16), dpInternal(8));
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
                // Kartu Pastel identitas tetap, sudut
                // besar selaras Material 3 Expressive.
                cardBg.setColor(Color.rgb(220, 239, 247));
                cardBg.setCornerRadius(dpInternal(32));
                card.setBackground(cardBg);
                card.setPadding(dpInternal(18), dpInternal(15), dpInternal(18), dpInternal(15));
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
                clockView = makeText("", 54, Color.WHITE, false);
                clockView.setTypeface(light);
                clockContainer.addView(clockView);
                dateView = makeText("", 16, softWhite, true);
                clockContainer.addView(dateView);
                break;
            }
        }
        tickClockInternal();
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
        return prefInternal("hz120", true) && !prefInternal("batterySaver", false)
                ? "120Hz" : "60Hz";
    }

    private void tickClockInternal() {
        handler.removeCallbacks(tickRunnable);
        // Background (aplikasi lain / layar mati): berhenti total,
        // onResume yang menghidupkan lagi. Tanpa gate ini Mono
        // Digital tick tiap detik selamanya walau tidak terlihat.
        if (!activityResumed) return;
        // Kartu media: tickClock juga dipanggil saat drawer/
        // settings/statistik ditutup, jadi progres hidup lagi
        // tepat saat beranda kembali terlihat.
        if (glanceMediaCard != null) glanceMediaCard.syncProgress();
        if (clockView == null || dateView == null) {
            handler.postDelayed(tickRunnable, 20000);
            return;
        }
        Date now = tickDate;
        now.setTime(System.currentTimeMillis());
        Calendar calendar = tickCalendar;
        calendar.setTime(now);
        Locale indonesia = LOCALE_ID;
        String hour = FMT_HOUR.format(now);
        String minute = FMT_MIN.format(now);
        String fullDate = FMT_FULL_DATE.format(now);
        String day = FMT_DAY.format(now);
        String dateOnly = FMT_DATE_ONLY.format(now);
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
                String second = FMT_SEC.format(now);
                clockView.setText("[ " + hour + ":" + minute + ":"
                        + second + " ]");
                dateView.setText(FMT_MONO_DATE.format(now)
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
        boolean homeVisible = !drawerController.isOpen() && !settingsScreens.isOpen() && !statsOpen;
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
        if (prefInternal("widgetWeather", true)) {
            sb.append(weatherLine()).append("\n");
        } else {
            sb.append("Mora Launcher  ·  sweet2 120Hz\n");
        }
        boolean first = true;
        try {
            Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bat != null && prefInternal("glanceBattery", true)) {
                int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (level >= 0) {
                    sb.append("Baterai ").append(level * 100 / scale).append("%");
                    first = false;
                }
            }
            if (prefInternal("glanceStorage", true)) {
                StatFs fs = new StatFs(new File("/data").getPath());
                long freeGb = fs.getAvailableBytes() / (1024L * 1024L * 1024L);
                if (!first) sb.append("  ·  ");
                sb.append("Sisa ").append(freeGb).append(" GB");
                first = false;
            }
        } catch (Exception ignored) { }
        if (!first) sb.append("\n");
        sb.append(prefInternal("widgetWeather", true)
                && !drawerController.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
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
        if (!drawerController.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) {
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

    private void requestWeatherPermission() {
        requestPermissions(new String[]{
                Manifest.permission.ACCESS_COARSE_LOCATION}, 1331);
    }

    private void maybeRefreshWeather() {
        if (!prefInternal("widgetWeather", true)) return;
        if (!drawerController.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) return;
        if (weatherStale()) refreshWeatherInternal(false);
    }

    private void refreshGlanceNowInternal() {
        lastGlanceMs = 0L;
        if (glanceView != null
                && glanceView.getVisibility() == View.VISIBLE) {
            glanceView.setText(glanceText());
            lastGlanceMs = System.currentTimeMillis();
        }
    }

    private void refreshWeatherInternal(boolean force) {
        if (!prefInternal("widgetWeather", true) || weatherLoading) return;
        if (!drawerController.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            requestWeatherPermission();
            return;
        }
        long now = System.currentTimeMillis();
        if (!force && now - lastWeatherAttemptMs < 5L * 60L * 1000L) return;
        lastWeatherAttemptMs = now;
        weatherLoading = true;
        weatherError = null;
        refreshGlanceNowInternal();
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
        handler.post(this::refreshGlanceNowInternal);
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
                handler.post(this::refreshGlanceNowInternal);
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

    private String blurLabel() {
        switch (wallpaperBlurMode()) {
            case 0: return "Mati";
            case 2: return "Selalu";
            default: return "Otomatis (drawer/menu)";
        }
    }

    private int crossBlurCache = -1;
    private long crossBlurCacheAt = 0L;

    private boolean isCrossBlurEnabled() {
        if (Build.VERSION.SDK_INT < 31) return false;
        // v1.79: cache 5 detik; panggilan binder WindowManager
        // ini dulu jalan tiap updateSurfaceTranslucency/blur.
        // Hemat baterai bisa mengubahnya, jadi bukan permanen.
        long now = System.currentTimeMillis();
        if (crossBlurCache >= 0 && now - crossBlurCacheAt < 5000L) {
            return crossBlurCache == 1;
        }
        try {
            WindowManager wm = (WindowManager)
                    getSystemService(Context.WINDOW_SERVICE);
            boolean on = wm != null && wm.isCrossWindowBlurEnabled();
            crossBlurCache = on ? 1 : 0;
            crossBlurCacheAt = now;
            return on;
        } catch (Exception e) {
            return false;
        }
    }

    /** Drawer/statistik/settings sedikit tembus supaya blur terlihat. */
    private void updateSurfaceTranslucency() {
        int alpha = wallpaperBlurMode() != 0 && isCrossBlurEnabled()
                ? 232 : 255;
        // v2.1: drawer selalu opaque merata seperti
        // screenshot kanan user: hijau gelap teal tema
        // lama default, hitam pekat hanya bila toggle
        // Latar drawer hitam sengaja dinyalakan. Blur
        // wallpaper tidak menembus drawer.
        boolean drawerBlack = prefInternal("drawerBlackBg", true);
        int drawerColor = drawerBlack ? Color.BLACK
                : Color.rgb(19, 47, 53);
        if (drawerController.drawerBackground() != null) {
            drawerController.drawerBackground().setColor(drawerColor);
        }
        if (drawerController.drawerHeaderBackground() != null) {
            drawerController.drawerHeaderBackground()
                    .setColor(drawerColor);
        }
        if (statsBgRef != null) {
            // v1.98: latar Statistik hitam pekat default;
            // kartu di atasnya tetap/frosted Monet.
            statsBgRef.setColor(prefInternal("statsBlackBg",
                    true) ? Color.BLACK
                    : Color.argb(alpha, 19, 47, 53));
        }
        if (settingsScreens.page() != null) {
            FrostedMonet.Palette mp = materialPalette();
            settingsScreens.page().setBackgroundColor(mp != null
                    ? mp.tintBottom
                    : Color.argb(alpha, 13, 21, 18));
        }
    }

    private void updateWallpaperBlur() {
        if (Build.VERSION.SDK_INT < 31) return;
        int mode = wallpaperBlurMode();
        // v1.79: blur drawer diaktifkan sesudah settle selesai
        // (finishSettle memanggil refresh ini), bukan di frame
        // pertama animasi/drag: perubahan radius blur memaksa
        // compositor kerja besar tepat saat drawer layout+animasi
        // mulai = frame spike >33ms di Adreno 618.
        // v2.1: drawer opaque (teal/hitam), bukan permukaan
        // blur; blur hanya untuk statistik/settings/menu.
        boolean statsSurface = (statsOpen || statsDragging)
                && !prefInternal("statsBlackBg", true);
        boolean surfaceOpen = statsSurface
                || settingsScreens.isOpen() || homeMenuOpen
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

    private String currentWeatherStatusLabel() {
        if (!prefInternal("widgetWeather", true)) return "Widget cuaca mati";
        if (!drawerController.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) {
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



    // ---------- v1.33: icon pack eksternal ----------
    // Pack terpasang ditemukan lewat intent tema launcher umum,
    // lalu appfilter.xml-nya diparse (component -> drawable,
    // iconback/iconmask/iconupon/scale untuk aplikasi tak terpetakan).
    private String currentIconPackPkg() {
        String pkg = prefs.getString("iconPackPkg", "");
        return pkg == null ? "" : pkg;
    }

    private String labelForIconPack(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            CharSequence label = pm.getApplicationLabel(
                    pm.getApplicationInfo(pkg, 0));
            return label == null ? pkg : label.toString();
        } catch (Exception e) {
            return pkg + " (tidak terpasang)";
        }
    }

    private List<String[]> findIconPacks() {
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


    private void applyIconThemeChoice(boolean mono, String packPkg) {
        iconPackFailAt.remove(packPkg);
        prefs.edit().putBoolean("monoIcons", mono)
                .putString("iconPackPkg", packPkg).apply();
        applyIconThemeInternal();
        if (!packPkg.isEmpty()) {
            preloadIconPackAsync();
            toast("Icon pack: " + labelForIconPack(packPkg));
        } else {
            toast(mono ? "Tema ikon mono GrapheneOS nyala"
                    : "Tema ikon asli nyala");
        }
    }

    private void preloadIconPackAsync() {
        preloadIconPackAsync(currentIconPackPkg(), null);
    }

    private void preloadIconPackAsync(String pkg, AppEntry only) {
        if (pkg == null || pkg.isEmpty()) return;
        iconExecutor.execute(() -> {
            boolean ok = loadIconPackSync(pkg) != null;
            handler.post(() -> {
                if (ok && only != null
                        && (pkg.equals(only.iconPackCustom)
                                || pkg.equals(currentIconPackPkg()))) {
                    // Pack per aplikasi siap: buang ikon fallback
                    // aplikasi itu saja, bukan seluruh cache.
                    // (Bila kustomisasi sudah diganti di tengah
                    // preload, jangan sentuh ikon barunya.)
                    only.iconVersion++;
                    iconCache.remove(only.key);
                    iconFailAt.remove(only.key);
                    scheduleIconRefresh();
                    refreshHomeViews();
                } else if (ok && only == null
                        && pkg.equals(currentIconPackPkg())) {
                    applyIconThemeInternal();
                } else if (!ok) {
                    Log.w("MoraLauncher",
                            "icon pack gagal dimuat: " + pkg);
                }
            });
        });
    }

    /** Parse appfilter.xml pack; data pack itu saja, null gagal. */
    private IconPackData loadIconPackSync(String pkg) {
        synchronized (iconPackLock) {
            IconPackData cached = iconPacks.get(pkg);
            if (cached != null) return cached;
            Long failAt = iconPackFailAt.get(pkg);
            if (failAt != null
                    && System.currentTimeMillis() - failAt < 60_000L) {
                return null;
            }
            try {
                Resources res = createPackageContext(pkg, 0)
                        .getResources();
                int id = res.getIdentifier("appfilter", "xml", pkg);
                if (id == 0) {
                    iconPackFailAt.put(pkg,
                            System.currentTimeMillis());
                    return null;
                }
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
                IconPackData data = new IconPackData();
                data.pkg = pkg;
                data.res = res;
                data.map = map;
                data.back = back;
                data.mask = mask;
                data.upon = upon;
                data.scale = Math.max(0.4f, Math.min(1f, scale));
                iconPackFailAt.remove(pkg);
                iconPacks.put(pkg, data);
                while (iconPacks.size() > 4) {
                    java.util.Iterator<String> it =
                            iconPacks.keySet().iterator();
                    it.next();
                    it.remove();
                }
                return data;
            } catch (Exception e) {
                Log.w("MoraLauncher", "parse appfilter gagal " + pkg, e);
                iconPackFailAt.put(pkg, System.currentTimeMillis());
                return null;
            }
        }
    }

    private Drawable packDrawable(IconPackData data, String name) {
        if (name == null || data == null || data.res == null) {
            return null;
        }
        try {
            int id = data.res.getIdentifier(name, "drawable",
                    data.pkg);
            return id == 0 ? null : data.res.getDrawable(id, null);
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

    private Bitmap loadPackIcon(AppEntry e) {
        return loadPackIcon(e, currentIconPackPkg());
    }

    /** Ikon dari pack eksternal tertentu; null = fallback. */
    private Bitmap loadPackIcon(AppEntry e, String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        boolean cached;
        synchronized (iconPackLock) {
            cached = iconPacks.containsKey(pkg);
        }
        if (!cached
                && Looper.myLooper() == Looper.getMainLooper()) {
            // Parse appfilter jangan di thread utama: fallback dulu,
            // preload background yang menyegarkan ikon setelah siap.
            preloadIconPackAsync(pkg, e);
            return null;
        }
        IconPackData data = loadIconPackSync(pkg);
        if (data == null) return null;
        // Gambar dari snapshot pack yang diminta, bukan slot
        // global yang bisa sudah diganti pack lain di tengah jalan.
        synchronized (iconPackLock) {
            String name = data.map.get(e.pkg + "/" + e.cls);
            if (name == null) name = data.map.get(e.pkg);
            int size = 168;
            if (name != null) {
                Drawable d = packDrawable(data, name);
                if (d != null) return drawDrawableSquare(d, size);
            }
            // Tak terpetakan: iconback + ikon asli diskala + mask/upon.
            Drawable back = packDrawable(data, data.back);
            if (back == null) return null;
            Bitmap bmp = drawDrawableSquare(back, size);
            Canvas canvas = new Canvas(bmp);
            try {
                Drawable original = getPackageManager()
                        .getApplicationIcon(e.pkg);
                int inner = Math.round(size * data.scale);
                int off = (size - inner) / 2;
                original.setBounds(off, off, off + inner, off + inner);
                original.draw(canvas);
            } catch (Exception ignored) { }
            Drawable mask = packDrawable(data, data.mask);
            if (mask != null) {
                Bitmap maskBmp = drawDrawableSquare(mask, size);
                Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                maskPaint.setXfermode(new android.graphics
                        .PorterDuffXfermode(
                                android.graphics.PorterDuff.Mode.DST_IN));
                canvas.drawBitmap(maskBmp, 0, 0, maskPaint);
            }
            Drawable upon = packDrawable(data, data.upon);
            if (upon != null) {
                upon.setBounds(0, 0, size, size);
                upon.draw(canvas);
            }
            return bmp;
        }
    }

    /**
     * Commit hasil warm-up ikon di main thread dengan cek ulang
     * generasi di sana. Cek-di-background lalu put terpisah
     * (TOCTOU) bisa menaruh ikon generasi lama sesudah main
     * thread membuang cache karena ganti tema/kustomisasi, dan
     * reload yang sudah tersupersede (paket berubah) bisa
     * menaruh ikon pra-update sesudah evict receiver paket.
     */
    private void commitWarmIcon(String key, Bitmap bmp, int gen,
            int customGen, int loadGen) {
        handler.post(() -> {
            if (gen != iconGen || customGen != appCustomGen
                    || loadGen != loadAppsGen) return;
            if (bmp != null) {
                iconCache.put(key, bmp);
                dirtyIconKeys.add(key);
            } else {
                iconFailAt.put(key, System.currentTimeMillis());
            }
        });
    }

    private void loadAppsAsyncInternal() {
        final int gen = iconGen;
        final int loadGen = ++loadAppsGen;
        final int customGen = appCustomGen;
        new Thread(() -> {
            List<AppEntry> loaded = queryApps();
            Set<String> warm = new LinkedHashSet<>();
            for (int pg = 0; pg < 8; pg++) {
                warm.addAll(csvSetInternal(pinnedKey(pg)));
            }
            warm.addAll(csvSetInternal("dock"));
            for (Folder f : loadFolders()) warm.addAll(f.pkgs);
            for (AppEntry e : loaded) {
                // Reload tersupersede (paket berubah di tengah
                // warm-up): berhenti, jangan isi cache lagi.
                if (loadGen != loadAppsGen) break;
                if ((warm.contains(e.key) || warm.contains(e.pkg))
                        && iconCache.get(e.key) == null
                        && !iconRecentlyFailed(e.key)) {
                    Bitmap d = loadIconSync(e);
                    commitWarmIcon(e.key, d, gen, customGen, loadGen);
                }
            }
            // Snapshot salinan entri untuk warm-up background di
            // bawah. Handler main thread mengurutkan + memigrasi
            // `loaded` (Collections.sort di handler dan di
            // migrateIdentityKeys); bila thread ini mengiterasi
            // list yang sama, iterator-nya melempar
            // ConcurrentModificationException dan proses mati
            // tiap start (FC v1.59/v1.60, thread mora-load-apps).
            // Salinan entri juga membuat loadIconSync tidak
            // membaca field yang sedang diubah handler.
            List<AppEntry> warmSnapshot = new ArrayList<>(loaded.size());
            for (AppEntry e : loaded) {
                AppEntry copy = new AppEntry(e.origLabel, e.pkg, e.cls);
                copy.label = e.label;
                copy.iconSource = e.iconSource;
                copy.iconPackCustom = e.iconPackCustom;
                copy.iconVersion = e.iconVersion;
                copy.system = e.system;
                copy.firstInstallMs = e.firstInstallMs;
                copy.newApp = e.newApp;
                copy.category = e.category;
                warmSnapshot.add(copy);
            }
            handler.post(() -> {
                // Reload lama yang selesai belakangan jangan
                // menimpa daftar hasil reload yang lebih baru.
                if (loadGen != loadAppsGen) return;
                // Rename/ganti ikon di tengah reload: queryApps
                // membaca appCustom lama, terapkan yang terbaru
                // sebelum daftar tampil, urutkan ulang, dan buang
                // cache ikon yang kustomisasinya berubah.
                java.util.Map<String, CoreLogic.AppCustom> fresh =
                        appCustomMap();
                boolean customChanged = false;
                for (AppEntry e : loaded) {
                    String oldLabel = e.label;
                    String oldSource = e.iconSource;
                    String oldPack = e.iconPackCustom;
                    applyCustomToEntry(e, fresh);
                    if (!oldLabel.equals(e.label)
                            || !oldSource.equals(e.iconSource)
                            || !oldPack.equals(e.iconPackCustom)) {
                        e.iconVersion++;
                        iconCache.remove(e.key);
                        iconFailAt.remove(e.key);
                        customChanged = true;
                    }
                }
                // Snapshot warm-up background jadi basi: naikkan
                // generasi supaya hasil ikon lama tidak masuk
                // cache sesudah handler membuangnya di atas.
                if (customChanged) appCustomGen++;
                Collections.sort(loaded, (a, b) ->
                        a.label.compareToIgnoreCase(b.label));
                allApps.clear();
                allApps.addAll(loaded);
                migrateIdentityKeys(loaded);
                // Migrasi mengurutkan loaded; allApps salinan
                // urutan lama, samakan urutannya.
                Collections.sort(allApps, (a, b) ->
                        a.label.compareToIgnoreCase(b.label));
                appByKey.clear();
                appByPkgFirst.clear();
                for (AppEntry e : allApps) {
                    appByKey.put(e.key, e);
                    if (!appByPkgFirst.containsKey(e.pkg)) {
                        appByPkgFirst.put(e.pkg, e);
                    }
                }
                ensureDefaultsInternal();
                drawerController.markFilterDirty();
                drawerController.applyFilter();
                refreshHomeViews();
            });
            // v1.78: panaskan hanya 40 ikon pertama (layar drawer
            // pertama + saran) sesudah idle. Memanaskan semua
            // aplikasi menyisakan 112 buffer HARDWARE/14MB di HP
            // user; ikon lain dimuat async saat sel-nya di-bind
            // oleh grid virtual (hanya sel terlihat).
            handler.post(() -> Looper.myQueue().addIdleHandler(() -> {
                iconExecutor.execute(() -> {
                    int warmed = 0;
                    for (AppEntry e : warmSnapshot) {
                        if (warmed >= 24) break;
                        if (gen != iconGen || customGen != appCustomGen
                                || loadGen != loadAppsGen) break;
                        if (iconCache.get(e.key) != null
                                || iconRecentlyFailed(e.key)) continue;
                        Bitmap d = loadIconSync(e);
                        commitWarmIcon(e.key, d, gen, customGen,
                                loadGen);
                        if (++warmed % 24 == 0) {
                            handler.post(this::scheduleIconRefresh);
                        }
                    }
                    handler.post(this::scheduleIconRefresh);
                });
                return false;
            }));
        }, "mora-load-apps").start();
    }


    // ---------- v1.51: kustomisasi nama + ikon per aplikasi ----------
    // Data kecil di pref appCustom (peta kunci komponen -> label/
    // sumber ikon, format CoreLogic), ikut backup. Gambar galeri
    // disimpan sebagai PNG kecil di filesDir/custom-icons, TIDAK
    // ikut backup (dijelaskan di dialog Ubah): restore di perangkat
    // lain tanpa file itu jatuh ke tema global, bukan ikon kosong.

    private java.util.Map<String, CoreLogic.AppCustom> appCustomMap() {
        String raw = prefs == null ? "" : prefs.getString("appCustom", "");
        if (raw == null) raw = "";
        synchronized (appCustomLock) {
            if (!raw.equals(appCustomRaw) || appCustomCache == null) {
                appCustomRaw = raw;
                appCustomCache = CoreLogic.parseAppCustom(raw);
            }
            return new java.util.LinkedHashMap<>(appCustomCache);
        }
    }

    private void applyCustomToEntry(AppEntry e,
            java.util.Map<String, CoreLogic.AppCustom> map) {
        CoreLogic.AppCustom c = map.get(e.key);
        if (c == null) c = map.get(e.pkg); // token lama, pra-migrasi
        e.label = c != null && !c.label.isEmpty() ? c.label : e.origLabel;
        e.iconSource = c == null ? "" : c.source;
        e.iconPackCustom = c == null ? "" : c.pack;
    }

    private File customIconFile(String key) {
        File dir = new File(getFilesDir(), "custom-icons");
        // Nama file dari hash kunci: kunci komponen tidak aman
        // jadi nama file apa adanya (slash, titik).
        try {
            byte[] digest = java.security.MessageDigest
                    .getInstance("SHA-256").digest(key.getBytes(
                            java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder();
            for (byte b : digest) name.append(String.format("%02x", b));
            return new File(dir, name + ".png");
        } catch (Exception e) {
            return new File(dir,
                    Integer.toHexString(key.hashCode()) + ".png");
        }
    }

    /**
     * Simpan kustomisasi satu aplikasi lalu segarkan semua
     * permukaan. Hanya cache ikon aplikasi itu yang dibuang.
     */
    private void saveAppCustom(AppEntry e, String label,
            String source, String pack) {
        java.util.Map<String, CoreLogic.AppCustom> map = appCustomMap();
        String clean = CoreLogic.sanitizeCustomLabel(label);
        // Label asli utuh (>40 karakter) yang diteruskan apa
        // adanya berarti tidak diganti, bukan label custom
        // hasil potongan sanitize.
        if (clean.equals(e.origLabel)
                || (label != null && label.equals(e.origLabel))) {
            clean = "";
        }
        CoreLogic.AppCustom custom =
                new CoreLogic.AppCustom(e.key, source, clean, pack);
        if (custom.isEmpty()) map.remove(e.key);
        else map.put(e.key, custom);
        String encoded = CoreLogic.encodeAppCustom(map);
        prefs.edit().putString("appCustom", encoded).apply();
        synchronized (appCustomLock) {
            appCustomRaw = encoded;
            appCustomCache = CoreLogic.parseAppCustom(encoded);
        }
        appCustomGen++;
        applyCustomToEntry(e, map);
        e.iconVersion++;
        // Dialog bisa menangkap entri lama sebelum reload mengganti
        // objek allApps: terapkan juga ke entri segar kunci sama.
        for (AppEntry fresh : allApps) {
            if (fresh != e && fresh.key.equals(e.key)) {
                applyCustomToEntry(fresh, map);
                fresh.iconVersion++;
            }
        }
        iconCache.remove(e.key);
        iconFailAt.remove(e.key);
        Collections.sort(allApps,
                (a, b) -> a.label.compareToIgnoreCase(b.label));
        drawerController.markFilterDirty();
        drawerController.applyFilter();
        refreshHomeViews();
        if (folderOpen && openFolderId != null) {
            String id = openFolderId;
            closeFolder(false);
            openFolder(id);
        }
    }

    /** Terapkan ulang appCustom ke daftar terload (sesudah restore). */
    private void refreshCustomFromPrefs() {
        appCustomGen++;
        iconFailAt.clear();
        java.util.Map<String, CoreLogic.AppCustom> map = appCustomMap();
        for (AppEntry e : allApps) {
            applyCustomToEntry(e, map);
            e.iconVersion++;
        }
        Collections.sort(allApps,
                (a, b) -> a.label.compareToIgnoreCase(b.label));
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
        // T.2: firstInstallTime per paket (cache per paket untuk
        // aplikasi multi-ikon), penanda dihitung di background ini.
        java.util.Map<String, Long> installAt =
                new java.util.HashMap<>();
        Set<String> seenNew = csvSetInternal("newAppSeen");
        java.util.Map<String, Integer> counts = launchCounts();
        long nowMs = System.currentTimeMillis();
        for (AppEntry e : out) {
            Long at = installAt.get(e.pkg);
            if (at == null) {
                long v = 0L;
                try {
                    v = pm.getPackageInfo(e.pkg, 0).firstInstallTime;
                } catch (Exception ignored) { }
                at = v;
                installAt.put(e.pkg, at);
            }
            e.firstInstallMs = at;
            Integer c = counts.get(e.key);
            e.newApp = CoreLogic.isNewApp(at, nowMs,
                    seenNew.contains(e.pkg) || seenNew.contains(e.key),
                    c == null ? 0 : c);
        }
        // Daftar seen dipangkas ke paket yang masih dalam jendela
        // 3 hari: sisanya tidak akan pernah ditandai lagi.
        Set<String> keepSeen = new LinkedHashSet<>();
        for (AppEntry e : out) {
            if (e.newApp || (e.firstInstallMs > 0L
                    && nowMs >= e.firstInstallMs
                    && nowMs - e.firstInstallMs
                            < CoreLogic.NEW_APP_WINDOW_MS)) {
                if (seenNew.contains(e.pkg)) keepSeen.add(e.pkg);
                if (seenNew.contains(e.key)) keepSeen.add(e.key);
            }
        }
        if (!keepSeen.equals(seenNew)) putCsv("newAppSeen", keepSeen);
        java.util.Map<String, CoreLogic.AppCustom> custom = appCustomMap();
        for (AppEntry e : out) applyCustomToEntry(e, custom);
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    private String resolvePkg(Intent intent) {
        try {
            ResolveInfo ri = getPackageManager().resolveActivity(intent, 0);
            return ri == null ? null : ri.activityInfo.packageName;
        } catch (Exception e) { return null; }
    }

    private void ensureDefaultsInternal() {
        if (prefs.contains("pinned_1")) return;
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
        putCsv("pinned_1", pinned);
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
     * v1.41: token bentuk pendek yang diterima validator backup
     * (pkg/.Class, tanpa #userId, #00) dinormalisasi ke bentuk
     * kanonis AppEntry.key, bukan dibiarkan tidak cocok.
     */
    private void migrateIdentityKeys(List<AppEntry> loaded) {
        if (loaded == null || loaded.isEmpty()) return;
        java.util.Map<String, String> primary = new java.util.HashMap<>();
        for (AppEntry e : loaded) primary.putIfAbsent(e.pkg, e.key);
        SharedPreferences.Editor editor = null;
        java.util.List<String> identityKeys = new ArrayList<>();
        for (int pg = 0; pg < 8; pg++) identityKeys.add(pinnedKey(pg));
        identityKeys.add("dock");
        identityKeys.add("hidden");
        for (String prefKey : identityKeys) {
            Set<String> before = csvSetInternal(prefKey);
            Set<String> after = new LinkedHashSet<>();
            for (String t : before) {
                after.add(normalizeAppKeyToken(t, primary));
            }
            if (!after.equals(before)) {
                if (editor == null) editor = prefs.edit();
                editor.putString(prefKey, String.join(",", after));
            }
        }
        for (String prefKey : new String[]{"pos_1", "pos_2", "pos_3",
                "pos_4", "pos_5", "pos_6", "pos_7", "pos_8"}) {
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
                    String next = token.startsWith("folder_") ? token
                            : normalizeAppKeyToken(token, primary);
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
        List<Folder> folderList = loadFolders();
        boolean foldersChanged = false;
        for (Folder f : folderList) {
            Set<String> after = new LinkedHashSet<>();
            for (String t : f.pkgs) {
                after.add(normalizeAppKeyToken(t, primary));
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
            String next = normalizeAppKeyToken(token, primary);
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
        // appCustom (v1.51): kunci token lama/bentuk pendek
        // dinormalisasi sama seperti pin/dock. Dua pass: record
        // komponen kanonis menang atas token paket lama.
        java.util.Map<String, CoreLogic.AppCustom> custom = appCustomMap();
        if (!custom.isEmpty()) {
            java.util.Map<String, CoreLogic.AppCustom> afterCustom =
                    new java.util.LinkedHashMap<>();
            boolean customChanged = false;
            // Pass 0 kanonis pkg/Class#user, 1 komponen bentuk
            // pendek, 2 token paket polos: kanonis selalu menang.
            for (int pass = 0; pass < 3; pass++) {
                for (CoreLogic.AppCustom c : custom.values()) {
                    int slash = c.key.indexOf('/');
                    int rank = slash < 0 ? 2
                            : (c.key.substring(slash + 1).startsWith(".")
                                    || c.key.indexOf('#') < 0) ? 1 : 0;
                    if (rank != pass) continue;
                    String next = normalizeAppKeyToken(c.key, primary);
                    if (!next.equals(c.key)) customChanged = true;
                    afterCustom.putIfAbsent(next,
                            new CoreLogic.AppCustom(next, c.source,
                                    c.label, c.pack));
                }
            }
            if (customChanged) {
                String encoded = CoreLogic.encodeAppCustom(afterCustom);
                if (editor == null) editor = prefs.edit();
                editor.putString("appCustom", encoded);
                synchronized (appCustomLock) {
                    appCustomRaw = encoded;
                    appCustomCache = CoreLogic.parseAppCustom(encoded);
                }
                appCustomGen++;
                for (AppEntry e : loaded) {
                    String oldLabel = e.label;
                    String oldSource = e.iconSource;
                    String oldPack = e.iconPackCustom;
                    applyCustomToEntry(e, afterCustom);
                    if (!oldLabel.equals(e.label)
                            || !oldSource.equals(e.iconSource)
                            || !oldPack.equals(e.iconPackCustom)) {
                        // Ikon hasil migrasi token pendek harus
                        // tampil sekarang, bukan ikon cache lama.
                        e.iconVersion++;
                        iconCache.remove(e.key);
                        iconFailAt.remove(e.key);
                    }
                }
                // Label hasil migrasi mengubah urutan alfabet/
                // scrubber: urutkan ulang + tandai filter kotor.
                Collections.sort(loaded, (a, b) ->
                        a.label.compareToIgnoreCase(b.label));
                if (drawerController != null) {
                    drawerController.markFilterDirty();
                }
            }
        }
        // iconGestures (v1.59): kunci ikon + target app: token
        // lama/bentuk pendek dinormalisasi sama seperti appCustom;
        // record kanonis menang atas token paket lama.
        java.util.Map<String, CoreLogic.IconGesture> gestures =
                iconGestureMap();
        if (!gestures.isEmpty()) {
            java.util.Map<String, CoreLogic.IconGesture> afterGestures =
                    new java.util.LinkedHashMap<>();
            boolean gesturesChanged = false;
            for (int pass = 0; pass < 3; pass++) {
                for (CoreLogic.IconGesture g : gestures.values()) {
                    int slash = g.key.indexOf('/');
                    int rank = CoreLogic.isFolderToken(g.key) ? 0
                            : slash < 0 ? 2
                            : (g.key.substring(slash + 1).startsWith(".")
                                    || g.key.indexOf('#') < 0) ? 1 : 0;
                    if (rank != pass) continue;
                    String nextKey = CoreLogic.isFolderToken(g.key)
                            ? g.key
                            : normalizeAppKeyToken(g.key, primary);
                    String nextUp = normalizeIconGestureAction(
                            g.up, primary);
                    String nextDown = normalizeIconGestureAction(
                            g.down, primary);
                    if (!nextKey.equals(g.key)
                            || !nextUp.equals(g.up)
                            || !nextDown.equals(g.down)) {
                        gesturesChanged = true;
                    }
                    afterGestures.putIfAbsent(nextKey,
                            new CoreLogic.IconGesture(
                                    nextKey, nextUp, nextDown));
                }
            }
            if (gesturesChanged) {
                String encoded =
                        CoreLogic.encodeIconGestures(afterGestures);
                if (editor == null) editor = prefs.edit();
                editor.putString("iconGestures", encoded);
                iconGesturesRaw = encoded;
                iconGesturesCache =
                        CoreLogic.parseIconGestures(encoded);
            }
        }
        if (editor != null) editor.apply();
    }

    private String normalizeIconGestureAction(String action,
            java.util.Map<String, String> primary) {
        if (action != null && action.startsWith("app:")) {
            return "app:" + normalizeAppKeyToken(
                    action.substring(4), primary);
        }
        return action;
    }

    @Override public List<AppEntry> entriesFor(Set<String> keys) {
        List<AppEntry> out = new ArrayList<>(keys.size());
        Set<String> seen = new HashSet<>();
        for (String token : keys) {
            // Token lama tanpa '/' cocok ke ikon pertama paketnya.
            AppEntry e = token.indexOf('/') < 0
                    ? appByPkgFirst.get(token) : appByKey.get(token);
            if (e != null && seen.add(e.key)) out.add(e);
        }
        return out;
    }

    /** v1.96: panaskan ikon dua baris di arah scroll drawer. */
    private int lastPrefetchStart = -1;
    private int lastPrefetchEnd = -1;

    @Override public void prefetchDrawerIcons(int first, int visible,
            int total, int direction) {
        if (filtered.isEmpty() || visible <= 0) return;
        int cols = Math.max(1, drawerColumnCount());
        int ahead = cols * 2;
        int start = direction >= 0 ? first + visible : first - ahead;
        int end = direction >= 0 ? start + ahead : first;
        start = Math.max(0, Math.min(start, filtered.size()));
        end = Math.max(start, Math.min(end, filtered.size()));
        // v1.97: onScroll bisa berulang untuk rentang sama
        // (layout/header); jangan antre kerja ikon yang sama.
        if (start == lastPrefetchStart && end == lastPrefetchEnd) {
            return;
        }
        lastPrefetchStart = start;
        lastPrefetchEnd = end;
        for (int i = start; i < end; i++) {
            AppEntry e = filtered.get(i);
            if (iconCache.get(e.key) == null) iconFor(e);
        }
    }

    /** Ikon Fennec asli di search bar beranda (bukan placeholder). */
    private void updateFennecIcon() {
        if (webSearchIcon == null) return;
        for (AppEntry e : allApps) {
            if (e.pkg.equals("org.mozilla.fennec_fdroid")) {
                // v1.77: jangan decode ikon di UI thread; iconFor
                // memuat background + placeholder, refresh terjadwal
                // memasang ikon asli saat siap.
                Bitmap bmp = iconFor(e);
                if (bmp != null) {
                    fennecIconLoaded = true;
                    webSearchIcon.clearColorFilter();
                    webSearchIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    webSearchIcon.setImageBitmap(bmp);
                }
                return;
            }
        }
    }

    // ---------- Aplikasi sering dipakai ----------
    @Override public java.util.Map<String, Integer> launchCounts() {
        String raw = prefs.getString("launchCounts", "");
        if (raw == null) raw = "";
        synchronized (csvCacheVal) {
            if (raw.equals(launchCountsRaw) && launchCountsVal != null) {
                // v3.7: pemanggil hanya membaca; salinan HashMap
                // per panggilan di jalur filter/dock dibuang.
                // recordLaunchNow menyalin sendiri sebelum mutasi.
                return launchCountsVal;
            }
        }
        java.util.Map<String, Integer> map = new java.util.HashMap<>();
        if (!raw.isEmpty()) {
            for (String part : raw.split(",")) {
                int eq = part.lastIndexOf('=');
                if (eq <= 0) continue;
                try {
                    map.put(part.substring(0, eq),
                            Integer.parseInt(part.substring(eq + 1)));
                } catch (Exception ignored) { }
            }
        }
        synchronized (csvCacheVal) {
            launchCountsRaw = raw;
            launchCountsVal = java.util.Collections
                    .unmodifiableMap(map);
        }
        return launchCountsVal;
    }
    private final java.util.Map<String, Integer>
            pendingLaunchRecords = new java.util.LinkedHashMap<>();
    private boolean launchRecordScheduled = false;

    /**
     * v1.96: pencatatan buka aplikasi (scan newApp + serialisasi
     * hitungan) keluar dari frame ketuk/animasi buka aplikasi.
     * Digabung 350ms; launcher biasanya sudah di background saat
     * kerja ini jalan, hitungan tetap tercatat.
     */
    private void recordLaunch(String key) {
        // v1.97: ketuk aplikasi sama dua kali dalam jendela
        // tunda tetap tercatat dua kali, bukan digabung hilang.
        Integer pending = pendingLaunchRecords.get(key);
        pendingLaunchRecords.put(key,
                pending == null ? 1 : pending + 1);
        if (launchRecordScheduled) return;
        launchRecordScheduled = true;
        handler.postDelayed(() -> {
            launchRecordScheduled = false;
            java.util.Map<String, Integer> batch =
                    new java.util.LinkedHashMap<>(pendingLaunchRecords);
            pendingLaunchRecords.clear();
            for (java.util.Map.Entry<String, Integer> e
                    : batch.entrySet()) {
                for (int i = 0; i < e.getValue(); i++) {
                    recordLaunchNow(e.getKey());
                }
            }
        }, 350);
    }

    private void recordLaunchNow(String key) {
        // T.2: dibuka lewat launcher = titik aplikasi baru hilang
        // permanen untuk paket ini (semua ikonnya).
        String pkg = pkgOfAppKey(key);
        if (pkg != null && !pkg.isEmpty()) {
            boolean wasNew = false;
            for (AppEntry e : allApps) {
                if (e.pkg.equals(pkg) && e.newApp) wasNew = true;
            }
            if (wasNew) {
                Set<String> seen = csvSetInternal("newAppSeen");
                if (seen.add(pkg)) putCsv("newAppSeen", seen);
                for (AppEntry e : allApps) {
                    if (e.pkg.equals(pkg)) e.newApp = false;
                }
            }
        }
        frequentCache = null;
        // N4: hitungan per blok waktu hanya saat toggle menyala;
        // mati = tanpa pencatatan/kerja tambahan.
        if (prefInternal("predictByHour", false)) {
            UsagePredictor.record(prefs, key,
                    System.currentTimeMillis());
        }
        drawerController.markDirty();
        java.util.Map<String, Integer> map =
                new java.util.HashMap<>(launchCounts());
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
    @Override public List<String> frequentKeys(int limit) {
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
        return prefInternal("dockRing", true) && frequentKeys(4).contains(key);
    }

    private void refreshHomeViews() {
        drawerController.markDirty();
        if (!drawerController.isOpen()) {
            drawerController.buildDrawerTabs();
            drawerController.buildCategoryBubbles();
        }
        updatePageDotsInternal();
        updateFennecIcon();
        rebuildHomeCanvasInternal();
        refreshDockViews();
        drawerController.refreshSuggestions();
    }

    // ---------- Posisi bebas beranda (drag & drop) ----------
    private java.util.Map<String, float[]> homePositions() {
        return homePositions(homePage);
    }

    private java.util.Map<String, float[]> homePositions(int page) {
        java.util.Map<String, float[]> map = new java.util.HashMap<>();
        String raw = prefs.getString(posKey(page), "");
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
        prefs.edit().putString(posKey(page),
                sb.toString()).apply();
    }

    private void removeHomePosition(int page, String key) {
        java.util.Map<String, float[]> map = homePositions(page);
        if (map.remove(key) == null) return;
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, float[]> e : map.entrySet()) {
            if (sb.length() > 0) sb.append(';');
            sb.append(e.getKey()).append('=')
                    .append(String.format(Locale.US, "%.1f:%.1f",
                            e.getValue()[0], e.getValue()[1]));
        }
        prefs.edit().putString(posKey(page),
                sb.toString()).apply();
    }

    private boolean freeDrag() { return prefInternal("freePos", true); }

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
        rebuildHomeCanvasInternal();
        toast(on ? "Drag bebas nyala, tekan lama ikon lalu geser"
                : "Drag bebas mati, ikon snap ke grid simetris");
    }


    // ---------- Halaman beranda dinamis (Fase 2.1, v1.54) ----------
    // Jumlah halaman 1..8 (pref homePages, default 2 = perilaku
    // lama). Pin/posisi per halaman kunci generik pinned_<n>/
    // pos_<n>; canvas hanya membangun halaman aktif, jadi halaman
    // lain tidak memakan RAM (sudah begitu sejak v1.34).
    private String pinnedKey(int page) {
        return CoreLogic.pinnedKeyForPage(page);
    }

    private String posKey(int page) {
        return CoreLogic.posKeyForPage(page);
    }

    private int homePagesInternal() {
        try {
            return Math.max(1, Math.min(8,
                    prefs.getInt("homePages", 2)));
        } catch (ClassCastException e) {
            return 2;
        }
    }

    /**
     * Migrasi kunci lama pinned/pinned2/homePos/homePos2 (<=v1.53)
     * ke pinned_1/pinned_2/pos_1/pos_2. Idempoten; bila kunci baru
     * sudah ada isinya digabung (pin union, posisi baru menang).
     * Sekalian pastikan homePages menampung data halaman tertinggi
     * yang benar-benar dipakai (folder/shortcut/widget/pin), mis.
     * sesudah restore backup edit manual.
     */
    private void migratePageKeys() {
        SharedPreferences.Editor editor = null;
        String[][] legacy = {{"pinned", "pinned_1"},
                {"pinned2", "pinned_2"}, {"homePos", "pos_1"},
                {"homePos2", "pos_2"}};
        for (String[] pair : legacy) {
            if (!prefs.contains(pair[0])) continue;
            String oldVal, newVal;
            try {
                oldVal = prefs.getString(pair[0], "");
                newVal = prefs.getString(pair[1], "");
            } catch (ClassCastException e) {
                if (editor == null) editor = prefs.edit();
                editor.remove(pair[0]);
                continue;
            }
            if (editor == null) editor = prefs.edit();
            editor.remove(pair[0]);
            if (oldVal == null || oldVal.isEmpty()) continue;
            if (newVal == null || newVal.isEmpty()) {
                editor.putString(pair[1], oldVal);
            } else if (pair[1].startsWith("pinned")) {
                Set<String> merged = new LinkedHashSet<>(
                        Arrays.asList(newVal.split(",")));
                merged.addAll(Arrays.asList(oldVal.split(",")));
                editor.putString(pair[1], String.join(",", merged));
            } else {
                java.util.Map<String, String> merged =
                        new java.util.LinkedHashMap<>();
                for (String part : oldVal.split(";", -1)) {
                    int eq = part.lastIndexOf('=');
                    if (eq > 0) merged.put(part.substring(0, eq),
                            part.substring(eq + 1));
                }
                for (String part : newVal.split(";", -1)) {
                    int eq = part.lastIndexOf('=');
                    if (eq > 0) merged.put(part.substring(0, eq),
                            part.substring(eq + 1));
                }
                StringBuilder sb = new StringBuilder();
                for (java.util.Map.Entry<String, String> e
                        : merged.entrySet()) {
                    if (sb.length() > 0) sb.append(';');
                    sb.append(e.getKey()).append('=')
                            .append(e.getValue());
                }
                editor.putString(pair[1], sb.toString());
            }
        }
        if (editor != null) editor.apply();
        ensurePageCountCoversDataInternal();
    }

    /** Naikkan homePages bila data memakai halaman lebih tinggi. */
    private void ensurePageCountCoversDataInternal() {
        int needed = 1;
        for (int pg = 0; pg < 8; pg++) {
            if (!csvSetInternal(pinnedKey(pg)).isEmpty()) {
                needed = Math.max(needed, pg + 1);
            }
        }
        for (Folder f : loadFolders()) {
            needed = Math.max(needed, f.page + 1);
        }
        for (CoreLogic.PinnedShortcut pin : loadPinnedShortcuts()) {
            needed = Math.max(needed, pin.page + 1);
        }
        if (widgetController != null) {
            for (WidgetController.WidgetItem w
                    : widgetController.loadItems()) {
                needed = Math.max(needed, w.page + 1);
            }
        }
        needed = Math.min(8, needed);
        if (needed > homePagesInternal()) {
            prefs.edit().putInt("homePages", needed).apply();
        }
        if (homePage >= homePagesInternal()) {
            homePage = homePagesInternal() - 1;
        }
    }

    /** Item di halaman: pin + folder + shortcut + widget. */
    private int pageItemCount(int page) {
        // Pin aplikasi yang sudah dicopot tidak tampil dan tidak
        // bisa di-remove dari UI: jangan blokir pengecilan halaman
        // selamanya (token basi dibersihkan saat shrink di bawah).
        Set<String> pinTokens = csvSetInternal(pinnedKey(page));
        int n = allApps.isEmpty() ? pinTokens.size()
                : entriesFor(pinTokens).size();
        for (Folder f : loadFolders()) if (f.page == page) n++;
        for (CoreLogic.PinnedShortcut pin : loadPinnedShortcuts()) {
            if (pin.page == page) n++;
        }
        if (widgetController != null) {
            for (WidgetController.WidgetItem w
                    : widgetController.loadItems()) {
                if (w.page == page) n++;
            }
        }
        return n;
    }

    /**
     * Ubah jumlah halaman. Mengecil hanya bila halaman yang
     * dibuang kosong; bila masih ada isi ditolak jujur, data
     * tidak pernah dibuang diam-diam.
     */
    private boolean setHomePageCountInternal(int count) {
        count = Math.max(1, Math.min(8, count));
        int current = homePagesInternal();
        if (count == current) return true;
        if (lockDesktopInternal()) { toastLockedInternal(); return false; }
        if (count < current) {
            for (int pg = count; pg < current; pg++) {
                if (pageItemCount(pg) > 0) {
                    toast("Halaman " + (pg + 1)
                            + " masih ada isinya, kosongkan dulu");
                    return false;
                }
            }
            // Sisa token pin basi halaman yang dibuang dibersihkan
            // supaya ensurePageCountCoversData tidak menghidupkan
            // halamannya lagi saat restart.
            SharedPreferences.Editor ed = null;
            for (int pg = count; pg < current; pg++) {
                if (!csvSetInternal(pinnedKey(pg)).isEmpty()) {
                    if (ed == null) ed = prefs.edit();
                    ed.remove(pinnedKey(pg)).remove(posKey(pg));
                }
            }
            if (ed != null) ed.apply();
        }
        prefs.edit().putInt("homePages", count).apply();
        if (homePage >= count) homePage = count - 1;
        updatePageDotsInternal();
        rebuildHomeCanvasInternal();
        toast("Halaman beranda: " + count);
        return true;
    }

    /** v2.3 hapus halaman kosong mana pun (termasuk halaman 2
     *  saat total 2): konfirmasi singkat, data halaman sesudahnya
     *  geser turun, minimal satu halaman tetap ada. */
    void confirmDeleteEmptyPage(int page) {
        int count = homePagesInternal();
        if (count <= 1) { toast("Minimal 1 halaman"); return; }
        if (page < 0 || page >= count) return;
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        if (pageItemCount(page) > 0) {
            toast("Halaman " + (page + 1)
                    + " masih ada isinya, kosongkan dulu");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Hapus halaman " + (page + 1) + "?")
                .setMessage("Halaman ini kosong. Halaman sesudahnya "
                        + "geser naik, layout lain tidak berubah.")
                .setPositiveButton("Hapus", (d, w) ->
                        doDeleteEmptyPage(page))
                .setNegativeButton("Batal", null)
                .show();
    }

    private void doDeleteEmptyPage(int page) {
        int count = homePagesInternal();
        if (count <= 1 || pageItemCount(page) > 0) return;
        SharedPreferences.Editor ed = prefs.edit();
        // Pin/posisi halaman sesudahnya geser turun satu kunci.
        for (int pg = page; pg < count - 1; pg++) {
            String pin = prefs.getString(pinnedKey(pg + 1), "");
            String pos = prefs.getString(posKey(pg + 1), "");
            if (pin == null || pin.isEmpty()) ed.remove(pinnedKey(pg));
            else ed.putString(pinnedKey(pg), pin);
            if (pos == null || pos.isEmpty()) ed.remove(posKey(pg));
            else ed.putString(posKey(pg), pos);
        }
        ed.remove(pinnedKey(count - 1)).remove(posKey(count - 1));
        ed.putInt("homePages", count - 1);
        ed.commit();
        List<Folder> folders = loadFolders();
        boolean fChanged = false;
        for (Folder fo : folders) {
            int np = CoreLogic.shiftedPageAfterDelete(fo.page, page);
            if (np != fo.page) { fo.page = np; fChanged = true; }
        }
        if (fChanged) saveFolders(folders);
        List<CoreLogic.PinnedShortcut> pins = loadPinnedShortcuts();
        boolean pChanged = false;
        for (CoreLogic.PinnedShortcut pin : pins) {
            int np = CoreLogic.shiftedPageAfterDelete(pin.page, page);
            if (np != pin.page) { pin.page = np; pChanged = true; }
        }
        if (pChanged) savePinnedShortcuts(pins);
        if (widgetController != null) {
            widgetController.shiftPagesAfterDelete(page);
        }
        if (homePage > page) homePage--;
        if (homePage >= count - 1) homePage = count - 2;
        if (homePage < 0) homePage = 0;
        pendingHomePage = -1;
        updatePageDotsInternal();
        rebuildHomeCanvasInternal();
        toast("Halaman " + (page + 1) + " dihapus · tersisa "
                + (count - 1) + " halaman");
    }

    /** Dialog pilih halaman (pin/pindah folder/shortcut/widget). */
    private void choosePageDialog(String title, int current,
            java.util.function.IntConsumer pick) {
        int count = homePagesInternal();
        String[] labels = new String[count];
        for (int i = 0; i < count; i++) {
            labels[i] = "Halaman " + (i + 1)
                    + (i == current ? "  ✓" : "");
        }
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(labels, (d, which) -> pick.accept(which))
                .setNegativeButton("Batal", null)
                .show();
    }

    private void updatePageDotsInternal() {
        if (pageDots == null) return;
        int count = homePagesInternal();
        if (homePage >= count) homePage = count - 1;
        // Bangun ulang hanya bila jumlah/posisi/tombol + berubah;
        // updatePageDots dipanggil dari banyak jalur refresh.
        boolean showPlus = homePage == count - 1 && count < 8;
        String sig = count + ":" + homePage + ":" + showPlus
                + ":" + currentAccentColor();
        if (sig.equals(pageDots.getTag())) return;
        pageDots.setTag(sig);
        pageDots.removeAllViews();
        // Spacer tak terlihat selebar tombol + di kiri (v1.69):
        // titik tetap persis di tengah layar, + tidak menggesernya.
        if (showPlus) {
            View spacer = new View(this);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    dpInternal(30), dpInternal(24));
            spacer.setLayoutParams(slp);
            pageDots.addView(spacer);
        }
        for (int i = 0; i < count; i++) {
            final int page = i;
            View dot = new View(this);
            LinearLayout.LayoutParams dlp =
                    new LinearLayout.LayoutParams(dpInternal(8), dpInternal(8));
            dlp.leftMargin = dpInternal(5);
            dlp.rightMargin = dpInternal(5);
            dlp.topMargin = dpInternal(8);
            dlp.bottomMargin = dpInternal(8);
            dot.setLayoutParams(dlp);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(i == homePage ? currentAccentColor()
                    : Color.argb(110, 255, 255, 255));
            dot.setBackground(bg);
            dot.setAlpha(i == homePage ? 1f : 0.75f);
            dot.setScaleX(i == homePage ? 1.35f : 1f);
            dot.setScaleY(i == homePage ? 1.35f : 1f);
            dot.setContentDescription("Halaman " + (i + 1));
            dot.setOnClickListener(v -> setHomePageInternal(page, true));
            dot.setOnLongClickListener(v -> {
                showPageDotsMenu();
                return true;
            });
            pageDots.addView(dot);
        }
        if (showPlus) {
            // Plus digambar garis (v1.70), bukan glyph teks:
            // pusatnya persis di tengah view 24dp yang sama
            // dengan titik, sejajar vertikal tanpa offset font.
            View plus = new View(this) {
                private final Paint plusPaint =
                        new Paint(Paint.ANTI_ALIAS_FLAG);
                @Override protected void onDraw(Canvas canvas) {
                    super.onDraw(canvas);
                    plusPaint.setStyle(Paint.Style.STROKE);
                    plusPaint.setStrokeWidth(dpInternal(2));
                    plusPaint.setStrokeCap(Paint.Cap.ROUND);
                    FrostedMonet.Palette pp = materialPalette();
                    plusPaint.setColor(pp != null
                            ? pp.onPrimaryContainer
                            : Color.argb(220, 255, 255, 255));
                    float cx = getWidth() / 2f;
                    float cy = getHeight() / 2f;
                    float arm = dpInternal(5);
                    canvas.drawLine(cx - arm, cy, cx + arm, cy,
                            plusPaint);
                    canvas.drawLine(cx, cy - arm, cx, cy + arm,
                            plusPaint);
                }
            };
            FrostedMonet.Palette plusPalette = materialPalette();
            if (plusPalette != null) {
                GradientDrawable plusBg = new GradientDrawable();
                plusBg.setColor(plusPalette.primaryContainer);
                plusBg.setCornerRadius(dpInternal(9));
                plus.setBackground(plusBg);
            }
            plus.setContentDescription("Tambah halaman beranda");
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    dpInternal(28), dpInternal(24));
            plp.leftMargin = dpInternal(2);
            plus.setLayoutParams(plp);
            plus.setOnClickListener(v -> {
                if (setHomePageCountInternal(count + 1)) {
                    setHomePageInternal(count, true);
                }
            });
            plus.setOnLongClickListener(v -> {
                showPageDotsMenu();
                return true;
            });
            pageDots.addView(plus);
        }
        pageDots.setContentDescription(
                "Halaman beranda " + (homePage + 1) + " dari " + count);
    }

    /** Menu tekan lama titik/+ halaman (v1.69): cara jelas
     *  mengurangi halaman kosong dari beranda. */
    private void showPageDotsMenu() {
        int count = homePagesInternal();
        boolean curEmpty = pageItemCount(homePage) == 0;
        String[] items = {
                "Tambah halaman",
                curEmpty && count > 1
                        ? "Hapus halaman ini (kosong)"
                        : "Hapus halaman ini",
                "Jumlah halaman: " + count
        };
        new AlertDialog.Builder(this)
                .setTitle("Halaman beranda")
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        if (count >= 8) toast("Maksimal 8 halaman");
                        else if (setHomePageCountInternal(count + 1)) {
                            setHomePageInternal(count, true);
                        }
                    } else if (which == 1) {
                        confirmDeleteEmptyPage(homePage);
                    } else {
                        toast("Atur juga di Settings > Home screen");
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    /** Kurangi satu halaman: hanya halaman terakhir dan hanya
     *  bila kosong, data tidak pernah dibuang diam-diam. */
    private void removeLastEmptyPage() {
        confirmDeleteEmptyPage(homePage);
    }

    private void setHomePageInternal(int page, boolean animate) {
        page = Math.max(0, Math.min(homePagesInternal() - 1, page));
        if (draggingIcon) return;
        if (pageAnimating) {
            // Swipe/ketuk titik kedua saat animasi halaman:
            // antre target terakhir, jangan dimakan diam-diam.
            pendingHomePage = page == homePage ? -1 : page;
            return;
        }
        if (page == homePage) return;
        int dir = page > homePage ? 1 : -1;
        homePage = page;
        updatePageDotsInternal();
        if (!animate || homeCanvas == null || !prefInternal("drawerAnim", true)) {
            rebuildHomeCanvasInternal();
            return;
        }
        pageAnimating = true;
        homeCanvas.animate().cancel();
        homeCanvas.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        homeCanvas.animate().alpha(0f).translationX(-dir * dpInternal(46))
                .setDuration(120)
                .setInterpolator(INTERP_IN)
                .withEndAction(() -> {
                    rebuildHomeCanvasInternal();
                    homeCanvas.setTranslationX(dir * dpInternal(46));
                    homeCanvas.animate().alpha(1f).translationX(0f)
                            .setDuration(210)
                            .setInterpolator(INTERP_SMOOTH)
                            .withEndAction(() -> {
                                pageAnimating = false;
                                homeCanvas.setLayerType(
                                        View.LAYER_TYPE_NONE, null);
                                int pending = pendingHomePage;
                                pendingHomePage = -1;
                                if (pending >= 0
                                        && pending != homePage) {
                                    setHomePageInternal(pending, true);
                                }
                            }).start();
                }).start();
    }

    private List<Folder> loadFolders() {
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
            Folder folder = new Folder(f[0],
                    CoreLogic.sanitizeFolderName(f[2]),
                    CoreLogic.clampPage(page));
            if (!f[3].isEmpty()) {
                for (String pkg : f[3].split(",", -1)) {
                    if (BackupManager.validAppKeyToken(pkg)) folder.pkgs.add(pkg);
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
        return CoreLogic.sanitizeFolderName(name);
    }

    private Folder folderById(String id) {
        for (Folder f : loadFolders()) if (f.id.equals(id)) return f;
        return null;
    }

    private void showCreateFolderDialog(AppEntry include, int page) {
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        if (loadFolders().size() >= 64) {
            toast("Folder sudah mencapai batas 64");
            return;
        }
        EditText input = new EditText(this);
        input.setHint("Nama folder");
        input.setText(include != null ? "Folder" : "");
        input.setSingleLine(true);
        input.setSelectAllOnFocus(true);
        int pad = dpInternal(20);
        input.setPadding(pad, dpInternal(12), pad, dpInternal(12));
        new AlertDialog.Builder(this)
                .setTitle("Folder baru · halaman " + (page + 1))
                .setView(input)
                .setPositiveButton("Buat", (d, w) -> {
                    List<Folder> list = loadFolders();
                    Folder f = new Folder("f" + System.currentTimeMillis(),
                            sanitizeFolderName(input.getText().toString()),
                            page);
                    if (include != null) f.pkgs.add(include.key);
                    list.add(f);
                    saveFolders(list);
                    if (homePage != page) setHomePageInternal(page, true);
                    else refreshHomeViews();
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
        List<Folder> list = loadFolders();
        String[] labels = new String[list.size() + 1];
        for (int i = 0; i < list.size(); i++) {
            Folder f = list.get(i);
            labels[i] = (f.pkgs.contains(e.key) ? "✓ " : "")
                    + f.name + " · halaman " + (f.page + 1)
                    + " (" + visibleFolderCount(f) + ")";
        }
        labels[list.size()] = "＋ Folder baru…";
        new AlertDialog.Builder(this)
                .setTitle("Tambah " + e.label + " ke folder")
                .setItems(labels, (d, which) -> {
                    if (which == list.size()) {
                        showCreateFolderDialog(e, homePage);
                        return;
                    }
                    Folder f = list.get(which);
                    if (f.pkgs.contains(e.key)) {
                        toast(e.label + " sudah di folder " + f.name);
                        return;
                    }
                    if (f.pkgs.size() >= 256) {
                        toast("Folder " + f.name
                                + " sudah mencapai batas 256 aplikasi");
                        return;
                    }
                    f.pkgs.add(e.key);
                    saveFolders(list);
                    refreshHomeViews();
                    toast(e.label + " masuk folder " + f.name);
                })
                .show();
    }

    private void chooseFolderApps(String folderId) {
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        Folder folder = folderById(folderId);
        if (folder == null || allApps.isEmpty()) return;
        Set<String> hidden = csvSetInternal("hidden");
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
                    List<String> entryKeys = new ArrayList<>();
                    List<String> checkedKeys = new ArrayList<>();
                    for (int i = 0; i < entries.size(); i++) {
                        entryKeys.add(entries.get(i).key);
                        if (checked[i]) {
                            checkedKeys.add(entries.get(i).key);
                        }
                    }
                    // Anggota tersembunyi/tidak terpasang dan
                    // urutan lama (cover) dipertahankan.
                    java.util.LinkedHashSet<String> merged =
                            CoreLogic.mergeFolderMembers(
                                    folder.pkgs, entryKeys,
                                    checkedKeys);
                    if (merged.size() > 256) {
                        toast("Satu folder maksimal 256 aplikasi");
                        return;
                    }
                    List<Folder> list = loadFolders();
                    for (Folder f : list) {
                        if (!f.id.equals(folderId)) continue;
                        f.pkgs.clear();
                        f.pkgs.addAll(merged);
                    }
                    saveFolders(list);
                    refreshHomeViews();
                    if (folderOpen && folderId.equals(openFolderId)) {
                        closeFolder(false);
                        openFolder(folderId);
                    }
                    if (settingsScreens.isOpen() && "folders".equals(settingsScreens.category())) {
                        settingsScreens.showSettingsCategory("folders");
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void renameFolderDialog(String folderId) {
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        Folder folder = folderById(folderId);
        if (folder == null) return;
        EditText input = new EditText(this);
        input.setText(folder.name);
        input.setSingleLine(true);
        input.setSelectAllOnFocus(true);
        int pad = dpInternal(20);
        input.setPadding(pad, dpInternal(12), pad, dpInternal(12));
        new AlertDialog.Builder(this)
                .setTitle("Ganti nama folder")
                .setView(input)
                .setPositiveButton("Simpan", (d, w) -> {
                    List<Folder> list = loadFolders();
                    for (Folder f : list) {
                        if (f.id.equals(folderId)) {
                            f.name = sanitizeFolderName(
                                    input.getText().toString());
                        }
                    }
                    saveFolders(list);
                    refreshHomeViews();
                    if (folderOpen && folderId.equals(openFolderId)) {
                        closeFolder(false);
                        openFolder(folderId);
                    }
                    if (settingsScreens.isOpen() && "folders".equals(settingsScreens.category())) {
                        settingsScreens.showSettingsCategory("folders");
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void deleteFolderDialog(String folderId) {
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        Folder folder = folderById(folderId);
        if (folder == null) return;
        new AlertDialog.Builder(this)
                .setTitle("Hapus folder " + folder.name + "?")
                .setMessage("Aplikasi di dalamnya tidak ikut terhapus.")
                .setPositiveButton("Hapus", (d, w) -> {
                    List<Folder> list = loadFolders();
                    list.removeIf(f -> f.id.equals(folderId));
                    saveFolders(list);
                    // Folder di dock ikut lepas (Fase 2.3).
                    Set<String> dock = csvSetInternal("dock");
                    if (dock.remove("folder_" + folderId)) {
                        putCsv("dock", dock);
                    }
                    // Gestur ikon folder ini ikut dibuang, posisi
                    // bebas token folder dibersihkan, dan aksi
                    // ikon lain yang menarget folder ini jadi
                    // Tidak ada (id folder tidak dipakai ulang,
                    // targetnya pasti mati selamanya).
                    removeIconGestureRecord("folder_" + folderId);
                    for (int p = 0; p < 8; p++) {
                        removeHomePosition(p, "folder_" + folderId);
                    }
                    clearIconGestureFolderTarget(folderId);
                    if (folderOpen && folderId.equals(openFolderId)) {
                        closeFolder(true);
                    }
                    refreshHomeViews();
                    if (settingsScreens.isOpen() && "folders".equals(settingsScreens.category())) {
                        settingsScreens.showSettingsCategory("folders");
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void showFolderMenu(String folderId) {
        showFolderMenu(folderId, null);
    }

    /** Menu folder kartu anchored (sama bahasa visual menu
     *  aplikasi), bukan AlertDialog abu. Aksi persis sama. */
    private void showFolderMenu(String folderId, View anchor) {
        showFolderMenu(folderId, anchor, false);
    }

    /** v2.4 menu folder simple: utama maks 5 baris
     *  (Buka, Tambah/atur, Ganti nama, Pin dock,
     *  Lainnya); Pindah halaman, Gestur ikon, dan Hapus
     *  folder masuk submenu Lainnya, fungsi tidak hilang. */
    private void showFolderMenu(String folderId, View anchor,
            boolean more) {
        Folder folder = folderById(folderId);
        if (folder == null || rootView == null || appMenuOpen) return;
        boolean inDock = csvSetInternal("dock")
                .contains("folder_" + folderId);
        String[] allItems = {"Buka folder",
                "Tambah / atur aplikasi", "Ganti nama",
                "Pindah halaman\u2026",
                inDock ? "Lepas dari dock" : "Pin ke dock",
                "Gestur ikon", "Hapus folder"};
        String[] allIcons = {"\u25a6", "\uff0b", "\u270e",
                "\u21c4", "\u25a6", "\u2195", "\u2715"};
        int[] visible = more
                ? new int[]{-2, 3, 5, 6}
                : new int[]{0, 1, 2, 4, -1};
        String[] items = new String[visible.length];
        String[] icons = new String[visible.length];
        for (int i = 0; i < visible.length; i++) {
            if (visible[i] == -1) {
                items[i] = "Lainnya";
                icons[i] = "\u22ef";
            } else if (visible[i] == -2) {
                items[i] = "Kembali";
                icons[i] = "\u2039";
            } else {
                items[i] = allItems[visible[i]];
                icons[i] = allIcons[visible[i]];
            }
        }
        appMenuOpen = true;
        updateWallpaperBlur();
        appMenuOverlay = new FrameLayout(this);
        appMenuOverlay.setBackgroundColor(Color.argb(28, 0, 0, 0));
        appMenuOverlay.setAlpha(0f);
        appMenuOverlay.setOnClickListener(v -> closeAppMenu());
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackground(surfaceBg(Color.rgb(24, 42, 46), 22));
        menu.setClipToOutline(true);
        menu.setElevation(dpInternal(14));
        int menuW = dpInternal(252);
        TextView head = makeText(folder.name + (more
                        ? "  \u00b7  Lainnya"
                        : "  \u00b7  " + visibleFolderCount(folder)
                                + " aplikasi"),
                15, frostedText(), true);
        head.setShadowLayer(0, 0, 0, 0);
        head.setMaxLines(1);
        head.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dpInternal(18), 0, dpInternal(18), 0);
        menu.addView(head, new LinearLayout.LayoutParams(
                menuW, dpInternal(50)));
        int rowH = dpInternal(48);
        for (int i = 0; i < items.length; i++) {
            final int which = visible[i];
            View div = new View(this);
            div.setBackgroundColor(frostedDivider());
            LinearLayout.LayoutParams divLp =
                    new LinearLayout.LayoutParams(menuW - dpInternal(36), 1);
            divLp.leftMargin = dpInternal(18);
            menu.addView(div, divLp);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dpInternal(18), 0, dpInternal(18), 0);
            boolean danger = which == 6;
            TextView ic = makeText(icons[i], 15,
                    danger ? Color.rgb(198, 40, 40)
                            : frostedSub(), false);
            ic.setShadowLayer(0, 0, 0, 0);
            ic.setGravity(Gravity.CENTER);
            row.addView(ic, new LinearLayout.LayoutParams(
                    dpInternal(26), ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView label = makeText(items[i], 15,
                    danger ? Color.rgb(198, 40, 40) : frostedText(), false);
            label.setShadowLayer(0, 0, 0, 0);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            labelLp.leftMargin = dpInternal(10);
            row.addView(label, labelLp);
            if (which == -1) {
                TextView chev = makeText("\u203a", 18,
                        frostedSub(), false);
                chev.setShadowLayer(0, 0, 0, 0);
                row.addView(chev);
            }
            row.setContentDescription(items[i]);
            row.setOnClickListener(v -> {
                if (which == -1 || which == -2) {
                    closeAppMenu();
                    handler.postDelayed(() -> showFolderMenu(
                            folderId, anchor, which == -1), 150);
                    return;
                }
                closeAppMenu();
                handler.postDelayed(() -> {
                    if (which > 0 && lockDesktopInternal()) {
                        toastLockedInternal();
                        return;
                    }
                    switch (which) {
                        case 0: openFolder(folderId); break;
                        case 1: chooseFolderApps(folderId); break;
                        case 2: renameFolderDialog(folderId); break;
                        case 3:
                            choosePageDialog("Pindah folder ke halaman",
                                    folder.page, target -> {
                                int oldPage = folder.page;
                                List<Folder> list = loadFolders();
                                for (Folder f : list) {
                                    if (f.id.equals(folderId)) f.page = target;
                                }
                                saveFolders(list);
                                if (oldPage != target) {
                                    String token = "folder_" + folderId;
                                    float[] pos = homePositions(oldPage).get(token);
                                    for (int pg = 0; pg < 8; pg++) {
                                        removeHomePosition(pg, token);
                                    }
                                    if (pos != null) {
                                        saveHomePosition(target, token,
                                                pos[0], pos[1]);
                                    }
                                }
                                if (homePage != target) {
                                    setHomePageInternal(target, true);
                                } else {
                                    refreshHomeViews();
                                }
                                if (settingsScreens.isOpen()
                                        && "folders".equals(
                                                settingsScreens.category())) {
                                    settingsScreens.showSettingsCategory("folders");
                                }
                            });
                            break;
                        case 4: toggleFolderDock(folderId); break;
                        case 5: showIconGestureDialog(
                                "folder_" + folderId, folder.name, null);
                            break;
                        default: deleteFolderDialog(folderId); break;
                    }
                }, 90);
            });
            menu.addView(row, new LinearLayout.LayoutParams(menuW, rowH));
            row.setAlpha(0f);
            row.animate().alpha(1f).setStartDelay(9L * i)
                    .setDuration(130)
                    .setInterpolator(INTERP_STD)
                    .start();
        }
        int menuH = dpInternal(50) + items.length * (rowH + 1);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        float anchorX = screenW / 2f, anchorY = screenH / 2f;
        int anchorH = 0;
        if (anchor != null) {
            int[] loc = new int[2];
            anchor.getLocationOnScreen(loc);
            anchorX = loc[0] + anchor.getWidth() / 2f;
            anchorY = loc[1];
            anchorH = anchor.getHeight();
        }
        int left = Math.round(Math.max(dpInternal(14),
                Math.min(anchorX - menuW / 2f,
                        screenW - menuW - dpInternal(14))));
        boolean below = anchorY + anchorH + menuH + dpInternal(20)
                < screenH - navInset;
        int top = Math.round(below
                ? anchorY + anchorH + dpInternal(8)
                : Math.max(statusInset + dpInternal(12),
                        anchorY - menuH - dpInternal(8)));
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
        appMenuOverlay.animate().alpha(1f).setDuration(110).withLayer().start();
        menu.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(190)
                .setInterpolator(INTERP_SMOOTH)
                .withEndAction(() -> menu.setLayerType(
                        View.LAYER_TYPE_NONE, null))
                .start();
    }

    // ---------- Gestur per ikon (Fase 2.4, v1.59) ----------
    // Geser atas/bawah pada ikon beranda/dock menjalankan satu
    // aksi tambahan per arah: shortcut aplikasi itu, aplikasi
    // lain, folder, aksi launcher, atau tidak ada. Data di pref
    // iconGestures (format CoreLogic, ikut backup Java + Rust);
    // titik indikator bisa dimatikan di Settings > Gestures.
    // Arbitrase sentuh di GestureController: ambang 36dp
    // dominan vertikal, menyamping/arah tanpa aksi melepas ke
    // gestur halaman/drawer/notifikasi, tekan lama tetap
    // drag/menu.

    private void ensureIconGestureCache() {
        String raw = prefs == null ? ""
                : prefs.getString("iconGestures", "");
        if (raw == null) raw = "";
        if (!raw.equals(iconGesturesRaw) || iconGesturesCache == null) {
            iconGesturesRaw = raw;
            iconGesturesCache = CoreLogic.parseIconGestures(raw);
        }
    }

    /** Salinan untuk diubah (simpan/migrasi). */
    private java.util.Map<String, CoreLogic.IconGesture>
            iconGestureMap() {
        ensureIconGestureCache();
        return new java.util.LinkedHashMap<>(iconGesturesCache);
    }

    private CoreLogic.IconGesture iconGestureFor(String key) {
        if (key == null) return null;
        ensureIconGestureCache();
        return iconGesturesCache.get(key);
    }

    private boolean hasIconGesture(String key) {
        CoreLogic.IconGesture g = iconGestureFor(key);
        return g != null && !g.isEmpty();
    }

    private void saveIconGesture(String key, String up, String down) {
        java.util.Map<String, CoreLogic.IconGesture> map =
                iconGestureMap();
        CoreLogic.IconGesture g =
                new CoreLogic.IconGesture(key, up, down);
        if (g.isEmpty()) map.remove(key);
        else map.put(key, g);
        String encoded = CoreLogic.encodeIconGestures(map);
        prefs.edit().putString("iconGestures", encoded).apply();
        iconGesturesRaw = encoded;
        iconGesturesCache = CoreLogic.parseIconGestures(encoded);
        refreshHomeViews();
    }

    private void removeIconGestureRecord(String key) {
        java.util.Map<String, CoreLogic.IconGesture> map =
                iconGestureMap();
        if (map.remove(key) == null) return;
        String encoded = CoreLogic.encodeIconGestures(map);
        prefs.edit().putString("iconGestures", encoded).apply();
        iconGesturesRaw = encoded;
        iconGesturesCache = CoreLogic.parseIconGestures(encoded);
    }

    /** Aksi gestur yang menarget folder terhapus jadi none. */
    private void clearIconGestureFolderTarget(String folderId) {
        String target = "folder:" + folderId;
        java.util.Map<String, CoreLogic.IconGesture> map =
                iconGestureMap();
        boolean changed = false;
        java.util.Iterator<CoreLogic.IconGesture> it =
                map.values().iterator();
        while (it.hasNext()) {
            CoreLogic.IconGesture g = it.next();
            if (target.equals(g.up)) { g.up = "none"; changed = true; }
            if (target.equals(g.down)) {
                g.down = "none";
                changed = true;
            }
            if (g.isEmpty()) it.remove();
        }
        if (!changed) return;
        String encoded = CoreLogic.encodeIconGestures(map);
        prefs.edit().putString("iconGestures", encoded).apply();
        iconGesturesRaw = encoded;
        iconGesturesCache = CoreLogic.parseIconGestures(encoded);
    }

    /**
     * Sesudah restore: buang referensi folder yatim (token dock,
     * posisi bebas, kunci/target gestur ikon) yang foldernya tidak
     * ada di data folders hasil restore. Tanpa ini token yatim
     * tidak tampil, tidak punya UI untuk dilepas, tapi tetap
     * memakan slot dock dan ikut export berikutnya.
     */
    private void pruneOrphanFolderRefs() {
        Set<String> folderIds = new HashSet<>();
        for (Folder f : loadFolders()) folderIds.add(f.id);
        Set<String> dock = csvSetInternal("dock");
        boolean dockChanged = dock.removeIf(t ->
                CoreLogic.isFolderToken(t)
                        && !folderIds.contains(t.substring(7)));
        if (dockChanged) putCsv("dock", dock);
        for (int p = 0; p < 8; p++) {
            for (String token
                    : new ArrayList<>(homePositions(p).keySet())) {
                if (CoreLogic.isFolderToken(token)
                        && !folderIds.contains(token.substring(7))) {
                    removeHomePosition(p, token);
                }
            }
        }
        java.util.Map<String, CoreLogic.IconGesture> map =
                iconGestureMap();
        boolean changed = false;
        java.util.Iterator<CoreLogic.IconGesture> it =
                map.values().iterator();
        while (it.hasNext()) {
            CoreLogic.IconGesture g = it.next();
            if (CoreLogic.isFolderToken(g.key)
                    && !folderIds.contains(g.key.substring(7))) {
                it.remove();
                changed = true;
                continue;
            }
            if (g.up.startsWith("folder:")
                    && !folderIds.contains(g.up.substring(7))) {
                g.up = "none";
                changed = true;
            }
            if (g.down.startsWith("folder:")
                    && !folderIds.contains(g.down.substring(7))) {
                g.down = "none";
                changed = true;
            }
            if (g.isEmpty()) it.remove();
        }
        if (changed) {
            String encoded = CoreLogic.encodeIconGestures(map);
            prefs.edit().putString("iconGestures", encoded).apply();
            iconGesturesRaw = encoded;
            iconGesturesCache =
                    CoreLogic.parseIconGestures(encoded);
        }
    }

    /** Label aksi gestur ikon untuk dialog. */
    private String iconGestureActionLabel(String action) {
        if (action == null || "none".equals(action)) {
            return "Tidak ada";
        }
        switch (action) {
            case "launcher:search": return "Pencarian aplikasi";
            case "launcher:notifications":
                return "Panel notifikasi";
            case "launcher:stats": return "Statistik";
            default: break;
        }
        if (action.startsWith("app:")) {
            // Gestur lama ke aplikasi yang kini tersembunyi +
            // terkunci: nama target tidak ditampilkan.
            if (hiddenLockEnabled() && isHiddenPkg(
                    pkgOfAppKey(action.substring(4)))) {
                return "Aplikasi tersembunyi (terkunci)";
            }
            List<AppEntry> found = entriesFor(
                    new LinkedHashSet<>(Arrays.asList(
                            action.substring(4))));
            return "Buka " + (found.isEmpty()
                    ? pkgOfAppKey(action.substring(4))
                            + " (tidak terpasang)"
                    : found.get(0).label);
        }
        if (action.startsWith("folder:")) {
            Folder folder = folderById(action.substring(7));
            return "Folder " + (folder == null
                    ? "(sudah dihapus)" : folder.name);
        }
        if (action.startsWith("shortcut:")) {
            String[] f = action.substring(9).split(":", -1);
            if (hiddenLockEnabled() && f.length == 3
                    && isHiddenPkg(f[0])) {
                return "Aplikasi tersembunyi (terkunci)";
            }
            String label = f.length == 3
                    ? CoreLogic.decodeText(f[2], 80, 320, false)
                    : null;
            return "Shortcut " + (label == null ? "?" : label);
        }
        return "Tidak ada";
    }

    /**
     * Dialog Gestur ikon dari menu tekan lama aplikasi/folder.
     * owner = aplikasi pemilik ikon (untuk pilihan shortcut),
     * null untuk folder.
     */
    private void showIconGestureDialog(String key, String title,
            AppEntry owner) {
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        CoreLogic.IconGesture g = iconGestureFor(key);
        String up = g == null ? "none" : g.up;
        String down = g == null ? "none" : g.down;
        String[] items = {
                "Geser atas · " + iconGestureActionLabel(up),
                "Geser bawah · " + iconGestureActionLabel(down),
                "Hapus gestur ikon",
        };
        new AlertDialog.Builder(this)
                .setTitle("Gestur ikon " + title)
                .setMessage("Geser ikon di beranda/dock ke atas "
                        + "atau bawah untuk menjalankan aksinya. "
                        + "Tekan lama tetap drag/menu.")
                .setItems(items, (d, which) -> {
                    if (which == 2) {
                        saveIconGesture(key, "none", "none");
                        toast("Gestur ikon " + title + " dihapus");
                    } else {
                        chooseIconGestureAction(key, title, owner,
                                which == 0);
                    }
                })
                .setNegativeButton("Tutup", null)
                .show();
    }

    private void chooseIconGestureAction(String key, String title,
            AppEntry owner, boolean up) {
        CoreLogic.IconGesture g = iconGestureFor(key);
        String current = g == null ? "none" : up ? g.up : g.down;
        List<String> labels = new ArrayList<>();
        List<String> actions = new ArrayList<>();
        labels.add("Tidak ada"); actions.add("none");
        if (owner != null) {
            labels.add("Shortcut aplikasi ini…");
            actions.add("pick:shortcut");
        }
        labels.add("Buka aplikasi lain…"); actions.add("pick:app");
        labels.add("Buka folder…"); actions.add("pick:folder");
        labels.add("Pencarian aplikasi");
        actions.add("launcher:search");
        labels.add("Panel notifikasi");
        actions.add("launcher:notifications");
        labels.add("Statistik"); actions.add("launcher:stats");
        String[] shown = new String[labels.size()];
        for (int i = 0; i < labels.size(); i++) {
            shown[i] = labels.get(i)
                    + (actions.get(i).equals(current) ? "  ✓" : "");
        }
        new AlertDialog.Builder(this)
                .setTitle((up ? "Geser atas" : "Geser bawah")
                        + " · " + title)
                .setItems(shown, (d, which) -> {
                    String action = actions.get(which);
                    if ("pick:shortcut".equals(action)) {
                        chooseIconGestureShortcut(key, title, owner, up);
                    } else if ("pick:app".equals(action)) {
                        chooseIconGestureApp(key, title, owner, up);
                    } else if ("pick:folder".equals(action)) {
                        chooseIconGestureFolder(key, title, owner, up);
                    } else {
                        applyIconGestureChoice(key, title, owner, up,
                                action);
                    }
                })
                .setNegativeButton("Batal", (d, w) ->
                        showIconGestureDialog(key, title, owner))
                .show();
    }

    private void applyIconGestureChoice(String key, String title,
            AppEntry owner, boolean up, String action) {
        if (!CoreLogic.validIconGestureAction(action)) {
            toast("Aksi gestur tidak valid");
            showIconGestureDialog(key, title, owner);
            return;
        }
        CoreLogic.IconGesture g = iconGestureFor(key);
        String nextUp = up ? action : g == null ? "none" : g.up;
        String nextDown = up ? g == null ? "none" : g.down : action;
        saveIconGesture(key, nextUp, nextDown);
        toast("Gestur " + (up ? "atas" : "bawah") + " " + title
                + ": " + iconGestureActionLabel(action));
        showIconGestureDialog(key, title, owner);
    }

    private void chooseIconGestureShortcut(String key, String title,
            AppEntry owner, boolean up) {
        if (!hasShortcutHostPermission()) {
            toast("Shortcut tidak tersedia · Mora bukan "
                    + "launcher bawaan");
            showIconGestureDialog(key, title, owner);
            return;
        }
        List<ShortcutInfo> shortcuts = appShortcuts(owner.pkg);
        if (shortcuts.isEmpty()) {
            toast(owner.label + " tidak punya shortcut");
            showIconGestureDialog(key, title, owner);
            return;
        }
        String[] labels = new String[shortcuts.size()];
        for (int i = 0; i < shortcuts.size(); i++) {
            labels[i] = shortcutLabel(shortcuts.get(i));
        }
        new AlertDialog.Builder(this)
                .setTitle("Shortcut " + owner.label)
                .setItems(labels, (d, which) -> {
                    ShortcutInfo sc = shortcuts.get(which);
                    String action = "shortcut:" + sc.getPackage()
                            + ":" + CoreLogic.encodeText(sc.getId())
                            + ":" + CoreLogic.encodeText(
                                    shortcutLabel(sc));
                    applyIconGestureChoice(key, title, owner, up,
                            action);
                })
                .setNegativeButton("Batal", (d, w) ->
                        showIconGestureDialog(key, title, owner))
                .show();
    }

    private void chooseIconGestureApp(String key, String title,
            AppEntry owner, boolean up) {
        // Aplikasi tersembunyi tidak ditawarkan sebagai target
        // gestur (sama seperti edit isi folder): daftar ini
        // tidak boleh membocorkan aplikasi tersembunyi.
        Set<String> hidden = csvSetInternal("hidden");
        List<AppEntry> candidates = new ArrayList<>();
        for (AppEntry e : allApps) {
            if (!e.key.equals(key) && !hidden.contains(e.key)) {
                candidates.add(e);
            }
        }
        if (candidates.isEmpty()) {
            toast("Tidak ada aplikasi lain");
            showIconGestureDialog(key, title, owner);
            return;
        }
        String[] labels = new String[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            labels[i] = candidates.get(i).label;
        }
        new AlertDialog.Builder(this)
                .setTitle("Buka aplikasi lain")
                .setItems(labels, (d, which) ->
                        applyIconGestureChoice(key, title, owner, up,
                                "app:" + candidates.get(which).key))
                .setNegativeButton("Batal", (d, w) ->
                        showIconGestureDialog(key, title, owner))
                .show();
    }

    private void chooseIconGestureFolder(String key, String title,
            AppEntry owner, boolean up) {
        List<Folder> candidates = new ArrayList<>();
        for (Folder f : loadFolders()) {
            if (!key.equals("folder_" + f.id)) candidates.add(f);
        }
        if (candidates.isEmpty()) {
            toast("Belum ada folder lain");
            showIconGestureDialog(key, title, owner);
            return;
        }
        String[] labels = new String[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            labels[i] = candidates.get(i).name;
        }
        new AlertDialog.Builder(this)
                .setTitle("Buka folder")
                .setItems(labels, (d, which) ->
                        applyIconGestureChoice(key, title, owner, up,
                                "folder:" + candidates.get(which).id))
                .setNegativeButton("Batal", (d, w) ->
                        showIconGestureDialog(key, title, owner))
                .show();
    }

    /** Jalankan aksi gestur ikon; gagal selalu jujur via toast. */
    @Override public void performIconGesture(String key, boolean up) {
        CoreLogic.IconGesture g = iconGestureFor(key);
        if (g == null) return;
        String action = up ? g.up : g.down;
        if (action == null || "none".equals(action)) return;
        switch (action) {
            case "launcher:search":
                drawerController.openDrawer(true);
                return;
            case "launcher:notifications":
                try {
                    Object sb = getSystemService("statusbar");
                    sb.getClass()
                            .getMethod("expandNotificationsPanel")
                            .invoke(sb);
                } catch (Exception e) {
                    toast("Panel notifikasi tidak bisa dibuka "
                            + "dari sini");
                }
                return;
            case "launcher:stats":
                openStatsInternal();
                return;
            default:
                break;
        }
        if (action.startsWith("app:")) {
            // Gestur dibuat sebelum target disembunyikan: kunci
            // nyala = tidak bisa meluncurkan tanpa autentikasi.
            if (hiddenLockEnabled() && isHiddenPkg(
                    pkgOfAppKey(action.substring(4)))) {
                toast("Aplikasi tujuan gestur tidak tersedia");
                return;
            }
            List<AppEntry> found = entriesFor(
                    new LinkedHashSet<>(Arrays.asList(
                            action.substring(4))));
            if (found.isEmpty()) {
                toast("Aplikasi tujuan gestur tidak terpasang");
            } else {
                launch(found.get(0), null);
            }
        } else if (action.startsWith("folder:")) {
            Folder folder = folderById(action.substring(7));
            if (folder == null) {
                toast("Folder tujuan gestur sudah dihapus");
            } else {
                openFolder(folder.id);
            }
        } else if (action.startsWith("shortcut:")) {
            if (!hasShortcutHostPermission()) {
                toast("Shortcut tidak tersedia · Mora bukan "
                        + "launcher bawaan");
                return;
            }
            String[] f = action.substring(9).split(":", -1);
            if (hiddenLockEnabled() && f.length == 3
                    && isHiddenPkg(f[0])) {
                toast("Shortcut gestur tidak tersedia");
                return;
            }
            String shortcutId = f.length == 3
                    ? CoreLogic.decodeText(f[1], 256, 1024, false)
                    : null;
            ShortcutInfo found = null;
            if (shortcutId != null) {
                for (ShortcutInfo sc : appShortcuts(f[0])) {
                    if (shortcutId.equals(sc.getId())) {
                        found = sc;
                        break;
                    }
                }
            }
            if (found == null) {
                toast("Shortcut gestur tidak lagi tersedia");
            } else {
                startShortcut(found);
            }
        }
    }

    /**
     * Sel beranda/dock teratas di titik sentuh, null bila tidak
     * ada. Satu arbitrase untuk gestur ikon + swipe folder:
     * sel teratas yang bukan target memblokir sel di bawahnya
     * (ikon bebas/shortcut/widget menimpa folder tidak boleh
     * memicu gestur milik sel di bawah).
     */
    private View topHomeCellAt(MotionEvent ev) {
        // v1.77: folderSwipeTarget + iconGestureTarget memanggil
        // ini dua kali untuk DOWN yang sama; hasil di-cache per
        // event, array lokasi dipakai ulang.
        if (ev.getEventTime() == topCellEventTime
                && ev.getRawX() == topCellX
                && ev.getRawY() == topCellY) {
            return topCellCache;
        }
        int[] loc = touchLoc;
        View found = null;
        for (int gi = 0; gi < 2 && found == null; gi++) {
            ViewGroup group = gi == 0 ? dockRow : homeCanvas;
            if (group == null
                    || group.getVisibility() != View.VISIBLE) continue;
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View child = group.getChildAt(i);
                if (child.getVisibility() != View.VISIBLE
                        || child.getWidth() == 0
                        || child.getHeight() == 0) continue;
                child.getLocationOnScreen(loc);
                float x = ev.getRawX(), y = ev.getRawY();
                if (x >= loc[0] && x < loc[0] + child.getWidth()
                        && y >= loc[1]
                        && y < loc[1] + child.getHeight()) {
                    found = child;
                    break;
                }
            }
        }
        topCellEventTime = ev.getEventTime();
        topCellX = ev.getRawX();
        topCellY = ev.getRawY();
        topCellCache = found;
        return found;
    }

    @Override public String iconGestureTarget(MotionEvent ev) {
        if (drawerController.isOpen() || statsOpen || folderOpen
                || homeMenuOpen || appMenuOpen || draggingIcon) {
            return null;
        }
        View child = topHomeCellAt(ev);
        if (child == null) return null;
        String key = null;
        Object tag = child.getTag();
        if (tag instanceof Holder
                && ((Holder) tag).entry != null
                && ((Holder) tag).gestureSurface) {
            key = ((Holder) tag).entry.key;
        } else if (tag instanceof String
                && ((String) tag).startsWith("folder:")) {
            key = "folder_" + ((String) tag).substring(7);
        }
        if (key == null) return null;
        CoreLogic.IconGesture g = iconGestureFor(key);
        if (g == null || g.isEmpty()) return null;
        boolean hasUp = !"none".equals(g.up);
        boolean hasDown = !"none".equals(g.down);
        // Folder gaya cover tanpa aksi atas: swipe-up
        // tetap milik panel folder (Fase 2.3), gestur
        // ikon hanya mengklaim arah bawah.
        return (hasUp && hasDown ? "B"
                : hasUp ? "U" : "D") + key;
    }

    /** 0 ketuk = panel (default), 1 ketuk = aplikasi pertama. */
    private int folderStyleInternal() {
        return Math.max(0, Math.min(1, prefs.getInt("folderStyle", 0)));
    }

    /** Aplikasi pertama folder yang terlihat, null bila kosong. */
    private AppEntry firstFolderEntry(Folder folder) {
        Set<String> hidden = csvSetInternal("hidden");
        for (AppEntry e : entriesFor(folder.pkgs)) {
            if (!hidden.contains(e.key)) return e;
        }
        return null;
    }

    /** Ketuk folder sesuai Gaya folder (Fase 2.3). */
    private void onFolderTap(Folder folder, View cell) {
        AppEntry first = firstFolderEntry(folder);
        if (CoreLogic.folderTapAction(folderStyleInternal(),
                first != null) == 1) {
            launch(first, cell);
        } else {
            openFolder(folder.id);
        }
    }

    /** Pin/lepas folder di dock, hormati dockMax (Fase 2.3). */
    private void toggleFolderDock(String folderId) {
        Folder folder = folderById(folderId);
        if (folder == null) return;
        Set<String> dock = csvSetInternal("dock");
        String token = "folder_" + folderId;
        if (dock.contains(token)) {
            dock.remove(token);
            putCsv("dock", dock);
            refreshHomeViews();
            toast("Folder " + folder.name + " lepas dari dock");
            return;
        }
        int max = prefs.getInt("dockMax", 4);
        // Token folder yatim dibersihkan, token aplikasi basi/
        // tersembunyi tidak memakan slot yang terlihat.
        Set<String> folderIds = new HashSet<>();
        for (Folder f : loadFolders()) folderIds.add(f.id);
        dock.removeIf(t -> CoreLogic.isFolderToken(t)
                && !folderIds.contains(t.substring(7)));
        if (presentDockTokens(new ArrayList<>(dock)).size()
                >= max) {
            toast("Dock penuh (maks " + max
                    + ") · lepas satu dulu atau naikkan Jumlah ikon dock");
            return;
        }
        dock.add(token);
        putCsv("dock", dock);
        refreshHomeViews();
        toast("Folder " + folder.name + " dipin ke dock");
        if (settingsScreens.isOpen()
                && "folders".equals(settingsScreens.category())) {
            settingsScreens.showSettingsCategory("folders");
        }
    }

    private View makeFolderCell(Folder folder) {
        return makeFolderCell(folder, false);
    }

    private View makeFolderCell(Folder folder, boolean inDock) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(dpInternal(2), dpInternal(6), dpInternal(2), dpInternal(6));
        cell.setContentDescription("Folder " + folder.name);
        // Tag untuk arbitrase swipe-up folder (GestureController)
        // dan refresh badge dock di tempat.
        cell.setTag("folder:" + folder.id);

        FrameLayout wrap = new FrameLayout(this);
        // Kaca teal gelap / frosted Monet: mini ikon terbaca
        // di wallpaper terang maupun gelap.
        int box = dpInternal(homeIconDp());
        wrap.setBackground(surfaceBgPx(
                Color.argb(150, 24, 52, 58),
                Math.max(dpInternal(10), box
                        * SmartDrawerV33.folderCornerFraction(
                                currentIconShape())),
                Color.argb(110, 255, 255, 255)));
        wrap.setClipToOutline(true);
        // Geometri eksak piksel: padding + 2 ikon + celah = box.
        // Dulu ikon 21dp+margin 4dp x2 + padding 14dp = 64dp di
        // kotak 56dp, jadi kolom/baris kedua terpotong.
        int miniPad = Math.max(dpInternal(5), Math.round(box * 0.11f));
        int miniGap = Math.max(dpInternal(3), Math.round(box * 0.07f));
        int miniIcon = Math.max(1, (box - miniPad * 2 - miniGap) / 2);
        int miniUsed = miniPad * 2 + miniIcon * 2 + miniGap;
        int miniSlack = Math.max(0, box - miniUsed);
        LinearLayout mini = new LinearLayout(this);
        mini.setOrientation(LinearLayout.VERTICAL);
        mini.setGravity(Gravity.CENTER);
        mini.setPadding(miniPad + miniSlack / 2, miniPad + miniSlack / 2,
                miniPad + miniSlack - miniSlack / 2,
                miniPad + miniSlack - miniSlack / 2);
        Set<String> hidden = csvSetInternal("hidden");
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
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                if (idx < inside.size()) {
                    iv.setImageBitmap(iconFor(inside.get(idx)));
                } else {
                    GradientDrawable empty = new GradientDrawable();
                    empty.setCornerRadius(miniIcon
                            * SmartDrawerV33.folderCornerFraction(
                                    currentIconShape()));
                    empty.setColor(Color.argb(45, 255, 255, 255));
                    empty.setStroke(Math.max(1, dpInternal(1)),
                            Color.argb(70, 255, 255, 255));
                    iv.setBackground(empty);
                }
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                        miniIcon, miniIcon);
                if (col == 0) ilp.rightMargin = miniGap;
                rowView.addView(iv, ilp);
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            if (row == 0) rlp.bottomMargin = miniGap;
            mini.addView(rowView, rlp);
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
            TextView dot = makeText(SmartDrawerV33.badgeLabel(
                            badge, currentBadgeStyle()),
                    currentBadgeStyle() == 3 ? 9 : 10,
                    Color.rgb(30, 41, 59), true);
            dot.setMinWidth(dpInternal(SmartDrawerV33
                    .badgeMinWidthDp(currentBadgeStyle())));
            dot.setShadowLayer(0, 0, 0, 0);
            dot.setGravity(Gravity.CENTER);
            dot.setPadding(dpInternal(4), 0, dpInternal(4), 0);
            GradientDrawable dg = new GradientDrawable();
            dg.setColor(pastelFor("folder_" + folder.id));
            dg.setCornerRadius(dpInternal(999));
            dg.setStroke(dpInternal(2), Color.rgb(19, 47, 53));
            dot.setBackground(dg);
            FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    dpInternal(SmartDrawerV33.badgeHeightDp(
                            currentBadgeStyle())));
            dlp.gravity = Gravity.TOP | Gravity.END;
            dlp.topMargin = dpInternal(1);
            dlp.rightMargin = dpInternal(1);
            wrap.addView(dot, dlp);
        }
        if (prefInternal("iconGestureDot", true)
                && hasIconGesture("folder_" + folder.id)) {
            View gdot = new View(this);
            GradientDrawable gbg = new GradientDrawable();
            gbg.setShape(GradientDrawable.OVAL);
            gbg.setColor(currentAccentColor());
            gbg.setStroke(dpInternal(1), Color.rgb(19, 47, 53));
            gdot.setBackground(gbg);
            gdot.setContentDescription("Punya gestur ikon");
            FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(
                    dpInternal(7), dpInternal(7));
            glp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            glp.bottomMargin = dpInternal(2);
            wrap.addView(gdot, glp);
        }
        cell.addView(wrap, new LinearLayout.LayoutParams(box, box));
        if (!inDock && showLabelsInternal()) {
            TextView label = makeText(folder.name, 11, Color.WHITE, false);
            label.setShadowLayer(0, 0, 0, 0);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(1);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = dpInternal(3);
            cell.addView(label, llp);
        }
        if (inDock) {
            cell.setOnClickListener(v -> onFolderTap(folder, v));
            cell.setOnLongClickListener(v -> {
                showFolderMenu(folder.id, v);
                return true;
            });
        } else {
            attachFolderDrag(cell, folder);
        }
        return cell;
    }

    private TextView folderActionChip(String label, Runnable action) {
        FrostedMonet.Palette mp = materialPalette();
        TextView chip = makeText(label, 13,
                mp != null ? mp.onPrimaryContainer : Color.WHITE,
                true);
        chip.setShadowLayer(0, 0, 0, 0);
        chip.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(mp != null ? mp.primaryContainer
                : Color.argb(70, 255, 255, 255));
        bg.setCornerRadius(dpInternal(999));
        chip.setBackground(bg);
        chip.setMinHeight(dpInternal(48));
        chip.setPadding(dpInternal(12), dpInternal(9), dpInternal(12), dpInternal(9));
        chip.setOnClickListener(v -> action.run());
        return chip;
    }

    private void openFolder(String folderId) {
        Folder folder = folderById(folderId);
        if (folder == null || rootView == null) return;
        if (folderOpen) closeFolder(false);
        folderOpen = true;
        openFolderId = folderId;
        updateWallpaperBlur();

        folderOverlay = new FrameLayout(this);
        folderOverlay.setBackgroundColor(Color.argb(120, 0, 0, 0));
        folderOverlay.setOnClickListener(v -> closeFolder(true));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(surfaceBg(
                Color.argb(242, 24, 42, 46), 28));
        card.setPadding(dpInternal(20), dpInternal(18), dpInternal(20), dpInternal(16));
        card.setElevation(dpInternal(14));
        card.setOnClickListener(v -> { });

        TextView title = makeText(folder.name, 21, frostedText(), true);
        title.setShadowLayer(0, 0, 0, 0);
        card.addView(title);
        Set<String> hidden = csvSetInternal("hidden");
        List<AppEntry> inside = new ArrayList<>();
        for (AppEntry e : entriesFor(folder.pkgs)) {
            if (!hidden.contains(e.key)) inside.add(e);
        }
        TextView sub = makeText(inside.size() + " aplikasi · halaman "
                + (folder.page + 1)
                + (csvSetInternal("dock").contains("folder_" + folder.id)
                        ? " · di dock" : ""), 12,
                frostedSub(), false);
        sub.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dpInternal(2);
        subLp.bottomMargin = dpInternal(12);
        card.addView(sub, subLp);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        if (inside.isEmpty()) {
            TextView empty = makeText("Folder kosong.\nKetuk Tambah untuk "
                    + "memilih aplikasi.", 14,
                    frostedSub(), false);
            empty.setShadowLayer(0, 0, 0, 0);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dpInternal(28), 0, dpInternal(28));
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
                                new LinearLayout.LayoutParams(0, dpInternal(94), 1f));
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
                                        if (lockDesktopInternal()) {
                                            toastLockedInternal();
                                            return;
                                        }
                                        List<Folder> list = loadFolders();
                                        for (Folder f : list) {
                                            if (f.id.equals(folderId)) {
                                                f.pkgs.remove(e.key);
                                            }
                                        }
                                        saveFolders(list);
                                        refreshHomeViews();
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
        int rows = inside.isEmpty() ? 1
                : (inside.size() + 3) / 4;
        int gridH = inside.isEmpty() ? dpInternal(104)
                : rows * dpInternal(94);
        int maxGridH = Math.min(dpInternal(392),
                (int) (getResources().getDisplayMetrics().heightPixels
                        * 0.46f));
        card.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.min(gridH, maxGridH)));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        actLp.topMargin = dpInternal(14);
        TextView add = folderActionChip("＋ Tambah",
                () -> chooseFolderApps(folderId));
        TextView rename = folderActionChip("Ganti nama",
                () -> renameFolderDialog(folderId));
        TextView delete = folderActionChip("Hapus",
                () -> deleteFolderDialog(folderId));
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        chipLp.rightMargin = dpInternal(8);
        actions.addView(add, chipLp);
        LinearLayout.LayoutParams chipLp2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        chipLp2.rightMargin = dpInternal(8);
        actions.addView(rename, chipLp2);
        actions.addView(delete, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(actions, actLp);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.CENTER;
        cardLp.leftMargin = dpInternal(22);
        cardLp.rightMargin = dpInternal(22);
        folderOverlay.addView(card, cardLp);
        rootView.addView(folderOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        folderOverlay.setAlpha(0f);
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        folderOverlay.animate().alpha(1f).setDuration(130)
                .withLayer().start();
        card.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        card.animate().scaleX(1f).scaleY(1f).setDuration(210)
                .setInterpolator(INTERP_SMOOTH)
                .withEndAction(() -> card.setLayerType(
                        View.LAYER_TYPE_NONE, null))
                .start();
    }

    private void closeFolder(boolean animate) {
        if (!folderOpen) return;
        folderOpen = false;
        openFolderId = null;
        updateWallpaperBlur();
        final FrameLayout overlay = folderOverlay;
        folderOverlay = null;
        if (overlay == null) return;
        if (!animate) {
            if (rootView != null) rootView.removeView(overlay);
            return;
        }
        overlay.animate().cancel();
        overlay.animate().alpha(0f).setDuration(140)
                .withLayer()
                .withEndAction(() -> {
                    if (rootView != null) rootView.removeView(overlay);
                }).start();
    }



    /**
     * v1.77 rebind sel beranda yang sudah ada tanpa membuang
     * hierarki: sel aplikasi di-bind ulang (ikon/badge), sel
     * folder diganti di tempat bila replaceFolder (badge folder
     * berubah), widget/shortcut cukup invalidate. Struktur
     * (pin/folder/widget/tema) tetap lewat rebuild penuh.
     */
    private void rebindHomeInPlace(boolean replaceFolder) {
        if (homeCanvas == null || draggingIcon
                || widgetController.isDragging()
                || widgetController.isResizeActive()) return;
        // Jangan ganti sel di tengah stream sentuh (target tap/
        // tekan lama hilang); refresh berikutnya menyusul.
        if (gestureController != null
                && gestureController.deferRebuild()) return;
        for (int i = 0; i < homeCanvas.getChildCount(); i++) {
            View child = homeCanvas.getChildAt(i);
            Object tag = child.getTag();
            if (tag instanceof Holder
                    && ((Holder) tag).entry != null) {
                Holder h = (Holder) tag;
                bindCell(child, h.entry, true, 0);
            } else if (replaceFolder && tag instanceof String
                    && ((String) tag).startsWith("folder:")) {
                Folder folder = folderById(
                        ((String) tag).substring(7));
                if (folder != null) {
                    ViewGroup.LayoutParams lp =
                            child.getLayoutParams();
                    int idx = homeCanvas.indexOfChild(child);
                    homeCanvas.removeViewAt(idx);
                    View cell = makeFolderCell(folder);
                    homeCanvas.addView(cell, idx, lp);
                }
            } else {
                child.invalidate();
            }
        }
    }

    private void rebuildHomeCanvasInternal() {
        Trace.beginSection("Mora rebuildHome");
        try {
            rebuildHomeCanvasTraced();
        } finally {
            Trace.endSection();
        }
    }

    private void rebuildHomeCanvasTraced() {
        if (homeCanvas == null || draggingIcon
                || widgetController.isDragging()
                || widgetController.isResizeActive()) return;
        // Badge/ikon selesai dimuat saat jari menahan sel: rebuild
        // melepas target sentuh (tap/tekan lama/gestur hilang).
        // Tunda sampai stream selesai; swipe yang sudah jalan
        // (swipeHandled) tidak ditunda.
        if (gestureController != null
                && gestureController.deferRebuild()) {
            if (!canvasRebuildDeferred) {
                canvasRebuildDeferred = true;
                handler.postDelayed(() -> {
                    canvasRebuildDeferred = false;
                    rebuildHomeCanvasInternal();
                }, 800);
            }
            return;
        }
        if (widgetController.deferRebuildIfTouch(
                this::rebuildHomeCanvasInternal)) return;
        if (homeCanvas.getWidth() == 0) {
            homeCanvas.post(this::rebuildHomeCanvasInternal);
            return;
        }
        // Posisi lama per paket untuk animasi snap saat toggle.
        java.util.Map<String, int[]> oldPos = new java.util.HashMap<>();
        if (snapAnimate) {
            for (int i = 0; i < homeCanvas.getChildCount(); i++) {
                View child = homeCanvas.getChildAt(i);
                Object tag = child.getTag();
                FrameLayout.LayoutParams olp = (FrameLayout.LayoutParams)
                        child.getLayoutParams();
                if (tag instanceof Holder && ((Holder) tag).entry != null) {
                    oldPos.put(((Holder) tag).entry.key,
                            new int[]{olp.leftMargin, olp.topMargin});
                } else if (tag instanceof String) {
                    // Sel shortcut terpin: tag = token posisinya.
                    oldPos.put((String) tag,
                            new int[]{olp.leftMargin, olp.topMargin});
                }
            }
        }
        homeCanvas.removeAllViews();
        Set<String> hidden = csvSetInternal("hidden");
        List<AppEntry> pinned = new ArrayList<>();
        for (AppEntry e : entriesFor(csvSetInternal(pinnedKey(homePage)))) {
            if (!hidden.contains(e.key)) pinned.add(e);
        }
        List<Folder> pageFolders = new ArrayList<>();
        for (Folder f : loadFolders()) {
            if (f.page == homePage) pageFolders.add(f);
        }
        List<CoreLogic.PinnedShortcut> pageShortcuts = new ArrayList<>();
        for (CoreLogic.PinnedShortcut pin : loadPinnedShortcuts()) {
            // Shortcut aplikasi tersembunyi ikut disembunyikan
            // dari beranda, sama seperti pin/dock/folder.
            if (pin.page == homePage && !isHiddenPkg(pin.pkg)) {
                pageShortcuts.add(pin);
            }
        }
        List<WidgetController.WidgetItem> pageWidgets = new ArrayList<>();
        for (WidgetController.WidgetItem w : widgetController.loadItems()) {
            if (w.page == homePage) pageWidgets.add(w);
        }
        int totalItems = pinned.size() + pageFolders.size()
                + pageShortcuts.size();
        if (totalItems == 0 && pageWidgets.isEmpty() && homePage > 0) {
            // v2.2 halaman kosong: TANPA kartu frosted
            // raksasa. Petunjuk ringkas pill kecil saja,
            // area kosong tetap wallpaper bersih. Ketuk
            // tetap buka daftar aplikasi, tekan lama area
            // kosong tetap menu folder/widget (dispatch
            // sentuhan beranda tidak berubah).
            LinearLayout emptyCard = new LinearLayout(this);
            emptyCard.setOrientation(LinearLayout.VERTICAL);
            emptyCard.setGravity(Gravity.CENTER);
            emptyCard.setPadding(dpInternal(28), dpInternal(16),
                    dpInternal(28), dpInternal(16));
            TextView emptyTitle = makeText("Halaman "
                    + (homePage + 1) + " kosong", 15,
                    frostedText(), true);
            emptyTitle.setShadowLayer(0, 0, 0, 0);
            emptyTitle.setGravity(Gravity.CENTER);
            emptyTitle.setPadding(dpInternal(16), dpInternal(7),
                    dpInternal(16), dpInternal(7));
            emptyTitle.setBackground(surfaceBg(
                    Color.rgb(24, 42, 46), 999));
            LinearLayout.LayoutParams titleLp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            titleLp.gravity = Gravity.CENTER_HORIZONTAL;
            emptyCard.addView(emptyTitle, titleLp);
            TextView empty = makeText("Tekan lama aplikasi lalu "
                    + "Pin ke halaman ini, atau tekan lama "
                    + "area kosong untuk folder/widget baru.",
                    13, Color.argb(235, 255, 255, 255), false);
            empty.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams emptyLp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            emptyLp.gravity = Gravity.CENTER_HORIZONTAL;
            emptyLp.topMargin = dpInternal(12);
            emptyLp.leftMargin = dpInternal(18);
            emptyLp.rightMargin = dpInternal(18);
            emptyCard.addView(empty, emptyLp);
            TextView tapHint = makeText(
                    "Ketuk untuk daftar aplikasi", 13,
                    frostedText(), true);
            tapHint.setShadowLayer(0, 0, 0, 0);
            tapHint.setGravity(Gravity.CENTER);
            tapHint.setPadding(dpInternal(16), dpInternal(8),
                    dpInternal(16), dpInternal(8));
            tapHint.setBackground(surfaceBg(
                    Color.rgb(24, 42, 46), 999));
            LinearLayout.LayoutParams tapLp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            tapLp.gravity = Gravity.CENTER_HORIZONTAL;
            tapLp.topMargin = dpInternal(14);
            emptyCard.addView(tapHint, tapLp);
            if (homePagesInternal() > 1) {
                TextView del = makeText("Hapus halaman ini", 14,
                        Color.WHITE, true);
                del.setShadowLayer(0, 0, 0, 0);
                del.setGravity(Gravity.CENTER);
                del.setMinHeight(dpInternal(44));
                GradientDrawable delBg = new GradientDrawable();
                delBg.setCornerRadius(dpInternal(999));
                delBg.setColor(Color.rgb(176, 62, 52));
                del.setBackground(delBg);
                del.setPadding(dpInternal(18), dpInternal(9),
                        dpInternal(18), dpInternal(9));
                LinearLayout.LayoutParams delLp =
                        new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT);
                delLp.gravity = Gravity.CENTER_HORIZONTAL;
                delLp.topMargin = dpInternal(14);
                del.setLayoutParams(delLp);
                del.setOnClickListener(v -> confirmDeleteEmptyPage(homePage));
                emptyCard.addView(del);
            } else if (homePagesInternal() <= 1) {
                TextView hint = makeText(
                        "Satu-satunya halaman, tidak bisa dihapus",
                        12, Color.argb(220, 255, 255, 255), false);
                hint.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams hintLp =
                        new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT);
                hintLp.gravity = Gravity.CENTER_HORIZONTAL;
                hintLp.topMargin = dpInternal(12);
                emptyCard.addView(hint, hintLp);
            }
            emptyCard.setOnClickListener(
                    v -> drawerController.openDrawer(false));
            FrameLayout.LayoutParams elp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            elp.gravity = Gravity.CENTER;
            homeCanvas.addView(emptyCard, elp);
            snapAnimate = false;
            return;
        }
        boolean free = freeDrag();
        java.util.Map<String, float[]> pos = free
                ? homePositions(homePage) : new java.util.HashMap<>();
        int canvasW = homeCanvas.getWidth();
        int canvasH = Math.max(homeCanvas.getHeight(), 1);
        int cellW = dpInternal(78);
        int cellH = dpInternal(showLabelsInternal() ? 94 : 78);
        int cols = Math.max(1, homeColsInternal());
        // Grid simetris: tiap kolom sama lebar, sel di tengah
        // kolomnya, baris terakhir yang tidak penuh dipusatkan
        // sebagai grup. Margin kiri/kanan selalu sama (v1.21).
        int slotW = canvasW / cols;
        for (int i = 0; i < pinned.size(); i++) {
            AppEntry e = pinned.get(i);
            View cell = makeCell(e, true, 0, false, true);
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
                y = row * (cellH + dpInternal(12));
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
                        .setInterpolator(INTERP_SMOOTH)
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
                y = row * (cellH + dpInternal(12));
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
        // Shortcut terpin sesudah folder di grid halaman ini;
        // posisi bebas dari homePos token shortcut_<id>.
        for (int si = 0; si < pageShortcuts.size(); si++) {
            CoreLogic.PinnedShortcut pin = pageShortcuts.get(si);
            int i = pinned.size() + pageFolders.size() + si;
            View cell = makeShortcutCell(pin);
            float[] saved = pos.get(pin.posKey());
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
                y = row * (cellH + dpInternal(12));
            }
            x = Math.max(0, Math.min(x, Math.max(0, canvasW - cellW)));
            y = Math.max(0, Math.min(y, Math.max(0, canvasH - cellH)));
            FrameLayout.LayoutParams lp =
                    new FrameLayout.LayoutParams(cellW, cellH);
            lp.leftMargin = x;
            lp.topMargin = y;
            if (free) nudgeIfStacked(cell, lp);
            homeCanvas.addView(cell, lp);
            int[] old = oldPos.get(pin.posKey());
            if (snapAnimate && old != null
                    && (old[0] != lp.leftMargin || old[1] != lp.topMargin)) {
                cell.setTranslationX(old[0] - lp.leftMargin);
                cell.setTranslationY(old[1] - lp.topMargin);
                cell.animate().translationX(0f).translationY(0f)
                        .setDuration(280)
                        .setInterpolator(INTERP_SMOOTH)
                        .start();
            }
        }
        // Widget Android asli di atas ikon/folder supaya ketuknya
        // tidak tertutup; posisi bebas per halaman, di-clamp canvas.
        for (WidgetController.WidgetItem item : pageWidgets) {
            int wPx = Math.min(dpInternal(item.wDp), canvasW);
            int hPx = Math.min(dpInternal(item.hDp), canvasH);
            int x = Math.round(item.x / 1000f * canvasW);
            int y = Math.round(item.y / 1000f * canvasH);
            x = Math.max(0, Math.min(x, Math.max(0, canvasW - wPx)));
            y = Math.max(0, Math.min(y, Math.max(0, canvasH - hPx)));
            FrameLayout.LayoutParams lp =
                    new FrameLayout.LayoutParams(wPx, hPx);
            lp.leftMargin = x;
            lp.topMargin = y;
            homeCanvas.addView(widgetController.makeView(item, wPx, hPx), lp);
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
        int step = dpInternal(18);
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
        int threshold = dpInternal(30);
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
            int cols = Math.max(1, homeColsInternal());
            int slotW = getWidth() / cols;
            int cellH = dpInternal(showLabelsInternal() ? 94 : 78);
            int rowH = cellH + dpInternal(12);
            float r = dpInternal(3);
            for (int row = 0; row * rowH < getHeight(); row++) {
                for (int col = 0; col < cols; col++) {
                    float cx = col * slotW + slotW / 2f;
                    float cy = row * rowH + dpInternal(39);
                    canvas.drawCircle(cx, cy, r, dot);
                }
            }
        }
    }

    private TextView dragZone(String label) {
        TextView t = makeText(label, 14, frostedText(), true);
        t.setShadowLayer(0, 0, 0, 0);
        t.setGravity(Gravity.CENTER);
        t.setBackground(surfaceBg(Color.argb(225, 43, 47, 49),
                999, Color.argb(90, 255, 255, 255)));
        t.setPadding(dpInternal(14), dpInternal(12),
                dpInternal(14), dpInternal(12));
        // UI lama tanpa elevasi: shadow elevasi v3.4/v3.5
        // terpotong batas parent dan terlihat sebagai
        // potongan hitam di pinggir kanan/kiri pill.
        t.setElevation(0);
        return t;
    }

    /** Pembungkus zona transparan dengan inset hover.
     *  Padding memberi ruang pill membesar 1.08x tanpa
     *  terpotong; margin layout dikurangi sebesar padding
     *  supaya posisi pill persis UI lama. */
    private void styleDragZonesBar(LinearLayout zones) {
        int inset = dpInternal(8);
        zones.setPadding(inset, inset, inset, inset);
        zones.setBackground(null);
        zones.setElevation(0);
        zones.setClipChildren(false);
        zones.setClipToPadding(false);
    }

    private void styleDragZone(TextView zone, boolean hot,
            boolean danger) {
        GradientDrawable bg = new GradientDrawable();
        FrostedMonet.Palette mp = materialPalette();
        bg.setColor(hot ? (danger ? Color.rgb(198, 40, 40)
                : Color.rgb(0, 121, 107))
                : mp != null ? mp.primaryContainer
                : Color.argb(225, 43, 47, 49));
        zone.setTextColor(hot ? Color.WHITE
                : mp != null ? mp.onPrimaryContainer
                : frostedText());
        bg.setCornerRadius(dpInternal(999));
        bg.setStroke(dpInternal(1), Color.argb(
                hot ? 200 : 90, 255, 255, 255));
        zone.setBackground(bg);
        zone.setElevation(0);
        zone.animate().scaleX(hot ? 1.08f : 1f)
                .scaleY(hot ? 1.08f : 1f)
                .setDuration(130)
                .setInterpolator(INTERP_STD)
                .start();
    }

    /** Overlay drag ala video: grid titik + zona Lepas/Copot di atas,
     *  masuk fade + slide, transform GPU saja (120fps). */
    private void showDragOverlay() { showDragOverlay(true); }

    /** withUninstall=false untuk shortcut terpin: zona Copot
     *  aplikasi tidak relevan, hanya zona Remove. */
    private void showDragOverlay(boolean withUninstall) {
        if (rootView == null || dragOverlay != null) return;
        dragHoverZone = 0;
        dragOverlay = new FrameLayout(this);
        dragOverlay.setClipChildren(false);
        dragOverlay.setClipToPadding(false);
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
        styleDragZonesBar(zones);
        dragRemoveZone = dragZone("✕  Remove");
        LinearLayout.LayoutParams zlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (withUninstall) {
            dragUninstallZone = dragZone("🗑  Uninstall");
            zlp.rightMargin = dpInternal(10);
            zones.addView(dragRemoveZone, zlp);
            zones.addView(dragUninstallZone, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        } else {
            dragUninstallZone = null;
            zones.addView(dragRemoveZone, zlp);
        }
        FrameLayout.LayoutParams zonesLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        zonesLp.leftMargin = dpInternal(10);
        zonesLp.rightMargin = dpInternal(10);
        zonesLp.topMargin = statusInset + dpInternal(6);
        dragOverlay.addView(zones, zonesLp);
        zones.setTranslationY(-dpInternal(18));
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
                .withLayer()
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
        int pad = dpInternal(4);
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
        int cols = Math.max(1, homeColsInternal());
        // Slot vertikal ikut tinggi baris grid: label mati baris
        // 90dp, bukan 106dp, supaya magnet sejajar titik grid.
        int slot = horizontal ? canvasSize / cols
                : dpInternal(showLabelsInternal() ? 106 : 90);
        if (slot <= 0) return value;
        int best = value;
        int bestDist = dpInternal(18);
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
                    .setInterpolator(INTERP_SMOOTH)
                    .withEndAction(() -> cell.setLayerType(
                            View.LAYER_TYPE_NONE, null))
                    .start();
        };
        final Runnable startDrag = () -> {
            // Sel sudah dilepas rebuild / drag lain aktif: jangan
            // mulai drag di view yatim, overlay bisa nyangkut.
            if (cell.getParent() == null || draggingIcon) return;
            longPressed[0] = true;
            if (lockDesktopInternal() || !prefInternal("freePos", true)) {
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
            cell.setElevation(dpInternal(12));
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
                    if (!dragStarted[0] && moved > dpInternal(10)) {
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
                                .setInterpolator(INTERP_SMOOTH)
                                .withEndAction(() -> cell.setLayerType(
                                        View.LAYER_TYPE_NONE, null))
                                .start();
                        if (dropZone == 1) {
                            // Drop ke zona Remove: unpin + Undo ala video.
                            float[] oldPos = homePositions(dragPage).get(e.key);
                            Set<String> pinned = csvSetInternal(pinnedKey(dragPage));
                            pinned.remove(e.key);
                            putCsv(pinnedKey(dragPage), pinned);
                            showUndoRemove(e, oldPos, dragPage);
                            cell.animate().alpha(0f).scaleX(0.6f)
                                    .scaleY(0.6f).setDuration(180)
                                    .withEndAction(this::refreshHomeViews)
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
                        } else if (ev.getActionMasked()
                                == MotionEvent.ACTION_CANCEL) {
                            // Stream dibatalkan sistem di tengah
                            // drag: ikon kembali ke posisi asal,
                            // posisi tengah tidak disimpan.
                            FrameLayout.LayoutParams lp =
                                    (FrameLayout.LayoutParams)
                                            cell.getLayoutParams();
                            lp.leftMargin = origMargin[0];
                            lp.topMargin = origMargin[1];
                            cell.setLayoutParams(lp);
                        } else {
                            FrameLayout.LayoutParams lp =
                                    (FrameLayout.LayoutParams)
                                            cell.getLayoutParams();
                            if (totalMoved >= dpInternal(12)) {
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
                            if (totalMoved < dpInternal(12)
                                    && ev.getActionMasked()
                                            == MotionEvent.ACTION_UP) {
                                showAppMenu(e, cell);
                            }
                        }
                    } else if (ev.getActionMasked() == MotionEvent.ACTION_UP
                            && totalMoved < dpInternal(12)) {
                        AppEntry cur = cell instanceof IconCellView
                                ? ((IconCellView) cell).entry : e;
                        if (cur != null) {
                            if (drawerController.isBulkMode()) {
                                drawerController.toggleBulkSelection(cur);
                            } else if (longPressed[0]) {
                                showAppMenu(cur, cell);
                            } else launch(cur, cell);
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

    /**
     * Dock efektif: mulai dari pin manual, lalu aplikasi tersering
     * (min. 2x dibuka) yang belum di dock menggantikan ikon dock
     * paling jarang dipakai, hanya bila hitungannya benar-benar
     * lebih tinggi (tidak churn saat seri). Pin manual di prefs
     * tidak ditimpa, jadi mematikan dock otomatis mengembalikan
     * dock manual persis seperti semula.
     */
    /**
     * Token dock manual yang benar-benar tampil: folder yang
     * masih ada, aplikasi terpasang (atau token paket lama tepat
     * satu ikon), tidak tersembunyi. Kapasitas dock dihitung dari
     * ini, bukan data mentah: token basi/yatim tidak memakan slot.
     */
    private Set<String> presentDockTokens(List<String> manual) {
        Set<String> hidden = csvSetInternal("hidden");
        Set<String> installed = new HashSet<>();
        for (AppEntry e : allApps) installed.add(e.key);
        Set<String> folderIds = new HashSet<>();
        for (Folder f : loadFolders()) folderIds.add(f.id);
        Set<String> present = new HashSet<>();
        for (String pkg : manual) {
            if (hidden.contains(pkg)) continue;
            if (CoreLogic.isFolderToken(pkg)) {
                if (folderIds.contains(pkg.substring(7))) {
                    present.add(pkg);
                }
            } else if (installed.contains(pkg)
                    || (pkg.indexOf('/') < 0 && entriesFor(
                            new LinkedHashSet<>(Arrays.asList(pkg)))
                            .size() == 1)) {
                present.add(pkg);
            }
        }
        return present;
    }

    private List<String> effectiveDockPkgs() {
        int dockMax = prefs.getInt("dockMax", 4);
        Set<String> hidden = csvSetInternal("hidden");
        Set<String> installed = new HashSet<>();
        for (AppEntry e : allApps) installed.add(e.key);
        List<String> manual = new ArrayList<>(csvSetInternal("dock"));
        Set<String> present = presentDockTokens(manual);
        boolean dockAuto = prefInternal("dockAuto", true);
        return CoreLogic.effectiveDock(manual, present, hidden, dockMax,
                dockAuto,
                dockAuto ? frequentKeys(8) : java.util.Collections.emptyList(),
                dockAuto ? launchCounts() : java.util.Collections.emptyMap(),
                installed);
    }

    private String dockSignatureNow(List<String> tokens) {
        StringBuilder sb = new StringBuilder();
        for (String t : tokens) sb.append(t).append(',');
        sb.append('|').append(iconGen)
                .append('|').append(homeIconDp())
                .append('|').append(showLabelsInternal())
                .append('|').append(fontStyle())
                .append('|').append(prefInternal("dockRing", true));
        return sb.toString();
    }

    /** v3.7: resume tanpa perubahan dock tidak membuat ulang sel. */
    private void refreshDockViewsIfChanged() {
        if (dockRow == null) return;
        List<String> tokens = effectiveDockPkgs();
        if (dockSignatureNow(tokens).equals(dockSignature)
                && dockRow.getChildCount() > 0) return;
        refreshDockViews(tokens);
    }

    private void refreshDockViews() {
        if (dockRow == null) return;
        refreshDockViews(effectiveDockPkgs());
    }

    private void refreshDockViews(List<String> tokens) {
        dockSignature = dockSignatureNow(tokens);
        dockRow.removeAllViews();
        // Urutan campuran aplikasi + folder dipertahankan (Fase 2.3).
        java.util.Map<String, AppEntry> byKey = new java.util.HashMap<>();
        for (AppEntry e : entriesFor(new LinkedHashSet<>(tokens))) {
            byKey.put(e.key, e);
        }
        // Token paket lama cocok ke ikon pertama paketnya.
        for (String token : tokens) {
            if (token.indexOf('/') < 0
                    && !CoreLogic.isFolderToken(token)
                    && !byKey.containsKey(token)) {
                List<AppEntry> one = entriesFor(
                        new LinkedHashSet<>(Arrays.asList(token)));
                if (!one.isEmpty()) byKey.put(token, one.get(0));
            }
        }
        int dockIndex = 0;
        for (String token : tokens) {
            View cell = null;
            if (CoreLogic.isFolderToken(token)) {
                Folder folder = folderById(token.substring(7));
                if (folder != null) cell = makeFolderCell(folder, true);
            } else {
                AppEntry e = byKey.get(token);
                if (e != null) cell = makeCell(e, false, 0, true, true);
            }
            if (cell != null) {
                if (cell.getTag() instanceof Holder) {
                    Holder hh = (Holder) cell.getTag();
                    hh.ringIndex = dockIndex;
                    if (hh.entry != null) {
                        bindCell(cell, hh.entry, false, 0);
                    }
                }
                dockIndex++;
                dockRow.addView(cell, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
        }
    }

    private void refreshAdapterViews() {
        drawerController.notifyAdapter();
        refreshHomeViews();
    }

    private int badgeSignatureNow() {
        int sig = DotService.version();
        sig = sig * 31 + currentBadgeStyle();
        sig = sig * 31 + (prefInternal("dots", true) ? 1 : 0);
        sig = sig * 31 + (hiddenLockEnabled() ? 1 : 0);
        sig = sig * 31 + iconGen;
        return sig;
    }

    /** Update badge/ring saja, tanpa rebuild dock/saran (120fps). */
    private void refreshBadgeViews() {
        badgeSignature = badgeSignatureNow();
        if (drawerController.isOpen()) {
            // Invalidate sel terlihat saja: notifyDataSetChanged saat
            // scroll drawer = rebind semua sel = jank.
            if (drawerController.grid() != null) {
                for (int i = 0; i < drawerController.grid().getChildCount(); i++) {
                    View child = drawerController.grid().getChildAt(i);
                    if (child instanceof IconCellView) {
                        IconCellView ic = (IconCellView) child;
                        if (ic.entry != null) {
                            ic.badgeCount = badgeCountFor(ic.entry.pkg);
                            ic.badgeStyle = currentBadgeStyle();
                            ic.badgeLabel = SmartDrawerV33.badgeLabel(
                                    ic.badgeCount, ic.badgeStyle);
                            ic.computeDrawMetrics();
                        }
                    }
                    child.invalidate();
                }
            }
        } else {
            // v1.77: badge berubah = rebind di tempat (folder
            // diganti selnya saja), bukan rebuild canvas.
            rebindHomeInPlace(true);
        }
        rebindDockInPlace();
        // v2.3 badge di folder yang sedang dibuka ikut segar
        // saat notifikasi berubah (adopsi Lawnchair).
        if (folderOpen && folderOverlay != null) {
            rebindFolderOverlayBadges(folderOverlay);
        }
        if (drawerController.suggestionsRow() != null) {
            for (int i = 0; i < drawerController.suggestionsRow().getChildCount(); i++) {
                drawerController.suggestionsRow().getChildAt(i).invalidate();
            }
        }
    }

    private void rebindFolderOverlayBadges(View v) {
        Object tag = v.getTag();
        if (tag instanceof Holder && ((Holder) tag).entry != null) {
            bindCell(v, ((Holder) tag).entry, true, 0);
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                rebindFolderOverlayBadges(g.getChildAt(i));
            }
        }
    }

    private void rebindDockInPlace() {
        if (dockRow == null) return;
        if (gestureController != null
                && gestureController.deferRebuild()) {
            if (!dockRebindDeferred) {
                dockRebindDeferred = true;
                handler.postDelayed(() -> {
                    dockRebindDeferred = false;
                    rebindDockInPlace();
                }, 800);
            }
            return;
        }
        for (int i = 0; i < dockRow.getChildCount(); i++) {
            View cell = dockRow.getChildAt(i);
            Object tag = cell.getTag();
            if (tag instanceof Holder && ((Holder) tag).entry != null) {
                bindCell(cell, ((Holder) tag).entry, false, 0);
            } else if (tag instanceof String
                    && ((String) tag).startsWith("folder:")) {
                // Badge gabungan folder di dock: ganti sel di tempat
                // supaya angka notifikasi tidak basi.
                Folder folder = folderById(((String) tag).substring(7));
                if (folder != null) {
                    ViewGroup.LayoutParams lp = cell.getLayoutParams();
                    dockRow.removeViewAt(i);
                    dockRow.addView(makeFolderCell(folder, true), i, lp);
                }
            }
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions,
                grantResults);
        if (requestCode == 1281 || requestCode == 1282
                || requestCode == 1283) {
            drawerController.markFilterDirty();
            drawerController.applyFilter();
        }
        // Penolakan permanen kalender: sistem tidak lagi
        // menampilkan dialog, jadi beri tahu jalan manualnya
        // supaya baris izin tidak jadi jalan buntu diam.
        if (requestCode == 1283 && grantResults.length > 0
                && grantResults[0]
                        != PackageManager.PERMISSION_GRANTED
                && !shouldShowRequestPermissionRationale(
                        Manifest.permission.READ_CALENDAR)) {
            Toast.makeText(this, "Izin kalender ditolak permanen"
                    + " · aktifkan di Pengaturan sistem > Aplikasi"
                    + " > Mora Launcher > Izin",
                    Toast.LENGTH_LONG).show();
        }
        if (requestCode == 1331) {
            if (drawerController.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) {
                refreshWeatherInternal(true);
            } else {
                toast("Cuaca butuh izin lokasi kasar");
                refreshGlanceNowInternal();
            }
            if (settingsScreens.isOpen() && "glance".equals(settingsScreens.category())) {
                settingsScreens.showSettingsCategory("glance");
            }
        }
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

    private boolean monoIconsEnabled() { return prefInternal("monoIcons", true); }

    private String iconThemeLabel() {
        String pack = currentIconPackPkg();
        if (!pack.isEmpty()) return "Tema ikon: " + labelForIconPack(pack);
        return monoIconsEnabled() ? "Tema ikon: Mono GrapheneOS" : "Tema ikon: Asli";
    }

    /** Terapkan tema ikon sekarang juga di semua permukaan. */
    private void applyIconThemeInternal() {
        iconGen++;
        iconFailAt.clear();
        iconCache.evictAll();
        placeholderIcon = null;
        synchronized (pendingIcons) { pendingIcons.clear(); }
        rebuildHomeCanvasInternal();
        drawerController.notifyAdapter();
        refreshHomeViews(); // dock + saran + ikon Fennec
    }

    private void setMonoIcons(boolean on) {
        if (monoIconsEnabled() == on && currentIconPackPkg().isEmpty()) return;
        applyIconThemeChoice(on, "");
    }


    // ---------- v1.35: gabungan konsep Lawnchair + Nova Pro ----------
    // Bentuk ikon (Lawnchair icon shape), tab kategori drawer +
    // kunci desktop + gaya badge + gestur cubit/dua jari (Nova).
    // Konsep saja: tidak ada kode Lawnchair/Nova yang disalin.


    private boolean lockDesktopInternal() { return prefInternal("lockDesktop", false); }

    private void toastLockedInternal() {
        toast("Desktop terkunci · buka di menu tekan lama / Settings");
    }

    /** 0 angka, 1 titik saja, 2 mati (toggle dots tetap master). */
    private int currentBadgeStyle() {
        return Math.max(0, Math.min(3, prefs.getInt("badgeStyle", 0)));
    }

    private int badgeCountFor(String pkg) {
        if (!prefInternal("dots", true) || currentBadgeStyle() == 2) return 0;
        // Kunci tersembunyi nyala: badge paket yang punya ikon
        // tersembunyi tidak ditampilkan (termasuk badge gabungan
        // folder), supaya jumlah notifikasi tidak membocorkan
        // aplikasi tersembunyi. Cache per nilai pref hidden.
        if (hiddenLockEnabled() && hiddenBadgePkgs().contains(pkg)) {
            return 0;
        }
        return DotService.countFor(pkg);
    }

    private Set<String> hiddenBadgePkgs() {
        String raw = prefs.getString("hidden", "");
        if (raw == null) raw = "";
        if (!raw.equals(hiddenBadgeRaw)) {
            hiddenBadgeRaw = raw;
            hiddenBadgePkgs.clear();
            for (String token : csvSetInternal("hidden")) {
                hiddenBadgePkgs.add(pkgOfAppKey(token));
            }
        }
        return hiddenBadgePkgs;
    }

    /** Paket punya ikon tersembunyi (cache sama dengan badge). */
    @Override public boolean isHiddenPkg(String pkg) {
        return pkg != null && hiddenBadgePkgs().contains(pkg);
    }

    /** Anggota folder yang terlihat; anggota tersembunyi tidak
     *  ikut dihitung supaya selisih jumlah tidak membocorkan
     *  berapa aplikasi tersembunyi di folder itu. */
    private int visibleFolderCount(Folder folder) {
        Set<String> hidden = csvSetInternal("hidden");
        int n = 0;
        for (String token : folder.pkgs) {
            if (!hidden.contains(token)
                    && !isHiddenPkg(pkgOfAppKey(token))) n++;
        }
        return n;
    }

    private String currentBadgeStyleName() {
        return currentBadgeStyle() == 1 ? "Titik saja"
                : currentBadgeStyle() == 2 ? "Mati"
                : currentBadgeStyle() == 3 ? "Angka kecil" : "Angka";
    }


    private int currentIconShape() {
        return Math.max(0, Math.min(7, prefs.getInt("iconShape", 0)));
    }

    private String currentIconShapeName() {
        switch (currentIconShape()) {
            case 1: return "Squircle";
            case 2: return "Kotak membulat";
            case 3: return "Tetes";
            case 4: return "Segi enam";
            case 5: return "Kotak";
            case 6: return "Squircle lembut";
            case 7: return "Oval";
            default: return "Bulat";
        }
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
            case 6: { // squircle lembut: superellipse lebih bulat
                for (int i = 0; i <= 72; i++) {
                    double a = Math.PI * 2.0 * i / 72.0;
                    double c = Math.cos(a), sn = Math.sin(a);
                    float x = r + (float) (r * Math.signum(c)
                            * Math.pow(Math.abs(c), 0.72));
                    float y = r + (float) (r * Math.signum(sn)
                            * Math.pow(Math.abs(sn), 0.72));
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                path.close();
                break;
            }
            case 7: // oval vertikal lembut, tetap dalam kotak ikon
                path.addOval(new RectF(size * 0.06f, 0,
                        size * 0.94f, size), Path.Direction.CW);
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
        int shape = currentIconShape();
        if (src == null) return src;
        int size = 168;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Path clip = iconShapePath(shape, size);
        canvas.clipPath(clip);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(Color.rgb(40, 56, 60));
        canvas.drawRect(0, 0, size, size, bg);
        // v3.3 ikon adaptif seragam: semua bentuk, termasuk
        // bulat, digambar dalam kotak sama dengan tepi halus
        // sama; sumber tidak lagi dibesarkan berlebihan.
        float inset = shape == 0 ? 0f : -size * 0.06f;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG
                | Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(src, null,
                new RectF(inset, inset, size - inset, size - inset), paint);
        Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(2f);
        edge.setColor(Color.argb(70, 255, 255, 255));
        canvas.drawPath(clip, edge);
        return out;
    }

    /** Drawable ikon per activity; null bila gagal. */
    private Drawable activityIconDrawable(AppEntry e) {
        try {
            // Ikon per activity: aplikasi dua ikon bisa beda ikon.
            try {
                return getPackageManager().getActivityIcon(
                        new ComponentName(e.pkg, e.cls));
            } catch (Exception noActivityIcon) {
                return getPackageManager().getApplicationIcon(e.pkg);
            }
        } catch (Exception ex) { return null; }
    }

    private Bitmap loadOriginalIcon(AppEntry e) {
        Drawable icon = activityIconDrawable(e);
        return icon == null ? null : shapedIcon(makeCircular(icon));
    }

    /**
     * Ikon mono satu aplikasi (v1.53): pemetaan glyph GrapheneOS
     * (110 aplikasi + kata kunci) tetap menang. Yang belum
     * terpetakan memakai lapisan monochrome ikon adaptif sistem
     * (Android 13+, toggle monoSystem default nyala) bila ada;
     * bila tidak ada, inisial seperti sebelumnya. Kerja di thread
     * background pemuat ikon, hasil masuk cache 24MB yang sama.
     */
    private Bitmap loadMonoIcon(AppEntry e) {
        if (!MonoIcons.isMapped(e.pkg, e.origLabel)
                && prefInternal("monoSystem", true)
                && Build.VERSION.SDK_INT >= 33) {
            try {
                Drawable icon = activityIconDrawable(e);
                if (icon instanceof AdaptiveIconDrawable) {
                    Drawable mono = ((AdaptiveIconDrawable) icon)
                            .getMonochrome();
                    Bitmap bmp = MonoIcons.renderMonochrome(mono);
                    if (bmp != null) return shapedIcon(bmp);
                }
            } catch (Exception ignored) {
                // Jatuh ke inisial di bawah, tidak pernah kosong.
            }
        }
        return shapedIcon(MonoIcons.render(e.pkg, e.origLabel));
    }

    /** Ikon galeri custom dari filesDir; null bila file hilang. */
    private Bitmap loadGalleryIcon(AppEntry e) {
        File file = customIconFile(e.key);
        if (!file.isFile()) return null;
        try {
            Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath());
            if (bmp == null) return null;
            // File sudah dipotong persegi 192px saat dipilih;
            // bentuk ikon tetap diterapkan seperti tema lain.
            return shapedIcon(makeCircular(
                    new android.graphics.drawable.BitmapDrawable(
                            getResources(), bmp)));
        } catch (Exception ex) {
            return null;
        }
    }

    /**
     * v1.77: bitmap ikon final jadi HARDWARE + prepareToDraw di
     * thread background, supaya upload tekstur tidak terjadi di
     * frame pertama ikon digambar (10 slow bitmap uploads di
     * baseline). Gagal = bitmap asal, tidak pernah null baru.
     * Hanya dipanggil dari thread background (warm-up/iconFor).
     */
    private Bitmap finalizeIcon(Bitmap bmp) {
        if (bmp == null) return null;
        try {
            if (bmp.getConfig() != Bitmap.Config.HARDWARE) {
                Bitmap hw = bmp.copy(Bitmap.Config.HARDWARE, false);
                if (hw != null) bmp = hw;
            }
            bmp.prepareToDraw();
        } catch (Exception ignored) { }
        return bmp;
    }

    private Bitmap loadIconSync(AppEntry e) {
        Trace.beginSection("Mora loadIcon");
        try {
            return finalizeIcon(loadIconSyncRaw(e));
        } finally {
            Trace.endSection();
        }
    }

    private Bitmap loadIconSyncRaw(AppEntry e) {
        // Kustomisasi per aplikasi (v1.51) menang atas tema global.
        // Sumber yang gagal (pack dicopot, file galeri hilang
        // sesudah restore) jatuh ke tema global di bawah, tidak
        // pernah ikon kosong.
        switch (e.iconSource == null ? "" : e.iconSource) {
            case "orig": {
                Bitmap orig = loadOriginalIcon(e);
                if (orig != null) return orig;
                break;
            }
            case "mono":
                return loadMonoIcon(e);
            case "pack": {
                Bitmap pack = loadPackIcon(e, e.iconPackCustom);
                if (pack != null) return shapedIcon(pack);
                break;
            }
            case "gallery": {
                Bitmap gallery = loadGalleryIcon(e);
                if (gallery != null) return gallery;
                break;
            }
            default:
                break;
        }
        // v2.3 ikon bertema Monet (Lawnchair): lapisan
        // monochrome adaptif tint Monet konsisten semua
        // permukaan; tidak ada lapisan = ikon asli.
        if (prefInternal("themedMonet", false)
                && Build.VERSION.SDK_INT >= 33) {
            try {
                Drawable icon = activityIconDrawable(e);
                if (icon instanceof AdaptiveIconDrawable) {
                    FrostedMonet.Palette p =
                            FrostedMonet.from(this, glassStyle(), prefs);
                    Bitmap themed = MonoIcons.renderThemed(
                            ((AdaptiveIconDrawable) icon).getMonochrome(),
                            p.tintTop, p.accent);
                    if (themed != null) return shapedIcon(themed);
                }
            } catch (Exception ignored) { }
            return loadOriginalIcon(e);
        }
        // Icon pack eksternal menang bila dipilih; gagal/tak
        // terpetakan jatuh ke mono/asli, tidak pernah ikon kosong.
        Bitmap packIcon = loadPackIcon(e);
        if (packIcon != null) return shapedIcon(packIcon);
        // Ikon mono GrapheneOS untuk semua aplikasi (default nyala,
        // bisa dimatikan di Settings > General).
        if (monoIconsEnabled()) {
            return loadMonoIcon(e);
        }
        return loadOriginalIcon(e);
    }

    /** Ikon dimuat di background: bind sel tidak lagi blokir thread utama. */
    private Bitmap iconFor(AppEntry e) {
        Bitmap bmp = iconCache.get(e.key);
        if (bmp != null) return bmp;
        final int version = e.iconVersion;
        final String pendingKey = e.key + "@" + version;
        // Gagal baru-baru ini: placeholder saja, jangan retry
        // tiap scheduleIconRefresh 120ms tanpa henti.
        if (!iconRecentlyFailed(e.key)
                && pendingIcons.add(pendingKey)) {
            final int gen = iconGen;
            final int customGen = appCustomGen;
            iconExecutor.execute(() -> {
                Bitmap loaded = loadIconSync(e);
                handler.post(() -> {
                    pendingIcons.remove(pendingKey);
                    if (gen != iconGen) return; // tema sudah ganti
                    // Kustomisasi berubah di tengah load (termasuk
                    // rename saat reload membuat entri baru): hasil
                    // lama jangan menimpa ikon baru di cache.
                    if (version != e.iconVersion
                            || customGen != appCustomGen) {
                        scheduleIconRefresh();
                        return;
                    }
                    if (loaded == null) {
                        iconFailAt.put(e.key,
                                System.currentTimeMillis());
                        scheduleIconRetry();
                        return;
                    }
                    iconCache.put(e.key, loaded);
                    dirtyIconKeys.add(e.key);
                    scheduleIconRefresh();
                });
            });
        }
        if (placeholderIcon == null) {
            placeholderIcon = finalizeIcon(shapedIcon(monoIconsEnabled() && currentIconPackPkg().isEmpty()
                    ? MonoIcons.render("", "")
                    : makeCircular(getDrawable(android.R.drawable.sym_def_app_icon))));
        }
        return placeholderIcon;
    }

    private void invalidateDirtyCells(ViewGroup parent,
            Set<String> dirty) {
        if (parent == null || dirty.isEmpty()) return;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child instanceof IconCellView) {
                IconCellView ic = (IconCellView) child;
                if (ic.entry != null && dirty.contains(ic.entry.key)) {
                    // v1.94: cachedIcon placeholder WAJIB dibuang,
                    // kalau tidak onDraw melihat cache non-null dan
                    // tidak pernah memanggil iconFor lagi, ikon
                    // asli yang sudah siap tidak pernah tampil.
                    ic.cachedIcon = null;
                    ic.placeholderRequested = false;
                    child.invalidate();
                }
            } else {
                Object tag = child.getTag();
                if (tag instanceof Holder
                        && ((Holder) tag).entry != null
                        && dirty.contains(((Holder) tag).entry.key)) {
                    child.invalidate();
                }
            }
        }
    }

    private void rebindDirtyHomeCells(Set<String> dirty) {
        if (homeCanvas == null || draggingIcon
                || widgetController.isDragging()
                || widgetController.isResizeActive()) return;
        if (gestureController != null
                && gestureController.deferRebuild()) {
            dirtyIconKeys.addAll(dirty);
            handler.postDelayed(this::scheduleIconRefresh, 800);
            return;
        }
        for (int i = 0; i < homeCanvas.getChildCount(); i++) {
            View child = homeCanvas.getChildAt(i);
            Object tag = child.getTag();
            if (tag instanceof Holder
                    && ((Holder) tag).entry != null
                    && dirty.contains(((Holder) tag).entry.key)) {
                bindCell(child, ((Holder) tag).entry, true, 0);
            } else if (tag instanceof String
                    && ((String) tag).startsWith("folder:")) {
                Folder folder = folderById(
                        ((String) tag).substring(7));
                if (folder != null
                        && !java.util.Collections.disjoint(
                                folder.pkgs, dirty)) {
                    child.invalidate();
                }
            }
        }
    }

    private void rebindDirtyDockCells(Set<String> dirty) {
        if (dockRow == null) return;
        for (int i = 0; i < dockRow.getChildCount(); i++) {
            View cell = dockRow.getChildAt(i);
            Object tag = cell.getTag();
            if (tag instanceof Holder
                    && ((Holder) tag).entry != null
                    && dirty.contains(((Holder) tag).entry.key)) {
                bindCell(cell, ((Holder) tag).entry, false, 0);
            }
        }
    }

    private void scheduleIconRefresh() {
        if (iconRefreshScheduled) return;
        iconRefreshScheduled = true;
        handler.postDelayed(() -> {
            iconRefreshScheduled = false;
            // v1.79: hanya sel yang ikonnya baru siap yang
            // di-invalidate/rebind. Batch warm-up/scroll dulu
            // me-redraw ~28 sel grid + rebind semua sel beranda
            // tiap 120ms walau yang berubah 1-2 ikon.
            Set<String> dirty = new HashSet<>(dirtyIconKeys);
            dirtyIconKeys.clear();
            if (drawerController.isOpen()) {
                invalidateDirtyCells(drawerController.grid(), dirty);
                invalidateDirtyCells(
                        drawerController.suggestionsRow(), dirty);
            } else if (!dirty.isEmpty()) {
                rebindDirtyHomeCells(dirty);
                rebindDirtyDockCells(dirty);
            }
            updateFennecIcon();
        }, 32);
    }

    /** Sel ikon ringan khusus drawer/saran: satu View, gambar bitmap saja. */
    private class IconCellView extends View {
        AppEntry entry;
        int iconSizeDp = 64;
        int badgeCount = 0;
        int badgeColor = 0;
        boolean dragAttached = false;
        boolean showDrawerLabel = false;
        boolean newAppDot = false;
        // T.3: tanda pilih banyak, di-bind per sel recycle.
        boolean bulkSelected = false;
        // v1.77: state gambar dihitung di bind, onDraw tanpa
        // alokasi (String badge, substring label, FontMetrics,
        // baca prefs) di tiap frame scroll.
        private String badgeLabel = "";
        private int badgeStyle = 0;
        private String drawLabel = null;
        private int drawLabelWidth = -1;
        private float badgeBaselineOff = 0f;
        private final Paint.FontMetrics fm = new Paint.FontMetrics();
        private Bitmap cachedIcon;
        boolean placeholderRequested = false;
        private int cachedGen = -1;
        private int cachedVersion = -1;
        private int sizePx;
        private int topPx;
        // v1.96: metrik gambar dihitung di bind/onSizeChanged,
        // onDraw scroll tidak lagi dp/measureText/setTypeface
        // berulang per sel per frame.
        private int dp2, dp3, dp4, dp5, dp6, dp7, dp10, dp20, dp999;
        private float badgeTextW, badgeH, badgeW, badgeBaselineOff2;
        private String lastContentDesc;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG
                | Paint.FILTER_BITMAP_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint badgeBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF iconRect = new RectF();
        private final RectF badgeRect = new RectF();
        private final RectF badgeStrokeRect = new RectF();

        IconCellView(Context c) {
            super(c);
            dp2 = dpInternal(2); dp3 = dpInternal(3);
            dp4 = dpInternal(4); dp5 = dpInternal(5);
            dp6 = dpInternal(6); dp7 = dpInternal(7);
            dp10 = dpInternal(10); dp20 = dpInternal(20);
            dp999 = dpInternal(999);
            dotPaint.setTextSize(dpInternal(11));
            dotPaint.setTextAlign(Paint.Align.CENTER);
        }

        private void computeDrawMetrics() {
            int style = fontStyle();
            if (badgeCount > 0) {
                dotPaint.setTextSize(dpInternal(
                        badgeStyle == 3 ? 9 : 11));
                dotPaint.setTypeface(MoraType.labelTypeface(style, true));
                dotPaint.setFakeBoldText(style == MoraType.SF);
                badgeTextW = dotPaint.measureText(badgeLabel);
                badgeH = dpInternal(SmartDrawerV33.badgeHeightDp(badgeStyle));
                badgeW = Math.max(badgeH, badgeTextW + dp10);
                dotPaint.getFontMetrics(fm);
                badgeBaselineOff2 = -(fm.ascent + fm.descent) / 2f;
            }
            if (showDrawerLabel && entry != null
                    && entry.label != null && getWidth() > 0) {
                dotPaint.setTypeface(MoraType.labelTypeface(style, false));
                dotPaint.setFakeBoldText(false);
                drawLabelWidth = getWidth();
                float maxW = Math.max(dpInternal(40),
                        getWidth() - dp6);
                int fit = dotPaint.breakText(entry.label, true,
                        maxW, null);
                if (fit >= entry.label.length()) {
                    drawLabel = entry.label;
                } else {
                    // Sisakan ruang elipsis, sama tampilan lama.
                    int fit2 = dotPaint.breakText(entry.label, true,
                            Math.max(0f, maxW
                                    - dotPaint.measureText("…")), null);
                    drawLabel = entry.label.substring(0,
                            Math.max(1, fit2)) + "…";
                }
            }
        }

        @Override protected void onSizeChanged(int w, int h,
                int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w != oldw) computeDrawMetrics();
        }

        void bind(AppEntry e, int sizeDp) {
            entry = e;
            iconSizeDp = sizeDp;
            badgeCount = badgeCountFor(e.pkg);
            badgeStyle = currentBadgeStyle();
            badgeLabel = SmartDrawerV33.badgeLabel(
                    badgeCount, badgeStyle);
            drawLabel = null;
            drawLabelWidth = -1;
            badgeColor = pastelFor(e.pkg);
            // T.2: titik aplikasi baru, state di-bind per sel
            // recycle (bukan dibaca ulang di onDraw).
            newAppDot = e.newApp && prefInternal("newAppDot", true);
            bulkSelected = drawerController != null
                    && drawerController.isBulkSelected(e.key);
            String desc = e.label
                    + (newAppDot ? ", aplikasi baru" : "")
                    + (bulkSelected ? ", dipilih" : "");
            if (!desc.equals(lastContentDesc)) {
                lastContentDesc = desc;
                setContentDescription(desc);
            }
            cachedIcon = null;
            placeholderRequested = false;
            cachedGen = -1;
            cachedVersion = -1;
            // Sel recycle bisa masih berskala feedback tekan/tekan lama
            // (animasi batal saat detach/launch): reset supaya ikon
            // aplikasi berikutnya tidak tampil mengecil/membesar.
            animate().cancel();
            setScaleX(1f);
            setScaleY(1f);
            sizePx = dpInternal(sizeDp);
            topPx = dp6;
            computeDrawMetrics();
            invalidate();
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec);
            int h = dpInternal(iconSizeDp + (showDrawerLabel ? 34 : 12));
            setMeasuredDimension(w, h);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (entry == null) return;
            int size = sizePx > 0 ? sizePx : dpInternal(iconSizeDp);
            int left = (getWidth() - size) / 2;
            int top = topPx > 0 ? topPx : dp6;
            iconRect.set(left, top, left + size, top + size);
            // Bitmap di-cache di sel: onDraw scroll tidak lagi lookup
            // LruCache sinkron per sel per frame. Gen berubah saat
            // tema ikon diganti, cache lama dibuang.
            if (cachedIcon == null || cachedGen != iconGen
                    || cachedVersion != entry.iconVersion
                    || (placeholderRequested
                            && iconCache.get(entry.key) != null)) {
                // v1.91: placeholder hanya minta load sekali per
                // bind; onDraw scroll berikutnya murni menggambar.
                // Ikon siap -> invalidateDirtyCells reset flag.
                if (!placeholderRequested
                        || iconCache.get(entry.key) != null) {
                    cachedIcon = iconFor(entry);
                    placeholderRequested =
                            cachedIcon == placeholderIcon;
                }
                cachedGen = iconGen;
                cachedVersion = entry.iconVersion;
            }
            canvas.drawBitmap(cachedIcon, null, iconRect, paint);
            if (bulkSelected) {
                // Ring aksen + centang kanan-bawah ikon (badge
                // notifikasi kanan-atas, titik baru kiri-atas).
                // Paint yang sudah ada, tanpa alokasi di onDraw.
                dotStroke.setStyle(Paint.Style.STROKE);
                dotStroke.setStrokeWidth(dp3);
                dotStroke.setColor(badgeColor);
                canvas.drawCircle(left + size / 2f, top + size / 2f,
                        size / 2f + dp2, dotStroke);
                dotStroke.setStyle(Paint.Style.FILL);
                // Centang utuh di dalam sel (v1.70): pusat
                // digeser masuk sejauh radius, dijepit ke batas
                // sel supaya tidak terpotong tepi/kolom sebelah.
                float cr = dp10;
                float ccx = Math.min(left + size - dp7,
                        getWidth() - cr - dp2);
                float ccy = Math.min(top + size - dp7,
                        getHeight() - cr - dp2);
                badgeBg.setColor(badgeColor);
                canvas.drawCircle(ccx, ccy, cr, badgeBg);
                dotPaint.setStyle(Paint.Style.STROKE);
                dotPaint.setStrokeWidth(dp2);
                dotPaint.setStrokeCap(Paint.Cap.ROUND);
                dotPaint.setColor(Color.rgb(30, 41, 59));
                canvas.drawLine(ccx - dp5, ccy,
                        ccx - dpInternal(1), ccy + dp4, dotPaint);
                canvas.drawLine(ccx - dpInternal(1),
                        ccy + dp4, ccx + dp6, ccy - dp4, dotPaint);
                dotPaint.setStyle(Paint.Style.FILL);
            }
            if (newAppDot) {
                // Titik aksen kecil kiri-atas ikon (badge notifikasi
                // di kanan-atas, jadi tidak bertumpuk). Tanpa alokasi.
                float r = dp5;
                float cx = left + dp2;
                float cy = top + dp2;
                dotStroke.setColor(Color.rgb(19, 47, 53));
                canvas.drawCircle(cx, cy, r + dp2, dotStroke);
                badgeBg.setColor(badgeColor);
                canvas.drawCircle(cx, cy, r, badgeBg);
            }
            if (showDrawerLabel && drawLabel != null) {
                dotPaint.setColor(Color.WHITE);
                dotPaint.setTypeface(Typeface.DEFAULT);
                canvas.drawText(drawLabel, getWidth() / 2f,
                        top + size + dp20, dotPaint);
            }
            if (badgeCount > 0) {
                // Badge angka seperti Lawnchair, di semua aplikasi.
                dotPaint.setColor(Color.rgb(30, 41, 59));
                dotPaint.setTypeface(Typeface.DEFAULT_BOLD);
                float right = Math.min(getWidth() - dp2,
                        left + size + dp6);
                float badgeTop = Math.max(dp2, top - dp4);
                badgeRect.set(right - badgeW, badgeTop,
                        right, badgeTop + badgeH);
                dotStroke.setColor(Color.rgb(19, 47, 53));
                badgeStrokeRect.set(badgeRect.left - dp2,
                        badgeRect.top - dp2, badgeRect.right + dp2,
                        badgeRect.bottom + dp2);
                canvas.drawRoundRect(badgeStrokeRect, dp999, dp999,
                        dotStroke);
                badgeBg.setColor(badgeColor);
                canvas.drawRoundRect(badgeRect, dp999, dp999, badgeBg);
                canvas.drawText(badgeLabel, badgeRect.centerX(),
                        badgeRect.centerY() + badgeBaselineOff2,
                        dotPaint);
            }
        }
    }

    @Override public View makeIconCell(AppEntry e, int sizeDp) {
        IconCellView cell = new IconCellView(this);
        cell.bind(e, sizeDp);
        cell.setOnClickListener(v -> launch(e, v));
        attachDrawerDrag(cell, e);
        return cell;
    }


    private static class Holder {
        AppEntry entry;
        ImageView icon;
        TextView label;
        TextView dot;
        View ring;
        boolean showRing;
        int ringIndex = -1;
        View gestureDot;
        boolean gestureSurface;
    }

    private View createCell() {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(dpInternal(2), dpInternal(6), dpInternal(2), dpInternal(6));

        Holder h = new Holder();
        FrameLayout iconWrap = new FrameLayout(this);
        // Ring aksen untuk aplikasi tersering di dock.
        h.ring = new View(this);
        GradientDrawable ringBg = new GradientDrawable();
        ringBg.setShape(GradientDrawable.OVAL);
        ringBg.setColor(Color.TRANSPARENT);
        ringBg.setStroke(dpInternal(3), pastelAt(0));
        h.ring.setBackground(ringBg);
        h.ring.setVisibility(View.GONE);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(
                dpInternal(homeIconDp() + 10), dpInternal(homeIconDp() + 10));
        rlp.gravity = Gravity.CENTER;
        iconWrap.addView(h.ring, rlp);
        h.icon = new ImageView(this);
        int size = dpInternal(homeIconDp());
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(size, size);
        ilp.gravity = Gravity.CENTER;
        iconWrap.addView(h.icon, ilp);
        // Badge angka notifikasi, bukan dot polos.
        h.dot = new TextView(this);
        h.dot.setTextColor(Color.rgb(30, 41, 59));
        h.dot.setTextSize(10);
        h.dot.setIncludeFontPadding(false);
        h.dot.setTypeface(Typeface.DEFAULT_BOLD);
        h.dot.setGravity(Gravity.CENTER);
        h.dot.setPadding(dpInternal(4), 0, dpInternal(4), 0);
        GradientDrawable dg = new GradientDrawable();
        dg.setColor(pastelAt(1));
        dg.setCornerRadius(dpInternal(999));
        dg.setStroke(dpInternal(2), Color.rgb(19, 47, 53));
        h.dot.setBackground(dg);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dpInternal(18));
        dlp.gravity = Gravity.TOP | Gravity.END;
        dlp.topMargin = dpInternal(1);
        dlp.rightMargin = dpInternal(1);
        iconWrap.addView(h.dot, dlp);
        // Titik halus penanda gestur per ikon (Fase 2.4), hanya
        // sel beranda/dock; bisa dimatikan di Settings > Gestures.
        h.gestureDot = new View(this);
        GradientDrawable gbg = new GradientDrawable();
        gbg.setShape(GradientDrawable.OVAL);
        gbg.setColor(currentAccentColor());
        gbg.setStroke(dpInternal(1), Color.rgb(19, 47, 53));
        h.gestureDot.setBackground(gbg);
        h.gestureDot.setContentDescription("Punya gestur ikon");
        h.gestureDot.setVisibility(View.GONE);
        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(
                dpInternal(7), dpInternal(7));
        glp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        glp.bottomMargin = dpInternal(1);
        iconWrap.addView(h.gestureDot, glp);
        cell.addView(iconWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        h.label = makeText("", 11, Color.WHITE, false);
        h.label.setShadowLayer(0, 0, 0, 0); // shadow per label = lag di grid
        h.label.setGravity(Gravity.CENTER);
        h.label.setMaxLines(1);
        h.label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = dpInternal(3);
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
        Trace.beginSection("Mora bindCell");
        try {
            bindCellTraced(cell, e, withLabel, iconSizeDp);
        } finally {
            Trace.endSection();
        }
    }

    private void bindCellTraced(View cell, AppEntry e, boolean withLabel, int iconSizeDp) {
        Holder h = (Holder) cell.getTag();
        h.entry = e;
        int size = dpInternal(iconSizeDp > 0 ? iconSizeDp : homeIconDp());
        ViewGroup.LayoutParams lp = h.icon.getLayoutParams();
        if (lp.width != size || lp.height != size) {
            lp.width = size;
            lp.height = size;
            h.icon.setLayoutParams(lp);
        }
        h.icon.setImageBitmap(iconFor(e));
        int ringSize = size + dpInternal(10);
        ViewGroup.LayoutParams rlp = h.ring.getLayoutParams();
        if (rlp.width != ringSize || rlp.height != ringSize) {
            rlp.width = ringSize;
            rlp.height = ringSize;
            h.ring.setLayoutParams(rlp);
        }
        h.ring.setVisibility(h.showRing && isFrequent(e.key)
                ? View.VISIBLE : View.GONE);
        if (h.ring.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) h.ring.getBackground()).setStroke(
                    dpInternal(3), h.ringIndex >= 0
                            ? pastelAt(h.ringIndex)
                            : pastelFor(e.key));
        }
        if (h.dot.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) h.dot.getBackground())
                    .setColor(pastelFor(e.pkg));
        }
        h.gestureDot.setVisibility(h.gestureSurface
                && prefInternal("iconGestureDot", true)
                && hasIconGesture(e.key)
                ? View.VISIBLE : View.GONE);
        int count = badgeCountFor(e.pkg);
        if (count > 0) {
            // v3.7: satu baca gaya badge per bind, bukan lima.
            int badgeStyle = currentBadgeStyle();
            h.dot.setText(SmartDrawerV33.badgeLabel(
                    count, badgeStyle));
            h.dot.setTextSize(badgeStyle == 3 ? 9 : 10);
            h.dot.setMinWidth(dpInternal(SmartDrawerV33
                    .badgeMinWidthDp(badgeStyle)));
            ViewGroup.LayoutParams dotLp = h.dot.getLayoutParams();
            int dotH = dpInternal(SmartDrawerV33.badgeHeightDp(
                    badgeStyle));
            if (dotLp.height != dotH) {
                dotLp.height = dotH;
                h.dot.setLayoutParams(dotLp);
            }
            h.dot.setVisibility(View.VISIBLE);
        } else {
            h.dot.setVisibility(View.GONE);
        }
        if (withLabel && showLabelsInternal()) {
            h.label.setTextColor(folderOpen && frostedOn()
                    ? frostedText() : Color.WHITE);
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
        return makeCell(e, withLabel, iconSizeDp, dockRing, false);
    }

    private View makeCell(AppEntry e, boolean withLabel, int iconSizeDp,
                          boolean dockRing, boolean gestureSurface) {
        View cell = createCell();
        Holder h = (Holder) cell.getTag();
        h.showRing = dockRing;
        h.gestureSurface = gestureSurface;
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
                cell.showDrawerLabel = prefInternal("drawerLabels", false);
                cell.bind(e, iconSizeDp > 0 ? iconSizeDp : drawerIconSizeDp());
                attachDrawerDrag(cell, e);
                return cell;
            }
            View cell = convert != null && !(convert instanceof IconCellView)
                    ? convert : createCell(); // recycle
            bindCell(cell, items.get(i), withLabel, iconSizeDp);
            return cell;
        }
    }

    @Override public void launch(AppEntry e, View from) {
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
            // N5: hasil pencarian diketuk = kueri terpakai.
            if (drawerController.isOpen()) {
                drawerController.noteSearchResultUsed();
            }
            recordLaunch(e.key);
            drawerController.closeDrawer();
        } catch (Exception ex) {
            Toast.makeText(this, "Tidak bisa membuka " + e.label, Toast.LENGTH_SHORT).show();
        }
    }

    /** Menu bawah membulat dark-teal, sederhana dan rapi. */
    private void showPrettyMenu(String title, String subtitle, String[] items,
                            String[] icons, SettingsScreens.MenuChoice cb) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(surfaceBg(Color.rgb(22, 52, 58), 28,
                Color.argb(60, 255, 255, 255)));
        card.setPadding(dpInternal(20), dpInternal(18), dpInternal(20), dpInternal(12));

        TextView t = makeText(title, 19, frostedText(), true);
        t.setShadowLayer(0, 0, 0, 0);
        card.addView(t);
        if (subtitle != null) {
            TextView sub = makeText(subtitle, 12, frostedSub(), false);
            sub.setShadowLayer(0, 0, 0, 0);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dpInternal(2);
            subLp.bottomMargin = dpInternal(8);
            card.addView(sub, subLp);
        }

        AlertDialog dialog = new AlertDialog.Builder(this).setView(card).create();
        for (int i = 0; i < items.length; i++) {
            final int which = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dpInternal(6), dpInternal(11), dpInternal(6), dpInternal(11));
            row.setMinimumHeight(dpInternal(48));

            TextView badge = makeText(icons != null && i < icons.length ? icons[i] : "•",
                    15, frostedTitle(), true);
            badge.setShadowLayer(0, 0, 0, 0);
            badge.setGravity(Gravity.CENTER);
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setShape(GradientDrawable.OVAL);
            badgeBg.setColor(frostedOn() ? FrostedMonet.withAlpha(frostedTitle(), 46) : Color.argb(70, 143, 216, 232));
            badge.setBackground(badgeBg);
            row.addView(badge, new LinearLayout.LayoutParams(dpInternal(38), dpInternal(38)));

            TextView label = makeText(items[i], 16, frostedText(), false);
            label.setShadowLayer(0, 0, 0, 0);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            labelLp.leftMargin = dpInternal(14);
            row.addView(label, labelLp);

            TextView chevron = makeText("›", 20, frostedSub(), false);
            chevron.setShadowLayer(0, 0, 0, 0);
            row.addView(chevron);

            row.setOnClickListener(v -> {
                dialog.dismiss();
                cb.pick(which);
            });
            card.addView(row);
            if (i < items.length - 1) {
                View divider = new View(this);
                divider.setBackgroundColor(frostedDivider());
                LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dpInternal(1));
                divLp.leftMargin = dpInternal(58);
                card.addView(divider, divLp);
            }
        }

        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    Color.TRANSPARENT));
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = getResources().getDisplayMetrics().widthPixels - dpInternal(28);
            lp.gravity = Gravity.BOTTOM;
            lp.y = dpInternal(16);
            w.setAttributes(lp);
        }
    }

    private void showAppMenu(AppEntry e) { showAppMenu(e, null); }

    /** Menu aplikasi anchored ala video Lawnchair: segmented gelap
     *  muncul dari ikon yang ditekan lama, bukan dialog bawah. */
    private void showAppMenu(AppEntry e, View anchor) {
        showAppMenu(e, anchor, false);
    }

    /** v2.4 menu aplikasi simple Material 3: utama maks
     *  5 baris (App info, Pin ke halaman, Tambah ke
     *  folder, Pin ke dock, Lainnya). Sembunyikan,
     *  Uninstall, Ubah nama & ikon, Gestur ikon, Bubble,
     *  Pilih banyak, Customize, dan shortcut aplikasi
     *  masuk submenu Lainnya; semua fungsi tetap ada. */
    private void showAppMenu(AppEntry e, View anchor,
            boolean more) {
        if (appMenuOpen || rootView == null || e == null) return;
        appMenuOpen = true;
        updateWallpaperBlur();
        Set<String> dock = csvSetInternal("dock");
        boolean hidden = csvSetInternal("hidden").contains(e.key);
        StringBuilder pinPages = new StringBuilder();
        for (int pg = 0; pg < homePagesInternal(); pg++) {
            if (csvSetInternal(pinnedKey(pg)).contains(e.key)) {
                if (pinPages.length() > 0) pinPages.append(", ");
                pinPages.append(pg + 1);
            }
        }
        String[] allItems = {
                "App info",
                pinPages.length() == 0 ? "Pin ke halaman…"
                        : "Pin halaman " + pinPages + " · ubah…",
                "Tambah ke folder",
                dock.contains(e.key) ? "Lepas dari dock" : "Pin ke dock",
                hidden ? "Tampilkan aplikasi" : "Sembunyikan aplikasi",
                "Uninstall",
                "Ubah nama & ikon",
                "Gestur ikon",
                "Bubble",
                "Pilih banyak",
                "Customize · " + iconThemeLabel().replace("Tema ikon: ", "")
        };
        String[] allIcons = {"ⓘ", "＋", "▭", "▦", "◐", "✕",
                "✎", "↕", "◍", "☑", "◑"};
        int[] visible = more
                ? new int[]{-2, 4, 5, 6, 7, 8, 9, 10}
                : new int[]{0, 1, 2, 3, -1};
        String[] items = new String[visible.length];
        String[] icons = new String[visible.length];
        for (int i = 0; i < visible.length; i++) {
            if (visible[i] == -1) {
                items[i] = "Lainnya";
                icons[i] = "⋯";
            } else if (visible[i] == -2) {
                items[i] = "Kembali";
                icons[i] = "‹";
            } else {
                items[i] = allItems[visible[i]];
                icons[i] = allIcons[visible[i]];
            }
        }
        // Shortcut aplikasi (dinamis/statis) dari LauncherApps,
        // hanya bila Mora Launcher launcher bawaan (izin host).
        // Shortcut hanya di submenu Lainnya supaya menu
        // utama tetap tepat 5 baris.
        List<ShortcutInfo> shortcuts = more
                ? appShortcuts(e.pkg)
                : java.util.Collections.emptyList();
        int rowH = dpInternal(48);

        appMenuOverlay = new FrameLayout(this);
        appMenuOverlay.setBackgroundColor(Color.argb(28, 0, 0, 0));
        appMenuOverlay.setAlpha(0f);
        appMenuOverlay.setOnClickListener(v -> closeAppMenu());

        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        // Satu kartu utuh: celah antar baris tidak lagi tembus
        // memperlihatkan ikon di belakangnya.
        menu.setBackground(surfaceBg(
                Color.rgb(43, 47, 49), 20, 0));
        menu.setClipToOutline(true);
        menu.setElevation(dpInternal(12));
        int menuW = dpInternal(252);
        int shortcutRows = 0;
        if (more && !hasShortcutHostPermission()) {
            // Jujur: shortcut hanya tersedia untuk launcher bawaan.
            TextView note = makeText(
                    "Shortcut tidak tersedia · Mora bukan launcher bawaan",
                    13, frostedSub(), false);
            note.setShadowLayer(0, 0, 0, 0);
            note.setGravity(Gravity.CENTER_VERTICAL);
            note.setPadding(dpInternal(16), 0, dpInternal(16), 0);
            note.setMaxLines(2);
            menu.addView(note, new LinearLayout.LayoutParams(
                    menuW, rowH));
            shortcutRows++;
        }
        for (ShortcutInfo sc : shortcuts) {
            if (shortcutRows >= 4) break;
            CharSequence labelCs = sc.getShortLabel();
            if (labelCs == null || labelCs.length() == 0) continue;
            LinearLayout srow = new LinearLayout(this);
            srow.setOrientation(LinearLayout.HORIZONTAL);
            srow.setGravity(Gravity.CENTER_VERTICAL);
            srow.setPadding(dpInternal(16), 0, dpInternal(16), 0);
            ImageView sic = new ImageView(this);
            try {
                LauncherApps la = (LauncherApps)
                        getSystemService(Context.LAUNCHER_APPS_SERVICE);
                Drawable d = la == null ? null
                        : la.getShortcutIconDrawable(sc, 0);
                if (d != null) sic.setImageDrawable(d);
            } catch (Exception ignored) { }
            srow.addView(sic, new LinearLayout.LayoutParams(
                    dpInternal(26), dpInternal(26)));
            TextView slabel = makeText(labelCs.toString(), 15,
                    frostedText(), false);
            slabel.setShadowLayer(0, 0, 0, 0);
            slabel.setMaxLines(1);
            slabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slabelLp =
                    new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            slabelLp.leftMargin = dpInternal(10);
            srow.addView(slabel, slabelLp);
            final ShortcutInfo fsc = sc;
            // Tombol pin di ujung baris + tekan lama baris sama-sama
            // membuka dialog Pin ke beranda (Fase 1.3). Asumsi
            // penyederhanaan: menu pin, bukan seret dari menu.
            boolean alreadyPinned = findPinnedShortcut(
                    fsc.getPackage(), fsc.getId()) != null;
            TextView pinBtn = makeText(alreadyPinned ? "✓" : "＋", 17,
                    frostedSub(), true);
            pinBtn.setShadowLayer(0, 0, 0, 0);
            pinBtn.setGravity(Gravity.CENTER);
            pinBtn.setContentDescription(alreadyPinned
                    ? "Shortcut sudah dipin" : "Pin shortcut ke beranda");
            pinBtn.setPadding(dpInternal(8), dpInternal(8),
                    dpInternal(2), dpInternal(8));
            pinBtn.setOnClickListener(v -> {
                closeAppMenu();
                handler.postDelayed(
                        () -> showPinShortcutDialog(fsc, e.label), 90);
            });
            srow.addView(pinBtn, new LinearLayout.LayoutParams(
                    dpInternal(40), ViewGroup.LayoutParams.WRAP_CONTENT));
            srow.setOnClickListener(v -> {
                closeAppMenu();
                handler.postDelayed(() -> startShortcut(fsc), 90);
            });
            srow.setOnLongClickListener(v -> {
                closeAppMenu();
                handler.postDelayed(
                        () -> showPinShortcutDialog(fsc, e.label), 90);
                return true;
            });
            if (shortcutRows > 0) {
                View div = new View(this);
                div.setBackgroundColor(frostedDivider());
                LinearLayout.LayoutParams divLp =
                        new LinearLayout.LayoutParams(menuW - dpInternal(32), 1);
                divLp.leftMargin = dpInternal(16);
                menu.addView(div, divLp);
            }
            menu.addView(srow, new LinearLayout.LayoutParams(
                    menuW, rowH));
            srow.setAlpha(0f);
            srow.animate().alpha(1f)
                    .setStartDelay(9L * shortcutRows).setDuration(130)
                    .setInterpolator(INTERP_STD)
                    .start();
            shortcutRows++;
        }
        for (int i = 0; i < items.length; i++) {
            final int which = visible[i];
            boolean danger = which == 5;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dpInternal(16), 0, dpInternal(16), 0);
            TextView ic = makeText(icons[i], 15,
                    danger ? Color.rgb(198, 40, 40)
                            : frostedSub(), false);
            ic.setShadowLayer(0, 0, 0, 0);
            ic.setGravity(Gravity.CENTER);
            row.addView(ic, new LinearLayout.LayoutParams(dpInternal(26),
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView label = makeText(items[i], 15,
                    danger ? Color.rgb(198, 40, 40)
                            : frostedText(), false);
            label.setShadowLayer(0, 0, 0, 0);
            label.setMaxLines(1);
            label.setEllipsize(
                    android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            labelLp.leftMargin = dpInternal(10);
            row.addView(label, labelLp);
            if (which == -1) {
                TextView chev = makeText("›", 18,
                        frostedSub(), false);
                chev.setShadowLayer(0, 0, 0, 0);
                row.addView(chev);
            }
            row.setContentDescription(items[i]);
            row.setOnClickListener(v -> {
                if (which == -1 || which == -2) {
                    closeAppMenu();
                    handler.postDelayed(() -> showAppMenu(
                            e, anchor, which == -1), 150);
                } else if (which == 10) {
                    closeAppMenu();
                    handler.postDelayed(settingsScreens::chooseIconPack, 90);
                } else if (which == 9) {
                    // Pilih banyak hanya dari tekan lama aplikasi
                    // (v1.69): buka drawer, aplikasi ini tertandai.
                    closeAppMenu();
                    handler.postDelayed(() -> {
                        drawerController.openDrawer(false);
                        drawerController.enterBulkMode(e);
                    }, 90);
                } else if (which == 8) {
                    closeAppMenu();
                    handler.postDelayed(() -> openAppBubble(e), 90);
                } else if (which == 7) {
                    closeAppMenu();
                    handler.postDelayed(() -> showIconGestureDialog(
                            e.key, e.label, e), 90);
                } else if (which == 6) {
                    closeAppMenu();
                    handler.postDelayed(() -> showAppCustomDialog(e), 90);
                } else {
                    closeAppMenu();
                    handler.postDelayed(() -> appMenuPick(e, which), 90);
                }
            });
            if (i > 0 || shortcutRows > 0) {
                View div = new View(this);
                div.setBackgroundColor(frostedDivider());
                LinearLayout.LayoutParams divLp =
                        new LinearLayout.LayoutParams(menuW - dpInternal(32), 1);
                divLp.leftMargin = dpInternal(16);
                menu.addView(div, divLp);
            }
            menu.addView(row, new LinearLayout.LayoutParams(menuW, rowH));
            row.setAlpha(0f);
            row.animate().alpha(1f)
                    .setStartDelay(9L * i).setDuration(130)
                    .setInterpolator(INTERP_STD)
                    .start();
        }

        int menuH = shortcutRows * rowH + items.length * rowH
                + shortcutRows + items.length - 1;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        float anchorX = gestureController.downX(), anchorY = gestureController.downY();
        int anchorH = dpInternal(64);
        if (anchor != null) {
            int[] loc = new int[2];
            anchor.getLocationOnScreen(loc);
            anchorX = loc[0] + anchor.getWidth() / 2f;
            anchorY = loc[1];
            anchorH = anchor.getHeight();
        }
        int left = Math.round(Math.max(dpInternal(14),
                Math.min(anchorX - menuW / 2f, screenW - menuW - dpInternal(14))));
        boolean below = anchorY + anchorH + menuH + dpInternal(20)
                < screenH - navInset;
        int top = Math.round(below ? anchorY + anchorH + dpInternal(8)
                : Math.max(statusInset + dpInternal(12), anchorY - menuH - dpInternal(8)));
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
        appMenuOverlay.animate().alpha(1f).setDuration(110).withLayer().start();
        menu.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(190)
                .setInterpolator(INTERP_SMOOTH)
                .withEndAction(() -> menu.setLayerType(
                        View.LAYER_TYPE_NONE, null))
                .start();
    }



    /**
     * App Bubbles ala Android 17 (v1.65): tekan lama ikon >
     * Bubble. Jujur soal batasnya: launcher biasa tidak bisa
     * menjalankan aplikasi lain melayang dan LineageOS Android
     * 16 tidak punya App Bubbles sistem, jadi yang dipakai
     * freeform windowing sistem lewat root (am --windowingMode
     * 5, diverifikasi dumpsys) + bubble melayang overlay
     * (maks 5, ketuk untuk membuka lagi, seret ke X untuk
     * membuang bubble). Ketuk di luar jendela freeform =
     * perilaku sistem (jendela kehilangan fokus), bubble tetap
     * di tepi untuk dibuka lagi. Bila ROM menolak freeform,
     * aplikasi terbuka fullscreen dan toast bilang apa adanya;
     * bubble tetap dibuat supaya bisa dicoba lagi.
     */
    private void openAppBubble(AppEntry e) {
        if (!prefInternal("appBubbles", true)) {
            toast("App Bubbles mati di Settings > Gestures");
            return;
        }
        if (hiddenLockEnabled() && isHiddenPkg(e.pkg)) {
            toast("Aplikasi tersembunyi terkunci");
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            new AlertDialog.Builder(this)
                    .setTitle("Bubble " + e.label)
                    .setMessage("Bubble melayang butuh izin tampil "
                            + "di atas aplikasi lain. Izinkan Mora "
                            + "Launcher, lalu tekan lama ikon > "
                            + "Bubble lagi. Membuka jendela melayang "
                            + "juga meminta root KazeSU sekali per "
                            + "ketuk (freeform sistem).")
                    .setPositiveButton("Buka izin", (d, w) -> {
                        try {
                            startActivity(new Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Exception ex) {
                            toast("Tidak bisa membuka pengaturan izin");
                        }
                    })
                    .setNegativeButton("Batal", null)
                    .show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Bubble " + e.label)
                .setMessage(e.label + " dibuka sebagai jendela "
                        + "melayang (freeform sistem lewat root "
                        + "KazeSU) dan bubble-nya tetap di tepi "
                        + "layar, maks 5 bubble. Ketuk bubble untuk "
                        + "membuka lagi, seret bubble ke X di bawah "
                        + "untuk membuangnya. Bila ROM menolak "
                        + "freeform, aplikasi terbuka fullscreen "
                        + "dan akan kuberi tahu.")
                .setPositiveButton("Bubble", (d, w) -> {
                    Intent svc = new Intent(this, BubbleService.class);
                    svc.setAction(BubbleService.ACTION_ADD);
                    svc.putExtra("pkg", e.pkg);
                    svc.putExtra("cls", e.cls);
                    svc.putExtra("label", e.label);
                    try {
                        if (Build.VERSION.SDK_INT >= 26) {
                            startForegroundService(svc);
                        } else {
                            startService(svc);
                        }
                        recordLaunch(e.key);
                        drawerController.closeDrawer();
                    } catch (Exception ex) {
                        toast("Bubble tidak bisa dimulai");
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    @Override public boolean bubbleOverlayGranted() {
        return Settings.canDrawOverlays(this);
    }

    @Override public void requestBubbleOverlay() {
        try {
            startActivity(new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception ex) {
            toast("Tidak bisa membuka pengaturan izin");
        }
    }

    @Override public void stopBubbles() {
        try { stopService(new Intent(this, BubbleService.class)); }
        catch (Exception ignored) { }
        toast("Semua bubble dihentikan");
    }

    // Wallpaper terjadwal (T.5, v1.68) untuk SettingsScreens.
    @Override public String wallpaperFolderLabel() {
        return wallpaperFolderLabelInternal();
    }
    @Override public String wallpaperStatusLabel() {
        return wallpaperStatusLabelInternal();
    }
    @Override public void pickWallpaperFolder() {
        pickWallpaperFolderInternal();
    }
    @Override public void changeWallpaperNow() {
        changeWallpaperNowInternal();
    }
    @Override public void onWallpaperAutoToggled() {
        onWallpaperAutoToggledInternal();
    }
    // Kartu sistem lanjutan Statistik (N2, v1.83).
    @Override public void onStatsAdvancedToggled() {
        invalidateStatsPageIfToggleChanged();
    }
    // Kartu media At a Glance (N1, v1.84).
    @Override public void onGlanceMediaToggled() {
        syncGlanceMediaCard();
    }

    /**
     * Dialog Ubah nama & ikon per aplikasi (Fase 1.2, v1.51).
     * Pilihan ikon: ikut tema global, asli, mono, icon pack
     * terpasang, gambar galeri, atau Reset. Simpan menerapkan
     * label + sumber sekaligus; Batal tidak mengubah apa pun
     * (kecuali gambar galeri yang dipilih, itu langsung tersimpan
     * bersama label yang sedang diketik).
     */
    private void showAppCustomDialog(AppEntry e) {
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        final String[] source = {e.iconSource == null ? "" : e.iconSource};
        final String[] pack = {e.iconPackCustom == null
                ? "" : e.iconPackCustom};
        final boolean[] resetFile = {false};
        final String initialLabel = e.label;
        final AlertDialog[] dialogRef = new AlertDialog[1];

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dpInternal(20);
        box.setPadding(pad, dpInternal(8), pad, 0);

        EditText input = new EditText(this);
        input.setHint("Nama aplikasi");
        input.setText(e.label);
        input.setSingleLine(true);
        input.setSelectAllOnFocus(true);
        input.setFilters(new android.text.InputFilter[]{
                new android.text.InputFilter.LengthFilter(40)});
        box.addView(input);

        TextView note = makeText(
                "Nama asli tetap bisa dicari. Gambar galeri disimpan "
                        + "di perangkat ini dan tidak ikut backup.",
                12, Color.rgb(120, 130, 132), false);
        note.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        noteLp.topMargin = dpInternal(6);
        noteLp.bottomMargin = dpInternal(8);
        box.addView(note, noteLp);

        final List<TextView> rows = new ArrayList<>();
        final String[][] choices = {
                {"", "Ikut tema ikon global"},
                {"orig", "Ikon asli"},
                {"mono", "Ikon mono"},
                {"pack", "Icon pack terpasang…"},
                {"gallery", "Gambar dari galeri…"},
        };
        final Runnable[] refreshRows = new Runnable[1];
        refreshRows[0] = () -> {
            for (int i = 0; i < rows.size(); i++) {
                String text = choices[i][1];
                if ("pack".equals(choices[i][0]) && !pack[0].isEmpty()) {
                    text = "Icon pack: " + labelForIconPack(pack[0]);
                }
                rows.get(i).setText(
                        (choices[i][0].equals(source[0]) ? "✓  " : "     ")
                                + text);
            }
        };
        for (String[] choice : choices) {
            TextView row = makeText(choice[1], 15,
                    Color.rgb(30, 40, 42), false);
            row.setShadowLayer(0, 0, 0, 0);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinHeight(dpInternal(48));
            row.setPadding(dpInternal(4), 0, dpInternal(4), 0);
            row.setOnClickListener(v -> {
                if ("pack".equals(choice[0])) {
                    chooseCustomIconPack(e, chosen -> {
                        source[0] = "pack";
                        pack[0] = chosen;
                        resetFile[0] = false;
                        refreshRows[0].run();
                    });
                } else if ("gallery".equals(choice[0])) {
                    String typed = input.getText().toString();
                    // Label asli >40 karakter terpotong filter input:
                    // teks tak berubah berarti label tetap seperti
                    // semula, bukan label custom hasil potongan.
                    if (typed.equals(initialLabel)
                            || initialLabel.startsWith(typed)
                                    && typed.length() == 40) {
                        typed = e.label;
                    }
                    if (dialogRef[0] != null) dialogRef[0].dismiss();
                    pickCustomGalleryIcon(e, typed);
                } else {
                    source[0] = choice[0];
                    if (!"pack".equals(source[0])) pack[0] = "";
                    resetFile[0] = false;
                    refreshRows[0].run();
                }
            });
            rows.add(row);
            box.addView(row);
        }
        TextView reset = makeText("     Reset kustomisasi", 15,
                Color.rgb(176, 48, 48), false);
        reset.setShadowLayer(0, 0, 0, 0);
        reset.setGravity(Gravity.CENTER_VERTICAL);
        reset.setMinHeight(dpInternal(48));
        reset.setPadding(dpInternal(4), 0, dpInternal(4), 0);
        reset.setOnClickListener(v -> {
            input.setText(e.origLabel);
            source[0] = "";
            pack[0] = "";
            resetFile[0] = true;
            refreshRows[0].run();
            toast("Reset siap, ketuk Simpan");
        });
        box.addView(reset);
        refreshRows[0].run();

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        dialogRef[0] = new AlertDialog.Builder(this)
                .setTitle("Ubah " + e.origLabel)
                .setView(scroll)
                .setPositiveButton("Simpan", (d, w) -> {
                    String typed = input.getText().toString();
                    if (typed.equals(initialLabel)
                            || initialLabel.startsWith(typed)
                                    && typed.length() == 40) {
                        typed = e.label;
                    }
                    // Reset: input terpotong LengthFilter 40 dari
                    // label asli panjang; kembalikan utuh supaya
                    // potongannya tidak tersimpan sebagai custom.
                    if (resetFile[0] && e.origLabel.length() > 40
                            && e.origLabel.startsWith(typed)) {
                        typed = e.origLabel;
                    }
                    saveAppCustom(e, typed, source[0], pack[0]);
                    if (resetFile[0] && !"gallery".equals(source[0])) {
                        File file = customIconFile(e.key);
                        iconExecutor.execute(() -> {
                            try { file.delete(); } catch (Exception ignored) { }
                        });
                    }
                    toast("Kustomisasi " + e.label + " tersimpan");
                })
                .setNegativeButton("Batal", null)
                .create();
        dialogRef[0].show();
    }

    private void chooseCustomIconPack(AppEntry e,
            java.util.function.Consumer<String> onChosen) {
        toast("Mencari icon pack terpasang…");
        iconExecutor.execute(() -> {
            List<String[]> packs = findIconPacks();
            handler.post(() -> {
                if (packs.isEmpty()) {
                    toast("Tidak ada icon pack terpasang");
                    return;
                }
                String[] labels = new String[packs.size()];
                for (int i = 0; i < packs.size(); i++) {
                    labels[i] = packs.get(i)[1]
                            + (packs.get(i)[0].equals(e.iconPackCustom)
                                    ? "  ✓" : "");
                }
                new AlertDialog.Builder(this)
                        .setTitle("Icon pack untuk " + e.label)
                        .setItems(labels, (d, which) ->
                                onChosen.accept(packs.get(which)[0]))
                        .show();
            });
        });
    }

    private void pickCustomGalleryIcon(AppEntry e, String typedLabel) {
        // Pending disimpan di prefs: proses bisa mati selagi
        // picker galeri terbuka (pola pending widget).
        boolean labelOrig = typedLabel != null
                && typedLabel.equals(e.origLabel);
        prefs.edit()
                .putString("pendingCustomGalleryKey", e.key)
                .putString("pendingCustomGalleryLabel", labelOrig
                        ? typedLabel
                        : CoreLogic.sanitizeCustomLabel(typedLabel))
                .putBoolean("pendingCustomGalleryLabelOrig", labelOrig)
                .apply();
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        try {
            startActivityForResult(intent, REQ_CUSTOM_GALLERY);
        } catch (Exception ex) {
            prefs.edit().remove("pendingCustomGalleryKey")
                    .remove("pendingCustomGalleryLabel")
                    .remove("pendingCustomGalleryLabelOrig").apply();
            toast("Tidak bisa membuka galeri");
        }
    }

    /** Hasil picker gambar galeri untuk ikon custom. */
    private boolean handleCustomGalleryResult(int requestCode,
            int resultCode, Intent data) {
        if (requestCode != REQ_CUSTOM_GALLERY) return false;
        String key = prefs.getString("pendingCustomGalleryKey", "");
        String typedLabel =
                prefs.getString("pendingCustomGalleryLabel", "");
        boolean labelOrig = prefs.getBoolean(
                "pendingCustomGalleryLabelOrig", false);
        prefs.edit().remove("pendingCustomGalleryKey")
                .remove("pendingCustomGalleryLabel")
                .remove("pendingCustomGalleryLabelOrig").apply();
        if (resultCode != RESULT_OK || data == null
                || data.getData() == null || key == null || key.isEmpty()) {
            return true; // batal: kustomisasi tidak berubah
        }
        final Uri uri = data.getData();
        toast("Memproses gambar ikon…");
        iconExecutor.execute(() -> {
            boolean ok = saveGalleryIconFile(key, uri);
            handler.post(() -> {
                if (!ok) {
                    toast("Gambar tidak bisa dipakai sebagai ikon");
                    return;
                }
                AppEntry entry = null;
                for (AppEntry candidate : allApps) {
                    if (candidate.key.equals(key)) {
                        entry = candidate;
                        break;
                    }
                }
                if (entry == null) {
                    // Daftar aplikasi belum termuat / aplikasi
                    // dicopot: simpan record-nya saja, label asli
                    // menyusul saat aplikasi muncul lagi.
                    String pkg = pkgOfAppKey(key);
                    int slash = key.indexOf('/');
                    int hash = key.lastIndexOf('#');
                    String cls = slash >= 0
                            ? key.substring(slash + 1,
                                    hash > slash ? hash : key.length())
                            : pkg;
                    entry = new AppEntry(pkg, pkg, cls);
                }
                // Label asli tidak diubah: jangan simpan sebagai
                // custom (termasuk entri dummy label paket).
                saveAppCustom(entry, labelOrig ? "" : typedLabel,
                        "gallery", "");
                toast("Ikon galeri " + entry.label + " tersimpan");
            });
        });
        return true;
    }

    /**
     * Decode gambar pilihan di background: downsample, hormati
     * orientasi EXIF, potong persegi tengah, kecilkan 192px,
     * simpan PNG kecil di filesDir. Tanpa izin media: URI dari
     * picker dokumen memberi akses baca sekali pakai.
     */
    private boolean saveGalleryIconFile(String key, Uri uri) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) return false;
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false;
            int sample = 1;
            // Sampel dari sisi terpanjang + total piksel, bukan
            // sisi terpendek: screenshot sangat panjang/panorama
            // rasio ekstrem ter-decode puluhan MB dan OOM (Error,
            // tidak tertangkap catch Exception) bila hanya min.
            while (Math.max(bounds.outWidth, bounds.outHeight)
                            / (sample * 2) >= 768
                    || (long) (bounds.outWidth / (sample * 2))
                            * (bounds.outHeight / (sample * 2))
                            >= 2_000_000L) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap decoded;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) return false;
                decoded = BitmapFactory.decodeStream(in, null, opts);
            }
            if (decoded == null) return false;
            Bitmap oriented = applyExifOrientation(uri, decoded);
            int side = Math.min(oriented.getWidth(), oriented.getHeight());
            Bitmap square = Bitmap.createBitmap(oriented,
                    (oriented.getWidth() - side) / 2,
                    (oriented.getHeight() - side) / 2, side, side);
            Bitmap small = Bitmap.createScaledBitmap(square, 192, 192, true);
            File file = customIconFile(key);
            File dir = file.getParentFile();
            if (dir != null && !dir.exists() && !dir.mkdirs()) return false;
            File tmp = new File(dir, file.getName() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                if (!small.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    return false;
                }
            }
            if (!tmp.renameTo(file)) {
                try (InputStream in = new java.io.FileInputStream(tmp);
                     FileOutputStream out = new FileOutputStream(file)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                tmp.delete();
            }
            return true;
        } catch (OutOfMemoryError e) {
            Log.w("MoraLauncher", "simpan ikon galeri OOM", e);
            return false;
        } catch (Exception e) {
            Log.w("MoraLauncher", "simpan ikon galeri gagal", e);
            return false;
        }
    }

    private Bitmap applyExifOrientation(Uri uri, Bitmap bmp) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) return bmp;
            int orientation = new android.media.ExifInterface(in)
                    .getAttributeInt(
                            android.media.ExifInterface.TAG_ORIENTATION,
                            android.media.ExifInterface.ORIENTATION_NORMAL);
            Matrix matrix = new Matrix();
            switch (orientation) {
                case android.media.ExifInterface.ORIENTATION_ROTATE_90:
                    matrix.postRotate(90); break;
                case android.media.ExifInterface.ORIENTATION_ROTATE_180:
                    matrix.postRotate(180); break;
                case android.media.ExifInterface.ORIENTATION_ROTATE_270:
                    matrix.postRotate(270); break;
                case android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                    matrix.postScale(-1, 1); break;
                case android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL:
                    matrix.postScale(1, -1); break;
                case android.media.ExifInterface.ORIENTATION_TRANSPOSE:
                    matrix.postRotate(90); matrix.postScale(-1, 1); break;
                case android.media.ExifInterface.ORIENTATION_TRANSVERSE:
                    matrix.postRotate(270); matrix.postScale(-1, 1); break;
                default:
                    return bmp;
            }
            return Bitmap.createBitmap(bmp, 0, 0,
                    bmp.getWidth(), bmp.getHeight(), matrix, true);
        } catch (Exception e) {
            return bmp;
        }
    }

    // ---------- Fase 1.3 (v1.52): pin shortcut ke beranda ----------
    // Data di pref pinnedShortcuts (format CoreLogic, ikut backup
    // Java + Rust). Posisi bebas memakai homePos/homePos2 token
    // shortcut_<id>. Shortcut hanya tersedia bila Mora Launcher
    // adalah launcher bawaan (izin host LauncherApps); keadaan itu
    // ditampilkan jujur di menu aplikasi dan sel yang tidak valid
    // tampil redup tapi tetap bisa dihapus.

    private boolean hasShortcutHostPermission() {
        try {
            LauncherApps la = (LauncherApps)
                    getSystemService(Context.LAUNCHER_APPS_SERVICE);
            return la != null && la.hasShortcutHostPermission();
        } catch (Exception ex) {
            return false;
        }
    }

    private List<CoreLogic.PinnedShortcut> loadPinnedShortcuts() {
        return CoreLogic.parsePinnedShortcuts(
                prefs.getString("pinnedShortcuts", ""));
    }

    private void savePinnedShortcuts(
            List<CoreLogic.PinnedShortcut> list) {
        pinnedShortcutGen++;
        prefs.edit().putString("pinnedShortcuts",
                CoreLogic.encodePinnedShortcuts(list)).apply();
    }

    private CoreLogic.PinnedShortcut findPinnedShortcut(
            String pkg, String shortcutId) {
        if (pkg == null || shortcutId == null) return null;
        for (CoreLogic.PinnedShortcut pin : loadPinnedShortcuts()) {
            if (pin.pkg.equals(pkg)
                    && pin.shortcutId.equals(shortcutId)) return pin;
        }
        return null;
    }

    private String shortcutLabel(ShortcutInfo sc) {
        CharSequence label = sc.getShortLabel();
        if (label == null || label.length() == 0) {
            label = sc.getLongLabel();
        }
        String clean = CoreLogic.sanitizeShortcutLabel(
                label == null ? "" : label.toString());
        if (clean.isEmpty()) {
            clean = CoreLogic.sanitizeShortcutLabel(sc.getId());
        }
        return clean.isEmpty() ? "Shortcut" : clean;
    }

    /** ShortcutInfo live untuk pin ini, atau null bila aplikasi
     *  dicopot / shortcut dihapus / bukan launcher bawaan. */
    private ShortcutInfo resolvePinnedShortcut(
            CoreLogic.PinnedShortcut pin) {
        long now = System.currentTimeMillis();
        if (now - shortcutResolveAt > 60_000L) {
            shortcutResolveCache.clear();
            shortcutResolveAt = now;
        }
        if (shortcutResolveCache.containsKey(pin.id)) {
            return shortcutResolveCache.get(pin.id);
        }
        ShortcutInfo found = null;
        for (ShortcutInfo sc : appShortcuts(pin.pkg)) {
            if (pin.shortcutId.equals(sc.getId())) {
                found = sc;
                break;
            }
        }
        shortcutResolveCache.put(pin.id, found);
        return found;
    }

    /**
     * Daftarkan daftar pin paket ini ke sistem (pinShortcuts
     * mengganti set terpin paket itu): shortcut dinamis yang
     * dipin tidak hilang saat aplikasi berhenti menerbitkannya,
     * dan pin yang dihapus ikut dilepas. Gagal = diam, data
     * lokal tetap sumber kebenaran tampilan.
     */
    private void syncSystemPinnedShortcuts(String pkg) {
        try {
            LauncherApps la = (LauncherApps)
                    getSystemService(Context.LAUNCHER_APPS_SERVICE);
            if (la == null || !la.hasShortcutHostPermission()) return;
            List<String> ids = new ArrayList<>();
            for (CoreLogic.PinnedShortcut pin : loadPinnedShortcuts()) {
                // Id yang tidak dikenal sistem membuat
                // pinShortcuts melempar dan menggagalkan seluruh
                // paket; hanya kirim yang masih ter-resolve.
                if (pin.pkg.equals(pkg)
                        && resolvePinnedShortcut(pin) != null) {
                    ids.add(pin.shortcutId);
                }
            }
            la.pinShortcuts(pkg, ids,
                    android.os.Process.myUserHandle());
        } catch (Exception ignored) { }
    }

    private void syncAllPinnedShortcuts() {
        int gen = pinnedShortcutGen;
        Set<String> pkgs = new HashSet<>();
        for (CoreLogic.PinnedShortcut pin : loadPinnedShortcuts()) {
            pkgs.add(pin.pkg);
        }
        // Paket yang hilang dari daftar lokal (restore backup
        // tanpa shortcut-nya / reset beranda) harus di-unpin
        // dari sistem, bukan tertinggal selamanya.
        try {
            LauncherApps la = (LauncherApps)
                    getSystemService(Context.LAUNCHER_APPS_SERVICE);
            if (la != null && la.hasShortcutHostPermission()) {
                LauncherApps.ShortcutQuery query =
                        new LauncherApps.ShortcutQuery();
                query.setQueryFlags(
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
                List<ShortcutInfo> pinned = la.getShortcuts(query,
                        android.os.Process.myUserHandle());
                if (pinned != null) {
                    Set<String> stale = new HashSet<>();
                    for (ShortcutInfo sc : pinned) {
                        if (!pkgs.contains(sc.getPackage())) {
                            stale.add(sc.getPackage());
                        }
                    }
                    for (String pkg : stale) {
                        // Pin baru sesudah snapshot: jangan unpin.
                        if (gen != pinnedShortcutGen) break;
                        boolean stillLocal = false;
                        for (CoreLogic.PinnedShortcut pin
                                : loadPinnedShortcuts()) {
                            if (pin.pkg.equals(pkg)) {
                                stillLocal = true;
                                break;
                            }
                        }
                        if (stillLocal) continue;
                        try {
                            la.pinShortcuts(pkg,
                                    java.util.Collections.emptyList(),
                                    android.os.Process.myUserHandle());
                        } catch (Exception ignored) { }
                    }
                }
            }
        } catch (Exception ignored) { }
        // Daftar segar sesudah fase unpin (pin baru ikut sync).
        Set<String> fresh = new HashSet<>();
        for (CoreLogic.PinnedShortcut pin : loadPinnedShortcuts()) {
            fresh.add(pin.pkg);
        }
        for (String pkg : fresh) syncSystemPinnedShortcuts(pkg);
    }

    /** Dialog pin dari menu shortcut (tombol ＋ / tekan lama). */
    private void showPinShortcutDialog(ShortcutInfo sc, String appLabel) {
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        String label = shortcutLabel(sc);
        CoreLogic.PinnedShortcut existing =
                findPinnedShortcut(sc.getPackage(), sc.getId());
        if (existing != null) {
            new AlertDialog.Builder(this)
                    .setTitle(label)
                    .setMessage("Sudah dipin di halaman "
                            + (existing.page + 1) + " beranda.")
                    .setPositiveButton("Pindah halaman…", (d, w) ->
                            choosePageDialog(
                                    "Pindah shortcut ke halaman",
                                    existing.page,
                                    target -> movePinnedShortcut(
                                            existing, target)))
                    .setNeutralButton("Hapus dari beranda", (d, w) ->
                            removePinnedShortcut(existing))
                    .setNegativeButton("Batal", null)
                    .show();
            return;
        }
        choosePageDialog("Pin shortcut " + label + " ke halaman",
                homePage, target -> pinShortcut(sc, target));
    }

    /** Shortcut bisa disimpan apa adanya di pinnedShortcuts? */
    private boolean pinnableShortcut(ShortcutInfo sc) {
        return sc != null
                && BackupManager.validPkgToken(sc.getPackage())
                && sc.getId() != null && !sc.getId().isEmpty()
                && sc.getId().length() <= 256
                && !CoreLogic.hasIsoControl(sc.getId());
    }

    private void pinShortcut(ShortcutInfo sc, int page) {
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        if (!pinnableShortcut(sc)) {
            toast("Shortcut ini tidak bisa dipin");
            return;
        }
        List<CoreLogic.PinnedShortcut> list = loadPinnedShortcuts();
        for (CoreLogic.PinnedShortcut pin : list) {
            if (pin.pkg.equals(sc.getPackage())
                    && pin.shortcutId.equals(sc.getId())) {
                movePinnedShortcut(pin, page);
                return;
            }
        }
        if (list.size() >= 128) {
            toast("Shortcut terpin sudah mencapai batas 128");
            return;
        }
        Set<String> usedIds = new HashSet<>();
        for (CoreLogic.PinnedShortcut pin : list) usedIds.add(pin.id);
        String localId = "s" + Long.toString(
                System.currentTimeMillis(), 36);
        int suffix = 0;
        while (usedIds.contains(localId)) {
            localId = "s" + Long.toString(
                    System.currentTimeMillis(), 36) + (++suffix);
        }
        CoreLogic.PinnedShortcut pin = new CoreLogic.PinnedShortcut(
                localId, sc.getPackage(), sc.getId(),
                shortcutLabel(sc), page);
        list.add(pin);
        savePinnedShortcuts(list);
        syncSystemPinnedShortcuts(pin.pkg);
        drawerController.closeDrawer();
        if (homePage != page) setHomePageInternal(page, true);
        else refreshHomeViews();
        toast(pin.label + " dipin ke halaman " + (page + 1));
    }

    private void movePinnedShortcut(
            CoreLogic.PinnedShortcut target, int page) {
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        List<CoreLogic.PinnedShortcut> list = loadPinnedShortcuts();
        for (CoreLogic.PinnedShortcut pin : list) {
            if (pin.id.equals(target.id)) {
                int oldPage = pin.page;
                pin.page = CoreLogic.clampPage(page);
                savePinnedShortcuts(list);
                // Token posisi ikut pindah halaman, tidak yatim
                // di halaman lama.
                if (oldPage != pin.page) {
                    float[] pos = homePositions(oldPage)
                            .get(pin.posKey());
                    // Token yatim di halaman lain ikut dibersihkan
                    // supaya tidak hidup lagi di halaman tujuan.
                    for (int p = 0; p < 8; p++) {
                        removeHomePosition(p, pin.posKey());
                    }
                    if (pos != null) {
                        saveHomePosition(pin.page, pin.posKey(),
                                pos[0], pos[1]);
                    }
                }
                if (homePage != pin.page) {
                    setHomePageInternal(pin.page, true);
                } else {
                    refreshHomeViews();
                }
                toast(pin.label + " dipindah ke halaman "
                        + (pin.page + 1));
                return;
            }
        }
    }

    private void removePinnedShortcut(
            CoreLogic.PinnedShortcut target) {
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        List<CoreLogic.PinnedShortcut> list = loadPinnedShortcuts();
        CoreLogic.PinnedShortcut removed = null;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id.equals(target.id)) {
                removed = list.remove(i);
            }
        }
        if (removed == null) return;
        savePinnedShortcuts(list);
        for (int p = 0; p < 8; p++) {
            removeHomePosition(p, removed.posKey());
        }
        iconCache.remove("shortcut_" + removed.id);
        iconFailAt.remove("shortcut_" + removed.id);
        shortcutResolveCache.remove(removed.id);
        syncSystemPinnedShortcuts(removed.pkg);
        refreshHomeViews();
        toast(removed.label + " dihapus dari beranda");
    }

    /**
     * Permintaan pin dari aplikasi lain
     * (ACTION_CONFIRM_PIN_SHORTCUT): dialog konfirmasi memilih
     * halaman; Batal = tidak accept, tidak ada yang tersimpan.
     * Mengembalikan true bila intent ini permintaan pin shortcut.
     */
    private boolean handlePinShortcutIntent(Intent intent) {
        if (intent == null || !LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT
                .equals(intent.getAction())) return false;
        try {
            LauncherApps la = (LauncherApps)
                    getSystemService(Context.LAUNCHER_APPS_SERVICE);
            LauncherApps.PinItemRequest request = la == null ? null
                    : la.getPinItemRequest(intent);
            if (request == null || !request.isValid()
                    || request.getRequestType()
                            != LauncherApps.PinItemRequest
                                    .REQUEST_TYPE_SHORTCUT
                    || request.getShortcutInfo() == null) {
                toast("Permintaan pin shortcut tidak valid");
                return true;
            }
            ShortcutInfo sc = request.getShortcutInfo();
            String label = shortcutLabel(sc);
            String appLabel = sc.getPackage();
            for (AppEntry e : allApps) {
                if (e.pkg.equals(sc.getPackage())) {
                    appLabel = e.origLabel;
                    break;
                }
            }
            if (lockDesktopInternal()) {
                new AlertDialog.Builder(this)
                        .setTitle("Pin shortcut ke beranda")
                        .setMessage(label + " · " + appLabel
                                + "\n\nDesktop terkunci, buka kunci "
                                + "dulu untuk menambah shortcut.")
                        .setPositiveButton("OK", null)
                        .show();
                return true;
            }
            CoreLogic.PinnedShortcut existing = findPinnedShortcut(
                    sc.getPackage(), sc.getId());
            if (existing != null) {
                new AlertDialog.Builder(this)
                        .setTitle(label)
                        .setMessage("Sudah dipin di halaman "
                                + (existing.page + 1) + " beranda.")
                        .setPositiveButton("OK", (d, w) -> {
                            try { request.accept(); }
                            catch (Exception ignored) { }
                        })
                        .show();
                return true;
            }
            // Batal pada dialog halaman = tidak accept, sama
            // seperti sebelumnya.
            choosePageDialog("Pin shortcut " + label + " ke halaman",
                    homePage,
                    target -> acceptPinRequest(request, sc, target));
            return true;
        } catch (Exception ex) {
            toast("Permintaan pin shortcut tidak bisa diproses");
            return true;
        }
    }

    private void acceptPinRequest(
            LauncherApps.PinItemRequest request, ShortcutInfo sc,
            int page) {
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        // Validasi + batas SEBELUM accept: aplikasi asal tidak
        // boleh menerima callback sukses untuk pin yang gagal
        // tersimpan.
        if (!pinnableShortcut(sc)) {
            toast("Shortcut ini tidak bisa dipin");
            return;
        }
        if (findPinnedShortcut(sc.getPackage(), sc.getId()) == null
                && loadPinnedShortcuts().size() >= 128) {
            toast("Shortcut terpin sudah mencapai batas 128");
            return;
        }
        boolean accepted = false;
        try {
            accepted = request.accept();
        } catch (Exception ignored) { }
        if (!accepted) {
            toast("Pin shortcut ditolak sistem");
            return;
        }
        pinShortcut(sc, page);
    }

    /** Ikon shortcut: cache 24MB yang sama, muat background. */
    private Bitmap shortcutIconFor(CoreLogic.PinnedShortcut pin,
            ShortcutInfo sc) {
        String cacheKey = "shortcut_" + pin.id;
        Bitmap bmp = iconCache.get(cacheKey);
        if (bmp != null) return bmp;
        if (sc != null && !iconRecentlyFailed(cacheKey)
                && pendingIcons.add(cacheKey)) {
            final int gen = iconGen;
            iconExecutor.execute(() -> {
                Bitmap loaded = null;
                try {
                    LauncherApps la = (LauncherApps) getSystemService(
                            Context.LAUNCHER_APPS_SERVICE);
                    Drawable d = la == null ? null
                            : la.getShortcutIconDrawable(sc, 0);
                    if (d != null) loaded = finalizeIcon(
                            shapedIcon(makeCircular(d)));
                } catch (Exception ignored) { }
                final Bitmap result = loaded;
                handler.post(() -> {
                    pendingIcons.remove(cacheKey);
                    if (gen != iconGen) return;
                    if (result == null) {
                        iconFailAt.put(cacheKey,
                                System.currentTimeMillis());
                        scheduleIconRetry();
                        return;
                    }
                    iconCache.put(cacheKey, result);
                    scheduleIconRefresh();
                });
            });
        }
        if (placeholderIcon == null) {
            placeholderIcon = finalizeIcon(shapedIcon(
                    monoIconsEnabled() && currentIconPackPkg().isEmpty()
                            ? MonoIcons.render("", "")
                            : makeCircular(getDrawable(
                                    android.R.drawable.sym_def_app_icon))));
        }
        return placeholderIcon;
    }

    /** Sel shortcut terpin: ikon shortcut + badge aplikasi asal. */
    private View makeShortcutCell(CoreLogic.PinnedShortcut pin) {
        ShortcutInfo sc = resolvePinnedShortcut(pin);
        boolean valid = sc != null && sc.isEnabled();
        String label = sc != null ? shortcutLabel(sc) : pin.label;

        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(dpInternal(2), dpInternal(6),
                dpInternal(2), dpInternal(6));
        cell.setTag(pin.posKey());
        cell.setContentDescription("Shortcut " + label
                + (valid ? "" : ", tidak tersedia"));

        FrameLayout wrap = new FrameLayout(this);
        int box = dpInternal(homeIconDp());
        ImageView icon = new ImageView(this);
        icon.setImageBitmap(shortcutIconFor(pin, sc));
        if (!valid) icon.setAlpha(0.45f);
        FrameLayout.LayoutParams ilp =
                new FrameLayout.LayoutParams(box, box);
        ilp.gravity = Gravity.CENTER;
        wrap.addView(icon, ilp);
        // Badge kecil aplikasi asal di pojok bawah ikon.
        AppEntry origin = null;
        for (AppEntry e : allApps) {
            if (e.pkg.equals(pin.pkg)) { origin = e; break; }
        }
        ImageView badge = new ImageView(this);
        badge.setImageBitmap(origin != null
                ? iconFor(origin) : shortcutIconFor(pin, null));
        if (!valid) badge.setAlpha(0.45f);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(Color.WHITE);
        badgeBg.setStroke(dpInternal(2), Color.rgb(19, 47, 53));
        badge.setBackground(badgeBg);
        badge.setPadding(dpInternal(2), dpInternal(2),
                dpInternal(2), dpInternal(2));
        int badgeSize = dpInternal(22);
        FrameLayout.LayoutParams blp =
                new FrameLayout.LayoutParams(badgeSize, badgeSize);
        blp.gravity = Gravity.BOTTOM | Gravity.END;
        wrap.addView(badge, blp);
        cell.addView(wrap, new LinearLayout.LayoutParams(box, box));

        if (showLabelsInternal()) {
            TextView text = makeText(label, 11, Color.WHITE, false);
            text.setShadowLayer(0, 0, 0, 0);
            text.setGravity(Gravity.CENTER);
            text.setMaxLines(1);
            text.setEllipsize(android.text.TextUtils.TruncateAt.END);
            if (!valid) text.setAlpha(0.6f);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = dpInternal(3);
            cell.addView(text, llp);
        }
        attachShortcutDrag(cell, pin, sc, valid);
        return cell;
    }

    private void showPinnedShortcutMenu(
            CoreLogic.PinnedShortcut pin, ShortcutInfo sc,
            boolean valid) {
        String label = sc != null ? shortcutLabel(sc) : pin.label;
        List<String> items = new ArrayList<>();
        if (valid) items.add("Buka shortcut");
        items.add("Pindah halaman…");
        items.add("Hapus dari beranda");
        new AlertDialog.Builder(this)
                .setTitle(label)
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    String picked = items.get(which);
                    if ("Buka shortcut".equals(picked)) {
                        startShortcut(sc);
                    } else if (picked.startsWith("Pindah")) {
                        choosePageDialog("Pindah shortcut ke halaman",
                                pin.page,
                                target -> movePinnedShortcut(pin, target));
                    } else {
                        removePinnedShortcut(pin);
                    }
                })
                .show();
    }

    /**
     * Sentuh sel folder beranda: ketuk = buka/jalankan sesuai
     * gaya folder, tekan lama tanpa geser = menu folder, tekan
     * lama + geser = drag bebas (zona Remove saja; drop ke
     * Remove meminta konfirmasi hapus folder, bukan langsung
     * menghapus). Pola sama attachShortcutDrag. Dulu sel folder
     * hanya punya OnLongClick menu, jadi tidak bisa dipindah.
     */
    private void attachFolderDrag(View cell, Folder folder) {
        final int dragPage = homePage;
        final float[] downRaw = new float[2];
        final boolean[] dragStarted = {false};
        final boolean[] longPressed = {false};
        final boolean[] swallowUp = {false};
        final int[] origMargin = new int[2];
        final Runnable cancelDrag = () -> {
            if (!dragStarted[0]) return;
            dragStarted[0] = false;
            swallowUp[0] = true;
            draggingIcon = false;
            dragView = null;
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
                    .setInterpolator(INTERP_SMOOTH)
                    .withEndAction(() -> cell.setLayerType(
                            View.LAYER_TYPE_NONE, null))
                    .start();
        };
        final Runnable startDrag = () -> {
            if (cell.getParent() == null || draggingIcon) return;
            longPressed[0] = true;
            if (lockDesktopInternal() || !prefInternal("freePos", true)) {
                cell.performHapticFeedback(
                        android.view.HapticFeedbackConstants.LONG_PRESS);
                return;
            }
            dragStarted[0] = true;
            draggingIcon = true;
            dragView = cell;
            dragCancelAction = cancelDrag;
            cell.bringToFront();
            cell.setElevation(dpInternal(12));
            cell.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            cell.animate().scaleX(1.15f).scaleY(1.15f).setDuration(170)
                    .setInterpolator(new android.view.animation
                            .OvershootInterpolator(1.6f)).start();
            showDragOverlay(false);
            cell.performHapticFeedback(
                    android.view.HapticFeedbackConstants.LONG_PRESS);
            if (homeCanvas != null && homeCanvas.getParent() != null) {
                homeCanvas.getParent()
                        .requestDisallowInterceptTouchEvent(true);
            }
        };
        cell.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (draggingIcon) return true;
                    downRaw[0] = ev.getRawX();
                    downRaw[1] = ev.getRawY();
                    dragStarted[0] = false;
                    longPressed[0] = false;
                    swallowUp[0] = false;
                    FrameLayout.LayoutParams lp0 =
                            (FrameLayout.LayoutParams)
                                    cell.getLayoutParams();
                    origMargin[0] = lp0.leftMargin;
                    origMargin[1] = lp0.topMargin;
                    dragOffX = ev.getRawX() - lp0.leftMargin;
                    dragOffY = ev.getRawY() - lp0.topMargin;
                    handler.postDelayed(startDrag, 420);
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_POINTER_UP:
                    if (swallowUp[0]) { swallowUp[0] = false; return true; }
                    if (dragStarted[0]) cancelDrag.run();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float moved = Math.max(
                            Math.abs(ev.getRawX() - downRaw[0]),
                            Math.abs(ev.getRawY() - downRaw[1]));
                    if (!dragStarted[0] && moved > dpInternal(10)) {
                        handler.removeCallbacks(startDrag);
                    }
                    if (dragStarted[0] && homeCanvas != null) {
                        FrameLayout.LayoutParams lp =
                                (FrameLayout.LayoutParams)
                                        cell.getLayoutParams();
                        int maxX = Math.max(0,
                                homeCanvas.getWidth() - lp.width);
                        int maxY = Math.max(0,
                                homeCanvas.getHeight() - lp.height);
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
                        int dropZone = ev.getActionMasked()
                                != MotionEvent.ACTION_UP ? 0
                                : zoneHit(dragRemoveZone,
                                        ev.getRawX(), ev.getRawY()) ? 1 : 0;
                        draggingIcon = false;
                        dragView = null;
                        dragCancelAction = null;
                        hideDragOverlay();
                        cell.setElevation(0f);
                        cell.animate().scaleX(1f).scaleY(1f)
                                .setDuration(170)
                                .setInterpolator(INTERP_SMOOTH)
                                .withEndAction(() -> cell.setLayerType(
                                        View.LAYER_TYPE_NONE, null))
                                .start();
                        if (dropZone == 1
                                || ev.getActionMasked()
                                        == MotionEvent.ACTION_CANCEL) {
                            FrameLayout.LayoutParams lp =
                                    (FrameLayout.LayoutParams)
                                            cell.getLayoutParams();
                            lp.leftMargin = origMargin[0];
                            lp.topMargin = origMargin[1];
                            cell.setLayoutParams(lp);
                            if (dropZone == 1) {
                                deleteFolderDialog(folder.id);
                            }
                        } else {
                            FrameLayout.LayoutParams lp =
                                    (FrameLayout.LayoutParams)
                                            cell.getLayoutParams();
                            if (totalMoved >= dpInternal(12)) {
                                nudgeIfStacked(cell, lp);
                                cell.setLayoutParams(lp);
                            }
                            if (homeCanvas != null
                                    && homeCanvas.getWidth() > 0
                                    && homeCanvas.getHeight() > 0) {
                                saveHomePosition(dragPage,
                                        "folder_" + folder.id,
                                        lp.leftMargin * 1000f
                                                / homeCanvas.getWidth(),
                                        lp.topMargin * 1000f
                                                / homeCanvas.getHeight());
                            }
                            if (totalMoved < dpInternal(12)) {
                                showFolderMenu(folder.id, cell);
                            }
                        }
                    } else if (ev.getActionMasked()
                            == MotionEvent.ACTION_UP
                            && totalMoved < dpInternal(12)) {
                        if (longPressed[0]) {
                            showFolderMenu(folder.id, cell);
                        } else {
                            onFolderTap(folder, cell);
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

    /**
     * Sentuh sel shortcut: ketuk = jalankan, tekan lama tanpa
     * geser = menu (Hapus/Pindah halaman), tekan lama + geser =
     * drag bebas (zona Remove saja, tanpa Copot aplikasi).
     * Pola sama dengan attachHomeDrag, state drag bersama supaya
     * gestur beranda tidak ikut jalan selama drag.
     */
    private void attachShortcutDrag(View cell,
            CoreLogic.PinnedShortcut pin, ShortcutInfo sc,
            boolean valid) {
        final int dragPage = homePage;
        final float[] downRaw = new float[2];
        final boolean[] dragStarted = {false};
        final boolean[] longPressed = {false};
        final boolean[] swallowUp = {false};
        final int[] origMargin = new int[2];
        final Runnable cancelDrag = () -> {
            if (!dragStarted[0]) return;
            dragStarted[0] = false;
            swallowUp[0] = true;
            draggingIcon = false;
            dragView = null;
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
                    .setInterpolator(INTERP_SMOOTH)
                    .withEndAction(() -> cell.setLayerType(
                            View.LAYER_TYPE_NONE, null))
                    .start();
        };
        final Runnable startDrag = () -> {
            if (cell.getParent() == null || draggingIcon) return;
            longPressed[0] = true;
            if (lockDesktopInternal() || !prefInternal("freePos", true)) {
                cell.performHapticFeedback(
                        android.view.HapticFeedbackConstants.LONG_PRESS);
                return;
            }
            dragStarted[0] = true;
            draggingIcon = true;
            dragView = cell;
            dragCancelAction = cancelDrag;
            cell.bringToFront();
            cell.setElevation(dpInternal(12));
            cell.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            cell.animate().scaleX(1.15f).scaleY(1.15f).setDuration(170)
                    .setInterpolator(new android.view.animation
                            .OvershootInterpolator(1.6f)).start();
            showDragOverlay(false);
            cell.performHapticFeedback(
                    android.view.HapticFeedbackConstants.LONG_PRESS);
            if (homeCanvas != null && homeCanvas.getParent() != null) {
                homeCanvas.getParent()
                        .requestDisallowInterceptTouchEvent(true);
            }
        };
        cell.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (draggingIcon) return true;
                    downRaw[0] = ev.getRawX();
                    downRaw[1] = ev.getRawY();
                    dragStarted[0] = false;
                    longPressed[0] = false;
                    swallowUp[0] = false;
                    FrameLayout.LayoutParams lp0 =
                            (FrameLayout.LayoutParams)
                                    cell.getLayoutParams();
                    origMargin[0] = lp0.leftMargin;
                    origMargin[1] = lp0.topMargin;
                    dragOffX = ev.getRawX() - lp0.leftMargin;
                    dragOffY = ev.getRawY() - lp0.topMargin;
                    handler.postDelayed(startDrag, 420);
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_POINTER_UP:
                    if (swallowUp[0]) { swallowUp[0] = false; return true; }
                    if (dragStarted[0]) cancelDrag.run();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float moved = Math.max(
                            Math.abs(ev.getRawX() - downRaw[0]),
                            Math.abs(ev.getRawY() - downRaw[1]));
                    if (!dragStarted[0] && moved > dpInternal(10)) {
                        handler.removeCallbacks(startDrag);
                    }
                    if (dragStarted[0] && homeCanvas != null) {
                        FrameLayout.LayoutParams lp =
                                (FrameLayout.LayoutParams)
                                        cell.getLayoutParams();
                        int maxX = Math.max(0,
                                homeCanvas.getWidth() - lp.width);
                        int maxY = Math.max(0,
                                homeCanvas.getHeight() - lp.height);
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
                        int dropZone = ev.getActionMasked()
                                != MotionEvent.ACTION_UP ? 0
                                : zoneHit(dragRemoveZone,
                                        ev.getRawX(), ev.getRawY()) ? 1 : 0;
                        draggingIcon = false;
                        dragView = null;
                        dragCancelAction = null;
                        hideDragOverlay();
                        cell.setElevation(0f);
                        cell.animate().scaleX(1f).scaleY(1f)
                                .setDuration(170)
                                .setInterpolator(INTERP_SMOOTH)
                                .withEndAction(() -> cell.setLayerType(
                                        View.LAYER_TYPE_NONE, null))
                                .start();
                        if (dropZone == 1) {
                            cell.animate().alpha(0f).scaleX(0.6f)
                                    .scaleY(0.6f).setDuration(180)
                                    .withEndAction(() ->
                                            removePinnedShortcut(pin))
                                    .start();
                        } else if (ev.getActionMasked()
                                == MotionEvent.ACTION_CANCEL) {
                            FrameLayout.LayoutParams lp =
                                    (FrameLayout.LayoutParams)
                                            cell.getLayoutParams();
                            lp.leftMargin = origMargin[0];
                            lp.topMargin = origMargin[1];
                            cell.setLayoutParams(lp);
                        } else {
                            FrameLayout.LayoutParams lp =
                                    (FrameLayout.LayoutParams)
                                            cell.getLayoutParams();
                            if (totalMoved >= dpInternal(12)) {
                                nudgeIfStacked(cell, lp);
                                cell.setLayoutParams(lp);
                            }
                            if (homeCanvas != null
                                    && homeCanvas.getWidth() > 0
                                    && homeCanvas.getHeight() > 0) {
                                saveHomePosition(dragPage, pin.posKey(),
                                        lp.leftMargin * 1000f
                                                / homeCanvas.getWidth(),
                                        lp.topMargin * 1000f
                                                / homeCanvas.getHeight());
                            }
                            if (totalMoved < dpInternal(12)
                                    && ev.getActionMasked()
                                            == MotionEvent.ACTION_UP) {
                                showPinnedShortcutMenu(pin, sc, valid);
                            }
                        }
                    } else if (ev.getActionMasked()
                            == MotionEvent.ACTION_UP
                            && totalMoved < dpInternal(12)) {
                        if (longPressed[0]) {
                            showPinnedShortcutMenu(pin, sc, valid);
                        } else if (valid && sc != null) {
                            startShortcut(sc);
                        } else if (!hasShortcutHostPermission()) {
                            toast("Shortcut tidak tersedia · Mora "
                                    + "bukan launcher bawaan");
                        } else {
                            toast("Shortcut tidak lagi tersedia · "
                                    + "tekan lama untuk menghapus");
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
            drawerController.hideKeyboard();
            drawerController.closeDrawer();
        } catch (Exception ex) {
            toast("Shortcut tidak bisa dibuka");
        }
    }

    private void closeAppMenu() {
        if (!appMenuOpen) return;
        appMenuOpen = false;
        updateWallpaperBlur();
        final FrameLayout overlay = appMenuOverlay;
        appMenuOverlay = null;
        if (overlay == null) return;
        View menu = overlay.getChildCount() > 0 ? overlay.getChildAt(0) : null;
        overlay.animate().cancel();
        overlay.animate().alpha(0f).setDuration(120).withLayer().start();
        if (menu != null) {
            menu.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            menu.animate().cancel();
            menu.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f)
                    .setDuration(140)
                    .setInterpolator(INTERP_IN)
                    .withEndAction(() -> {
                        if (rootView != null) rootView.removeView(overlay);
                    })
                    .start();
        } else if (rootView != null) {
            rootView.removeView(overlay);
        }
    }

    /** Toggle pin satu aplikasi di satu halaman (Fase 2.1). */
    private void togglePinPage(AppEntry e, int page) {
        Set<String> pinned = csvSetInternal(pinnedKey(page));
        if (pinned.contains(e.key)) {
            float[] oldPos = homePositions(page).get(e.key);
            pinned.remove(e.key);
            putCsv(pinnedKey(page), pinned);
            refreshHomeViews();
            showUndoRemove(e, oldPos, page);
        } else {
            pinned.add(e.key);
            putCsv(pinnedKey(page), pinned);
            refreshHomeViews();
            toast(e.label + " dipin ke halaman " + (page + 1));
        }
    }

    /** Dialog pin per halaman: ketuk halaman untuk pin/remove. */
    private void showPinPagesDialog(AppEntry e) {
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        int count = homePagesInternal();
        String[] labels = new String[count];
        for (int i = 0; i < count; i++) {
            boolean on = csvSetInternal(pinnedKey(i)).contains(e.key);
            labels[i] = (on ? "✓  " : "＋  ") + "Halaman " + (i + 1)
                    + (on ? " · ketuk untuk remove" : "");
        }
        new AlertDialog.Builder(this)
                .setTitle("Pin " + e.label + " ke halaman")
                .setItems(labels, (d, which) -> {
                    togglePinPage(e, which);
                    // Buka lagi supaya bisa pin ke beberapa halaman.
                    handler.postDelayed(() -> showPinPagesDialog(e), 60);
                })
                .setNegativeButton("Selesai", null)
                .show();
    }

    private void appMenuPick(AppEntry e, int which) {
        if (lockDesktopInternal() && which >= 1 && which <= 5) {
            toastLockedInternal();
            return;
        }
        Set<String> dock = csvSetInternal("dock");
        switch (which) {
            case 0:
                startActivity(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + e.pkg))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                break;
            case 1:
                showPinPagesDialog(e);
                break;
            case 2:
                chooseFolderForApp(e);
                break;
            case 3:
                if (dock.contains(e.key)) dock.remove(e.key);
                else {
                    int max = prefs.getInt("dockMax", 4);
                    // Token folder yatim dibersihkan dulu; kapasitas
                    // dari dock yang tampil, bukan data mentah.
                    Set<String> folderIds = new HashSet<>();
                    for (Folder f : loadFolders()) {
                        folderIds.add(f.id);
                    }
                    dock.removeIf(t -> CoreLogic.isFolderToken(t)
                            && !folderIds.contains(t.substring(7)));
                    Set<String> present = presentDockTokens(
                            new ArrayList<>(dock));
                    if (present.size() > max) {
                        // Dock mentah melebihi maks (mis. Jumlah
                        // ikon dock diturunkan): jangan usir banyak
                        // pin diam-diam, user lepas manual dulu.
                        toast("Dock melebihi maks " + max
                                + " · lepas ikon dock dulu");
                        break;
                    }
                    if (present.size() == max) {
                        // Folder manual tidak diusir (Fase 2.3):
                        // hanya aplikasi tampil tertua, satu saja.
                        String evict = null;
                        for (String t : dock) {
                            if (!CoreLogic.isFolderToken(t)
                                    && present.contains(t)) {
                                evict = t;
                                break;
                            }
                        }
                        if (evict == null) {
                            toast("Dock penuh folder (maks " + max
                                    + ") · lepas satu folder dulu");
                            break;
                        }
                        dock.remove(evict);
                        List<AppEntry> gone = entriesFor(
                                new LinkedHashSet<>(
                                        Arrays.asList(evict)));
                        toast((gone.isEmpty() ? evict
                                : gone.get(0).label)
                                + " lepas dari dock");
                    }
                    dock.add(e.key);
                }
                putCsv("dock", dock);
                refreshHomeViews();
                break;
            case 4: {
                Set<String> hidden = csvSetInternal("hidden");
                if (hidden.contains(e.key)) hidden.remove(e.key);
                else hidden.add(e.key);
                putCsv("hidden", hidden);
                drawerController.markFilterDirty();
                drawerController.applyFilter();
                refreshHomeViews();
                toast(hidden.contains(e.key)
                        ? e.label + " disembunyikan"
                        : e.label + " ditampilkan lagi");
                break;
            }
            case 5:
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
        undoBar.setPadding(dpInternal(18), dpInternal(12), dpInternal(10), dpInternal(12));
        undoBar.setBackground(surfaceBg(
                Color.rgb(232, 238, 238), 999));
        undoBar.setElevation(dpInternal(8));
        TextView msg = makeText("Item removed", 14, frostedText(), false);
        msg.setShadowLayer(0, 0, 0, 0);
        undoBar.addView(msg, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView undo = makeText("Undo", 14, frostedTitle(), true);
        undo.setShadowLayer(0, 0, 0, 0);
        undo.setPadding(dpInternal(14), dpInternal(6), dpInternal(14), dpInternal(6));
        undo.setOnClickListener(v -> {
            Set<String> pinned = csvSetInternal(pinnedKey(page));
            pinned.add(e.key);
            putCsv(pinnedKey(page), pinned);
            if (oldPos != null) {
                saveHomePosition(page, e.key, oldPos[0], oldPos[1]);
            }
            refreshHomeViews();
            hideUndoBar(true);
        });
        undoBar.addView(undo);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM;
        lp.leftMargin = dpInternal(18);
        lp.rightMargin = dpInternal(18);
        lp.bottomMargin = Math.max(navInset, dpInternal(16)) + dpInternal(72);
        rootView.addView(undoBar, lp);
        undoBar.setAlpha(0f);
        undoBar.setTranslationY(dpInternal(18));
        undoBar.animate().alpha(1f).translationY(0f).setDuration(200)
                .setInterpolator(INTERP_SMOOTH)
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
        bar.animate().alpha(0f).translationY(dpInternal(14)).setDuration(160)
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
            if (cell.getParent() == null || draggingIcon
                    || drawerController.isBulkMode()) return;
            longPressed[0] = true;
            cell.performHapticFeedback(
                    android.view.HapticFeedbackConstants.LONG_PRESS);
            cell.animate().scaleX(1.12f).scaleY(1.12f).setDuration(150)
                    .setInterpolator(INTERP_SMOOTH).start();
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
                            .setInterpolator(INTERP_STD).start();
                    // Mode pilih banyak (T.3): tekan lama tidak
                    // membuka menu/drag, ketuk menandai.
                    if (!drawerController.isBulkMode()) {
                        handler.postDelayed(startLong, 420);
                    }
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float moved = Math.max(
                            Math.abs(ev.getRawX() - downRaw[0]),
                            Math.abs(ev.getRawY() - downRaw[1]));
                    if (!longPressed[0] && moved > dpInternal(10)) {
                        handler.removeCallbacks(startLong);
                        cell.animate().scaleX(1f).scaleY(1f)
                                .setDuration(120).start();
                    }
                    if (longPressed[0] && !external[0] && moved > dpInternal(18)
                            && !drawerController.isBulkMode()
                            && !lockDesktopInternal()) {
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
                            && totalMoved < dpInternal(12)) {
                        // Entry dibaca dari sel sekarang, bukan closure
                        // e: sel recycle sudah bind aplikasi lain, e lama
                        // membuat ketuk/tekan lama membuka aplikasi salah.
                        AppEntry cur = cell instanceof IconCellView
                                ? ((IconCellView) cell).entry : e;
                        if (cur != null) {
                            // Mode pilih banyak (v1.70): ketuk grid/
                            // saran/pencarian hanya menandai, tidak
                            // pernah meluncurkan/menu. Ini jalur
                            // drawer yang sebelumnya lolos cek bulk
                            // (jalur beranda sudah benar).
                            if (drawerController.isBulkMode()) {
                                drawerController.toggleBulkSelection(cur);
                            } else if (longPressed[0]) {
                                showAppMenu(cur, cell);
                            } else launch(cur, cell);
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
        drawerController.closeDrawer();
        drawerController.hideKeyboard();

        externalDragOverlay = new FrameLayout(this);
        externalDragOverlay.setClipChildren(false);
        externalDragOverlay.setClipToPadding(false);
        externalDragOverlay.setAlpha(0f);
        // Outline workspace preview ala video.
        View workspace = new View(this);
        GradientDrawable wsBg = new GradientDrawable();
        wsBg.setColor(Color.argb(36, 255, 255, 255));
        wsBg.setCornerRadius(dpInternal(28));
        wsBg.setStroke(dpInternal(1), Color.argb(120, 255, 255, 255));
        workspace.setBackground(wsBg);
        FrameLayout.LayoutParams wsLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        wsLp.leftMargin = dpInternal(14);
        wsLp.rightMargin = dpInternal(14);
        wsLp.topMargin = statusInset + dpInternal(64);
        wsLp.bottomMargin = Math.max(navInset, dpInternal(16)) + dpInternal(92);
        externalDragOverlay.addView(workspace, wsLp);

        externalPlaceholder = new View(this);
        GradientDrawable phBg = new GradientDrawable();
        phBg.setColor(Color.argb(30, 255, 255, 255));
        phBg.setCornerRadius(dpInternal(18));
        phBg.setStroke(dpInternal(1), Color.argb(150, 255, 255, 255));
        externalPlaceholder.setBackground(phBg);
        externalPlaceholder.setVisibility(View.INVISIBLE);
        externalDragOverlay.addView(externalPlaceholder,
                new FrameLayout.LayoutParams(dpInternal(78),
                        dpInternal(showLabelsInternal() ? 94 : 78)));

        LinearLayout zones = new LinearLayout(this);
        zones.setOrientation(LinearLayout.HORIZONTAL);
        zones.setGravity(Gravity.CENTER);
        styleDragZonesBar(zones);
        externalCancelZone = dragZone("✕  Cancel");
        externalUninstallZone = dragZone("🗑  Uninstall");
        LinearLayout.LayoutParams zlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        zlp.rightMargin = dpInternal(10);
        zones.addView(externalCancelZone, zlp);
        zones.addView(externalUninstallZone, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        FrameLayout.LayoutParams zonesLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        zonesLp.leftMargin = dpInternal(10);
        zonesLp.rightMargin = dpInternal(10);
        zonesLp.topMargin = statusInset + dpInternal(6);
        externalDragOverlay.addView(zones, zonesLp);
        zones.setTranslationY(-dpInternal(18));
        zones.animate().translationY(0f).setDuration(210)
                .setInterpolator(INTERP_SMOOTH).start();

        externalDragIcon = new ImageView(this);
        externalDragIcon.setImageBitmap(iconFor(e));
        externalDragIcon.setElevation(dpInternal(14));
        externalDragOverlay.addView(externalDragIcon,
                new FrameLayout.LayoutParams(dpInternal(64), dpInternal(64)));
        rootView.addView(externalDragOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        externalDragOverlay.animate().alpha(1f).setDuration(150).start();
        if (home != null) {
            home.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            home.animate().cancel();
            home.animate().scaleX(0.9f).scaleY(0.9f).alpha(0.92f)
                    .setDuration(210)
                    .setInterpolator(INTERP_SMOOTH).start();
        }
        updateExternalDrag(rawX, rawY);
    }

    private void updateExternalDrag(float rawX, float rawY) {
        if (externalDragOverlay == null) return;
        if (externalDragIcon != null) {
            externalDragIcon.setTranslationX(rawX - dpInternal(32));
            externalDragIcon.setTranslationY(rawY - dpInternal(32));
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
            boolean inside = relX >= -dpInternal(20) && relY >= -dpInternal(20)
                    && relX <= homeCanvas.getWidth() + dpInternal(20)
                    && relY <= homeCanvas.getHeight() + dpInternal(20);
            externalPlaceholder.setVisibility(
                    inside && zone == 0 ? View.VISIBLE : View.INVISIBLE);
            if (inside) {
                int cols = Math.max(1, homeColsInternal());
                int slotW = homeCanvas.getWidth() / cols;
                int cellW = dpInternal(78);
                int cellH = dpInternal(showLabelsInternal() ? 94 : 78);
                int rowH = cellH + dpInternal(12);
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
                    .setInterpolator(INTERP_SMOOTH)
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
            float relX = rawX - loc[0] - dpInternal(39);
            float relY = rawY - loc[1] - dpInternal(39);
            boolean inside = relX >= -dpInternal(60) && relY >= -dpInternal(60)
                    && relX <= homeCanvas.getWidth()
                    && relY <= homeCanvas.getHeight();
            if (inside) {
                Set<String> pinned = csvSetInternal(pinnedKey(homePage));
                pinned.add(e.key);
                putCsv(pinnedKey(homePage), pinned);
                int cols = Math.max(1, homeColsInternal());
                int slotW = homeCanvas.getWidth() / cols;
                int cellW = dpInternal(78);
                int cellH = dpInternal(showLabelsInternal() ? 94 : 78);
                int rowH = cellH + dpInternal(12);
                int col = Math.max(0, Math.min(cols - 1,
                        Math.round((relX + dpInternal(39)) / Math.max(1, slotW) - 0.5f)));
                int row = Math.max(0,
                        Math.round((relY + dpInternal(39)) / Math.max(1, rowH) - 0.5f));
                int px = col * slotW + (slotW - cellW) / 2;
                int py = row * rowH;
                px = Math.max(0, Math.min(px,
                        Math.max(0, homeCanvas.getWidth() - cellW)));
                py = Math.max(0, Math.min(py,
                        Math.max(0, homeCanvas.getHeight() - cellH)));
                saveHomePosition(homePage, e.key,
                        px * 1000f / homeCanvas.getWidth(),
                        py * 1000f / homeCanvas.getHeight());
                refreshHomeViews();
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
    private void showHomeMenuInternal() {
        if (homeMenuOpen || rootView == null) return;
        homeMenuOpen = true;
        updateWallpaperBlur();

        homeMenuOverlay = new FrameLayout(this);
        homeMenuOverlay.setBackgroundColor(Color.argb(64, 0, 0, 0));
        homeMenuOverlay.setAlpha(0f);
        homeMenuOverlay.setOnClickListener(v -> closeHomeMenu());

        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int menuW = Math.min(dpInternal(300), screenW - dpInternal(28));

        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackground(surfaceBg(Color.rgb(34, 40, 44), 24,
                Color.argb(36, 255, 255, 255)));
        menu.setClipToOutline(true);
        menu.setElevation(dpInternal(12));
        menu.setPadding(dpInternal(14), dpInternal(12), dpInternal(14), dpInternal(10));

        // Header: judul + halaman, chip kunci di kanan.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView title = makeText("Beranda", 17, frostedText(), true);
        title.setShadowLayer(0, 0, 0, 0);
        titleBox.addView(title);
        TextView sub = makeText("Halaman " + (homePage + 1)
                + " · " + currentClockStyleName(), 12,
                frostedSub(), false);
        sub.setShadowLayer(0, 0, 0, 0);
        titleBox.addView(sub);
        header.addView(titleBox, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView lockChip = makeText("", 12, frostedText(), true);
        lockChip.setShadowLayer(0, 0, 0, 0);
        lockChip.setGravity(Gravity.CENTER);
        lockChip.setPadding(dpInternal(12), dpInternal(8), dpInternal(12), dpInternal(8));
        lockChip.setMinHeight(dpInternal(44));
        updateLockChip(lockChip);
        lockChip.setContentDescription("Kunci desktop");
        lockChip.setOnClickListener(v -> {
            prefs.edit().putBoolean("lockDesktop", !lockDesktopInternal()).apply();
            updateLockChip(lockChip);
            toast(lockDesktopInternal() ? "Desktop terkunci"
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
            tile.setPadding(dpInternal(4), dpInternal(10), dpInternal(4), dpInternal(8));
            FrostedMonet.Palette tilePalette = materialPalette();
            tile.setBackground(menuRipple(tilePalette != null
                    ? tilePalette.primaryContainer
                    : frostedOn() ? FrostedMonet.withAlpha(frostedText(), 26)
                    : Color.argb(30, 255, 255, 255), 16));
            tile.setContentDescription(tileLabels[i]);
            TextView ic = makeText(tileIcons[i], 20, currentAccentColor(), true);
            ic.setShadowLayer(0, 0, 0, 0);
            ic.setGravity(Gravity.CENTER);
            tile.addView(ic);
            TextView lb = makeText(tileLabels[i], 11, frostedText(), false);
            lb.setShadowLayer(0, 0, 0, 0);
            lb.setGravity(Gravity.CENTER);
            lb.setMaxLines(1);
            LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lbLp.topMargin = dpInternal(4);
            tile.addView(lb, lbLp);
            tile.setOnClickListener(v -> {
                closeHomeMenu();
                handler.postDelayed(() -> homeMenuPick(which), 100);
            });
            LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(
                    0, dpInternal(72), 1f);
            if (i > 0) tileLp.leftMargin = dpInternal(8);
            tiles.addView(tile, tileLp);
        }
        LinearLayout.LayoutParams tilesLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tilesLp.topMargin = dpInternal(10);
        menu.addView(tiles, tilesLp);

        // 4 baris utama.
        String themeShort = iconThemeLabel()
                .replace("Tema ikon: ", "");
        menu.addView(menuRow("◐", "Tampilan",
                themeShort + " · " + currentClockStyleName(), v -> {
                    closeHomeMenu();
                    handler.postDelayed(this::showAppearanceMenu, 100);
                }));
        menu.addView(menuRow("◑", "Aplikasi tersembunyi", null, v -> {
            closeHomeMenu();
            handler.postDelayed(() -> homeMenuPick(5), 100);
        }));
        menu.addView(menuRow("▦",
                "Halaman " + (homePage + 1) + " dari "
                        + homePagesInternal()
                        + (homePage < homePagesInternal() - 1
                                ? " · berikutnya" : " · ke pertama"),
                null, v -> {
                    closeHomeMenu();
                    handler.postDelayed(() -> homeMenuPick(10), 100);
                }));
        if (homePagesInternal() > 1) {
            menu.addView(menuRow("✕",
                    "Hapus halaman ini"
                            + (pageItemCount(homePage) == 0
                            ? " (kosong)" : ""),
                    null, v -> {
                        closeHomeMenu();
                        handler.postDelayed(() ->
                                confirmDeleteEmptyPage(homePage), 100);
                    }));
        }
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
        int left = Math.round(Math.max(dpInternal(14),
                Math.min(gestureController.downX() - menuW / 2f, screenW - menuW - dpInternal(14))));
        boolean below = gestureController.downY() + menuH + dpInternal(28) < screenH - navInset;
        int top = Math.round(below ? gestureController.downY() + dpInternal(14)
                : Math.max(statusInset + dpInternal(14), gestureController.downY() - menuH - dpInternal(14)));
        // Jepit juga bila menu lebih tinggi dari ruang di atas.
        top = Math.max(statusInset + dpInternal(8),
                Math.min(top, Math.max(statusInset + dpInternal(8),
                        screenH - navInset - menuH - dpInternal(8))));
        FrameLayout.LayoutParams menuLp =
                new FrameLayout.LayoutParams(menuW, menuH);
        menuLp.leftMargin = left;
        menuLp.topMargin = top;
        homeMenuOverlay.addView(menu, menuLp);
        rootView.addView(homeMenuOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        menu.setPivotX(Math.max(0, Math.min(menuW, gestureController.downX() - left)));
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
                .setInterpolator(INTERP_SMOOTH)
                .withEndAction(() -> menu.setLayerType(
                        View.LAYER_TYPE_NONE, null))
                .start();
        if (home != null) {
            home.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            home.animate().cancel();
            home.animate().scaleX(0.975f).scaleY(0.975f).alpha(0.9f)
                    .setDuration(170)
                    .setInterpolator(INTERP_STD)
                    .start();
        }
    }

    private void updateLockChip(TextView chip) {
        boolean locked = lockDesktopInternal();
        chip.setText(locked ? "⚿ Terkunci" : "⚿ Kunci");
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dpInternal(999));
        FrostedMonet.Palette chipPalette = materialPalette();
        bg.setColor(locked ? currentAccentColor()
                : chipPalette != null
                        ? chipPalette.primaryContainer
                        : FrostedMonet.withAlpha(frostedText(), 28));
        chip.setBackground(new RippleDrawable(
                ColorStateList.valueOf(
                        FrostedMonet.withAlpha(frostedText(), 60)),
                bg, null));
        FrostedMonet.Palette lp = frostedPalette();
        chip.setTextColor(locked && lp != null ? lp.onAccent
                : chipPalette != null
                        ? chipPalette.onPrimaryContainer
                        : frostedText());
    }

    private RippleDrawable menuRipple(int color, float radiusDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dpInternal(radiusDp));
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
        row.setPadding(dpInternal(8), 0, dpInternal(8), 0);
        FrostedMonet.Palette rowPalette = materialPalette();
        row.setBackground(menuRipple(rowPalette != null
                ? rowPalette.primaryContainer
                : Color.TRANSPARENT, 999));
        row.setContentDescription(label);
        TextView badge = makeText(icon, 15, currentAccentColor(), true);
        badge.setShadowLayer(0, 0, 0, 0);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        FrostedMonet.Palette badgePalette = materialPalette();
        badgeBg.setColor(badgePalette != null
                ? badgePalette.primaryContainer
                : FrostedMonet.withAlpha(
                        currentAccentColor(), 34));
        badge.setBackground(badgeBg);
        row.addView(badge, new LinearLayout.LayoutParams(dpInternal(34), dpInternal(34)));
        TextView lb = makeText(label, 15, frostedText(), false);
        lb.setShadowLayer(0, 0, 0, 0);
        lb.setMaxLines(1);
        lb.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lbLp.leftMargin = dpInternal(12);
        row.addView(lb, lbLp);
        if (value != null) {
            TextView val = makeText(value, 12,
                    frostedSub(), false);
            val.setShadowLayer(0, 0, 0, 0);
            val.setMaxLines(1);
            val.setEllipsize(android.text.TextUtils.TruncateAt.END);
            val.setGravity(Gravity.END);
            LinearLayout.LayoutParams valLp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            valLp.leftMargin = dpInternal(8);
            row.addView(val, valLp);
        }
        TextView chev = makeText("›", 18, frostedSub(),
                false);
        chev.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams chevLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        chevLp.leftMargin = dpInternal(6);
        row.addView(chev, chevLp);
        row.setOnClickListener(click);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dpInternal(52));
        rowLp.topMargin = dpInternal(6);
        row.setLayoutParams(rowLp);
        return row;
    }

    /** Submenu Tampilan: fungsi lama yang jarang dipakai. */
    private void showAppearanceMenu() {
        String[] items = {iconThemeLabel(),
                "Style jam · " + currentClockStyleName(),
                freeDragLabel(), "Dot notifikasi"};
        String[] icons = {"◐", "◷", "✥", "●"};
        showPrettyMenu("Tampilan", "Tema, jam, dan perilaku beranda",
                items, icons, which -> {
                    if (which == 0) settingsScreens.chooseIconPack();
                    else if (which == 1) settingsScreens.chooseClockStyle();
                    else if (which == 2) setFreeDrag(!freeDrag());
                    else homeMenuPick(7);
                });
    }

    private void closeHomeMenu() {
        if (!homeMenuOpen) return;
        homeMenuOpen = false;
        updateWallpaperBlur();
        final FrameLayout overlay = homeMenuOverlay;
        homeMenuOverlay = null;
        if (home != null) {
            home.animate().cancel();
            home.animate().scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(170)
                    .setInterpolator(INTERP_STD)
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
                    .setInterpolator(INTERP_IN)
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
            case 1: drawerController.openDrawer(false); break;
            case 2: settingsScreens.chooseIconPack(); break;
            case 3: setFreeDrag(!freeDrag()); break;
            case 4: settingsScreens.chooseClockStyle(); break;
            case 5: showHiddenApps(); break;
            case 6: settingsScreens.openSettings(); break;
            case 7:
                startActivity(new Intent(
                        "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                break;
            case 8: showCreateFolderDialog(null, homePage); break;
            case 9: widgetController.showPicker(homePage); break;
            case 10:
                setHomePageInternal(
                        homePage < homePagesInternal() - 1
                                ? homePage + 1 : 0, true);
                break;
        }
    }

    // ---------- Kunci aplikasi tersembunyi (Fase 3.2, v1.62) ----------

    private boolean hiddenLockEnabled() {
        return prefInternal("hiddenLock", false);
    }

    /** Perangkat bisa autentikasi: kunci layar aman (PIN/pola/
     *  sandi) dan/atau biometrik terdaftar. Fallback kredensial
     *  perangkat selalu diizinkan, jadi kunci layar aman saja
     *  sudah cukup walau tanpa sidik jari/wajah. */
    private boolean hiddenLockCapable() {
        try {
            KeyguardManager km = (KeyguardManager)
                    getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && km.isDeviceSecure()) return true;
        } catch (Exception ignored) { }
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                BiometricManager bm = (BiometricManager)
                        getSystemService(Context.BIOMETRIC_SERVICE);
                return bm != null && bm.canAuthenticate(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG
                                | BiometricManager.Authenticators
                                        .DEVICE_CREDENTIAL)
                        == BiometricManager.BIOMETRIC_SUCCESS;
            } catch (Exception ignored) { }
        }
        return false;
    }

    private boolean hiddenSessionValid() {
        return CoreLogic.hiddenLockSessionValid(
                hiddenAuthAtMs, System.currentTimeMillis());
    }

    /** Jalankan aksi sesudah autentikasi. Bila kunci mati atau
     *  sesi 30 detik masih sah, langsung jalan. Bila kunci layar
     *  sudah tidak ada (dihapus pengguna), kunci dimatikan
     *  jujur supaya daftar tidak terkunci selamanya. */
    private void authenticateHidden(Runnable onSuccess, boolean force) {
        if (!force && (!hiddenLockEnabled() || hiddenSessionValid())) {
            onSuccess.run();
            return;
        }
        if (hiddenAuthInFlight) {
            toast("Autentikasi sedang berjalan");
            return;
        }
        if (!hiddenLockCapable()) {
            if (hiddenLockEnabled()) {
                prefs.edit().putBoolean("hiddenLock", false).apply();
                hiddenAuthAtMs = 0L;
                refreshBadgeViews();
                if (settingsScreens.isOpen()
                        && "drawer".equals(settingsScreens.category())) {
                    settingsScreens.showSettingsCategory("drawer");
                }
                toast("Kunci layar/biometrik tidak tersedia, "
                        + "kunci aplikasi tersembunyi dimatikan");
            } else {
                toast("Atur kunci layar atau biometrik dulu "
                        + "di pengaturan sistem");
            }
            if (!force) onSuccess.run();
            return;
        }
        hiddenAuthInFlight = true;
        try {
            BiometricPrompt.Builder builder =
                    new BiometricPrompt.Builder(this)
                            .setTitle("Aplikasi tersembunyi")
                            .setSubtitle("Autentikasi untuk melanjutkan")
                            .setConfirmationRequired(false);
            if (Build.VERSION.SDK_INT >= 30) {
                builder.setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG
                                | BiometricManager.Authenticators
                                        .DEVICE_CREDENTIAL);
            } else {
                builder.setDeviceCredentialAllowed(true);
            }
            builder.build().authenticate(new CancellationSignal(),
                    getMainExecutor(),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override public void onAuthenticationSucceeded(
                                BiometricPrompt.AuthenticationResult result) {
                            hiddenAuthInFlight = false;
                            hiddenAuthAtMs = System.currentTimeMillis();
                            onSuccess.run();
                        }

                        @Override public void onAuthenticationError(
                                int errorCode, CharSequence errString) {
                            hiddenAuthInFlight = false;
                            if (errorCode != BiometricPrompt
                                            .BIOMETRIC_ERROR_USER_CANCELED
                                    && errorCode != BiometricPrompt
                                            .BIOMETRIC_ERROR_CANCELED) {
                                toast("Autentikasi gagal: " + errString);
                            }
                        }
                    });
        } catch (Exception e) {
            hiddenAuthInFlight = false;
            toast("Autentikasi tidak tersedia di perangkat ini");
        }
    }

    /** Toggle Settings > App drawer. Menghidupkan wajib lolos
     *  autentikasi dulu (bukti prompt jalan di ROM ini);
     *  mematikan juga wajib autentikasi/sesi sah supaya kunci
     *  tidak bisa dilepas dari launcher yang sedang terbuka. */
    private void toggleHiddenLockInternal() {
        if (!hiddenLockEnabled()) {
            if (!hiddenLockCapable()) {
                toast("Tidak bisa dikunci: atur kunci layar "
                        + "atau biometrik dulu di pengaturan sistem");
                return;
            }
            authenticateHidden(() -> {
                prefs.edit().putBoolean("hiddenLock", true).apply();
                refreshBadgeViews();
                if (settingsScreens.isOpen()
                        && "drawer".equals(settingsScreens.category())) {
                    settingsScreens.showSettingsCategory("drawer");
                }
                toast("Kunci aplikasi tersembunyi nyala");
            }, true);
        } else {
            authenticateHidden(() -> {
                prefs.edit().putBoolean("hiddenLock", false).apply();
                hiddenAuthAtMs = 0L;
                refreshBadgeViews();
                if (settingsScreens.isOpen()
                        && "drawer".equals(settingsScreens.category())) {
                    settingsScreens.showSettingsCategory("drawer");
                }
                toast("Kunci aplikasi tersembunyi mati");
            }, false);
        }
    }

    private String hiddenLockLabelInternal() {
        if (hiddenLockEnabled()) {
            return "Nyala · biometrik/PIN perangkat, sesi 30 detik";
        }
        return hiddenLockCapable()
                ? "Mati · ketuk untuk mengunci daftar tersembunyi"
                : "Tidak tersedia · atur kunci layar/biometrik dulu";
    }

    /** Kelola aplikasi tersembunyi: centang = sembunyi dari drawer,
     *  beranda, dock, saran, dan pencarian. Bila kunci nyala,
     *  wajib autentikasi (sesi 30 detik) sebelum daftar tampil. */
    private void showHiddenApps() {
        authenticateHidden(this::showHiddenAppsInternal, false);
    }

    private void showHiddenAppsInternal() {
        if (allApps.isEmpty()) {
            toast("Daftar aplikasi belum termuat");
            return;
        }
        // Satu baris per ikon launcher (v1.39): aplikasi dua ikon
        // bisa disembunyikan per ikon.
        List<AppEntry> entries = new ArrayList<>(allApps);
        Collections.sort(entries,
                (a, b) -> a.label.compareToIgnoreCase(b.label));
        Set<String> hidden = csvSetInternal("hidden");
        String[] labels = new String[entries.size()];
        boolean[] checked = new boolean[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            labels[i] = entries.get(i).label;
            checked[i] = hidden.contains(entries.get(i).key);
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Aplikasi tersembunyi (" + hidden.size() + ")")
                .setMultiChoiceItems(labels, checked,
                        (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Simpan", (d, w) -> {
                    Set<String> next = new LinkedHashSet<>();
                    for (int i = 0; i < entries.size(); i++) {
                        if (checked[i]) next.add(entries.get(i).key);
                    }
                    putCsv("hidden", next);
                    drawerController.markFilterDirty();
                    drawerController.applyFilter();
                    refreshHomeViews();
                    if (hiddenLockEnabled()) {
                        hiddenAuthAtMs = System.currentTimeMillis();
                    }
                    toast(next.size() + " aplikasi disembunyikan");
                    if (settingsScreens.isOpen() && "drawer".equals(settingsScreens.category())) {
                        settingsScreens.showSettingsCategory("drawer");
                    }
                })
                .setNegativeButton("Batal", null)
                .setNeutralButton("Tampilkan semua", (d, w) -> {
                    putCsv("hidden", new LinkedHashSet<>());
                    drawerController.markFilterDirty();
                    drawerController.applyFilter();
                    refreshHomeViews();
                    if (hiddenLockEnabled()) {
                        hiddenAuthAtMs = System.currentTimeMillis();
                    }
                    toast("Semua aplikasi ditampilkan");
                })
                .create();
        hiddenDialog = dialog;
        dialog.setOnDismissListener(d -> {
            if (hiddenDialog == dialog) hiddenDialog = null;
            // Sesi 30 detik dihitung dari selesai mengedit,
            // bukan dari prompt, supaya tidak minta berulang.
            if (hiddenLockEnabled() && activityResumed) {
                hiddenAuthAtMs = System.currentTimeMillis();
            }
        });
        dialog.show();
    }




















    @Override public void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override public Activity activity() { return this; }

    @Override public SharedPreferences prefs() { return prefs; }

    @Override public void onBackupRestored() {
        onBackupRestoredInternal(true);
    }

    private void onBackupRestoredInternal(boolean showSettings) {
        cachedFontStyle = -1;
        dockSignature = null;
        badgeSignature = Integer.MIN_VALUE;
        // Restore bisa mengubah toggle kartu lanjutan Statistik.
        invalidateStatsPageIfToggleChanged();
        // Restore bisa mengubah toggle kartu media At a Glance.
        syncGlanceMediaCard();
        applyFrostedMonetCards(true);
        // Restore bisa mengubah kunci/daftar tersembunyi:
        // sesi autentikasi lama tidak berlaku lagi.
        hiddenAuthAtMs = 0L;
        if (hiddenDialog != null) {
            hiddenDialog.dismiss();
            hiddenDialog = null;
        }
        frequentCache = null;
        // Wallpaper hasil restore boleh dicoba lagi segera,
        // jangan tertahan throttle percobaan sebelum restore.
        wallpaperAttemptMs = 0L;
        if (!prefInternal("appBubbles", true)) {
            try { stopService(new Intent(this, BubbleService.class)); }
            catch (Exception ignored) { }
        }
        // Backup lama kunci paket dimigrasi sekarang juga;
        // bila daftar aplikasi belum termuat, loadAppsAsync
        // memigrasi saat daftar tiba.
        migratePageKeys();
        migrateIdentityKeys(allApps);
        pruneOrphanFolderRefs();
        refreshCustomFromPrefs();
        // Shortcut terpin hasil restore: daftarkan lagi ke sistem
        // supaya shortcut dinamis tidak hilang (background).
        shortcutResolveCache.clear();
        shortcutResolveAt = 0L;
        iconExecutor.execute(this::syncAllPinnedShortcuts);
        drawerController.resetTab();
        refreshAmbientColorInternal();
        drawerController.buildDrawerTabs();
        drawerController.buildCategoryBubbles();
        drawerController.markFilterDirty();
        homePage = 0;
        if (folderOpen) closeFolder(false);
        updatePageDotsInternal();
        applyRefreshRateInternal();
        appliedClockStyle = -1;
        applyClockStyle();
        applyGlanceVisibilityInternal();
        applyDockSearchVisibilityInternal();
        updateSurfaceTranslucency();
        appliedBlurRadius = -1;
        updateWallpaperBlur();
        applyIconThemeInternal();
        preloadIconPackAsync();
        refreshGlanceNowInternal();
        maybeRefreshWeather();
        refreshAdapterViews();
        if (showSettings) {
            toast("Layout + pengaturan dipulihkan");
            settingsScreens.showSettingsList();
        }
    }


    // ---------- SettingsScreens.Host ----------
    @Override public BackupManager backupManager() { return backupManager; }
    @Override public ExecutorService iconExecutor() { return iconExecutor; }
    @Override public LruCache<String, Bitmap> iconCache() { return iconCache; }
    @Override public boolean pref(String k, boolean def) { return prefInternal(k, def); }
    @Override public void prettyMenu(String title, String subtitle, String[] items,
                                     String[] icons, SettingsScreens.MenuChoice cb) {
        showPrettyMenu(title, subtitle, items, icons, cb);
    }
    @Override public int cols() { return homeColsInternal(); }
    @Override public int iconDp() { return homeIconDp(); }
    @Override public int drawerCols() { return drawerColumnCount(); }
    @Override public int drawerIconDp() { return drawerIconSizeDp(); }
    @Override public String clockStyleName() { return currentClockStyleName(); }
    @Override public int clockStyle() { return currentClockStyle(); }
    @Override public String[] clockStyleNames() { return CLOCK_STYLE_NAMES; }
    @Override public String wallpaperBlurLabel() { return blurLabel(); }
    @Override public boolean crossBlurEnabled() { return isCrossBlurEnabled(); }
    @Override public String iconPackPkg() { return currentIconPackPkg(); }
    @Override public String iconPackLabel(String pkg) { return labelForIconPack(pkg); }
    @Override public boolean monoIcons() { return monoIconsEnabled(); }
    @Override public String badgeStyleName() { return currentBadgeStyleName(); }
    @Override public int badgeStyle() { return currentBadgeStyle(); }
    @Override public String iconShapeName() { return currentIconShapeName(); }
    @Override public int iconShape() { return currentIconShape(); }
    @Override public int ambientColor() { return ambientColor; }
    @Override public void setAmbientColor(int c) { ambientColor = c; }
    @Override public String gestureActionLabel(String a) { return gestureController.labelForGestureAction(a); }
    @Override public String weatherStatusLabel() { return currentWeatherStatusLabel(); }
    @Override public boolean hasPerm(String perm) { return drawerController.hasPermission(perm); }
    @Override public Set<String> csvSet(String key) { return csvSetInternal(key); }
    @Override public int allAppsSize() { return allApps.size(); }
    @Override public int currentHomePage() { return homePage; }
    @Override public int homePageCount() { return homePagesInternal(); }
    @Override public boolean setHomePageCount(int count) {
        return setHomePageCountInternal(count);
    }
    @Override public int pageItemCountHost(int page) {
        return pageItemCount(page);
    }
    @Override public List<WidgetController.WidgetItem> widgetItems() { return widgetController.loadItems(); }
    @Override public String widgetItemLabel(WidgetController.WidgetItem item) { return widgetController.labelForItem(item); }
    @Override public List<Folder> folders() { return loadFolders(); }
    @Override public void setClockStyle(int style) { applyClockStyleChoice(style); }
    @Override public void applySurfaceTranslucency() { updateSurfaceTranslucency(); }
    @Override public void refreshWallpaperBlur() { updateWallpaperBlur(); }
    @Override public void resetBlurRadius() { appliedBlurRadius = -1; }
    @Override public List<String[]> discoverIconPacks() { return findIconPacks(); }
    @Override public void setIconThemeChoice(boolean mono, String pkg) { applyIconThemeChoice(mono, pkg); }
    @Override public void refreshBadges() { refreshBadgeViews(); }
    @Override public void refreshHome() { refreshHomeViews(); }
    @Override public void refreshAdapters() { refreshAdapterViews(); }
    @Override public void refreshDock() { refreshDockViews(); }
    @Override public void applyIconTheme() { applyIconThemeInternal(); }
    @Override public void applyRefreshRate() { applyRefreshRateInternal(); }
    @Override public void loadAppsAsync() { loadAppsAsyncInternal(); }
    @Override public void refreshAmbientColor() { refreshAmbientColorInternal(); }
    @Override public void buildCategoryBubbles() { drawerController.buildCategoryBubbles(); }
    @Override public void rebuildHomeCanvas() { rebuildHomeCanvasInternal(); }
    @Override public void ensurePageCountCoversData() {
        ensurePageCountCoversDataInternal();
    }
    @Override public void setHomePage(int page, boolean animate) { setHomePageInternal(page, animate); }
    @Override public void createFolderDialog(AppEntry include, int page) { showCreateFolderDialog(include, page); }
    @Override public void updatePageDots() { updatePageDotsInternal(); }
    @Override public void ensureDefaults() { ensureDefaultsInternal(); }
    @Override public void resetHomePage() { homePage = 0; }
    @Override public void deleteAllWidgets() { widgetController.deleteAllWidgets(); }
    @Override public void setSnapAnimate(boolean on) { snapAnimate = on; }
    @Override public void markFilterDirty() { drawerController.markFilterDirty(); }
    @Override public void applyFilter() { drawerController.applyFilter(); }
    @Override public void applyDrawerLayout() { drawerController.applyDrawerLayout(); }
    @Override public void applyGlanceVisibility() { applyGlanceVisibilityInternal(); }
    @Override public void applyDockSearchVisibility() { applyDockSearchVisibilityInternal(); }
    @Override public void tickClock() { tickClockInternal(); }
    @Override public void requestWeatherPerm() { requestWeatherPermission(); }
    @Override public void refreshWeather(boolean force) { refreshWeatherInternal(force); }
    @Override public void refreshGlanceNow() { refreshGlanceNowInternal(); }
    @Override public void requestSearchPerms(boolean contacts) { drawerController.requestSearchPermissions(contacts); }
    @Override public void requestCalendarPerm() { drawerController.requestCalendarPermission(); }
    @Override public void openDrawer(boolean focusSearch) { drawerController.openDrawer(focusSearch); }
    @Override public void showWidgetPicker(int page) { widgetController.showPicker(page); }
    @Override public void showWidgetMenu(WidgetController.WidgetItem item) { widgetController.showMenu(item); }
    @Override public void folderMenu(String folderId) { showFolderMenu(folderId); }
    @Override public void showHidden() { showHiddenApps(); }
    @Override public boolean hiddenLock() { return hiddenLockEnabled(); }
    @Override public String hiddenLockLabel() {
        return hiddenLockLabelInternal();
    }
    @Override public void toggleHiddenLock() {
        toggleHiddenLockInternal();
    }
    // Backup berisi daftar tersembunyi apa adanya dan restore
    // bisa mengubah kunci/daftar: autentikasi digerbang di
    // onActivityResult sesudah file dipilih, sebelum commit
    // (lihat komentar di sana). Picker sendiri tidak membaca
    // atau menulis apa pun.
    @Override public void exportBackup() {
        backupManager.exportSettings();
    }
    @Override public void importBackup() {
        backupManager.importSettings();
    }
    @Override public void showOpeningIntro() { showOpeningIntroInternal(); }
    @Override public void syncPinnedShortcuts() {
        shortcutResolveCache.clear();
        iconExecutor.execute(this::syncAllPinnedShortcuts);
    }

    // WidgetController.Host (Fase 0.2 langkah 3); handler/dp/text/
    // accentColor di bawah juga memenuhi SettingsScreens.Host.
    @Override public Handler handler() { return handler; }
    @Override public SettingsScreens settingsScreens() { return settingsScreens; }
    @Override public int dp(float v) { return dpInternal(v); }
    @Override public TextView text(String s, float sp, int color, boolean bold) {
        return makeText(s, sp, color, bold);
    }
    @Override public GradientDrawable glass(int alpha, float radiusDp) {
        return glassInternal(alpha, radiusDp);
    }
    @Override public boolean lockDesktop() { return lockDesktopInternal(); }
    @Override public void toastLocked() { toastLockedInternal(); }
    @Override public int accentColor() { return currentAccentColor(); }
    @Override public FrameLayout homeCanvas() { return homeCanvas; }
    @Override public FrameLayout rootView() { return rootView; }
    @Override public int homeCols() { return homeColsInternal(); }
    @Override public boolean showLabels() { return showLabelsInternal(); }
    @Override public int iconItemsOnPage(int page) {
        int n = csvSetInternal(pinnedKey(page)).size();
        for (Folder f : loadFolders()) if (f.page == page) n++;
        return n;
    }

    // ---------- Hapus massal / pilih banyak (T.3, v1.66) ----------
    private static final int REQ_BULK_UNINSTALL = 1341;
    private final java.util.ArrayDeque<String> bulkUninstallQueue =
            new java.util.ArrayDeque<>();
    private final List<String> bulkUninstallAttempted =
            new ArrayList<>();
    private int bulkUninstallSystemSkipped = 0;
    private boolean bulkUninstallActive = false;

    /** Entri terpilih yang masih ada, urut pilihan. */
    private List<AppEntry> bulkEntries(Set<String> keys) {
        java.util.Map<String, AppEntry> byKey =
                new java.util.HashMap<>();
        for (AppEntry e : allApps) byKey.put(e.key, e);
        List<AppEntry> out = new ArrayList<>();
        for (String k : keys) {
            AppEntry e = byKey.get(k);
            if (e != null) out.add(e);
        }
        return out;
    }

    @Override public void bulkHide(Set<String> keys) {
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        List<AppEntry> entries = bulkEntries(keys);
        if (entries.isEmpty()) {
            toast("Aplikasi terpilih sudah tidak ada");
            drawerController.exitBulkMode();
            return;
        }
        Set<String> hidden = csvSetInternal("hidden");
        for (AppEntry e : entries) hidden.add(e.key);
        putCsv("hidden", hidden);
        drawerController.exitBulkMode();
        drawerController.markFilterDirty();
        drawerController.applyFilter();
        refreshHomeViews();
        toast(entries.size() + " aplikasi disembunyikan");
    }

    @Override public void bulkAddToFolder(Set<String> keys) {
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        List<AppEntry> entries = bulkEntries(keys);
        if (entries.isEmpty()) {
            toast("Aplikasi terpilih sudah tidak ada");
            drawerController.exitBulkMode();
            return;
        }
        List<Folder> list = loadFolders();
        String[] labels = new String[list.size() + 1];
        for (int i = 0; i < list.size(); i++) {
            Folder f = list.get(i);
            labels[i] = f.name + " · halaman " + (f.page + 1)
                    + " (" + visibleFolderCount(f) + ")";
        }
        labels[list.size()] = "＋ Folder baru…";
        new AlertDialog.Builder(this)
                .setTitle("Tambah " + entries.size()
                        + " aplikasi ke folder")
                .setItems(labels, (d, which) -> {
                    if (which == list.size()) {
                        showCreateFolderDialogBulk(entries);
                        return;
                    }
                    Folder f = list.get(which);
                    int added = 0;
                    for (AppEntry e : entries) {
                        if (!f.pkgs.contains(e.key)) added++;
                    }
                    if (f.pkgs.size() + added > 256) {
                        toast("Folder " + f.name
                                + " tidak muat (maks 256 aplikasi)");
                        return;
                    }
                    for (AppEntry e : entries) f.pkgs.add(e.key);
                    saveFolders(list);
                    drawerController.exitBulkMode();
                    refreshHomeViews();
                    toast(added == 0
                            ? "Semua sudah di folder " + f.name
                            : added + " aplikasi masuk folder "
                                    + f.name);
                })
                .show();
    }

    private void showCreateFolderDialogBulk(List<AppEntry> entries) {
        if (loadFolders().size() >= 64) {
            toast("Folder sudah mencapai batas 64");
            return;
        }
        if (entries.size() > 256) {
            toast("Satu folder maksimal 256 aplikasi");
            return;
        }
        EditText input = new EditText(this);
        input.setHint("Nama folder");
        input.setText("Folder");
        input.setSingleLine(true);
        input.setSelectAllOnFocus(true);
        int pad = dpInternal(20);
        input.setPadding(pad, dpInternal(12), pad, dpInternal(12));
        new AlertDialog.Builder(this)
                .setTitle("Folder baru · halaman " + (homePage + 1))
                .setView(input)
                .setPositiveButton("Buat", (d, w) -> {
                    List<Folder> list = loadFolders();
                    Folder f = new Folder("f" + System.currentTimeMillis(),
                            sanitizeFolderName(
                                    input.getText().toString()),
                            homePage);
                    for (AppEntry e : entries) f.pkgs.add(e.key);
                    list.add(f);
                    saveFolders(list);
                    drawerController.exitBulkMode();
                    refreshHomeViews();
                    toast(entries.size() + " aplikasi masuk folder "
                            + f.name);
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    @Override public void bulkUninstall(Set<String> keys) {
        if (lockDesktopInternal()) { toastLockedInternal(); return; }
        if (bulkUninstallActive) {
            toast("Copot massal sedang berjalan");
            return;
        }
        List<AppEntry> entries = bulkEntries(keys);
        if (entries.isEmpty()) {
            toast("Aplikasi terpilih sudah tidak ada");
            drawerController.exitBulkMode();
            return;
        }
        // Copot per paket: aplikasi multi-ikon satu paket cukup
        // sekali. Aplikasi sistem dan Mora sendiri dilewati.
        List<String> pkgs = new ArrayList<>();
        Set<String> systemPkgs = new HashSet<>();
        java.util.Map<String, String> labelByPkg =
                new java.util.HashMap<>();
        for (AppEntry e : entries) {
            if (!pkgs.contains(e.pkg)) pkgs.add(e.pkg);
            if (e.system) systemPkgs.add(e.pkg);
            labelByPkg.put(e.pkg, e.label);
        }
        List<String> targets = CoreLogic.bulkUninstallTargets(
                pkgs, systemPkgs, getPackageName());
        int systemSkipped = 0;
        for (String pkg : pkgs) {
            if (systemPkgs.contains(pkg)
                    && !pkg.equals(getPackageName())) systemSkipped++;
        }
        if (targets.isEmpty()) {
            toast(systemSkipped > 0
                    ? "Aplikasi sistem tidak bisa dicopot ("
                            + systemSkipped + " dilewati)"
                    : "Tidak ada aplikasi yang bisa dicopot");
            return;
        }
        StringBuilder msg = new StringBuilder();
        msg.append(targets.size())
                .append(" aplikasi akan dicopot bergantian lewat ")
                .append("dialog sistem:\n");
        int shown = Math.min(8, targets.size());
        for (int i = 0; i < shown; i++) {
            msg.append("• ").append(labelByPkg.get(targets.get(i)))
                    .append("\n");
        }
        if (targets.size() > shown) {
            msg.append("• dan ").append(targets.size() - shown)
                    .append(" lainnya\n");
        }
        if (systemSkipped > 0) {
            msg.append(systemSkipped)
                    .append(" aplikasi sistem dilewati karena ")
                    .append("tidak bisa dicopot.");
        }
        final int skipped = systemSkipped;
        new AlertDialog.Builder(this)
                .setTitle("Copot " + targets.size() + " aplikasi?")
                .setMessage(msg.toString().trim())
                .setPositiveButton("Copot", (d, w) -> {
                    drawerController.exitBulkMode();
                    bulkUninstallQueue.clear();
                    bulkUninstallQueue.addAll(targets);
                    bulkUninstallAttempted.clear();
                    bulkUninstallSystemSkipped = skipped;
                    bulkUninstallActive = true;
                    continueBulkUninstall();
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    /** Lanjut antrean copot: satu ACTION_DELETE per aplikasi. */
    private void continueBulkUninstall() {
        String pkg = bulkUninstallQueue.poll();
        if (pkg == null) {
            finishBulkUninstall();
            return;
        }
        bulkUninstallAttempted.add(pkg);
        try {
            startActivityForResult(new Intent(Intent.ACTION_DELETE,
                    Uri.parse("package:" + pkg)), REQ_BULK_UNINSTALL);
        } catch (Exception ex) {
            // Dialog sistem tidak bisa dibuka untuk paket ini:
            // lanjut berikutnya, hasil akhir dihitung dari
            // paket yang benar-benar hilang.
            continueBulkUninstall();
        }
    }

    private void finishBulkUninstall() {
        if (!bulkUninstallActive) return;
        bulkUninstallActive = false;
        int gone = 0;
        for (String pkg : bulkUninstallAttempted) {
            if (!isPackageInstalled(pkg)) gone++;
        }
        int kept = bulkUninstallAttempted.size() - gone;
        StringBuilder sb = new StringBuilder("Copot massal selesai: ");
        sb.append(gone).append(" tercopot");
        if (kept > 0) sb.append(", ").append(kept)
                .append(" tidak tercopot");
        if (bulkUninstallSystemSkipped > 0) {
            sb.append(", ").append(bulkUninstallSystemSkipped)
                    .append(" sistem dilewati");
        }
        toast(sb.toString());
        loadAppsAsyncInternal();
    }

    private boolean isPackageInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    // DrawerController.Host (Fase 0.2 langkah 4); activity/prefs/
    // handler/dp/text/toast/accentColor/drawerCols/drawerIconDp/
    // csvSet/pref/iconExecutor/settingsScreens/tickClock/
    // refreshWallpaperBlur/rebuildHomeCanvas/refreshWeather/
    // refreshGlanceNow di atas juga memenuhi interface ini.
    @Override public List<AppEntry> allApps() { return allApps; }
    @Override public List<AppEntry> filtered() { return filtered; }
    @Override public BaseAdapter createDrawerAdapter(List<AppEntry> items) {
        drawerAdapter = new AppAdapter(items, false, 62);
        return drawerAdapter;
    }
    @Override public void configureDrawerAdapter(int iconSizeDp) {
        if (drawerAdapter != null) drawerAdapter.iconSizeDp = iconSizeDp;
    }
    @Override public LinearLayout homeView() { return home; }
    @Override public boolean isHomeMenuOpen() { return homeMenuOpen; }
    @Override public void rebindDock() { rebindDockInPlace(); }

    // GestureController.Host (Fase 0.2 langkah 5); activity/prefs/
    // handler/dp/pref/toast/settingsScreens/homeView/homeCanvas/
    // currentHomePage/setHomePage/showHidden di atas juga memenuhi
    // interface ini.
    @Override public DrawerController drawerController() { return drawerController; }
    @Override public WidgetController widgetController() { return widgetController; }
    @Override public boolean isIntroOpen() { return introOpen; }
    @Override public boolean isAppMenuOpen() { return appMenuOpen; }
    @Override public boolean isFolderOpen() { return folderOpen; }
    @Override public boolean isDraggingIcon() { return draggingIcon; }
    @Override public void cancelIconDrag() {
        if (dragCancelAction != null) dragCancelAction.run();
    }
    @Override public boolean isStatsOpen() { return statsOpen; }
    @Override public boolean isStatsDragging() { return statsDragging; }
    @Override public boolean statsDragWasOpen() { return statsDragWasOpen; }
    @Override public float statsProgress() { return statsProgressInternal(); }
    @Override public void settleStats(boolean open, float velocity) {
        settleStatsInternal(open, velocity);
    }
    @Override public void beginStatsDrag(float dx) { beginStatsDragInternal(dx); }
    @Override public void dragStatsTo(float dx) { dragStatsToInternal(dx); }
    @Override public void openStats() { openStatsInternal(); }
    @Override public void closeStats() { closeStatsInternal(); }
    @Override public View statsPageView() { return statsPage; }
    @Override public LinearLayout dockRow() { return dockRow; }
    @Override public String folderSwipeTarget(MotionEvent ev) {
        // Hanya gaya cover: swipe-up folder membuka panel, ketuk
        // menjalankan aplikasi pertama. Gaya panel: swipe-up
        // tetap membuka drawer seperti sebelumnya. Folder hanya
        // klaim bila selnya memang teratas di titik sentuh.
        if (folderStyleInternal() != 1 || drawerController.isOpen()
                || statsOpen) return null;
        View child = topHomeCellAt(ev);
        if (child == null) return null;
        Object tag = child.getTag();
        if (tag instanceof String
                && ((String) tag).startsWith("folder:")) {
            return ((String) tag).substring(7);
        }
        return null;
    }
    @Override public void openFolderById(String folderId) {
        openFolder(folderId);
    }
    @Override public LinearLayout webSearchBar() { return webSearchBar; }
    @Override public boolean hitsHomeChrome(MotionEvent ev) {
        // Widget jam/glance/search pill/titik halaman punya klik
        // sendiri: tekan lama di atasnya jangan juga membuka menu
        // beranda (widget jam tekan lama = pengaturan launcher).
        int[] loc = touchLoc;
        for (int ci = 0; ci < 4; ci++) {
            View v = ci == 0 ? clockContainer
                    : ci == 1 ? glanceView
                    : ci == 2 ? homeSearchPill : pageDots;
            if (v == null || v.getVisibility() != View.VISIBLE) {
                continue;
            }
            v.getLocationOnScreen(loc);
            float x = ev.getRawX(), y = ev.getRawY();
            if (x >= loc[0] && x < loc[0] + v.getWidth()
                    && y >= loc[1] && y < loc[1] + v.getHeight()) {
                return true;
            }
        }
        return false;
    }
    @Override public void showHomeMenu() { showHomeMenuInternal(); }
    @Override public boolean superDispatchTouch(MotionEvent ev) {
        return super.dispatchTouchEvent(ev);
    }





    private void applyGlanceVisibilityInternal() {
        lastGlanceMs = 0L;
        if (glanceView != null) {
            glanceView.setVisibility(prefInternal("glanceShow", true) ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * Kartu media At a Glance (N1, v1.84): buat+pasang hanya
     * saat toggle glanceMedia menyala (sesudah glanceView),
     * hancurkan total saat dimatikan (listener dilepas, bitmap
     * dilepas, view dibuang). Dipanggil dari buildUi, toggle
     * Settings, dan restore backup.
     */
    private void syncGlanceMediaCard() {
        if (prefInternal("glanceMedia", false)) {
            if (glanceMediaCard == null && home != null
                    && glanceView != null) {
                glanceMediaCard = new GlanceMediaCard(this);
                glanceMediaCard.attach(home,
                        home.indexOfChild(glanceView) + 1);
            }
            if (glanceMediaCard != null && activityResumed) {
                glanceMediaCard.onResume();
            }
        } else if (glanceMediaCard != null) {
            glanceMediaCard.destroy();
            glanceMediaCard = null;
        }
    }

    // GlanceMediaCard.Host: progres hanya saat beranda terlihat.
    @Override public boolean homeVisible() {
        return !drawerController.isOpen()
                && !settingsScreens.isOpen() && !statsOpen;
    }

    private void applyDockSearchVisibilityInternal() {
        if (webSearchBar != null) {
            webSearchBar.setVisibility(prefInternal("dockSearch", true) ? View.VISIBLE : View.GONE);
        }
    }


    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // Copot massal (T.3): dialog sistem selesai, lanjut
        // aplikasi berikutnya dalam antrean.
        if (requestCode == REQ_BULK_UNINSTALL) {
            continueBulkUninstall();
            return;
        }
        // Bind/configure widget: data sering null walau RESULT_OK,
        // jadi ditangani sebelum guard file backup di bawah.
        if (widgetController.handleActivityResult(requestCode, resultCode)) {
            return;
        }
        if (handleCustomGalleryResult(requestCode, resultCode, data)) {
            return;
        }
        if (handleWallpaperFolderResult(requestCode, resultCode,
                data)) {
            return;
        }
        // Gerbang kunci di titik commit, bukan sebelum picker:
        // picker SAF membuat launcher ke background (sesi gugur
        // di onPause), jadi autentikasi sebelum picker tidak
        // melindungi file yang dipilih sesudahnya. Di sini sesi
        // selalu sudah gugur, prompt tampil sekali sebelum
        // backup ditulis / restore di-commit.
        if ((requestCode == 41 || requestCode == 42)
                && resultCode == RESULT_OK && data != null
                && data.getData() != null && hiddenLockEnabled()) {
            authenticateHidden(() -> backupManager
                    .handleActivityResult(requestCode, resultCode,
                            data), false);
            return;
        }
        backupManager.handleActivityResult(requestCode, resultCode, data);
    }



    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        return gestureController.dispatchTouchEvent(ev);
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

    private void registerPkgReceiver() {
        pkgReceiver = new BroadcastReceiver() {
            public void onReceive(Context c, Intent i) {
                String removed = i.getData() == null ? null
                        : i.getData().getSchemeSpecificPart();
                if (removed != null
                        && Intent.ACTION_PACKAGE_REMOVED.equals(
                                i.getAction())) {
                    synchronized (iconPackLock) {
                        iconPacks.remove(removed);
                    }
                    iconPackFailAt.remove(removed);
                    boolean replacing = i.getBooleanExtra(
                            Intent.EXTRA_REPLACING, false);
                    if (!replacing
                            && removed.equals(currentIconPackPkg())) {
                        prefs.edit().remove("iconPackPkg").apply();
                        toast("Icon pack dicopot, kembali ke tema ikon");
                    }
                }
                if (removed != null) iconPackFailAt.remove(removed);
                iconFailAt.clear();
                iconCache.evictAll();
                shortcutResolveCache.clear();
                shortcutResolveAt = 0L;
                loadAppsAsyncInternal();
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
        // Daftar tersembunyi tidak boleh tetap tampil saat
        // launcher ke background; sesi autentikasi ikut gugur.
        if (hiddenDialog != null) {
            hiddenDialog.dismiss();
            hiddenDialog = null;
        }
        hiddenAuthAtMs = 0L;
        if (gestureController != null) {
            gestureController.cancelLongPress();
        }
        handler.removeCallbacks(tickRunnable);
        handler.removeCallbacks(iconWarmRunnable);
        iconWarmScheduled = false;
        // v1.91: Statistik tidak membaca /proc+sysfs tiap detik
        // saat launcher background/layar mati.
        handler.removeCallbacks(statsRunnable);
        if (perfMeter != null) perfMeter.stop();
        if (glanceMediaCard != null) glanceMediaCard.onPause();
        // Host widget berhenti mendengar update saat launcher tidak
        // terlihat; hidup lagi di onResume.
        widgetController.stopListening();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        activityResumed = true;
        // Animator halaman yang dibatalkan detach/power jangan
        // mengunci swipe/titik/Back halaman selamanya.
        if (pageAnimating) {
            pageAnimating = false;
            pendingHomePage = -1;
            if (homeCanvas != null) {
                homeCanvas.animate().cancel();
                homeCanvas.setAlpha(1f);
                homeCanvas.setTranslationX(0f);
                homeCanvas.setLayerType(View.LAYER_TYPE_NONE, null);
            }
            rebuildHomeCanvasInternal();
        }
        widgetController.startListening();
        syncPerfMeter();
        if (tiltPages != null) tiltPages.sync(true);
        // Kartu media: toggle bisa berubah lewat restore saat
        // background; sync membuat/menghancurkan sesuai pref,
        // lalu listener sesi hidup lagi hanya saat resumed.
        syncGlanceMediaCard();
        // Wallpaper/tema sistem bisa berubah saat background:
        // palet Monet dibaca ulang hanya bila toggle menyala.
        if (frostedOn()) {
            // v3.0: palet dibaca ulang, drawable hanya
            // dibuat ulang bila palet/gaya berubah
            // (frosted/monet selalu, backdrop wallpaper).
            applyFrostedMonetCards(false);
        }
        // Drag yang UP-nya hilang (telepon masuk, power, gesture
        // sistem) jangan mengunci overlay/gesture selamanya.
        if (draggingIcon && dragCancelAction != null) {
            dragCancelAction.run();
        }
        // Sama untuk drag widget: UP hilang (power/telepon masuk)
        // jangan mengunci rebuild canvas selamanya.
        widgetController.onResumeRecover();
        applyRefreshRateInternal();
        updateWallpaperBlur();
        refreshAmbientColorInternal();
        // Wallpaper terjadwal (T.5): cek jatuh tempo hanya saat
        // foreground, tanpa timer/service jalan terus.
        maybeChangeWallpaperOnForeground();
        maybeRefreshWeather();
        tickClockInternal();
        if (statsOpen) {
            handler.removeCallbacks(statsRunnable);
            handler.postDelayed(statsRunnable, 1000);
        }
        if (!allApps.isEmpty() && !drawerController.isOpen()) {
            // v3.7: frame pertama sesudah Home tidak berebut
            // dengan warm ikon/badge/dock/saran. Warm ikon
            // ditunda 250ms dan digabung; badge/dock/saran
            // hanya disentuh bila signature-nya berubah.
            if (!iconWarmScheduled) {
                iconWarmScheduled = true;
                handler.postDelayed(iconWarmRunnable, 250L);
            }
            if (badgeSignatureNow() != badgeSignature) {
                refreshBadgeViews();
            }
            if (prefInternal("dockAuto", true)) {
                refreshDockViewsIfChanged();
                drawerController.refreshSuggestions();
            }
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // Tekan Home mengakhiri mode resize widget dulu.
        if (widgetController != null) widgetController.finishResize();
        if (handlePinShortcutIntent(intent)) return;
        if (introOpen) finishOpeningIntro(true);
        if (appMenuOpen) closeAppMenu();
        if (homeMenuOpen) closeHomeMenu();
        if (folderOpen) closeFolder(false);
        pendingHomePage = -1;
        if (homePage != 0) {
            homePage = 0;
            updatePageDotsInternal();
            rebuildHomeCanvasInternal();
        }
        closeStatsInternal();
        drawerController.closeDrawer();
        // Tekan Home dari drawer/statistik: segarkan jam sekarang,
        // jangan tunggu tick terjadwal (detik Mono bisa basi).
        // Settle async juga tick di finishSettle/finishStatsSettle;
        // aman karena tickClock removeCallbacks dulu.
        tickClockInternal();
    }

    /**
     * v1.48 (Fase 0.4 tahap kedua): targetSdk 36 di Android 16
     * tidak lagi memanggil onBackPressed() dan tidak mengirim
     * KEYCODE_BACK; predictive back aktif secara default. Back
     * ditangani lewat OnBackInvokedCallback platform (API 33+,
     * tanpa AndroidX) yang didaftarkan sekali di onCreate.
     * Callback selalu terdaftar karena launcher tidak pernah
     * keluar lewat Back: di beranda Back memang tidak melakukan
     * apa-apa, sama seperti perilaku lama. Di API < 33 jalur
     * onBackPressed() lama tetap dipakai.
     */
    private void registerBackCallback() {
        if (Build.VERSION.SDK_INT < 33 || backCallback != null) return;
        OnBackInvokedCallback callback = this::handleBack;
        backCallback = callback;
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
    }

    private void unregisterBackCallback() {
        if (Build.VERSION.SDK_INT < 33 || backCallback == null) return;
        try {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                    (OnBackInvokedCallback) backCallback);
        } catch (Exception ignored) { }
        backCallback = null;
    }

    private void handleBack() {
        if (widgetController != null
                && widgetController.finishResize()) {
            // Back mengakhiri mode resize widget, bukan pindah halaman.
        } else if (introOpen) finishOpeningIntro(true);
        else if (folderOpen) closeFolder(true);
        else if (appMenuOpen) closeAppMenu();
        else if (homeMenuOpen) closeHomeMenu();
        else if (settingsScreens.isOpen()) {
            if (settingsScreens.category() != null) settingsScreens.showSettingsList();
            else settingsScreens.closeSettings();
        } else if (statsOpen) closeStatsInternal();
        else if (drawerController.isOpen()
                && drawerController.isBulkMode()) {
            drawerController.exitBulkMode();
        }
        else if (drawerController.isOpen() && drawerController.searchActive()) drawerController.cancelSearch();
        else if (drawerController.isOpen()) drawerController.closeDrawer();
        else if (homePage > 0) setHomePageInternal(homePage - 1, true);
    }

    // Hanya untuk API < 33; di API 33+ callback di atas yang jalan
    // (enableOnBackInvokedCallback=true di manifest).
    @Override public void onBackPressed() {
        handleBack();
    }

    // v1.38: lepas cache ikon saat sistem menekan memori supaya
    // launcher tidak ikut dibunuh di sweet2; ikon dimuat ulang
    // async saat dibutuhkan lagi.
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN
                && glanceMediaCard != null) {
            glanceMediaCard.onTrimMemory();
        }
        // v1.92: jangan buang semua ikon saat aplikasi lain lama
        // di depan. LRU mempertahankan ikon terakhir (saran +
        // halaman pertama drawer), jadi kembali ke launcher tidak
        // menampilkan placeholder Android berderet. 6MB cukup
        // untuk ~50 ikon 168px dan tetap melepas separuh cache.
        if (level >= TRIM_MEMORY_COMPLETE) {
            iconCache.trimToSize(6 * 1024);
        } else if (level >= TRIM_MEMORY_UI_HIDDEN) {
            iconCache.trimToSize(8 * 1024);
        }
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        if (glanceMediaCard != null) glanceMediaCard.onTrimMemory();
        iconCache.trimToSize(3 * 1024);
    }

    @Override protected void onDestroy() {
        if (glanceMediaCard != null) {
            glanceMediaCard.destroy();
            glanceMediaCard = null;
        }
        unregisterBackCallback();
        widgetController.stopListening();
        handler.removeCallbacksAndMessages(null);
        if (pkgReceiver != null) {
            try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) { }
        }
        DotService.listener = null;
        // v1.91: executor jangan bocor thread/lambda Activity
        // lama sesudah recreate.
        iconExecutor.shutdownNow();
        weatherExecutor.shutdownNow();
        wallpaperExecutor.shutdownNow();
        if (drawerController != null) drawerController.destroy();
        super.onDestroy();
    }
}
