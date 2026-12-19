package com.mora.launcher;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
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
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Mora Launcher - lightweight Lawnchair-style launcher tuned for
 * Redmi Note 12 Pro 4G (sweet2), LineageOS, 120Hz AMOLED.
 * No blur, no heavy effects: icon cache + async load keep it light
 * on Snapdragon 732G / Adreno 618 (819 driver kit).
 */
public class MainActivity extends Activity {

    static class AppEntry {
        String label, pkg, cls;
        AppEntry(String l, String p, String c) { label = l; pkg = p; cls = c; }
    }

    private SharedPreferences prefs;
    private final List<AppEntry> allApps = new ArrayList<>();
    private final List<AppEntry> filtered = new ArrayList<>();
    private final LruCache<String, Drawable> iconCache = new LruCache<>(256);
    private final Handler handler = new Handler(Looper.getMainLooper());

    private LinearLayout home, drawer, dockRow;
    private GridView favGrid, drawerGrid;
    private TextView clockView, dateView, glanceView;
    private EditText searchBox;
    private AppAdapter favAdapter, drawerAdapter;
    private boolean drawerOpen = false;
    private BroadcastReceiver pkgReceiver;

    private int cols() { return prefs.getInt("cols", 5); }
    private int iconDp() { return prefs.getInt("iconDp", 56); }
    private boolean showLabels() { return prefs.getBoolean("labels", true); }
    private boolean drawerAsGrid() { return prefs.getBoolean("drawerGrid", true); }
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
        applyRefreshRate();
        buildUi();
        loadAppsAsync();
        registerPkgReceiver();
        DotService.listener = () -> handler.post(this::refreshAdapters);
        tickClock();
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

        home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setPadding(dp(18), dp(44), dp(18), dp(14));

        clockView = text("", 54, Color.WHITE, false);
        clockView.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        home.addView(clockView);
        dateView = text("", 16, Color.argb(230, 255, 255, 255), true);
        home.addView(dateView);

        glanceView = text("", 13, Color.argb(220, 255, 255, 255), false);
        glanceView.setBackground(glass(90, 20));
        glanceView.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gp.topMargin = dp(12);
        home.addView(glanceView, gp);
        glanceView.setOnClickListener(v -> openSettings());

        TextView searchPill = text("  Cari aplikasi…", 15, Color.argb(210, 255, 255, 255), false);
        searchPill.setBackground(glass(110, 28));
        searchPill.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(14);
        home.addView(searchPill, sp);
        searchPill.setOnClickListener(v -> openDrawer(true));

        favGrid = new GridView(this);
        favGrid.setNumColumns(cols());
        favGrid.setVerticalSpacing(dp(10));
        favGrid.setHorizontalSpacing(dp(4));
        favGrid.setSelector(android.R.color.transparent);
        favAdapter = new AppAdapter(new ArrayList<>());
        favGrid.setAdapter(favAdapter);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        fp.topMargin = dp(16);
        home.addView(favGrid, fp);

