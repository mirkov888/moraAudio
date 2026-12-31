package com.mora.launcher;

import android.Manifest;
import android.app.Activity;
import android.content.ContentUris;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Trace;
import android.provider.CalendarContract;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * App drawer + pencarian (Fase 0.2 langkah 4, v1.44). Dipindah
 * utuh dari MainActivity tanpa mengubah perilaku: buildUi drawer,
 * tab kategori + gelembung kategori, baris saran, drag drawer
 * mengikuti jari (settle/progress), dan pencarian (skor pintar,
 * Smart Search hitung/konversi, saran web, kontak/file lokal).
 * State drawer (terbuka/drag/settle, tab aktif, kotak pencarian,
 * token saran/lokal, executor pencarian) milik class ini; akses
 * ke Activity/prefs/daftar aplikasi/sel ikon/refresh permukaan
 * lain lewat interface Host supaya tidak ada referensi melingkar
 * ke state MainActivity. Drag ikon dari drawer ke beranda tetap
 * di MainActivity (domain drag beranda), dipanggil lewat sel
 * yang dibuat Host.makeIconCell/createDrawerAdapter.
 */
final class DrawerController {
    // v2.0: interpolator dipakai ulang, tanpa alokasi
    // per animasi settle drawer.
    private static final PathInterpolator EMPHASIZED =
            new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);

    interface Host {
        Activity activity();
        SharedPreferences prefs();
        Handler handler();
        ExecutorService iconExecutor();
        SettingsScreens settingsScreens();
        int dp(float v);
        boolean pref(String k, boolean def);
        TextView text(String s, float sp, int color, boolean bold);
        void toast(String s);
        int accentColor();
        int drawerCols();
        int drawerIconDp();
        List<MainActivity.AppEntry> allApps();
        List<MainActivity.AppEntry> filtered();
        Set<String> csvSet(String key);
        java.util.Map<String, Integer> launchCounts();
        List<String> frequentKeys(int limit);
        List<MainActivity.AppEntry> entriesFor(Set<String> keys);
        void prefetchDrawerIcons(int first, int visible, int total,
                int direction);
        View makeIconCell(MainActivity.AppEntry e, int sizeDp);
        BaseAdapter createDrawerAdapter(List<MainActivity.AppEntry> items);
        void configureDrawerAdapter(int iconSizeDp);
        void launch(MainActivity.AppEntry e, View from);
        LinearLayout homeView();
        boolean isHomeMenuOpen();
        void refreshWallpaperBlur();
        void rebuildHomeCanvas();
        void rebindDock();
        void tickClock();
        void refreshWeather(boolean force);
        void refreshGlanceNow();
        // T.3 hapus massal: aksi atas kunci terpilih di drawer.
        void bulkHide(Set<String> keys);
        void bulkAddToFolder(Set<String> keys);
        void bulkUninstall(Set<String> keys);
        GradientDrawable surfaceBg(int color, float radiusDp,
                int strokeColor);
        FrostedMonet.Palette frostedPalette();
    }

    private final Host host;
    private float lastDrawerProgress = -1f;
    private LinearLayout drawer, suggestionsRow, drawerHeader;
    private HorizontalScrollView categoryBubblesScroll;
    private LinearLayout categoryBubblesRow;
    private LinearLayout webSuggestBox;
    private LinearLayout localSearchBox;
    private LinearLayout historyBox;
    private int localSearchToken = 0;
    private final Runnable localSearchRunnable = this::fetchLocalSearch;
    void destroy() {
        host.handler().removeCallbacks(filterRunnable);
        searchExecutor.shutdownNow();
    }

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
    private GridView drawerGrid;
    private EditText searchBox;
    private BaseAdapter drawerAdapter;
    private boolean drawerOpen = false;
    private boolean filterDirty = true;
    // v1.96: filter aplikasi digabung 56ms selama mengetik;
    // applyFilter penuh per ketikan berebut frame dengan IME.
    private final Runnable filterRunnable = () -> applyFilter();
    private int lastFirstVisible = 0;
    private boolean searchWasEmpty = true;
    private boolean drawerDragging = false;
    private boolean drawerDragWasOpen = false;
    private boolean drawerSettling = false;
    private int drawerAnimGen = 0;
    private float dragStartDy = 0f;
    private float dragBaseTranslation = 0f;
    private boolean drawerDirty = true;
    private GradientDrawable drawerBgRef, drawerHeaderBgRef;
    // Scrubber huruf drawer (Fase 1.1, v1.49): index huruf pertama
    // dihitung sekali tiap daftar berubah (applyFilter), bukan
    // per sentuhan/frame.
    private ScrubberView scrubber;
    private TextView scrubberBubble;
    private GradientDrawable scrubberBubbleBg;
    private final int[] scrubberFirst = new int[27];
    private boolean scrubberActive = false;
    private boolean scrubberEnded = false;
    // T.3 hapus massal (v1.66): mode pilih banyak di drawer.
    // Pilihan per kunci identitas aplikasi, hanya selama drawer
    // terbuka; keluar mode/Back/tutup drawer membersihkannya.
    private String suggestionsSignature = null;
    private boolean bulkMode = false;
    private final LinkedHashSet<String> bulkSelected =
            new LinkedHashSet<>();
    private LinearLayout bulkBar;
    private TextView bulkCountLabel;
    private TextView bulkCopotBtn, bulkHideBtn, bulkFolderBtn;

    DrawerController(Host host) {
        this.host = host;
    }

    boolean isOpen() { return drawerOpen; }
    boolean isDragging() { return drawerDragging; }
    boolean isSettling() { return drawerSettling; }
    /** Jari sedang di scrubber: gestur drawer jangan ikut campur. */
    boolean isScrubberActive() { return scrubberActive; }
    boolean dragWasOpen() { return drawerDragWasOpen; }
    LinearLayout drawerView() { return drawer; }
    LinearLayout suggestionsRow() { return suggestionsRow; }
    GridView grid() { return drawerGrid; }
    GradientDrawable drawerBackground() { return drawerBgRef; }

    /** v2.1: search pill drawer solid abu gelap seperti
     *  drawer lama (screenshot kanan user), tanpa border
     *  frosted mencolok, apa pun keadaan Glass frosted
     *  Monet. Frosted permukaan lain tetap jalan. */
    /** v2.1: permukaan di dalam drawer solid seperti
     *  drawer lama, tidak ikut frosted Monet. */
    private GradientDrawable solidBg(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(host.dp(radiusDp));
        return g;
    }

    private GradientDrawable solidSearchBg() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.rgb(43, 47, 49));
        g.setCornerRadius(host.dp(999));
        return g;
    }

    void refreshFrosted() {
        if (searchBox != null) {
            searchBox.setBackground(solidSearchBg());
        }
    }
    GradientDrawable drawerHeaderBackground() { return drawerHeaderBgRef; }
    void markDirty() { drawerDirty = true; }
    void resetTab() { drawerTab = 0; }
    void hideWebSuggestions() {
        if (webSuggestBox != null) webSuggestBox.setVisibility(View.GONE);
    }
    void markFilterDirty() { filterDirty = true; }
    void notifyAdapter() {
        if (drawerAdapter != null) drawerAdapter.notifyDataSetChanged();
    }

    // ---------- Hapus massal / pilih banyak (T.3, v1.66) ----------
    boolean isBulkMode() { return bulkMode; }
    boolean isBulkSelected(String key) {
        return bulkMode && bulkSelected.contains(key);
    }

    private TextView bulkActionButton(String label, boolean danger) {
        TextView b = host.text(label, 13, Color.WHITE, true);
        b.setShadowLayer(0, 0, 0, 0);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(host.dp(44));
        b.setPadding(host.dp(12), host.dp(8), host.dp(12), host.dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(host.dp(999));
        bg.setColor(danger ? Color.rgb(176, 62, 52)
                : Color.argb(56, 255, 255, 255));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = host.dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    /** Masuk mode pilih banyak dari tekan lama aplikasi (v1.69):
     *  aplikasi itu langsung tertandai. Tombol permanen di drawer
     *  dihapus atas permintaan user. */
    void enterBulkMode(MainActivity.AppEntry initial) {
        bulkMode = true;
        bulkSelected.clear();
        if (initial != null) bulkSelected.add(initial.key);
        hideKeyboard();
        // Baris hasil lokal/web bisa meluncurkan aplikasi lain:
        // sembunyikan selama menandai, grid tetap bisa dicari.
        if (localSearchBox != null) {
            localSearchBox.setVisibility(View.GONE);
        }
        if (webSuggestBox != null) {
            webSuggestBox.setVisibility(View.GONE);
        }
        if (historyBox != null) {
            historyBox.setVisibility(View.GONE);
        }
        updateBulkBar();
        notifyAdapter();
        refreshSuggestions();
        host.toast("Ketuk ikon untuk menandai, Back untuk keluar");
    }

    /** Keluar mode pilih banyak: pilihan dibersihkan. */
    void exitBulkMode() {
        if (!bulkMode && bulkSelected.isEmpty()) {
            if (bulkBar != null) bulkBar.setVisibility(View.GONE);
            return;
        }
        bulkMode = false;
        bulkSelected.clear();
        updateBulkBar();
        notifyAdapter();
        refreshSuggestions();
        // Pulihkan baris hasil pencarian yang disembunyikan.
        filterDirty = true;
        applyFilter();
    }

    /** Ketuk ikon saat mode pilih banyak: tandai / lepas tanda.
     *  Entry dibaca pemanggil dari sel recycle saat sentuh. */
    void toggleBulkSelection(MainActivity.AppEntry e) {
        if (!bulkMode || e == null) return;
        if (!bulkSelected.remove(e.key)) bulkSelected.add(e.key);
        updateBulkBar();
        notifyAdapter();
        refreshSuggestions();
    }

    private void updateBulkBar() {
        if (bulkBar == null) return;
        bulkBar.setVisibility(bulkMode ? View.VISIBLE : View.GONE);
        if (bulkCountLabel != null) {
            bulkCountLabel.setText(bulkSelected.size() + " dipilih");
        }
        float alpha = bulkSelected.isEmpty() ? 0.45f : 1f;
        if (bulkCopotBtn != null) bulkCopotBtn.setAlpha(alpha);
        if (bulkHideBtn != null) bulkHideBtn.setAlpha(alpha);
        if (bulkFolderBtn != null) bulkFolderBtn.setAlpha(alpha);
    }

    private void bulkAction(int which) {
        if (!bulkMode) return;
        if (bulkSelected.isEmpty()) {
            host.toast("Pilih aplikasi dulu");
            return;
        }
        // Salinan: aksi boleh keluar mode/mengubah pilihan.
        Set<String> keys = new LinkedHashSet<>(bulkSelected);
        if (which == 0) host.bulkUninstall(keys);
        else if (which == 1) host.bulkHide(keys);
        else host.bulkAddToFolder(keys);
    }

    /** Pilihan aplikasi yang sudah dicopot/dihapus dari daftar
     *  dibuang supaya jumlah di bar tidak basi. */
    private void pruneBulkSelection() {
        if (!bulkMode || bulkSelected.isEmpty()) return;
        Set<String> present = new HashSet<>();
        for (MainActivity.AppEntry e : host.allApps()) {
            present.add(e.key);
        }
        if (bulkSelected.retainAll(present)) updateBulkBar();
    }

    private void buildBulkBar() {
        bulkBar = new LinearLayout(host.activity());
        bulkBar.setOrientation(LinearLayout.HORIZONTAL);
        bulkBar.setGravity(Gravity.CENTER_VERTICAL);
        bulkBar.setPadding(host.dp(6), host.dp(8), host.dp(6), 0);
        bulkBar.setVisibility(View.GONE);
        bulkCountLabel = host.text("0 dipilih", 14, Color.WHITE, true);
        bulkCountLabel.setShadowLayer(0, 0, 0, 0);
        bulkBar.addView(bulkCountLabel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bulkCopotBtn = bulkActionButton("Copot", true);
        bulkCopotBtn.setOnClickListener(v -> bulkAction(0));
        bulkBar.addView(bulkCopotBtn);
        bulkHideBtn = bulkActionButton("Sembunyikan", false);
        bulkHideBtn.setOnClickListener(v -> bulkAction(1));
        bulkBar.addView(bulkHideBtn);
        bulkFolderBtn = bulkActionButton("Folder", false);
        bulkFolderBtn.setOnClickListener(v -> bulkAction(2));
        bulkBar.addView(bulkFolderBtn);
        TextView bulkExitBtn = bulkActionButton("\u2715", false);
        bulkExitBtn.setContentDescription("Keluar mode pilih banyak");
        bulkExitBtn.setOnClickListener(v -> exitBulkMode());
        bulkBar.addView(bulkExitBtn);
        drawer.addView(bulkBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    void attachCategoryBubbles(LinearLayout parent) {
        // Gelembung kategori ala Smart Launcher (opsional, default
        // mati): ketuk membuka drawer langsung di tab kategori itu.
        categoryBubblesScroll = new HorizontalScrollView(host.activity());
        categoryBubblesScroll.setHorizontalScrollBarEnabled(false);
        categoryBubblesScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        categoryBubblesRow = new LinearLayout(host.activity());
        categoryBubblesRow.setOrientation(LinearLayout.HORIZONTAL);
        categoryBubblesRow.setGravity(Gravity.CENTER);
        categoryBubblesRow.setPadding(host.dp(2), host.dp(4), host.dp(2), host.dp(2));
        categoryBubblesScroll.addView(categoryBubblesRow);
        parent.addView(categoryBubblesScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    void attachDrawer(FrameLayout root) {
        drawer = new LinearLayout(host.activity());
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setPadding(host.dp(14), host.dp(10), host.dp(14), host.dp(36));
        GradientDrawable drawerBg = new GradientDrawable();
        drawerBgRef = drawerBg;
        // v2.1: latar drawer hijau gelap teal tema lama
        // default lagi (screenshot kanan user); hitam
        // pekat hanya bila toggle sengaja dinyalakan.
        drawerBg.setColor(host.pref("drawerBlackBg", true)
                ? Color.BLACK : Color.rgb(19, 47, 53));
        drawerBg.setCornerRadii(new float[]{host.dp(28), host.dp(28), host.dp(28), host.dp(28), 0, 0, 0, 0});
        drawer.setBackground(drawerBg);
        drawer.setVisibility(View.GONE);

        View handle = new View(host.activity());
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(Color.argb(220, 255, 255, 255));
        handleBg.setCornerRadius(host.dp(3));
        handle.setBackground(handleBg);
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(host.dp(38), host.dp(4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = host.dp(10);
        drawer.addView(handle, handleLp);

        FrameLayout searchWrap = new FrameLayout(host.activity());
        searchBox = new EditText(host.activity());
        searchBox.setHint("Search web and more");
        // v2.3 sedikit lebih kecil dari 64dp: pill 56dp,
        // teks 17sp, target sentuh tetap di atas 44dp.
        searchBox.setTextSize(17);
        searchBox.setMinHeight(host.dp(56));
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setTextColor(Color.WHITE);
        searchBox.setHintTextColor(Color.argb(160, 255, 255, 255));
        searchBox.setBackground(solidSearchBg());
        searchBox.setPadding(host.dp(54), host.dp(10), host.dp(20), host.dp(10));
        searchBox.setSingleLine(true);
        searchBox.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        searchBox.setImeOptions(EditorInfo.IME_ACTION_SEARCH
                | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        searchBox.setSelectAllOnFocus(true);
        searchBox.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                filterDirty = true;
                host.handler().removeCallbacks(filterRunnable);
                // Hapus sampai kosong langsung terasa; mengetik
                // digabung supaya skor/sort tidak per ketikan.
                if (s == null || s.length() == 0) applyFilter();
                else host.handler().postDelayed(filterRunnable, 56);
            }
            public void afterTextChanged(Editable s) { }
        });
        // N5: riwayat tampil saat kolom pencarian aktif+kosong.
        searchBox.setOnFocusChangeListener(
                (v, hasFocus) -> updateSearchHistory());
        searchBox.setOnEditorActionListener((v, actionId, event) -> {
            // Mode pilih banyak: Enter tidak meluncurkan aplikasi.
            if (bulkMode) return true;
            String q = searchBox.getText().toString().trim();
            host.handler().removeCallbacks(filterRunnable);
            if (filterDirty) applyFilter();
            if (!host.filtered().isEmpty()) host.launch(host.filtered().get(0), v);
            else if (!q.isEmpty()) openWebQuery(q);
            return true;
        });
        searchWrap.addView(searchBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(56)));
        ImageView searchIcon = new ImageView(host.activity());
        searchIcon.setImageResource(android.R.drawable.ic_menu_search);
        searchIcon.setColorFilter(Color.rgb(143, 216, 232));
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(host.dp(24), host.dp(24));
        iconLp.gravity = Gravity.CENTER_VERTICAL | Gravity.START;
        iconLp.leftMargin = host.dp(20);
        searchWrap.addView(searchIcon, iconLp);
        drawer.addView(searchWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // v1.78 virtualisasi drawer: GridView sendiri yang scroll
        // setinggi viewport (AbsListView recycle ~28 sel, bukan
        // ScrollView full-height ~110 sel). v1.80: header (tab/
        // saran/All apps/hasil pencarian) overlay di atas grid
        // dan ikut bergeser naik mengikuti scroll grid, seperti
        // perilaku lama: ikon terpotong di bawah search bar,
        // bukan di bawah All apps. Grid diberi padding atas
        // setinggi header supaya baris pertama tidak tertimpa.
        LinearLayout drawerContent = new LinearLayout(host.activity());
        drawerHeader = drawerContent;
        drawerContent.setOrientation(LinearLayout.VERTICAL);
        drawerContent.setPadding(0, host.dp(18), 0, host.dp(4));
        drawerHeaderBgRef = new GradientDrawable();
        drawerHeaderBgRef.setColor(host.pref("drawerBlackBg", true)
                ? Color.BLACK : Color.rgb(19, 47, 53));
        drawerContent.setBackground(drawerHeaderBgRef);
        drawerContent.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, orr, ob) -> {
                    int h = b - t;
                    if (drawerGrid != null && h > 0
                            && drawerGrid.getPaddingTop() != h) {
                        drawerGrid.setPadding(0, h, 0, host.dp(28));
                    }
                });

        // v1.35: tab kategori drawer ala Nova (Semua/Sering/Sosial/
        // Media/Game/Sistem/Lainnya), chip bisa digeser horizontal.
        drawerTabsScroll = new HorizontalScrollView(host.activity());
        drawerTabsScroll.setHorizontalScrollBarEnabled(false);
        drawerTabsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        drawerTabsRow = new LinearLayout(host.activity());
        drawerTabsRow.setOrientation(LinearLayout.HORIZONTAL);
        drawerTabsRow.setPadding(host.dp(2), host.dp(2), host.dp(2), host.dp(6));
        drawerTabsScroll.addView(drawerTabsRow);
        drawerContent.addView(drawerTabsScroll,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        buildDrawerTabs();

        suggestionsRow = new LinearLayout(host.activity());
        suggestionsRow.setOrientation(LinearLayout.HORIZONTAL);
        suggestionsRow.setGravity(Gravity.CENTER);
        drawerContent.addView(suggestionsRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // N5 (v1.89): riwayat pencarian lokal, default mati.
        // Kotak GONE; toggle mati = tidak pernah diisi.
        historyBox = new LinearLayout(host.activity());
        historyBox.setOrientation(LinearLayout.VERTICAL);
        historyBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams histLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        histLp.topMargin = host.dp(10);
        drawerContent.addView(historyBox, histLp);

        // Baris "All apps" saja di tengah (v1.69): Pilih banyak
        // tidak lagi tampil permanen, masuknya lewat tekan lama
        // suatu aplikasi > Pilih banyak.
        allAppsLabel = host.text("All apps", 15, Color.WHITE, false);
        allAppsLabel.setShadowLayer(0, 0, 0, 0);
        allAppsLabel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams allRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        allRowLp.topMargin = host.dp(10);
        allRowLp.bottomMargin = host.dp(4);
        drawerContent.addView(allAppsLabel, allRowLp);

        emptySearchLabel = host.text("", 15, Color.argb(210, 220, 240, 242), false);
        emptySearchLabel.setShadowLayer(0, 0, 0, 0);
        emptySearchLabel.setGravity(Gravity.CENTER);
        emptySearchLabel.setVisibility(View.GONE);
        LinearLayout.LayoutParams emptyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        emptyLp.topMargin = host.dp(18);
        emptyLp.bottomMargin = host.dp(6);
        drawerContent.addView(emptySearchLabel, emptyLp);

        localSearchBox = new LinearLayout(host.activity());
        localSearchBox.setOrientation(LinearLayout.VERTICAL);
        localSearchBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams lsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lsLp.topMargin = host.dp(6);
        drawerContent.addView(localSearchBox, lsLp);

        webSuggestBox = new LinearLayout(host.activity());
        webSuggestBox.setOrientation(LinearLayout.VERTICAL);
        webSuggestBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams wsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wsLp.topMargin = host.dp(6);
        drawerContent.addView(webSuggestBox, wsLp);

        drawerGrid = new GridView(host.activity());
        drawerGrid.setNumColumns(4);
        drawerGrid.setVerticalSpacing(host.dp(26));
        drawerGrid.setHorizontalSpacing(host.dp(4));
        drawerGrid.setSelector(android.R.color.transparent);
        drawerGrid.setFastScrollEnabled(false);
        drawerGrid.setVerticalScrollBarEnabled(false);
        drawerGrid.setHorizontalScrollBarEnabled(false);
        drawerGrid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // v3.0: hardware acceleration sudah menggambar grid;
        // scrolling cache bitmap lama hanya menambah memori
        // dan kerja salin saat fling 120Hz.
        drawerGrid.setScrollingCacheEnabled(false);
        drawerGrid.setNestedScrollingEnabled(false);
        drawerGrid.setClipToPadding(false);
        // Perkiraan awal tinggi header; listener layout header
        // menyetelnya persis sesudah terukur.
        drawerGrid.setPadding(0, host.dp(host.pref("drawerTabs", true)
                ? 196 : 144), 0, host.dp(28));
        drawerAdapter = host.createDrawerAdapter(host.filtered());
        drawerGrid.setAdapter(drawerAdapter);
        drawerGrid.setOnScrollListener(
                new android.widget.AbsListView.OnScrollListener() {
                    public void onScrollStateChanged(
                            android.widget.AbsListView view, int state) { }
                    public void onScroll(android.widget.AbsListView view,
                            int firstVisible, int visible, int total) {
                        syncDrawerHeader(firstVisible);
                        // v1.96: ikon dua baris berikutnya dimuat
                        // sebelum selnya masuk layar, placeholder
                        // saat scroll cepat berkurang.
                        if (firstVisible != lastFirstVisible) {
                            int dir = firstVisible > lastFirstVisible
                                    ? 1 : -1;
                            lastFirstVisible = firstVisible;
                            host.prefetchDrawerIcons(firstVisible,
                                    visible, total, dir);
                        }
                    }
                });
        // Grid + scrubber overlay dalam satu FrameLayout setinggi
        // sisa layar; scrubber menumpang tepi grid.
        FrameLayout scrollWrap = new FrameLayout(host.activity());
        scrollWrap.addView(drawerGrid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams headerLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        headerLp.gravity = Gravity.TOP;
        scrollWrap.addView(drawerContent, headerLp);
        scrubber = new ScrubberView();
        scrubber.setVisibility(View.GONE);
        FrameLayout.LayoutParams scrubLp = new FrameLayout.LayoutParams(
                host.dp(28), ViewGroup.LayoutParams.MATCH_PARENT);
        scrubLp.gravity = Gravity.RIGHT | Gravity.CENTER_VERTICAL;
        scrubLp.topMargin = host.dp(6);
        scrubLp.bottomMargin = host.dp(6);
        scrollWrap.addView(scrubber, scrubLp);
        scrubberBubble = host.text("", 34, Color.WHITE, true);
        scrubberBubble.setShadowLayer(0, 0, 0, 0);
        scrubberBubble.setGravity(Gravity.CENTER);
        scrubberBubbleBg = new GradientDrawable();
        scrubberBubbleBg.setShape(GradientDrawable.OVAL);
        scrubberBubbleBg.setColor(host.accentColor());
        scrubberBubble.setBackground(scrubberBubbleBg);
        scrubberBubble.setVisibility(View.GONE);
        FrameLayout.LayoutParams bubbleLp = new FrameLayout.LayoutParams(
                host.dp(76), host.dp(76));
        bubbleLp.gravity = Gravity.CENTER;
        scrollWrap.addView(scrubberBubble, bubbleLp);
        drawer.addView(scrollWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        buildBulkBar();

        root.addView(drawer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ---------- Pencarian pintar ----------
    private String normalizeSearch(String s) {
        String nativeNorm = NativeCore.normalize(s);
        if (nativeNorm != null) return nativeNorm;
        return CoreLogic.normalizeSearchFallback(s);
    }

    private int searchScore(MainActivity.AppEntry e, String q,
                            java.util.Map<String, Integer> counts,
                            Set<String> pinned, Set<String> dock) {
        // Nama custom dicari, nama asli tetap bisa dicari (v1.51):
        // skor tertinggi dari keduanya.
        int score = searchScoreLabel(e.label, e, q, counts, pinned, dock);
        if (e.origLabel != null && !e.origLabel.equals(e.label)) {
            score = Math.max(score,
                    searchScoreLabel(e.origLabel, e, q, counts, pinned, dock));
        }
        return score;
    }

    private int searchScoreLabel(String label, MainActivity.AppEntry e,
                            String q,
                            java.util.Map<String, Integer> counts,
                            Set<String> pinned, Set<String> dock) {
        int nativeScore = NativeCore.searchScore(label, e.pkg, q,
                counts.getOrDefault(e.key, 0),
                pinned.contains(e.key), dock.contains(e.key));
        boolean typo = host.pref("searchTypo", false);
        if (nativeScore != Integer.MIN_VALUE) {
            // v3.3: typo hanya jalur cadangan saat skor biasa
            // tidak cocok; mati = perilaku lama persis.
            if (nativeScore >= 0 || !typo) return nativeScore;
            return CoreLogic.searchScoreFallback(label, e.pkg, e.key, q,
                    counts, pinned, dock, true);
        }
        return CoreLogic.searchScoreFallback(label, e.pkg, e.key, q,
                counts, pinned, dock, typo);
    }

    private static Set<String> hiddenPkgs(Set<String> hiddenKeys) {
        Set<String> out = new HashSet<>();
        for (String k : hiddenKeys) {
            int slash = k.indexOf('/');
            out.add(slash > 0 ? k.substring(0, slash) : k);
        }
        return out;
    }

    /** Baris saran drawer: aplikasi tersering dulu, lalu pin/dock. */
    void refreshSuggestions() {
        if (suggestionsRow == null) return;
        Set<String> hidden = host.csvSet("hidden");
        List<MainActivity.AppEntry> picks = new ArrayList<>();
        Set<String> used = new HashSet<>();
        List<MainActivity.AppEntry> pool = new ArrayList<>();
        // N4: mode sesuai jam (default mati) mendahulukan skor
        // blok waktu; mati = urutan lama persis (tersering dulu).
        if (host.pref("predictByHour", false)) {
            if (host.pref("usageInsight", false)) {
                UsagePredictor.ensureUsageCache(host.activity(),
                        hiddenPkgs(hidden), null);
            }
            pool.addAll(host.entriesFor(new LinkedHashSet<>(
                    UsagePredictor.rankedKeys(host.prefs(),
                            host.launchCounts(), hidden,
                            System.currentTimeMillis(), 8))));
        }
        pool.addAll(host.entriesFor(
                new LinkedHashSet<>(host.frequentKeys(8))));
        for (int pg = 0; pg < 8; pg++) {
            pool.addAll(host.entriesFor(
                    host.csvSet(CoreLogic.pinnedKeyForPage(pg))));
        }
        pool.addAll(host.entriesFor(host.csvSet("dock")));
        pool.addAll(host.allApps());
        for (MainActivity.AppEntry e : pool) {
            if (hidden.contains(e.key) || !used.add(e.key)) continue;
            picks.add(e);
            if (picks.size() >= 4) break;
        }
        // v3.7: baris saran tidak dibuat ulang bila pilihan,
        // badge, pilihan bulk, dan ukuran ikon sama. Ini jalur
        // onResume/refreshHome yang dulu selalu removeAllViews.
        StringBuilder sig = new StringBuilder();
        for (MainActivity.AppEntry e : picks) {
            sig.append(e.key).append(',');
        }
        sig.append('|').append(DotService.version())
                .append('|').append(host.drawerIconDp())
                .append('|').append(bulkMode)
                .append('|').append(bulkSelected);
        String nextSig = sig.toString();
        if (nextSig.equals(suggestionsSignature)
                && suggestionsRow.getChildCount() == picks.size()) {
            return;
        }
        suggestionsSignature = nextSig;
        suggestionsRow.removeAllViews();
        for (MainActivity.AppEntry e : picks) {
            suggestionsRow.addView(host.makeIconCell(e, host.drawerIconDp()),
                    new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
    }

    void applyFilter() {
        host.handler().removeCallbacks(filterRunnable);
        Trace.beginSection("Mora applyFilter");
        try {
            applyFilterTraced();
        } finally {
            Trace.endSection();
        }
    }

    private void applyFilterTraced() {
        if (!filterDirty && drawerAdapter != null) return;
        filterDirty = false;
        pruneBulkSelection();
        String q = normalizeSearch(searchBox == null ? ""
                : searchBox.getText().toString());
        Set<String> hidden = host.csvSet("hidden");
        host.filtered().clear();
        if (q.isEmpty()) {
            int tab = host.pref("drawerTabs", true) ? drawerTab : 0;
            java.util.Map<String, Integer> counts = host.launchCounts();
            for (MainActivity.AppEntry e : host.allApps()) {
                if (hidden.contains(e.key)) continue;
                if (tab == 1) {
                    if (counts.getOrDefault(e.key, 0) > 0) host.filtered().add(e);
                } else if (tab == 0 || drawerCategory(e) == tab) {
                    host.filtered().add(e);
                }
            }
            if (tab >= 1) {
                // Urutan pintar ala Smart Launcher: yang sering
                // dipakai naik dulu di dalam kategori.
                Collections.sort(host.filtered(), (a, b) -> {
                    int byCount = counts.getOrDefault(b.key, 0)
                            - counts.getOrDefault(a.key, 0);
                    return byCount != 0 ? byCount
                            : a.label.compareToIgnoreCase(b.label);
                });
            }
        } else if (host.pref("smartSearch", true)) {
            // Pencarian pintar: awalan kata, inisial, fuzzy subsequence,
            // alias (wa/ig/tt/yt), lalu aplikasi tersering/pin naik.
            java.util.Map<String, Integer> counts = host.launchCounts();
            Set<String> pinned = new java.util.HashSet<>();
            for (int pg = 0; pg < 8; pg++) {
                pinned.addAll(host.csvSet(
                        CoreLogic.pinnedKeyForPage(pg)));
            }
            Set<String> dock = host.csvSet("dock");
            List<MainActivity.AppEntry> scored = new ArrayList<>();
            for (MainActivity.AppEntry e : host.allApps()) {
                if (hidden.contains(e.key)) continue;
                int score = searchScore(e, q, counts, pinned, dock);
                if (score >= 0) {
                    // v1.77: skor di entri, tanpa HashMap+boxing
                    // per ketikan pencarian.
                    e.searchScoreTmp = score;
                    scored.add(e);
                }
            }
            Collections.sort(scored, (a, b) -> {
                int byScore = b.searchScoreTmp - a.searchScoreTmp;
                return byScore != 0 ? byScore
                        : a.label.compareToIgnoreCase(b.label);
            });
            host.filtered().addAll(scored);
        } else {
            for (MainActivity.AppEntry e : host.allApps()) {
                if (hidden.contains(e.key)) continue;
                // v1.77: normalisasi di-cache per entri (label
                // bisa diganti user, jadi kunci cache = label).
                if (e.normLabel == null
                        || !e.label.equals(e.normLabelSrc)) {
                    e.normLabelSrc = e.label;
                    e.normLabel = normalizeSearch(e.label);
                }
                if (e.normOrig == null) {
                    e.normOrig = normalizeSearch(e.origLabel);
                }
                if (e.normPkg == null) {
                    e.normPkg = normalizeSearch(e.pkg);
                }
                if (e.normLabel.contains(q)
                        || e.normOrig.contains(q)
                        || e.normPkg.contains(q)) host.filtered().add(e);
            }
        }
        if (drawerAdapter != null) drawerAdapter.notifyDataSetChanged();
        // v1.81: search mulai terisi = balik ke atas, header
        // utuh lagi (sebelumnya grid tertinggal di posisi
        // scroll lama, hasil pencarian terpotong header).
        boolean searchingNow = !q.isEmpty();
        // v1.82: hasil kosong juga reset header. Tanpa ini
        // header yang sudah INVISIBLE karena scroll tetap
        // hilang, label kosong + Cari di web ikut lenyap.
        if ((searchingNow && searchWasEmpty)
                || host.filtered().isEmpty()) scrollDrawerTop();
        searchWasEmpty = !searchingNow;
        if (suggestionsRow != null) {
            boolean searching = !q.isEmpty();
            boolean tabAll = !host.pref("drawerTabs", true) || drawerTab == 0;
            suggestionsRow.setVisibility(!searching && tabAll
                    && host.pref("suggestions", true)
                    ? View.VISIBLE : View.GONE);
            allAppsLabel.setVisibility(searching ? View.GONE : View.VISIBLE);
            if (!searching) {
                allAppsLabel.setText(tabAll ? "All apps"
                        : drawerTabName(drawerTab) + " · "
                                + host.filtered().size() + " aplikasi");
            }
        }
        if (drawerTabsScroll != null) {
            drawerTabsScroll.setVisibility(q.isEmpty()
                    && host.pref("drawerTabs", true)
                    ? View.VISIBLE : View.GONE);
        }
        if (emptySearchLabel != null) {
            boolean empty = host.filtered().isEmpty()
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
        updateScrubber(q);
        updateWebSuggestions();
        updateSearchHistory();
    }

    // ---------- Scrubber huruf drawer (Fase 1.1, v1.49) ----------

    /**
     * Tampil hanya mode urut alfabet (tab Semua) dan tidak sedang
     * mencari. Index huruf dihitung di sini, sekali saat daftar
     * berubah; sentuhan scrubber tinggal membaca array-nya.
     */
    private void updateScrubber(String q) {
        if (scrubber == null) return;
        boolean alphabetical = !host.pref("drawerTabs", true)
                || drawerTab == 0;
        boolean show = host.pref("drawerScrubber", false)
                && q.isEmpty() && alphabetical
                && !host.filtered().isEmpty();
        if (!show) {
            scrubber.setVisibility(View.GONE);
            endScrub();
            return;
        }
        Arrays.fill(scrubberFirst, -1);
        List<MainActivity.AppEntry> items = host.filtered();
        for (int i = 0; i < items.size(); i++) {
            int letter = CoreLogic.scrubberLetterIndex(items.get(i).label);
            if (scrubberFirst[letter] < 0) scrubberFirst[letter] = i;
        }
        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) scrubber.getLayoutParams();
        int side = host.prefs().getInt("drawerScrubberSide", 0);
        lp.gravity = (side == 1 ? Gravity.LEFT : Gravity.RIGHT)
                | Gravity.CENTER_VERTICAL;
        scrubber.setLayoutParams(lp);
        if (scrubberBubbleBg != null) {
            scrubberBubbleBg.setColor(host.accentColor());
        }
        scrubber.setVisibility(View.VISIBLE);
        scrubber.invalidate();
    }

    /**
     * Akhiri tampilan scrub (bubble/highlight mati). Bila jari
     * masih turun di strip (drawer ditutup Back/Home atau tab
     * diganti jari kedua di tengah scrub), scrubberActive
     * dipertahankan sampai UP/CANCEL: MOVE sisa jari itu milik
     * scrubber, jangan ditafsirkan GestureController sebagai
     * drag buka/tutup drawer. UP/CANCEL memanggil forceEndScrub.
     */
    private void endScrub() {
        scrubberEnded = scrubberActive;
        if (scrubber != null) scrubber.clearLetter();
        if (scrubberBubble != null) {
            scrubberBubble.setVisibility(View.GONE);
        }
    }

    /** Reset penuh state scrubber (UP/CANCEL, atau pemulihan
     *  stream sentuh lama yang UP/CANCEL-nya hilang). */
    void forceEndScrub() {
        scrubberActive = false;
        scrubberEnded = false;
        if (scrubber != null) scrubber.clearLetter();
        if (scrubberBubble != null) {
            scrubberBubble.setVisibility(View.GONE);
        }
    }

    /** Lompat scroll ke baris huruf tujuan (dihitung saat sentuh,
     *  jadi posisi grid yang sudah ter-layout yang dipakai). */
    private void scrubToLetter(int letter) {
        int target = CoreLogic.scrubberTargetIndex(scrubberFirst, letter);
        if (target < 0 || drawerGrid == null) return;
        drawerGrid.setSelection(target);
    }

    /** Header drawer mengikuti scroll grid kontinu (v1.81):
     *  bergeser naik persis sejauh scroll (baris x pitch +
     *  sisa posisi anak pertama), hilang hanya sesudah
     *  seluruh tingginya lewat. v1.80 cuma ikut baris
     *  pertama lalu INVISIBLE, header hilang mendadak
     *  separuh. Hanya transform, tanpa layout/alokasi. */
    private void syncDrawerHeader(int firstVisible) {
        if (drawerHeader == null || drawerGrid == null) return;
        int headerH = drawerHeader.getHeight();
        if (headerH <= 0) return;
        View first = drawerGrid.getChildAt(0);
        if (first == null) {
            // Grid kosong: header wajib utuh lagi.
            drawerHeader.setTranslationY(0f);
            drawerHeader.setVisibility(View.VISIBLE);
            return;
        }
        int rowPitch = first.getHeight()
                + drawerGrid.getVerticalSpacing();
        float ty = CoreLogic.drawerHeaderTranslation(
                firstVisible, Math.max(1,
                        drawerGrid.getNumColumns()),
                first.getTop(), drawerGrid.getPaddingTop(),
                rowPitch, headerH);
        // v3.0: onScroll bisa terpanggil beberapa kali per
        // frame; transform/visibility hanya bila berubah.
        if (Math.abs(drawerHeader.getTranslationY() - ty) > 0.01f) {
            drawerHeader.setTranslationY(ty);
        }
        int vis = ty <= -headerH ? View.INVISIBLE : View.VISIBLE;
        if (drawerHeader.getVisibility() != vis) {
            drawerHeader.setVisibility(vis);
        }
    }

    private void scrollDrawerTop() {
        if (drawerHeader != null) {
            drawerHeader.setTranslationY(0f);
            drawerHeader.setVisibility(View.VISIBLE);
        }
        if (drawerGrid != null) drawerGrid.setSelection(0);
    }

    /**
     * Strip vertikal #A-Z satu View custom. Paint/RectF dibuat
     * sekali di konstruktor: onDraw tanpa alokasi. Sentuhan
     * dikonsumsi penuh + parent dilarang intercept, jadi tidak
     * bentrok scroll; GestureController juga melewati MOVE
     * selama scrubber aktif supaya drag tutup drawer tidak jalan.
     */
    private final class ScrubberView extends View {
        private static final String[] LETTERS = {
                "#", "A", "B", "C", "D", "E", "F", "G", "H", "I",
                "J", "K", "L", "M", "N", "O", "P", "Q", "R", "S",
                "T", "U", "V", "W", "X", "Y", "Z"};
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint letterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bgRect = new RectF();
        private int currentLetter = -1;

        ScrubberView() {
            super(host.activity());
            bgPaint.setColor(Color.argb(110, 10, 30, 36));
            letterPaint.setColor(Color.argb(210, 220, 240, 242));
            letterPaint.setTextAlign(Paint.Align.CENTER);
            letterPaint.setTextSize(host.dp(10));
            activePaint.setColor(Color.WHITE);
            activePaint.setTextAlign(Paint.Align.CENTER);
            activePaint.setTextSize(host.dp(12));
            activePaint.setTypeface(Typeface.DEFAULT_BOLD);
            setContentDescription("Scrubber huruf drawer");
        }

        void clearLetter() {
            if (currentLetter != -1) {
                currentLetter = -1;
                invalidate();
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            // v2.1: strip scrubber drawer solid lama.
            bgPaint.setColor(Color.argb(110, 10, 30, 36));
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float pad = host.dp(8);
            bgRect.set(host.dp(2), 0, w - host.dp(2), h);
            canvas.drawRoundRect(bgRect, host.dp(14), host.dp(14), bgPaint);
            float step = (h - pad * 2) / LETTERS.length;
            float cx = w / 2f;
            for (int i = 0; i < LETTERS.length; i++) {
                float cy = pad + step * (i + 0.5f);
                boolean has = scrubberFirst[i] >= 0;
                if (i == currentLetter) {
                    activePaint.setColor(host.accentColor());
                    canvas.drawCircle(cx, cy, host.dp(11), activePaint);
                    activePaint.setColor(Color.WHITE);
                    canvas.drawText(LETTERS[i], cx,
                            cy - (activePaint.ascent()
                                    + activePaint.descent()) / 2f,
                            activePaint);
                } else {
                    letterPaint.setAlpha(has ? 220 : 80);
                    canvas.drawText(LETTERS[i], cx,
                            cy - (letterPaint.ascent()
                                    + letterPaint.descent()) / 2f,
                            letterPaint);
                }
            }
        }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    scrubberActive = true;
                    scrubberEnded = false;
                    // jatuh ke MOVE untuk langsung lompat ke huruf
                case MotionEvent.ACTION_MOVE: {
                    if (!scrubberActive || scrubberEnded) return true;
                    float pad = host.dp(8);
                    float step = Math.max(1f,
                            (getHeight() - pad * 2) / LETTERS.length);
                    int letter = (int) ((ev.getY() - pad) / step);
                    letter = Math.max(0,
                            Math.min(LETTERS.length - 1, letter));
                    if (letter != currentLetter) {
                        currentLetter = letter;
                        // Warna aksen dibaca live: bubble tidak basi
                        // bila aksen diganti sejak applyFilter terakhir.
                        if (scrubberBubbleBg != null) {
                            scrubberBubbleBg.setColor(host.accentColor());
                        }
                        scrubberBubble.setText(LETTERS[letter]);
                        scrubberBubble.setVisibility(View.VISIBLE);
                        performHapticFeedback(
                                HapticFeedbackConstants.CLOCK_TICK);
                        scrubToLetter(letter);
                        invalidate();
                    }
                    return true;
                }
                case MotionEvent.ACTION_POINTER_DOWN:
                    // Jari kedua mengakhiri scrub tapi sentuhan tetap
                    // milik scrubber sampai UP/CANCEL, supaya MOVE
                    // berikutnya tidak diambil drag tutup drawer.
                    scrubberEnded = true;
                    clearLetter();
                    scrubberBubble.setVisibility(View.GONE);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    forceEndScrub();
                    return true;
                default:
                    return true;
            }
        }
    }

    // ---------- Drawer search: web suggestions + keyboard ----------
    private void showKeyboard() {
        if (searchBox == null) return;
        searchBox.requestFocus();
        host.handler().postDelayed(() -> {
            InputMethodManager imm = (InputMethodManager)
                    host.activity().getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null && drawerOpen) {
                imm.showSoftInput(searchBox, InputMethodManager.SHOW_IMPLICIT);
            }
        }, host.pref("drawerAnim", true) ? 180 : 0);
    }

    boolean searchActive() {
        return searchBox != null && (searchBox.hasFocus()
                || !searchBox.getText().toString().trim().isEmpty());
    }

    /** Batalkan pencarian: keyboard turun, query bersih, drawer tetap terbuka. */
    void cancelSearch() {
        hideKeyboard();
        if (searchBox != null && !searchBox.getText().toString().isEmpty()) {
            searchBox.setText("");
        }
        filterDirty = true;
        applyFilter();
        scrollDrawerTop();
    }

    void hideKeyboard() {
        host.handler().removeCallbacks(suggestRunnable);
        suggestToken++;
        host.handler().removeCallbacks(localSearchRunnable);
        localSearchToken++;
        if (localSearchBox != null) {
            localSearchBox.setVisibility(View.GONE);
            localSearchBox.removeAllViews();
        }
        if (searchBox == null) return;
        InputMethodManager imm = (InputMethodManager)
                host.activity().getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(searchBox.getWindowToken(), 0);
        }
        searchBox.clearFocus();
    }

    private String searchQueryUrl(String q) {
        String base = host.prefs().getString("searchUrl", "https://duckduckgo.com/");
        String enc = Uri.encode(q);
        if (base.contains("google")) return "https://www.google.com/search?q=" + enc;
        if (base.contains("bing")) return "https://www.bing.com/search?q=" + enc;
        return "https://duckduckgo.com/?q=" + enc;
    }

    /** N5: hasil pencarian diketuk, catat kueri terpakai.
     *  No-op total bila toggle riwayat mati. */
    void noteSearchResultUsed() {
        if (searchBox == null) return;
        SearchHistory.record(host.prefs(),
                searchBox.getText().toString());
    }

    private void openWebQuery(String q) {
        SearchHistory.record(host.prefs(), q);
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
                host.activity().startActivity(intent);
                hideKeyboard();
                closeDrawer();
                return;
            } catch (Exception ignored) { }
        }
        Toast.makeText(host.activity(), "Tidak bisa membuka pencarian web",
                Toast.LENGTH_SHORT).show();
    }

    private View suggestionRow(String label, boolean exact) {
        LinearLayout row = new LinearLayout(host.activity());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(host.dp(14), host.dp(11), host.dp(14), host.dp(11));
        row.setBackground(solidBg(
                Color.argb(120, 10, 30, 36), 16));
        TextView icon = host.text(exact ? "⌕" : "↗", 17,
                Color.rgb(143, 216, 232), true);
        icon.setShadowLayer(0, 0, 0, 0);
        row.addView(icon, new LinearLayout.LayoutParams(host.dp(30),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView t = host.text(label, 15, Color.WHITE, exact);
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
        if (query.isEmpty() || !drawerOpen || bulkMode) {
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
            lp.topMargin = host.dp(6);
            webSuggestBox.addView(row, lp);
            shown++;
        }
    }

    /**
     * N5 (v1.89): riwayat pencarian, maks 5 teratas, tampil
     * hanya saat toggle nyala + drawer terbuka + kolom
     * pencarian fokus + masih kosong. Toggle mati = kotak
     * GONE dan tidak ada data dibaca/dibangun.
     */
    private void updateSearchHistory() {
        if (historyBox == null) return;
        boolean show = SearchHistory.enabled(host.prefs())
                && drawerOpen && !bulkMode
                && searchBox != null && searchBox.hasFocus()
                && searchBox.getText().toString().trim().isEmpty();
        List<String> items = show
                ? SearchHistory.load(host.prefs())
                : Collections.emptyList();
        if (items.isEmpty()) {
            historyBox.setVisibility(View.GONE);
            historyBox.removeAllViews();
            return;
        }
        historyBox.removeAllViews();
        LinearLayout head = new LinearLayout(host.activity());
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = host.text("Riwayat pencarian", 13,
                Color.argb(200, 220, 240, 242), true);
        title.setShadowLayer(0, 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView clearAll = host.text("Hapus semua", 13,
                host.accentColor(), true);
        clearAll.setShadowLayer(0, 0, 0, 0);
        clearAll.setGravity(Gravity.CENTER);
        clearAll.setMinHeight(host.dp(44));
        clearAll.setPadding(host.dp(10), host.dp(6),
                host.dp(10), host.dp(6));
        clearAll.setOnClickListener(v -> {
            SearchHistory.clear(host.prefs());
            updateSearchHistory();
            host.toast("Riwayat pencarian dihapus");
        });
        head.addView(clearAll);
        historyBox.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        int shown = Math.min(items.size(), SearchHistory.SHOW);
        for (int i = 0; i < shown; i++) {
            final String query = items.get(i);
            LinearLayout row = new LinearLayout(host.activity());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(host.dp(14), host.dp(4),
                    host.dp(6), host.dp(4));
            row.setBackground(solidBg(
                    Color.argb(120, 10, 30, 36), 16));
            TextView icon = host.text("\u21ba", 16,
                    Color.rgb(143, 216, 232), true);
            icon.setShadowLayer(0, 0, 0, 0);
            icon.setGravity(Gravity.CENTER);
            row.addView(icon, new LinearLayout.LayoutParams(
                    host.dp(30),
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView label = host.text(query, 15, Color.WHITE, false);
            label.setShadowLayer(0, 0, 0, 0);
            label.setMaxLines(1);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView del = host.text("\u2715", 15,
                    Color.argb(200, 220, 240, 242), true);
            del.setShadowLayer(0, 0, 0, 0);
            del.setGravity(Gravity.CENTER);
            del.setMinWidth(host.dp(44));
            del.setMinHeight(host.dp(44));
            del.setContentDescription("Hapus riwayat " + query);
            del.setOnClickListener(v -> {
                SearchHistory.removeOne(host.prefs(), query);
                updateSearchHistory();
            });
            row.addView(del);
            row.setOnClickListener(v -> {
                searchBox.setText(query);
                searchBox.setSelection(query.length());
                searchBox.requestFocus();
            });
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = host.dp(6);
            historyBox.addView(row, lp);
        }
        historyBox.setVisibility(View.VISIBLE);
    }

    private void updateWebSuggestions() {
        if (webSuggestBox == null || searchBox == null) return;
        String q = searchBox.getText().toString().trim();
        host.handler().removeCallbacks(suggestRunnable);
        suggestToken++;
        if (q.isEmpty() || !drawerOpen) {
            webSuggestBox.setVisibility(View.GONE);
            webSuggestBox.removeAllViews();
            host.handler().removeCallbacks(localSearchRunnable);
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
        if (host.pref("webSuggestions", true) && q.length() >= 2) {
            host.handler().postDelayed(suggestRunnable, 250);
        }
    }


    // ---------- Pencarian kontak + file (v1.28) ----------
    boolean hasPermission(String perm) {
        return host.activity().checkSelfPermission(perm)
                == PackageManager.PERMISSION_GRANTED;
    }

    void requestCalendarPermission() {
        host.activity().requestPermissions(
                new String[]{Manifest.permission.READ_CALENDAR}, 1283);
    }

    void requestSearchPermissions(boolean contacts) {
        if (contacts) {
            host.activity().requestPermissions(
                    new String[]{Manifest.permission.READ_CONTACTS}, 1281);
        } else {
            host.activity().requestPermissions(new String[]{
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_AUDIO}, 1282);
        }
    }


    private void updateLocalSearch(String q) {
        host.handler().removeCallbacks(localSearchRunnable);
        localSearchToken++;
        if (localSearchBox == null) return;
        boolean wantContacts = host.pref("searchContacts", true);
        boolean wantFiles = host.pref("searchFiles", true);
        boolean wantSettings = host.pref("searchSettings", true);
        boolean wantCalendar = host.pref("searchCalendar", false);
        if (q.length() < 2 || (!wantContacts && !wantFiles
                && !wantSettings && !wantCalendar
                && smartSearchResult(q) == null)) {
            localSearchBox.setVisibility(View.GONE);
            localSearchBox.removeAllViews();
            return;
        }
        renderLocalSearch(q, null, null, null, null);
        host.handler().postDelayed(localSearchRunnable, 250);
    }

    private View localRow(String glyph, String title, String subtitle) {
        LinearLayout row = new LinearLayout(host.activity());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(host.dp(14), host.dp(10), host.dp(14), host.dp(10));
        row.setBackground(solidBg(
                Color.argb(120, 10, 30, 36), 16));
        TextView icon = host.text(glyph, 16, Color.rgb(143, 216, 232), true);
        icon.setShadowLayer(0, 0, 0, 0);
        icon.setGravity(Gravity.CENTER);
        row.addView(icon, new LinearLayout.LayoutParams(host.dp(30),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout texts = new LinearLayout(host.activity());
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = host.text(title, 15, Color.WHITE, false);
        t.setShadowLayer(0, 0, 0, 0);
        t.setMaxLines(1);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView st = host.text(subtitle, 12,
                    Color.argb(180, 220, 240, 242), false);
            st.setShadowLayer(0, 0, 0, 0);
            st.setMaxLines(1);
            st.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(st);
        }
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = host.dp(6);
        row.addView(texts, textsLp);
        return row;
    }

    private void addLocalRow(View row) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        if (localSearchBox.getChildCount() > 0) lp.topMargin = host.dp(6);
        localSearchBox.addView(row, lp);
    }

    /** Daftar null = masih memuat / belum izin. */
    private void renderLocalSearch(String q,
            List<String[]> settings, List<String[]> events,
            List<String[]> contacts, List<String[]> files) {
        if (localSearchBox == null) return;
        localSearchBox.removeAllViews();
        if (bulkMode) {
            localSearchBox.setVisibility(View.GONE);
            return;
        }
        boolean any = false;
        String smart = smartSearchResult(q);
        if (smart != null) {
            View row = localRow("=", smart,
                    "Smart Search · ketuk untuk menyalin hasil");
            row.setOnClickListener(v -> {
                noteSearchResultUsed();
                android.content.ClipboardManager cm =
                        (android.content.ClipboardManager)
                                host.activity().getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(android.content.ClipData
                            .newPlainText("Mora Smart Search", smart));
                    host.toast("Hasil disalin: " + smart);
                }
            });
            addLocalRow(row);
            any = true;
        }
        if (host.pref("searchSettings", true) && settings != null) {
            for (String[] item : settings) {
                final String id = item[0];
                View row = localRow("⚙", item[1],
                        "Pengaturan sistem · ketuk untuk membuka");
                row.setOnClickListener(v -> openSettingsShortcut(id));
                addLocalRow(row);
                any = true;
            }
        }
        if (host.pref("searchCalendar", false)) {
            if (!hasPermission(Manifest.permission.READ_CALENDAR)) {
                View row = localRow("▦", "Izinkan kalender",
                        "Supaya event 7 hari ke depan ikut dicari");
                row.setOnClickListener(v -> requestCalendarPermission());
                addLocalRow(row);
                any = true;
            } else if (events != null) {
                for (String[] e : events) {
                    final String eventId = e[0];
                    final long begin = parseLongOr(e[3], 0);
                    final long end = parseLongOr(e[4], 0);
                    View row = localRow("▦", e[1], e[2]);
                    row.setOnClickListener(v -> {
                        noteSearchResultUsed();
                        try {
                            Uri uri = ContentUris.withAppendedId(
                                    CalendarContract.Events.CONTENT_URI,
                                    Long.parseLong(eventId));
                            Intent intent = new Intent(
                                    Intent.ACTION_VIEW, uri);
                            intent.putExtra(CalendarContract
                                    .EXTRA_EVENT_BEGIN_TIME, begin);
                            intent.putExtra(CalendarContract
                                    .EXTRA_EVENT_END_TIME, end);
                            intent.addFlags(
                                    Intent.FLAG_ACTIVITY_NEW_TASK);
                            host.activity().startActivity(intent);
                            hideKeyboard();
                            closeDrawer();
                        } catch (Exception ex) {
                            host.toast("Tidak bisa membuka event");
                        }
                    });
                    addLocalRow(row);
                    any = true;
                }
            }
        }
        if (host.pref("searchContacts", true)) {
            if (!hasPermission(Manifest.permission.READ_CONTACTS)) {
                View row = localRow("◎", "Izinkan kontak",
                        "Supaya kontak ikut muncul di pencarian");
                row.setOnClickListener(v -> requestSearchPermissions(true));
                addLocalRow(row);
                any = true;
            } else if (contacts != null) {
                for (String[] c : contacts) {
                    final String id = c[0];
                    View row = localRow("◎", c[1], c[2]);
                    row.setOnClickListener(v -> {
                        noteSearchResultUsed();
                        try {
                            Uri uri = ContentUris.withAppendedId(
                                    ContactsContract.Contacts.CONTENT_URI,
                                    Long.parseLong(id));
                            host.activity().startActivity(new Intent(Intent.ACTION_VIEW, uri)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                            hideKeyboard();
                            closeDrawer();
                        } catch (Exception ex) {
                            host.toast("Tidak bisa membuka kontak");
                        }
                    });
                    addLocalRow(row);
                    any = true;
                }
            }
        }
        if (host.pref("searchFiles", true)) {
            // Akses sebagian (foto/video pilihan user, Android 14+)
            // juga sah: query MediaStore mengembalikan pilihan itu saja,
            // jangan tampilkan baris izin lagi seolah belum diizinkan.
            boolean mediaOk = hasPermission(Manifest.permission.READ_MEDIA_IMAGES)
                    || hasPermission(Manifest.permission.READ_MEDIA_VIDEO)
                    || hasPermission(Manifest.permission.READ_MEDIA_AUDIO)
                    || hasPermission(Manifest.permission
                            .READ_MEDIA_VISUAL_USER_SELECTED);
            if (!mediaOk) {
                View row = localRow("▤", "Izinkan file",
                        "Supaya foto, video, audio & unduhan ikut dicari");
                row.setOnClickListener(v -> requestSearchPermissions(false));
                addLocalRow(row);
                any = true;
            } else if (files != null) {
                for (String[] f : files) {
                    final String uriStr = f[0];
                    final String mime = f[3];
                    View row = localRow("▤", f[1], f[2]);
                    row.setOnClickListener(v -> {
                        noteSearchResultUsed();
                        try {
                            Intent intent = new Intent(Intent.ACTION_VIEW);
                            intent.setDataAndType(Uri.parse(uriStr),
                                    mime == null || mime.isEmpty()
                                            ? "*/*" : mime);
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                    | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            host.activity().startActivity(intent);
                            hideKeyboard();
                            closeDrawer();
                        } catch (Exception ex) {
                            host.toast("Tidak ada aplikasi untuk file ini");
                        }
                    });
                    addLocalRow(row);
                    any = true;
                }
            }
        }
        localSearchBox.setVisibility(any ? View.VISIBLE : View.GONE);
    }

    private static long parseLongOr(String s, long def) {
        try { return Long.parseLong(s); } catch (Exception e) {
            return def;
        }
    }

    /** Id katalog CoreLogic -> halaman Settings sistem. */
    private static String settingsActionFor(String id) {
        switch (id == null ? "" : id) {
            case "bluetooth": return Settings.ACTION_BLUETOOTH_SETTINGS;
            case "wifi": return Settings.ACTION_WIFI_SETTINGS;
            case "network": return Settings.ACTION_WIRELESS_SETTINGS;
            case "datausage": return Settings.ACTION_DATA_USAGE_SETTINGS;
            case "apn": return Settings.ACTION_APN_SETTINGS;
            case "battery": return Settings.ACTION_BATTERY_SAVER_SETTINGS;
            case "display": return Settings.ACTION_DISPLAY_SETTINGS;
            case "sound": return Settings.ACTION_SOUND_SETTINGS;
            case "notifications":
                return Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS;
            case "dnd": return Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS;
            case "apps": return Settings.ACTION_APPLICATION_SETTINGS;
            case "defaultapps":
                return Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS;
            case "home": return Settings.ACTION_HOME_SETTINGS;
            case "storage":
                return Settings.ACTION_INTERNAL_STORAGE_SETTINGS;
            case "location":
                return Settings.ACTION_LOCATION_SOURCE_SETTINGS;
            case "security": return Settings.ACTION_SECURITY_SETTINGS;
            case "privacy": return Settings.ACTION_PRIVACY_SETTINGS;
            case "accessibility":
                return Settings.ACTION_ACCESSIBILITY_SETTINGS;
            case "language": return Settings.ACTION_LOCALE_SETTINGS;
            case "keyboard":
                return Settings.ACTION_INPUT_METHOD_SETTINGS;
            case "datetime": return Settings.ACTION_DATE_SETTINGS;
            case "accounts": return Settings.ACTION_SYNC_SETTINGS;
            case "vpn": return Settings.ACTION_VPN_SETTINGS;
            case "nfc": return Settings.ACTION_NFC_SETTINGS;
            case "airplane":
                return Settings.ACTION_AIRPLANE_MODE_SETTINGS;
            case "cast": return Settings.ACTION_CAST_SETTINGS;
            case "print": return Settings.ACTION_PRINT_SETTINGS;
            case "developer":
                return Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS;
            case "about": return Settings.ACTION_DEVICE_INFO_SETTINGS;
            default: return null;
        }
    }

    private void openSettingsShortcut(String id) {
        noteSearchResultUsed();
        String action = settingsActionFor(id);
        if (action == null) {
            host.toast("Halaman pengaturan tidak tersedia");
            return;
        }
        try {
            host.activity().startActivity(new Intent(action)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            hideKeyboard();
            closeDrawer();
        } catch (Exception ex) {
            host.toast("Halaman pengaturan tidak tersedia di ROM ini");
        }
    }

    /**
     * Pintasan Settings yang cocok DAN resolve di ROM ini.
     * Dipanggil dari thread background pencarian lokal.
     */
    private List<String[]> fetchSettingsShortcuts(String q) {
        List<String[]> out = new ArrayList<>();
        if (!host.pref("searchSettings", true)) return out;
        for (String[] item
                : CoreLogic.settingsShortcutMatches(q, 8)) {
            String action = settingsActionFor(item[0]);
            if (action == null) continue;
            try {
                if (host.activity().getPackageManager()
                        .resolveActivity(new Intent(action),
                                PackageManager.MATCH_DEFAULT_ONLY)
                        != null) {
                    out.add(item);
                    if (out.size() >= 3) break;
                }
            } catch (Exception ignored) { }
        }
        return out;
    }

    /**
     * Event kalender 7 hari ke depan yang judulnya cocok,
     * maks 3, urut waktu mulai. Thread background saja.
     */
    private List<String[]> fetchCalendarEvents(String q) {
        List<String[]> out = new ArrayList<>();
        if (!host.pref("searchCalendar", false)
                || !hasPermission(Manifest.permission.READ_CALENDAR)) {
            return out;
        }
        long now = System.currentTimeMillis();
        long until = now + 7L * 24 * 60 * 60 * 1000;
        Uri uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
                .appendPath(String.valueOf(now))
                .appendPath(String.valueOf(until)).build();
        java.text.SimpleDateFormat fmt = new java.text
                .SimpleDateFormat("EEE, d MMM HH:mm",
                        new Locale("id", "ID"));
        java.text.SimpleDateFormat fmtDay = new java.text
                .SimpleDateFormat("EEE, d MMM",
                        new Locale("id", "ID"));
        // Event seharian disimpan tengah malam UTC; format
        // dengan zona UTC agar tanggalnya tidak bergeser.
        fmtDay.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        Set<String> seen = new HashSet<>();
        try (Cursor cur = host.activity().getContentResolver().query(
                uri,
                new String[]{
                        CalendarContract.Instances.EVENT_ID,
                        CalendarContract.Instances.TITLE,
                        CalendarContract.Instances.BEGIN,
                        CalendarContract.Instances.END,
                        CalendarContract.Instances.ALL_DAY,
                        CalendarContract.Instances.EVENT_LOCATION},
                CalendarContract.Instances.TITLE
                        + " LIKE ? ESCAPE '\\'",
                new String[]{likeArg(q)},
                CalendarContract.Instances.BEGIN + " ASC")) {
            while (cur != null && cur.moveToNext()
                    && out.size() < 3) {
                long eventId = cur.getLong(0);
                String title = cur.getString(1);
                long begin = cur.getLong(2);
                long end = cur.getLong(3);
                if (title == null || title.trim().isEmpty()
                        || !seen.add(eventId + "|" + begin)) {
                    continue;
                }
                boolean allDay = cur.getInt(4) != 0;
                String when = allDay
                        ? fmtDay.format(new java.util.Date(begin))
                                + " · Seharian"
                        : fmt.format(new java.util.Date(begin));
                String loc = cur.getString(5);
                if (loc != null && !loc.trim().isEmpty()) {
                    when += " · " + loc.trim();
                }
                out.add(new String[]{String.valueOf(eventId),
                        title.trim(), when,
                        String.valueOf(begin),
                        String.valueOf(end)});
            }
        } catch (Exception ignored) { }
        return out;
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
            List<String[]> settings = fetchSettingsShortcuts(q);
            List<String[]> events = fetchCalendarEvents(q);
            List<String[]> contacts = new ArrayList<>();
            List<String[]> files = new ArrayList<>();
            if (host.pref("searchContacts", true)
                    && hasPermission(Manifest.permission.READ_CONTACTS)) {
                Uri phoneUri = ContactsContract.CommonDataKinds.Phone
                        .CONTENT_URI.buildUpon().appendQueryParameter(
                                ContactsContract.LIMIT_PARAM_KEY, "20")
                        .build();
                try (Cursor cur = host.activity().getContentResolver().query(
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
            if (host.pref("searchFiles", true)) {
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
                    try (Cursor cur = host.activity().getContentResolver().query(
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
            host.handler().post(() -> {
                if (token == localSearchToken && drawerOpen
                        && q.equals(searchBox.getText().toString().trim())) {
                    renderLocalSearch(q, settings, events, contacts, files);
                }
            });
        });
    }

    private void fetchWebSuggestions() {
        final String q = searchBox == null ? ""
                : searchBox.getText().toString().trim();
        if (q.length() < 2 || !drawerOpen) return;
        final int token = ++suggestToken;
        host.iconExecutor().execute(() -> {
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
            host.handler().post(() -> {
                if (token == suggestToken && drawerOpen
                        && q.equals(searchBox.getText().toString().trim())) {
                    renderSuggestions(q, out);
                }
            });
        });
    }

    private static final String[] DRAWER_TABS = {
            "Semua", "Sering", "Sosial", "Media", "Game", "Sistem",
            "Lainnya"};

    private String drawerTabName(int tab) {
        return DRAWER_TABS[Math.max(0, Math.min(DRAWER_TABS.length - 1, tab))];
    }

    void buildDrawerTabs() {
        if (drawerTabsRow == null) return;
        drawerTabsRow.removeAllViews();
        // v1.38: hitung semua tab dalam satu pass. Sebelumnya loop
        // per tab mem-parse csvSet + host.launchCounts 7x dan memindai
        // semua aplikasi 7x tiap refreshHome di sweet2.
        int[] tabCounts = new int[DRAWER_TABS.length];
        if (!host.allApps().isEmpty()) {
            Set<String> hidden = host.csvSet("hidden");
            java.util.Map<String, Integer> counts = host.launchCounts();
            for (MainActivity.AppEntry e : host.allApps()) {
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
            TextView chip = host.text(DRAWER_TABS[i]
                    + (host.allApps().isEmpty() ? "" : " " + count),
                    14, Color.WHITE, tab == drawerTab);
            chip.setShadowLayer(0, 0, 0, 0);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(host.dp(16), host.dp(9), host.dp(16), host.dp(9));
            chip.setMinHeight(host.dp(44));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(host.dp(999));
            bg.setColor(tab == drawerTab ? host.accentColor()
                    : Color.argb(48, 255, 255, 255));
            chip.setBackground(bg);
            chip.setContentDescription("Tab drawer " + DRAWER_TABS[i]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = host.dp(8);
            chip.setOnClickListener(v -> {
                if (drawerTab == tab) return;
                drawerTab = tab;
                buildDrawerTabs();
                filterDirty = true;
                applyFilter();
                scrollDrawerTop();
            });
            drawerTabsRow.addView(chip, lp);
        }
    }

    /** Kategori tab drawer: ApplicationInfo.category dulu, lalu
     *  kata kunci paket/label, aplikasi sistem, sisanya Lainnya. */
    private int drawerCategory(MainActivity.AppEntry e) {
        // v1.38: kategori di-cache per entri; pkg/label tidak
        // berubah selama entri hidup, jadi tidak perlu concat +
        // lowercase + puluhan hasAny tiap refresh/search.
        if (e.drawerCat >= 0) return e.drawerCat;
        int cat = CoreLogic.computeDrawerCategory(e.pkg, e.origLabel,
                e.category, e.system);
        e.drawerCat = cat;
        return cat;
    }

    void buildCategoryBubbles() {
        if (categoryBubblesRow == null || categoryBubblesScroll == null) {
            return;
        }
        boolean show = host.pref("smartBubbles", false) && !host.allApps().isEmpty();
        categoryBubblesScroll.setVisibility(show ? View.VISIBLE : View.GONE);
        categoryBubblesRow.removeAllViews();
        if (!show) return;
        Set<String> hidden = host.csvSet("hidden");
        String[] glyphs = {"", "", "◐", "▸", "✦", "⚙", "▦"};
        // v1.38: satu pass untuk semua kategori (sebelumnya 5x).
        int[] catCounts = new int[DRAWER_TABS.length];
        for (MainActivity.AppEntry e : host.allApps()) {
            if (hidden.contains(e.key)) continue;
            int cat = drawerCategory(e);
            if (cat >= 2 && cat < catCounts.length) catCounts[cat]++;
        }
        for (int tab = 2; tab <= 6; tab++) {
            int count = catCounts[tab];
            if (count == 0) continue;
            final int target = tab;
            FrostedMonet.Palette chipPalette =
                    host.frostedPalette();
            TextView chip = host.text(glyphs[tab] + " " + DRAWER_TABS[tab]
                    + " " + count, 14,
                    chipPalette != null ? chipPalette.text
                            : Color.WHITE, false);
            chip.setShadowLayer(0, 0, 0, 0);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(host.dp(16), host.dp(9), host.dp(16), host.dp(9));
            chip.setMinHeight(host.dp(44));
            GradientDrawable bg = host.surfaceBg(
                    Color.rgb(10, 30, 36), 999,
                    host.accentColor());
            chip.setBackground(bg);
            chip.setContentDescription("Kategori " + DRAWER_TABS[tab]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = host.dp(8);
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
        if (!host.pref("smartCalc", true)) return null;
        return CoreLogic.smartSearchResult(raw);
    }

    void applyDrawerLayout() {
        drawerGrid.setNumColumns(host.drawerCols());
        host.configureDrawerAdapter(host.drawerIconDp());
        drawerAdapter.notifyDataSetChanged();
        refreshSuggestions();
    }

    private int drawerTravel() {
        int h = host.homeView() != null && host.homeView().getHeight() > 0 ? host.homeView().getHeight()
                : host.activity().getResources().getDisplayMetrics().heightPixels;
        return h;
    }

    /** Progress drawer 0 (tertutup) .. 1 (terbuka penuh). */
    float drawerProgress() {
        int travel = Math.max(1, drawerTravel());
        float p = 1f - drawer.getTranslationY() / travel;
        return Math.max(0f, Math.min(1f, p));
    }

    /** Efek Lawnchair selama drawer bergerak: host.homeView() mengecil + memudar. */
    private void applyDrawerProgress() {
        float p = drawerProgress();
        if (Math.abs(p - lastDrawerProgress) < 0.0015f) return;
        lastDrawerProgress = p;
        if (host.homeView() != null) {
            float scale = 1f - 0.035f * p;
            host.homeView().setScaleX(scale);
            host.homeView().setScaleY(scale);
            host.homeView().setAlpha(1f - 0.18f * p);
        }
        // Tanpa alpha drawer: layer besar full-screen mahal di
        // 120Hz. v1.77: radius blur konstan selama drag/settle,
        // refresh blur cukup di open/finishSettle, bukan per
        // frame animasi (kerja compositor + baca prefs).
    }

    private void prepareDrawerOpen() {
        // Rebuild saran/layout hanya bila data berubah, supaya frame
        // pertama animasi/drag tidak hitch di 120Hz.
        if (drawerDirty) {
            applyDrawerLayout();
            drawerDirty = false;
        }
        suggestionsRow.setVisibility(host.pref("suggestions", true)
                && (!host.pref("drawerTabs", true) || drawerTab == 0)
                && searchBox.getText().toString().isEmpty() ? View.VISIBLE : View.GONE);
        applyFilter();
        scrollDrawerTop();
        drawer.setVisibility(View.VISIBLE);
        if (host.homeView() != null) host.homeView().setLayerType(View.LAYER_TYPE_HARDWARE, null);
    }

    /**
     * Settle drawer ke terbuka/tertutup seperti Lawnchair: durasi
     * mengikuti sisa jarak + kecepatan lemparan jari, kurva emphasized
     * (cepat di awal, melambat halus di akhir), transform GPU saja.
     */
    void settleDrawer(boolean open, float velocity) {
        drawerDragging = false;
        drawerOpen = open;
        final int gen = ++drawerAnimGen;
        drawerSettling = true;
        float target = open ? 0f : drawerTravel();
        float distance = Math.abs(target - drawer.getTranslationY());
        if (!host.pref("drawerAnim", true) || distance < 1f) {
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
        if (host.homeView() != null) host.homeView().setLayerType(View.LAYER_TYPE_HARDWARE, null);
        drawer.animate().translationY(target)
                .setDuration(duration)
                .withLayer()
                .setInterpolator(EMPHASIZED)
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
        host.refreshWallpaperBlur();
        lastDrawerProgress = -1f;
        if (host.homeView() != null && !host.isHomeMenuOpen()) host.homeView().setLayerType(View.LAYER_TYPE_NONE, null);
        if (open) {
            drawer.setTranslationY(0f);
            drawer.setAlpha(1f);
            applyDrawerProgress();
        } else {
            exitBulkMode();
            drawer.setVisibility(View.GONE);
            drawer.setTranslationY(0f);
            drawer.setAlpha(1f);
            if (host.homeView() != null) {
                host.homeView().setScaleX(1f);
                host.homeView().setScaleY(1f);
                host.homeView().setAlpha(1f);
            }
            if (!searchBox.getText().toString().isEmpty()) searchBox.setText("");
            host.tickClock();
            // v1.79: rebuild canvas + rebind dock (pin baru dari
            // drawer harus muncul) ditunda ke idle sesudah frame
            // settle, bukan frame yang sama dengan akhir animasi
            // tutup + blur mati = spike >33ms.
            android.os.Looper.myQueue().addIdleHandler(() -> {
                if (!drawerOpen && !drawerDragging) {
                    host.rebuildHomeCanvas();
                    host.rebindDock();
                }
                return false;
            });
        }
    }

    void openDrawer(boolean focusSearch) {
        host.refreshWallpaperBlur();
        if (drawerOpen && !drawerDragging && !drawerSettling) return;
        boolean wasGone = drawer.getVisibility() != View.VISIBLE;
        drawerOpen = true;
        host.refreshWallpaperBlur();
        if (wasGone) prepareDrawerOpen();
        if (host.pref("drawerAnim", true)) {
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

    void closeDrawer() {
        exitBulkMode();
        if (drawer.getVisibility() != View.VISIBLE) {
            drawerOpen = false;
            drawerDragging = false;
            endScrub();
            return;
        }
        hideKeyboard();
        endScrub();
        if (webSuggestBox != null) webSuggestBox.setVisibility(View.GONE);
        if (localSearchBox != null) localSearchBox.setVisibility(View.GONE);
        settleDrawer(false, 3.6f);
    }

    /** Mulai drag drawer mengikuti jari dari posisi saat ini. */
    void beginDrawerDrag(float dy) {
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

    void dragDrawerTo(float dy) {
        Trace.beginSection("Mora drawerDrag");
        try {
            float t = dragBaseTranslation + (dy - dragStartDy);
            t = Math.max(0f, Math.min(drawerTravel(), t));
            drawer.setTranslationY(t);
            applyDrawerProgress();
        } finally {
            Trace.endSection();
        }
    }

    boolean drawerAtTop() {
        if (drawerGrid == null) return true;
        if (drawerGrid.getFirstVisiblePosition() != 0) return false;
        View first = drawerGrid.getChildAt(0);
        return first == null
                || first.getTop() >= drawerGrid.getPaddingTop() - 1;
    }
}
