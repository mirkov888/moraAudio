package com.mora.launcher;

import android.Manifest;
import android.app.Activity;
import android.content.ContentUris;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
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
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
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
    }

    private final Host host;
    private float lastDrawerProgress = -1f;
    private LinearLayout drawer, suggestionsRow;
    private HorizontalScrollView categoryBubblesScroll;
    private LinearLayout categoryBubblesRow;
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
    private GridView drawerGrid;
    private EditText searchBox;
    private BaseAdapter drawerAdapter;
    private boolean drawerOpen = false;
    private boolean filterDirty = true;
    private boolean drawerDragging = false;
    private boolean drawerDragWasOpen = false;
    private boolean drawerSettling = false;
    private int drawerAnimGen = 0;
    private float dragStartDy = 0f;
    private float dragBaseTranslation = 0f;
    private boolean drawerDirty = true;
    private GradientDrawable drawerBgRef;

    DrawerController(Host host) {
        this.host = host;
    }

    boolean isOpen() { return drawerOpen; }
    boolean isDragging() { return drawerDragging; }
    boolean dragWasOpen() { return drawerDragWasOpen; }
    LinearLayout drawerView() { return drawer; }
    LinearLayout suggestionsRow() { return suggestionsRow; }
    GridView grid() { return drawerGrid; }
    GradientDrawable drawerBackground() { return drawerBgRef; }
    void markDirty() { drawerDirty = true; }
    void resetTab() { drawerTab = 0; }
    void hideWebSuggestions() {
        if (webSuggestBox != null) webSuggestBox.setVisibility(View.GONE);
    }
    void markFilterDirty() { filterDirty = true; }
    void notifyAdapter() {
        if (drawerAdapter != null) drawerAdapter.notifyDataSetChanged();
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
        drawerBg.setColor(Color.rgb(19, 47, 53)); // dark teal seperti screenshot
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
        // Sebesar search bar Lawnchair: pill 64dp, teks 18sp.
        searchBox.setTextSize(18);
        searchBox.setMinHeight(host.dp(64));
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setTextColor(Color.WHITE);
        searchBox.setHintTextColor(Color.argb(160, 255, 255, 255));
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(Color.rgb(43, 47, 49));
        searchBg.setCornerRadius(host.dp(999));
        searchBox.setBackground(searchBg);
        searchBox.setPadding(host.dp(62), host.dp(14), host.dp(22), host.dp(14));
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
            if (!host.filtered().isEmpty()) host.launch(host.filtered().get(0), v);
            else if (!q.isEmpty()) openWebQuery(q);
            return true;
        });
        searchWrap.addView(searchBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(64)));
        ImageView searchIcon = new ImageView(host.activity());
        searchIcon.setImageResource(android.R.drawable.ic_menu_search);
        searchIcon.setColorFilter(Color.rgb(143, 216, 232));
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(host.dp(28), host.dp(28));
        iconLp.gravity = Gravity.CENTER_VERTICAL | Gravity.START;
        iconLp.leftMargin = host.dp(22);
        searchWrap.addView(searchIcon, iconLp);
        drawer.addView(searchWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Satu area scroll di bawah search bar: saran + "All apps" + grid
        // ikut scroll bersama, jadi potongan (cut) ada tepat di bawah
        // search bar seperti Lawnchair, bukan di "All apps".
        drawerScroll = new ScrollView(host.activity());
        drawerScroll.setVerticalScrollBarEnabled(false);
        drawerScroll.setHorizontalScrollBarEnabled(false);
        drawerScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        drawerScroll.setFillViewport(false);
        drawerScroll.setSmoothScrollingEnabled(true);
        LinearLayout drawerContent = new LinearLayout(host.activity());
        drawerContent.setOrientation(LinearLayout.VERTICAL);
        // Padding bawah besar: baris terakhir harus bisa scroll
        // sampai utuh di atas gesture bar, tidak kepotong (v1.20).
        drawerContent.setPadding(0, host.dp(18), 0, host.dp(28));
        drawerScroll.addView(drawerContent, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        drawer.addView(drawerScroll, scrollLp);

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

        allAppsLabel = host.text("All apps", 15, Color.WHITE, false);
        allAppsLabel.setShadowLayer(0, 0, 0, 0);
        allAppsLabel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams allLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        allLp.topMargin = host.dp(16);
        allLp.bottomMargin = host.dp(4);
        drawerContent.addView(allAppsLabel, allLp);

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
        drawerGrid.setNestedScrollingEnabled(false);
        drawerAdapter = host.createDrawerAdapter(host.filtered());
        drawerGrid.setAdapter(drawerAdapter);
        LinearLayout.LayoutParams dgp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dgp.topMargin = host.dp(8);
        drawerContent.addView(drawerGrid, dgp);

        root.addView(drawer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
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

    private int searchScore(MainActivity.AppEntry e, String q,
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
    void refreshSuggestions() {
        if (suggestionsRow == null) return;
        suggestionsRow.removeAllViews();
        Set<String> hidden = host.csvSet("hidden");
        List<MainActivity.AppEntry> picks = new ArrayList<>();
        Set<String> used = new HashSet<>();
        List<MainActivity.AppEntry> pool = new ArrayList<>(
                host.entriesFor(new LinkedHashSet<>(host.frequentKeys(8))));
        pool.addAll(host.entriesFor(host.csvSet("pinned")));
        pool.addAll(host.entriesFor(host.csvSet("pinned2")));
        pool.addAll(host.entriesFor(host.csvSet("dock")));
        pool.addAll(host.allApps());
        for (MainActivity.AppEntry e : pool) {
            if (hidden.contains(e.key) || !used.add(e.key)) continue;
            picks.add(e);
            if (picks.size() >= 4) break;
        }
        for (MainActivity.AppEntry e : picks) {
            suggestionsRow.addView(host.makeIconCell(e, host.drawerIconDp()),
                    new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
    }

    void applyFilter() {
        if (!filterDirty && drawerAdapter != null) return;
        filterDirty = false;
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
            Set<String> pinned = host.csvSet("pinned");
            pinned.addAll(host.csvSet("pinned2"));
            Set<String> dock = host.csvSet("dock");
            List<MainActivity.AppEntry> scored = new ArrayList<>();
            java.util.Map<String, Integer> scores = new java.util.HashMap<>();
            for (MainActivity.AppEntry e : host.allApps()) {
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
            host.filtered().addAll(scored);
        } else {
            for (MainActivity.AppEntry e : host.allApps()) {
                if (hidden.contains(e.key)) continue;
                if (normalizeSearch(e.label).contains(q)
                        || normalizeSearch(e.pkg).contains(q)) host.filtered().add(e);
            }
        }
        if (drawerAdapter != null) drawerAdapter.notifyDataSetChanged();
        updateDrawerGridHeight();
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
        updateWebSuggestions();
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
        if (drawerScroll != null) drawerScroll.scrollTo(0, 0);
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
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(120, 10, 30, 36));
        bg.setCornerRadius(host.dp(16));
        row.setBackground(bg);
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
            lp.topMargin = host.dp(6);
            webSuggestBox.addView(row, lp);
            shown++;
        }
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
        if (q.length() < 2 || (!wantContacts && !wantFiles
                && smartSearchResult(q) == null)) {
            localSearchBox.setVisibility(View.GONE);
            localSearchBox.removeAllViews();
            return;
        }
        renderLocalSearch(q, null, null);
        host.handler().postDelayed(localSearchRunnable, 250);
    }

    private View localRow(String glyph, String title, String subtitle) {
        LinearLayout row = new LinearLayout(host.activity());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(host.dp(14), host.dp(10), host.dp(14), host.dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(120, 10, 30, 36));
        bg.setCornerRadius(host.dp(16));
        row.setBackground(bg);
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
            boolean mediaOk = hasPermission(Manifest.permission.READ_MEDIA_IMAGES)
                    || hasPermission(Manifest.permission.READ_MEDIA_VIDEO)
                    || hasPermission(Manifest.permission.READ_MEDIA_AUDIO);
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
    private int drawerCategory(MainActivity.AppEntry e) {
        // v1.38: kategori di-cache per entri; pkg/label tidak
        // berubah selama entri hidup, jadi tidak perlu concat +
        // lowercase + puluhan hasAny tiap refresh/search.
        if (e.drawerCat >= 0) return e.drawerCat;
        int cat = computeDrawerCategory(e);
        e.drawerCat = cat;
        return cat;
    }

    private int computeDrawerCategory(MainActivity.AppEntry e) {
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
            TextView chip = host.text(glyphs[tab] + " " + DRAWER_TABS[tab]
                    + " " + count, 14, Color.WHITE, false);
            chip.setShadowLayer(0, 0, 0, 0);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(host.dp(16), host.dp(9), host.dp(16), host.dp(9));
            chip.setMinHeight(host.dp(44));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(host.dp(999));
            bg.setColor(Color.argb(90, 10, 30, 36));
            bg.setStroke(host.dp(1), host.accentColor());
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
        if (!host.pref("smartCalc", true) || raw == null) return null;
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

    /** Tinggi grid drawer = isi penuh; yang scroll ScrollView di luarnya. */
    private void updateDrawerGridHeight() {
        if (drawerGrid == null) return;
        int cols = Math.max(1, host.drawerCols());
        int rows = (host.filtered().size() + cols - 1) / cols;
        int cellH = host.drawerIconDp() + (host.pref("drawerLabels", false) ? 34 : 12);
        // Hitung dalam px, bukan dp: host.dp(74)+host.dp(26) membulat ke atas
        // per baris, sedangkan host.dp(rows*100) tidak, selisihnya menumpuk
        // ~10dp di 28 baris dan baris terakhir ter-clip GridView
        // (penyebab ikon bawah kepotong yang tersisa). +10dp aman.
        ViewGroup.LayoutParams lp = drawerGrid.getLayoutParams();
        int heightPx = rows == 0 ? 0
                : rows * host.dp(cellH) + (rows - 1) * host.dp(26) + host.dp(10);
        if (lp.height != heightPx) {
            lp.height = heightPx;
            drawerGrid.setLayoutParams(lp);
        }
    }

    void applyDrawerLayout() {
        drawerGrid.setNumColumns(host.drawerCols());
        host.configureDrawerAdapter(host.drawerIconDp());
        drawerAdapter.notifyDataSetChanged();
        updateDrawerGridHeight();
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
        // Tanpa alpha drawer: layer besar full-screen mahal di 120Hz.
        host.refreshWallpaperBlur();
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
        if (drawerScroll != null) drawerScroll.scrollTo(0, 0);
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
        host.refreshWallpaperBlur();
        lastDrawerProgress = -1f;
        if (host.homeView() != null && !host.isHomeMenuOpen()) host.homeView().setLayerType(View.LAYER_TYPE_NONE, null);
        if (open) {
            drawer.setTranslationY(0f);
            drawer.setAlpha(1f);
            applyDrawerProgress();
        } else {
            drawer.setVisibility(View.GONE);
            drawer.setTranslationY(0f);
            drawer.setAlpha(1f);
            if (host.homeView() != null) {
                host.homeView().setScaleX(1f);
                host.homeView().setScaleY(1f);
                host.homeView().setAlpha(1f);
            }
            if (!searchBox.getText().toString().isEmpty()) searchBox.setText("");
            host.rebuildHomeCanvas();
            host.rebindDock();
            host.tickClock();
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
        float t = dragBaseTranslation + (dy - dragStartDy);
        t = Math.max(0f, Math.min(drawerTravel(), t));
        drawer.setTranslationY(t);
        applyDrawerProgress();
    }

    boolean drawerAtTop() {
        return drawerScroll == null || drawerScroll.getScrollY() <= 0;
    }
}