        dockRow = new LinearLayout(this);
        dockRow.setOrientation(LinearLayout.HORIZONTAL);
        dockRow.setGravity(Gravity.CENTER);
        dockRow.setBackground(glass(120, 30));
        dockRow.setPadding(dp(8), dp(8), dp(8), dp(8));
        home.addView(dockRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(home, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        drawer = new LinearLayout(this);
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setPadding(dp(16), dp(40), dp(16), dp(10));
        drawer.setBackgroundColor(Color.argb(215, 12, 10, 22));
        drawer.setVisibility(View.GONE);

        searchBox = new EditText(this);
        searchBox.setHint("Cari aplikasi");
        searchBox.setTextColor(Color.WHITE);
        searchBox.setHintTextColor(Color.argb(160, 255, 255, 255));
        searchBox.setBackground(glass(120, 26));
        searchBox.setPadding(dp(16), dp(12), dp(16), dp(12));
        searchBox.setSingleLine(true);
        searchBox.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchBox.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { applyFilter(); }
            public void afterTextChanged(Editable s) { }
        });
        searchBox.setOnEditorActionListener((v, actionId, event) -> {
            if (!filtered.isEmpty()) launch(filtered.get(0), v);
            return true;
        });
        drawer.addView(searchBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        drawerGrid = new GridView(this);
        drawerGrid.setNumColumns(drawerAsGrid() ? cols() : 1);
        drawerGrid.setVerticalSpacing(dp(8));
        drawerGrid.setHorizontalSpacing(dp(4));
        drawerGrid.setSelector(android.R.color.transparent);
        drawerGrid.setFastScrollEnabled(true);
        drawerAdapter = new AppAdapter(filtered);
        drawerGrid.setAdapter(drawerAdapter);
        LinearLayout.LayoutParams dgp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        dgp.topMargin = dp(12);
        drawer.addView(drawerGrid, dgp);

        root.addView(drawer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        GestureDetector gestures = new GestureDetector(this,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override public boolean onFling(MotionEvent e1, MotionEvent e2,
                                                     float vx, float vy) {
                        if (e1 == null || e2 == null) return false;
                        float dy = e2.getY() - e1.getY();
                        if (Math.abs(dy) < dp(70)) return false;
                        if (dy < 0 && !drawerOpen) { openDrawer(false); return true; }
                        if (dy > 0 && !drawerOpen) { expandNotifications(); return true; }
                        if (dy > 0 && drawerOpen) { closeDrawer(); return true; }
                        return false;
                    }
                    @Override public boolean onDoubleTap(MotionEvent e) {
                        if (!drawerOpen) { doubleTapSleep(); return true; }
                        return false;
                    }
                    @Override public void onLongPress(MotionEvent e) {
                        if (!drawerOpen) showHomeMenu();
                    }
                });
        home.setOnTouchListener((v, ev) -> gestures.onTouchEvent(ev));
        drawer.setOnTouchListener((v, ev) -> gestures.onTouchEvent(ev));

        setContentView(root);
    }

    private void tickClock() {
        SimpleDateFormat time = new SimpleDateFormat("HH:mm", Locale.getDefault());
        SimpleDateFormat date = new SimpleDateFormat("EEEE, d MMMM", new Locale("id", "ID"));
        clockView.setText(time.format(new Date()));
        dateView.setText(date.format(new Date()));
        glanceView.setText(glanceText());
        handler.postDelayed(this::tickClock, 20000);
    }

