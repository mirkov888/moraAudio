package com.mora.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Widget Android asli (AppWidgetHost) (Fase 0.2 langkah 3, v1.43).
 * Dipindah utuh dari MainActivity tanpa mengubah perilaku: picker,
 * bind, configure, menu widget, ukuran preset, wrapper drag/tekan
 * lama, placeholder provider dicopot, cache HostView, dan pending
 * bind/configure yang disimpan supaya proses mati di tengah dialog
 * sistem tidak kehilangan ID. State widget (manager, host, pending,
 * sentuhan/drag aktif, cache view/ukuran) milik class ini; akses ke
 * Activity/prefs/canvas/refresh permukaan lain lewat interface Host
 * supaya tidak ada referensi melingkar ke state MainActivity.
 */
final class WidgetController {

    interface Host {
        Activity activity();
        SharedPreferences prefs();
        Handler handler();
        SettingsScreens settingsScreens();
        int dp(float v);
        TextView text(String s, float sp, int color, boolean bold);
        GradientDrawable glass(int alpha, float radiusDp);
        void toast(String s);
        boolean lockDesktop();
        void toastLocked();
        int accentColor();
        FrameLayout homeCanvas();
        int currentHomePage();
        int homePageCount();
        void setHomePage(int page, boolean animate);
        void rebuildHomeCanvas();
        int homeCols();
        boolean showLabels();
        /** Jumlah ikon pin + folder di halaman (posisi awal widget). */
        int iconItemsOnPage(int page);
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
    static final int REQ_WIDGET_BIND = 4101;
    static final int REQ_WIDGET_CONFIG = 4102;

    private final Host host;
    private final AppWidgetManager widgetManager;
    private final AppWidgetHost widgetHost;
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

    WidgetController(Host host) {
        this.host = host;
        widgetManager = AppWidgetManager.getInstance(host.activity());
        widgetHost = new AppWidgetHost(host.activity(), WIDGET_HOST_ID);
        restorePending();
    }

    boolean isTouchActive() { return widgetTouchActive; }
    void setTouchActive(boolean on) { widgetTouchActive = on; }
    boolean isDragging() { return draggingWidget; }

    /**
     * Rebuild canvas di tengah sentuhan widget melepas wrapper dari
     * jari: ketuk hilang dan tekan lama bisa nyangkut. Tunda sampai
     * sentuhan lepas (800ms, sama seperti sebelum refactor).
     * Mengembalikan true bila rebuild ditunda.
     */
    boolean deferRebuildIfTouch(Runnable rebuild) {
        if (!widgetTouchActive) return false;
        if (!widgetRebuildDeferred) {
            widgetRebuildDeferred = true;
            host.handler().postDelayed(() -> {
                widgetRebuildDeferred = false;
                rebuild.run();
            }, 800);
        }
        return true;
    }

    void startListening() {
        try { widgetHost.startListening(); }
        catch (Exception e) {
            Log.w("MoraLauncher", "widgetHost.startListening gagal", e);
        }
    }

    void stopListening() {
        try { widgetHost.stopListening(); }
        catch (Exception ignored) { }
    }

    /** Drag widget yang UP-nya hilang (telepon masuk, power, gesture
     *  sistem) jangan mengunci rebuild canvas selamanya. */
    void onResumeRecover() {
        widgetTouchActive = false;
        if (draggingWidget) {
            draggingWidget = false;
            host.rebuildHomeCanvas();
        }
    }

    void deleteAllWidgets() {
        for (WidgetItem w : loadItems()) {
            try { widgetHost.deleteAppWidgetId(w.id); }
            catch (Exception ignored) { }
        }
        widgetViewCache.clear();
        widgetSizeCache.clear();
        // Pending bind/configure ikut reset: hasil dialog lama
        // tidak boleh memasang widget sesudah reset.
        discardPendingWidget();
    }

    /**
     * Hasil dialog bind/configure sistem. Data sering null walau
     * RESULT_OK, jadi ditangani sebelum guard file backup.
     * Mengembalikan true bila request ini milik widget.
     */
    boolean handleActivityResult(int requestCode, int resultCode) {
        if (requestCode == REQ_WIDGET_BIND) {
            if (pendingWidgetId <= 0) return true;
            if (resultCode == Activity.RESULT_OK) {
                configureOrFinishWidget();
            } else {
                cancelPendingWidget("Penambahan widget dibatalkan");
            }
            return true;
        }
        if (requestCode == REQ_WIDGET_CONFIG) {
            if (pendingWidgetId <= 0) return true;
            if (pendingWidgetExisting) {
                clearPendingWidget();
                host.rebuildHomeCanvas();
                if (resultCode == Activity.RESULT_OK) {
                    host.toast("Konfigurasi widget disimpan");
                }
            } else if (resultCode == Activity.RESULT_OK) {
                AppWidgetProviderInfo info = widgetManager
                        .getAppWidgetInfo(pendingWidgetId);
                if (info != null) finishAddWidget(info);
                else cancelPendingWidget("Widget gagal ditambah");
            } else {
                cancelPendingWidget("Penambahan widget dibatalkan");
            }
            return true;
        }
        return false;
    }

    List<WidgetItem> loadItems() {
        List<WidgetItem> out = new ArrayList<>();
        String raw = host.prefs().getString("appWidgets", "");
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
                        CoreLogic.clampPage(page),
                        Math.max(0f, Math.min(1000f, x)),
                        Math.max(0f, Math.min(1000f, y)),
                        Math.max(40, Math.min(600, w)),
                        Math.max(40, Math.min(600, h))));
            } catch (NumberFormatException ignored) { }
        }
        return out;
    }

    private void saveItems(List<WidgetItem> list) {
        StringBuilder sb = new StringBuilder();
        for (WidgetItem w : list) {
            if (sb.length() > 0) sb.append(';');
            sb.append(w.id).append(':').append(w.page).append(':')
                    .append(String.format(Locale.US, "%.1f:%.1f", w.x, w.y))
                    .append(':').append(w.wDp).append(':').append(w.hDp);
        }
        host.prefs().edit().putString("appWidgets", sb.toString()).apply();
    }

    private WidgetItem widgetById(int id) {
        for (WidgetItem w : loadItems()) if (w.id == id) return w;
        return null;
    }

    private String widgetLabel(AppWidgetProviderInfo info) {
        if (info == null) return "Widget";
        try {
            String label = info.loadLabel(host.activity().getPackageManager());
            if (label != null && !label.trim().isEmpty()) return label;
        } catch (Exception ignored) { }
        return info.provider == null ? "Widget"
                : info.provider.getShortClassName();
    }

    private String widgetAppLabel(String pkg) {
        try {
            return host.activity().getPackageManager().getApplicationLabel(
                    host.activity().getPackageManager().getApplicationInfo(pkg, 0))
                    .toString();
        } catch (Exception e) { return pkg; }
    }

    String labelForItem(WidgetItem item) {
        AppWidgetProviderInfo info = widgetManager == null ? null
                : widgetManager.getAppWidgetInfo(item.id);
        return info == null ? "Widget tidak tersedia"
                : widgetLabel(info);
    }

    /** Pending bind/configure disimpan supaya proses yang mati di
     *  tengah dialog sistem tidak kehilangan ID yang sudah dialokasi.
     *  Pending basi (>10 menit, hasil tidak akan datang lagi) dibersihkan. */
    private void savePendingWidget() {
        host.prefs().edit().putInt("pendingWidgetId", pendingWidgetId)
                .putInt("pendingWidgetPage", pendingWidgetPage)
                .putBoolean("pendingWidgetExisting", pendingWidgetExisting)
                .putLong("pendingWidgetAt", System.currentTimeMillis())
                .apply();
    }

    private void clearPendingWidget() {
        pendingWidgetId = 0;
        pendingWidgetExisting = false;
        host.prefs().edit().remove("pendingWidgetId")
                .remove("pendingWidgetPage")
                .remove("pendingWidgetExisting")
                .remove("pendingWidgetAt").apply();
    }

    private void restorePending() {
        int id = host.prefs().getInt("pendingWidgetId", 0);
        if (id <= 0) return;
        long at = host.prefs().getLong("pendingWidgetAt", 0L);
        if (System.currentTimeMillis() - at > 10 * 60 * 1000L) {
            // Pending konfigurasi ulang widget yang sudah terpasang
            // tidak boleh menghapus ID-nya: widget itu masih hidup
            // di beranda, hanya hasil konfigurasinya yang basi.
            boolean existing = host.prefs().getBoolean(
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
                host.prefs().getInt("pendingWidgetPage", 0)));
        pendingWidgetExisting =
                host.prefs().getBoolean("pendingWidgetExisting", false);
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
    void showPicker(int page) {
        if (host.lockDesktop()) { host.toastLocked(); return; }
        if (widgetManager == null) {
            host.toast("Widget tidak tersedia di ROM ini");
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
            host.toast("Daftar widget gagal dimuat");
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

        LinearLayout box = new LinearLayout(host.activity());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(host.dp(18), host.dp(10), host.dp(18), host.dp(6));
        TextView note = host.settingsScreens().sText("Widget asli dari aplikasi terpasang ("
                + all.size() + "). Sistem bisa meminta izin bind "
                + "sekali saat widget ditambah.", 13,
                Color.argb(190, 220, 230, 228), false);
        box.addView(note);
        EditText search = new EditText(host.activity());
        search.setHint("Cari widget…");
        search.setSingleLine(true);
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.topMargin = host.dp(8);
        box.addView(search, searchLp);
        TextView empty = host.settingsScreens().sText("Tidak ada widget yang cocok.", 14,
                Color.argb(200, 220, 230, 228), false);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, host.dp(18), 0, host.dp(18));
        empty.setVisibility(all.isEmpty() ? View.VISIBLE : View.GONE);
        if (all.isEmpty()) {
            empty.setText("Tidak ada widget home screen terpasang "
                    + "di perangkat ini.");
        }
        box.addView(empty);
        android.widget.ListView list = new android.widget.ListView(host.activity());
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
                    row = new LinearLayout(host.activity());
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(host.dp(4), host.dp(10), host.dp(4), host.dp(10));
                    icon = new ImageView(host.activity());
                    row.addView(icon, new LinearLayout.LayoutParams(
                            host.dp(42), host.dp(42)));
                    LinearLayout texts = new LinearLayout(
                            host.activity());
                    texts.setOrientation(LinearLayout.VERTICAL);
                    title = host.settingsScreens().sText("", 16, Color.WHITE, false);
                    sub = host.settingsScreens().sText("", 13,
                            Color.argb(190, 220, 230, 228), false);
                    texts.addView(title);
                    texts.addView(sub);
                    LinearLayout.LayoutParams tlp =
                            new LinearLayout.LayoutParams(0,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    1f);
                    tlp.leftMargin = host.dp(12);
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
                        widgetIcon = info.loadIcon(host.activity(),
                                host.activity().getResources().getDisplayMetrics()
                                        .densityDpi);
                    } catch (Exception e) {
                        widgetIcon = host.activity().getDrawable(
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
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(420)));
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
        AlertDialog dialog = new AlertDialog.Builder(host.activity())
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
        if (host.lockDesktop()) { host.toastLocked(); return; }
        int id;
        try {
            id = widgetHost.allocateAppWidgetId();
        } catch (Exception e) {
            Log.w("MoraLauncher", "allocateAppWidgetId gagal", e);
            host.toast("Widget gagal ditambah");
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
            host.activity().startActivityForResult(bind, REQ_WIDGET_BIND);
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
                host.activity().startActivityForResult(config, REQ_WIDGET_CONFIG);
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
        float density = host.activity().getResources().getDisplayMetrics().density;
        int canvasWDp = host.homeCanvas() != null && host.homeCanvas().getWidth() > 0
                ? Math.round(host.homeCanvas().getWidth() / density) : 360;
        int canvasHDp = host.homeCanvas() != null && host.homeCanvas().getHeight() > 0
                ? Math.round(host.homeCanvas().getHeight() / density) : 440;
        int wDp = Math.min(size[0], canvasWDp);
        int hDp = Math.min(size[1], canvasHDp);
        // Taruh di bawah baris ikon/folder dan widget halaman ini
        // sebisa mungkin; bila canvas penuh, di atas dan user geser.
        int iconItems = host.iconItemsOnPage(page);
        int rows = (iconItems + Math.max(1, host.homeCols()) - 1)
                / Math.max(1, host.homeCols());
        int yDp = rows * (host.showLabels() ? 106 : 90);
        for (WidgetItem w : loadItems()) {
            if (w.page != page) continue;
            int bottom = Math.round(w.y / 1000f * canvasHDp) + w.hDp + 8;
            yDp = Math.max(yDp, bottom);
        }
        if (yDp + hDp > canvasHDp) yDp = Math.max(0, canvasHDp - hDp);
        float x = Math.max(0f, (canvasWDp - wDp) / 2f)
                / Math.max(1, canvasWDp) * 1000f;
        float y = yDp / (float) Math.max(1, canvasHDp) * 1000f;
        List<WidgetItem> list = loadItems();
        list.add(new WidgetItem(id, page, x, y, wDp, hDp));
        saveItems(list);
        clearPendingWidget();
        if (host.settingsScreens().isOpen()) host.settingsScreens().closeSettings();
        if (host.currentHomePage() != page) host.setHomePage(page, true);
        else host.rebuildHomeCanvas();
        host.toast("Widget " + widgetLabel(info) + " ditambah · "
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
        if (message != null) host.toast(message);
    }

    private void removeWidget(WidgetItem item) {
        if (pendingWidgetId == item.id) clearPendingWidget();
        List<WidgetItem> list = loadItems();
        list.removeIf(w -> w.id == item.id);
        saveItems(list);
        try { widgetHost.deleteAppWidgetId(item.id); }
        catch (Exception ignored) { }
        widgetViewCache.remove(item.id);
        widgetSizeCache.remove(item.id);
        host.rebuildHomeCanvas();
        if (host.settingsScreens().isOpen() && "widgets".equals(host.settingsScreens().category())) {
            host.settingsScreens().showSettingsCategory("widgets");
        }
        host.toast("Widget dihapus");
    }

    void showMenu(WidgetItem item) {
        if (host.lockDesktop()) { host.toastLocked(); return; }
        AppWidgetProviderInfo info =
                widgetManager.getAppWidgetInfo(item.id);
        List<String> labels = new ArrayList<>();
        labels.add("Ubah ukuran (" + item.wDp + "×" + item.hDp + "dp)");
        labels.add("Pindah halaman…");
        if (info != null && info.configure != null) {
            labels.add("Konfigurasi widget");
        }
        labels.add("Hapus widget");
        new AlertDialog.Builder(host.activity())
                .setTitle(labelForItem(item)
                        + " · halaman " + (item.page + 1))
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    String pick = labels.get(which);
                    if (pick.startsWith("Ubah ukuran")) {
                        chooseWidgetSize(item, info);
                    } else if (pick.startsWith("Pindah")) {
                        int count = host.homePageCount();
                        String[] pageLabels = new String[count];
                        for (int i = 0; i < count; i++) {
                            pageLabels[i] = "Halaman " + (i + 1)
                                    + (i == item.page ? "  ✓" : "");
                        }
                        new AlertDialog.Builder(host.activity())
                                .setTitle("Pindah widget ke halaman")
                                .setItems(pageLabels, (d2, target) -> {
                                    List<WidgetItem> list = loadItems();
                                    for (WidgetItem w : list) {
                                        if (w.id == item.id) {
                                            w.page = target;
                                        }
                                    }
                                    saveItems(list);
                                    if (host.currentHomePage() != target) {
                                        host.setHomePage(target, true);
                                    } else {
                                        host.rebuildHomeCanvas();
                                    }
                                    host.toast("Widget pindah ke halaman "
                                            + (target + 1));
                                })
                                .setNegativeButton("Batal", null)
                                .show();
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
                            host.activity().startActivityForResult(config,
                                    REQ_WIDGET_CONFIG);
                        } catch (Exception e) {
                            cancelPendingWidget(
                                    "Konfigurasi widget tidak bisa dibuka");
                        }
                    } else {
                        new AlertDialog.Builder(host.activity())
                                .setTitle("Hapus widget "
                                        + labelForItem(item) + "?")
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
            host.toast("Widget tidak tersedia, hanya bisa dihapus");
            return;
        }
        boolean canW = (info.resizeMode
                & AppWidgetProviderInfo.RESIZE_HORIZONTAL) != 0;
        boolean canH = (info.resizeMode
                & AppWidgetProviderInfo.RESIZE_VERTICAL) != 0;
        if (!canW && !canH) {
            host.toast("Widget ini tidak mendukung ubah ukuran");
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
        new AlertDialog.Builder(host.activity())
                .setTitle("Ukuran widget " + widgetLabel(info))
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    int[] size = options.get(which);
                    List<WidgetItem> list = loadItems();
                    for (WidgetItem w : list) {
                        if (w.id == item.id) {
                            w.wDp = size[0];
                            w.hDp = size[1];
                        }
                    }
                    saveItems(list);
                    widgetSizeCache.remove(item.id);
                    host.rebuildHomeCanvas();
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
            if (host.lockDesktop()) return;
            longFired = true;
            draggingWidget = true;
            performHapticFeedback(
                    android.view.HapticFeedbackConstants.LONG_PRESS);
            GradientDrawable outline = new GradientDrawable();
            outline.setColor(Color.TRANSPARENT);
            outline.setCornerRadius(host.dp(18));
            outline.setStroke(host.dp(2), host.accentColor());
            setForeground(outline);
            setElevation(host.dp(10));
            setScaleX(1.02f);
            setScaleY(1.02f);
        };

        WidgetWrapper(WidgetItem item) {
            super(host.activity());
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
                    host.handler().removeCallbacks(longRunnable);
                    if (!host.lockDesktop()) {
                        host.handler().postDelayed(longRunnable, 550);
                    }
                    return false;
                case MotionEvent.ACTION_MOVE:
                    float dist = (float) Math.hypot(
                            ev.getRawX() - downRawX,
                            ev.getRawY() - downRawY);
                    if (longFired) return true;
                    if (dist > host.dp(16)) {
                        host.handler().removeCallbacks(longRunnable);
                    }
                    return false;
                case MotionEvent.ACTION_POINTER_DOWN:
                    host.handler().removeCallbacks(longRunnable);
                    if (dragging) restorePosition();
                    longFired = false;
                    dragging = false;
                    draggingWidget = false;
                    clearDragVisual();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    host.handler().removeCallbacks(longRunnable);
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
            host.handler().removeCallbacks(longRunnable);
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
                    if (Math.hypot(dx, dy) > host.dp(8)) dragging = true;
                    FrameLayout.LayoutParams lp =
                            (FrameLayout.LayoutParams) getLayoutParams();
                    if (lp != null && host.homeCanvas() != null) {
                        lp.leftMargin = Math.max(0, Math.min(
                                Math.round(startLeft + dx),
                                Math.max(0, host.homeCanvas().getWidth()
                                        - lp.width)));
                        lp.topMargin = Math.max(0, Math.min(
                                Math.round(startTop + dy),
                                Math.max(0, host.homeCanvas().getHeight()
                                        - lp.height)));
                        setLayoutParams(lp);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    host.handler().removeCallbacks(longRunnable);
                    boolean wasLong = longFired;
                    boolean wasDragging = dragging;
                    longFired = false;
                    dragging = false;
                    draggingWidget = false;
                    clearDragVisual();
                    if (!wasLong) return false;
                    if (wasDragging && host.homeCanvas() != null
                            && host.homeCanvas().getWidth() > 0
                            && host.homeCanvas().getHeight() > 0) {
                        FrameLayout.LayoutParams lp =
                                (FrameLayout.LayoutParams) getLayoutParams();
                        List<WidgetItem> list = loadItems();
                        for (WidgetItem w : list) {
                            if (w.id == item.id) {
                                w.x = lp.leftMargin * 1000f
                                        / host.homeCanvas().getWidth();
                                w.y = lp.topMargin * 1000f
                                        / host.homeCanvas().getHeight();
                                item = w;
                            }
                        }
                        saveItems(list);
                        host.rebuildHomeCanvas();
                    } else if (!wasDragging) {
                        WidgetItem fresh = widgetById(item.id);
                        if (fresh != null) showMenu(fresh);
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    host.handler().removeCallbacks(longRunnable);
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
    View makeView(WidgetItem item, int wPx, int hPx) {
        WidgetWrapper wrapper = new WidgetWrapper(item);
        wrapper.setTag(item);
        wrapper.setContentDescription("Widget " + labelForItem(item));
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
            TextView placeholder = host.text("Widget tidak tersedia\n"
                    + "Aplikasi widget mungkin dicopot/nonaktif.\n"
                    + "Tekan lama untuk hapus.", 14,
                    Color.argb(225, 255, 255, 255), false);
            placeholder.setGravity(Gravity.CENTER);
            placeholder.setBackground(host.glass(90, 20));
            placeholder.setPadding(host.dp(16), host.dp(16), host.dp(16), host.dp(16));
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
                hostView = widgetHost.createView(host.activity(), item.id, info);
                hostView.setAppWidget(item.id, info);
            } catch (Exception e) {
                // Provider rusak tidak boleh crash-loop launcher
                // tiap rebuild canvas: placeholder jujur saja.
                Log.w("MoraLauncher", "createView widget gagal", e);
                TextView failed = host.text("Widget gagal dimuat\n"
                        + "Tekan lama untuk hapus.", 14,
                        Color.argb(225, 255, 255, 255), false);
                failed.setGravity(Gravity.CENTER);
                failed.setBackground(host.glass(90, 20));
                failed.setPadding(host.dp(16), host.dp(16), host.dp(16), host.dp(16));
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
        float density = host.activity().getResources().getDisplayMetrics().density;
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

    boolean hitsWidget(MotionEvent ev) {
        if (host.homeCanvas() == null) return false;
        int[] loc = new int[2];
        for (int i = 0; i < host.homeCanvas().getChildCount(); i++) {
            View child = host.homeCanvas().getChildAt(i);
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
}