    private String glanceText() {
        StringBuilder sb = new StringBuilder("Mora Launcher  ·  sweet2 120Hz");
        try {
            Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bat != null) {
                int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (level >= 0) sb.append("  ·  Baterai ").append(level * 100 / scale).append("%");
            }
            StatFs fs = new StatFs(new File("/data").getPath());
            long freeGb = fs.getAvailableBytes() / (1024L * 1024L * 1024L);
            sb.append("  ·  Sisa ").append(freeGb).append(" GB");
        } catch (Exception ignored) { }
        sb.append("\nKetuk untuk pengaturan launcher");
        return sb.toString();
    }

    private void loadAppsAsync() {
        new Thread(() -> {
            List<AppEntry> loaded = queryApps();
            handler.post(() -> {
                allApps.clear();
                allApps.addAll(loaded);
                ensureDefaults();
                applyFilter();
                refreshHome();
            });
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
            out.add(new AppEntry(label == null ? pkg : label.toString(), pkg, cls));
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
        Set<String> have = new HashSet<>();
        for (AppEntry e : allApps) have.add(e.pkg);
        Set<String> pinned = new LinkedHashSet<>();
        for (String c : candidates) if (have.contains(c)) pinned.add(c);
        putCsv("pinned", pinned);
        Set<String> dock = new LinkedHashSet<>();
        for (String c : pinned) { dock.add(c); if (dock.size() >= 4) break; }
        putCsv("dock", dock);
    }

    private List<AppEntry> entriesFor(Set<String> pkgs) {
        List<AppEntry> out = new ArrayList<>();
        for (String pkg : pkgs) {
            for (AppEntry e : allApps) {
                if (e.pkg.equals(pkg)) { out.add(e); break; }
            }
        }
        return out;
    }

    private void refreshHome() {
        favGrid.setNumColumns(cols());
        favAdapter.setItems(entriesFor(csvSet("pinned")));
        dockRow.removeAllViews();
        for (AppEntry e : entriesFor(csvSet("dock"))) {
            View cell = makeCell(e, false);
            dockRow.addView(cell, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
    }

    private void refreshAdapters() {
        favAdapter.notifyDataSetChanged();
        drawerAdapter.notifyDataSetChanged();
        refreshHome();
    }

    private void applyFilter() {
        String q = searchBox == null ? "" : searchBox.getText().toString().trim().toLowerCase(Locale.ROOT);
        Set<String> hidden = csvSet("hidden");
        filtered.clear();
        for (AppEntry e : allApps) {
            if (hidden.contains(e.pkg)) continue;
            if (q.isEmpty() || e.label.toLowerCase(Locale.ROOT).contains(q)
                    || e.pkg.toLowerCase(Locale.ROOT).contains(q)) filtered.add(e);
        }
        if (drawerAdapter != null) drawerAdapter.notifyDataSetChanged();
    }

    private Drawable iconFor(AppEntry e) {
        Drawable d = iconCache.get(e.pkg);
        if (d == null) {
            try { d = getPackageManager().getApplicationIcon(e.pkg); }
            catch (Exception ex) { d = getDrawable(android.R.drawable.sym_def_app_icon); }
            if (d != null) iconCache.put(e.pkg, d);
        }
        return d;
    }

    private View makeCell(AppEntry e, boolean withLabel) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(dp(2), dp(6), dp(2), dp(6));

        FrameLayout iconWrap = new FrameLayout(this);
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(iconFor(e));
        int size = dp(iconDp());
        iconWrap.addView(icon, new FrameLayout.LayoutParams(size, size));
        if (DotService.hasDot(e.pkg)) {
            View dot = new View(this);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(Color.rgb(255, 92, 138));
            dot.setBackground(dg);
            FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(12), dp(12));
            dlp.gravity = Gravity.TOP | Gravity.END;
            iconWrap.addView(dot, dlp);
        }
        cell.addView(iconWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (withLabel && showLabels()) {
            TextView label = text(e.label, 11, Color.WHITE, false);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(1);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = dp(3);
            cell.addView(label, llp);
        }
        cell.setOnClickListener(v -> launch(e, v));
        cell.setOnLongClickListener(v -> { showAppMenu(e); return true; });
        return cell;
    }

    private class AppAdapter extends BaseAdapter {
        private List<AppEntry> items;
        AppAdapter(List<AppEntry> items) { this.items = items; }
        void setItems(List<AppEntry> next) { items = next; notifyDataSetChanged(); }
        public int getCount() { return items.size(); }
        public Object getItem(int i) { return items.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View convert, ViewGroup parent) {
            return makeCell(items.get(i), true);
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
            closeDrawer();
        } catch (Exception ex) {
            Toast.makeText(this, "Tidak bisa membuka " + e.label, Toast.LENGTH_SHORT).show();
        }
    }

    private void showAppMenu(AppEntry e) {
        Set<String> pinned = csvSet("pinned");
        Set<String> dock = csvSet("dock");
        String[] items = {
                "Buka",
                pinned.contains(e.pkg) ? "Lepas dari beranda" : "Pin ke beranda",
                dock.contains(e.pkg) ? "Lepas dari dock" : "Pin ke dock",
                "Sembunyikan aplikasi",
                "Info aplikasi",
                "Copot pemasangan"
        };
        new AlertDialog.Builder(this)
                .setTitle(e.label)
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: launch(e, null); break;
                        case 1:
                            if (pinned.contains(e.pkg)) pinned.remove(e.pkg); else pinned.add(e.pkg);
                            putCsv("pinned", pinned); refreshHome(); break;
                        case 2:
                            if (dock.contains(e.pkg)) dock.remove(e.pkg);
                            else { if (dock.size() >= 5) dock.remove(dock.iterator().next()); dock.add(e.pkg); }
                            putCsv("dock", dock); refreshHome(); break;
                        case 3: {
                            Set<String> hidden = csvSet("hidden");
                            hidden.add(e.pkg); putCsv("hidden", hidden);
                            applyFilter(); refreshHome(); break;
                        }
                        case 4:
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + e.pkg))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                            break;
                        case 5:
                            startActivity(new Intent(Intent.ACTION_DELETE,
                                    Uri.parse("package:" + e.pkg))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                            break;
                    }
                }).show();
    }

    private void showHomeMenu() {
        String[] items = {"Pengaturan Mora Launcher", "Wallpaper", "Aplikasi tersembunyi",
                "Jadikan launcher bawaan", "Dot notifikasi"};
        new AlertDialog.Builder(this)
                .setTitle("Mora Launcher")
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: openSettings(); break;
                        case 1:
                            try {
                                startActivity(Intent.createChooser(
                                        new Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper"));
                            } catch (Exception ex) {
                                Toast.makeText(this, "Wallpaper tidak tersedia", Toast.LENGTH_SHORT).show();
                            }
                            break;
                        case 2: showHidden(); break;
                        case 3:
                            try {
                                startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
                            } catch (Exception ex) {
                                startActivity(new Intent(Settings.ACTION_SETTINGS));
                            }
                            break;
                        case 4:
                            startActivity(new Intent(
                                    "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                            break;
                    }
                }).show();
    }

    private void showHidden() {
        Set<String> hidden = csvSet("hidden");
        if (hidden.isEmpty()) {
            Toast.makeText(this, "Tidak ada aplikasi tersembunyi", Toast.LENGTH_SHORT).show();
            return;
        }
        List<AppEntry> entries = entriesFor(hidden);
        String[] labels = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) labels[i] = entries.get(i).label;
        new AlertDialog.Builder(this)
                .setTitle("Ketuk untuk menampilkan lagi")
                .setItems(labels, (d, which) -> {
                    hidden.remove(entries.get(which).pkg);
                    putCsv("hidden", hidden);
                    applyFilter();
                }).show();
    }

    private void openSettings() {
        String[] items = {
                "Kolom grid: " + cols(),
                "Ukuran ikon: " + iconDp() + "dp",
                "Label ikon: " + (showLabels() ? "nyala" : "mati"),
                "Drawer: " + (drawerAsGrid() ? "grid" : "daftar"),
                "Refresh 120Hz: " + (prefs.getBoolean("hz120", true) ? "nyala" : "mati"),
                "Dot notifikasi",
                "Reset beranda & dock"
        };
        new AlertDialog.Builder(this)
                .setTitle("Pengaturan Mora Launcher")
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: chooseInt("Kolom grid", new int[]{4, 5, 6}, cols(), v -> {
                            prefs.edit().putInt("cols", v).apply();
                            drawerGrid.setNumColumns(drawerAsGrid() ? v : 1);
                            refreshHome(); openSettings();
                        }); break;
                        case 1: chooseInt("Ukuran ikon (dp)", new int[]{48, 56, 64}, iconDp(), v -> {
                            prefs.edit().putInt("iconDp", v).apply();
                            refreshAdapters(); openSettings();
                        }); break;
                        case 2:
                            prefs.edit().putBoolean("labels", !showLabels()).apply();
                            refreshAdapters(); openSettings(); break;
                        case 3:
                            prefs.edit().putBoolean("drawerGrid", !drawerAsGrid()).apply();
                            drawerGrid.setNumColumns(drawerAsGrid() ? cols() : 1);
                            openSettings(); break;
                        case 4:
                            prefs.edit().putBoolean("hz120",
                                    !prefs.getBoolean("hz120", true)).apply();
                            applyRefreshRate(); openSettings(); break;
                        case 5:
                            startActivity(new Intent(
                                    "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                            break;
                        case 6:
                            prefs.edit().remove("pinned").remove("dock").apply();
                            ensureDefaults(); refreshHome();
                            Toast.makeText(this, "Beranda direset", Toast.LENGTH_SHORT).show();
                            break;
                    }
                }).show();
    }

    private interface IntChoice { void pick(int v); }
    private void chooseInt(String title, int[] values, int current, IntChoice cb) {
        String[] labels = new String[values.length];
        for (int i = 0; i < values.length; i++)
            labels[i] = values[i] + (values[i] == current ? "  ✓" : "");
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(labels, (d, which) -> cb.pick(values[which])).show();
    }

    private void openDrawer(boolean focusSearch) {
        drawerOpen = true;
        drawer.setVisibility(View.VISIBLE);
        drawer.setAlpha(0f);
        drawer.setTranslationY(dp(36));
        drawer.animate().alpha(1f).translationY(0).setDuration(180).start();
        applyFilter();
        if (focusSearch) searchBox.requestFocus();
    }

    private void closeDrawer() {
        if (!drawerOpen) return;
        drawerOpen = false;
        drawer.animate().alpha(0f).translationY(dp(36)).setDuration(150)
                .withEndAction(() -> {
                    drawer.setVisibility(View.GONE);
                    searchBox.setText("");
                }).start();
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
            Toast.makeText(this, "Ketuk dua kali untuk tidur butuh izin sistem di ROM ini",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void registerPkgReceiver() {
        pkgReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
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

    @Override protected void onResume() {
        super.onResume();
        applyRefreshRate();
        tickClock();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        closeDrawer();
    }

    @Override public void onBackPressed() {
        if (drawerOpen) closeDrawer();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (pkgReceiver != null) {
            try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) { }
        }
        DotService.listener = null;
        super.onDestroy();
    }
}
