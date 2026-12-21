package com.mora.launcher;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Trace;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/**
 * Gestur beranda (Fase 0.2 langkah 5, v1.45). Dipindah utuh dari
 * MainActivity tanpa mengubah perilaku: dispatchTouchEvent level
 * Activity (swipe atas/bawah/kiri/kanan, drag drawer/statistik
 * mengikuti jari, tekan lama menu beranda), gestur cubit masuk/
 * keluar dan dua jari geser atas/bawah, ketuk dua kali, serta
 * aksi gestur (tidur, drawer, pencarian, notifikasi, pengaturan,
 * Statistik, aplikasi tersembunyi). State sentuh (titik turun,
 * kecepatan, swipeHandled, tekan lama, multi-jari) milik class
 * ini; akses ke Activity/prefs/drawer/settings/widget/statistik/
 * halaman/menu lain lewat interface Host supaya tidak ada
 * referensi melingkar ke state MainActivity. Drag ikon tetap di
 * MainActivity; jari kedua saat drag ikon membatalkannya lewat
 * Host.cancelIconDrag.
 */
final class GestureController {

    interface Host {
        Activity activity();
        SharedPreferences prefs();
        Handler handler();
        int dp(float v);
        boolean pref(String k, boolean def);
        void toast(String s);
        DrawerController drawerController();
        SettingsScreens settingsScreens();
        WidgetController widgetController();
        boolean isIntroOpen();
        boolean isHomeMenuOpen();
        boolean isAppMenuOpen();
        boolean isFolderOpen();
        boolean isDraggingIcon();
        void cancelIconDrag();
        boolean isStatsOpen();
        boolean isStatsDragging();
        boolean statsDragWasOpen();
        float statsProgress();
        void settleStats(boolean open, float velocity);
        void beginStatsDrag(float dx);
        void dragStatsTo(float dx);
        void openStats();
        void closeStats();
        View statsPageView();
        int currentHomePage();
        int homePageCount();
        void setHomePage(int page, boolean animate);
        LinearLayout homeView();
        FrameLayout homeCanvas();
        LinearLayout dockRow();
        LinearLayout webSearchBar();
        boolean hitsHomeChrome(MotionEvent ev);
        void showHomeMenu();
        void showHidden();
        /** Id folder gaya cover di titik sentuh, null bila bukan. */
        String folderSwipeTarget(MotionEvent ev);
        void openFolderById(String folderId);
        /**
         * Target gestur per ikon (Fase 2.4) di titik sentuh:
         * "U<kunci>", "D<kunci>", atau "B<kunci>" (atas/bawah/
         * keduanya punya aksi), null bila bukan ikon beranda/dock
         * yang punya gestur.
         */
        String iconGestureTarget(MotionEvent ev);
        void performIconGesture(String key, boolean up);
        boolean superDispatchTouch(MotionEvent ev);
    }

    private final Host host;

    GestureController(Host host) {
        this.host = host;
        longPressRunnable = () -> {
            if (swipeHandled || host.drawerController().isDragging()
                    || host.isStatsDragging()
                    || host.drawerController().isOpen() || host.isStatsOpen()
                    || host.isHomeMenuOpen() || host.isFolderOpen()
                    || host.isAppMenuOpen() || host.isIntroOpen()
                    || host.settingsScreens().isOpen()) return;
            longPressFired = true;
            if (host.homeView() != null) host.homeView().performHapticFeedback(
                    HapticFeedbackConstants.LONG_PRESS);
            host.showHomeMenu();
        };
    }

    private float downX, downY;
    private boolean swipeHandled = false;
    private float lastTouchY = 0f;
    private long lastTouchTime = 0L;
    private float velocityY = 0f; // px per ms, negatif = ke atas
    private float velocityX = 0f;
    private float lastTouchX = 0f;
    private boolean longPressFired = false;
    private final Runnable longPressRunnable;
    // Swipe-up folder gaya cover (Fase 2.3): sentuhan yang mulai
    // di sel folder milik folder sampai ambang/UP, drawer tidak
    // ikut terbuka.
    private String folderSwipeId = null;
    // Gestur per ikon (Fase 2.4): sentuhan yang mulai di ikon
    // beranda/dock beraksi milik ikon itu sampai ambang 36dp,
    // lepas kepemilikan (menyamping / arah tanpa aksi), jari
    // kedua, atau tekan lama drag/menu mengambil alih.
    private String iconGestureKey = null;
    private boolean iconGestureHasUp = false;
    private boolean iconGestureHasDown = false;
    private boolean resizeStreamSwallow = false;
    // Gestur tepi layar (T.4): kandidat zona saat DOWN di beranda;
    // hanya swipe ke dalam dominan horizontal yang memicu aksi,
    // gerak vertikal/keluar/jari kedua/CANCEL sistem (back)
    // melepasnya tanpa aksi.
    private int edgeZone = -1;
    private boolean touchStreamActive = false;
    private boolean multiActive = false;
    private boolean multiFired = false;
    private float multiSpan0 = 0f;
    private float multiCentroidY0 = 0f;

    /** Titik sentuh terakhir turun: jangkar menu tekan lama. */
    float downX() { return downX; }
    float downY() { return downY; }

    /** Rebuild canvas/dock ditunda: jari menahan sel yang belum
     *  jadi swipe, rebuild akan melepas target sentuh. */
    boolean deferRebuild() {
        return touchStreamActive && !swipeHandled && !multiActive;
    }

    /** Batalkan tekan lama yang tertunda (intro tampil). */
    void cancelLongPress() {
        host.handler().removeCallbacks(longPressRunnable);
    }

    /** Ketuk dua kali di latar beranda (GestureDetector). */
    void attachDoubleTap(View home) {
        GestureDetector gestures = new GestureDetector(host.activity(),
                new GestureDetector.SimpleOnGestureListener() {
                    @Override public boolean onDown(MotionEvent e) { return true; }
                    @Override public boolean onDoubleTap(MotionEvent e) {
                        if (!host.drawerController().isOpen() && host.pref("gestureDoubleTap", true)) { performGestureAction(host.prefs().getString("gestureDoubleTapAction", "sleep")); return true; }
                        return false;
                    }
                });
        home.setOnTouchListener((v, ev) -> gestures.onTouchEvent(ev));
    }

    // ---------- Gestur khusus ----------
    private void performGestureAction(String action) {
        if (action == null) action = "none";
        switch (action) {
            case "sleep": doubleTapSleep(); break;
            case "drawer": host.drawerController().openDrawer(false); break;
            case "search": host.drawerController().openDrawer(true); break;
            case "notifications": expandNotifications(); break;
            case "settings": host.settingsScreens().openSettings(); break;
            case "stats": host.openStats(); break;
            case "hidden": host.showHidden(); break;
            default: break;
        }
    }

    String labelForGestureAction(String action) {
        return CoreLogic.labelForGestureAction(action);
    }

    /**
     * Swipe vertikal dideteksi di level Activity, jadi jalan dari mana pun
     * (grid beranda, dock, latar). Ambang 56dp + dominan vertikal supaya
     * ketuk dan scroll drawer tidak ikut terpicu.
     */
    private final int[] touchLoc = new int[2];
    // v1.78: ambang dp di-cache sekali, bukan host.dp() +
    // baca prefs berulang di tiap ACTION_MOVE.
    private int dp8 = -1, dp10, dp24, dp36, dp48, dp56;
    private boolean longPressScheduled = false;
    private void cacheThresholds() {
        if (dp8 >= 0) return;
        dp8 = host.dp(8); dp10 = dp10;
        dp24 = host.dp(24); dp36 = host.dp(36);
        dp48 = dp48; dp56 = host.dp(56);
    }

    private boolean hitsAppCell(MotionEvent ev) {
        if (host.hitsHomeChrome(ev)) return true;
        int[] loc = touchLoc;
        if (host.webSearchBar() != null) {
            host.webSearchBar().getLocationOnScreen(loc);
            float x = ev.getRawX(), y = ev.getRawY();
            if (x >= loc[0] && x < loc[0] + host.webSearchBar().getWidth()
                    && y >= loc[1] && y < loc[1] + host.webSearchBar().getHeight()) return true;
        }
        // Baris saran hanya ada di drawer: koordinat lamanya jangan
        // memblokir tekan lama beranda saat drawer tertutup.
        int groupCount = host.drawerController().isOpen() ? 3 : 2;
        for (int gi = 0; gi < groupCount; gi++) {
            ViewGroup g = gi == 0 ? host.homeCanvas()
                    : gi == 1 ? host.dockRow()
                    : host.drawerController().suggestionsRow();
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

    boolean dispatchTouchEvent(MotionEvent ev) {
        // v1.78: tanpa Trace.beginSection per event sentuh:
        // 749/1628 frame high input latency di HP user, jalur
        // ini harus sependek mungkin. Trace tetap di bindCell/
        // applyFilter/rebuildHome/loadIcon.
        return dispatchTouchTraced(ev);
    }

    private boolean dispatchTouchTraced(MotionEvent ev) {
        // Intro di atas segalanya: sentuhan hanya untuk skip,
        // tidak boleh memicu swipe/long-press beranda di belakangnya.
        if (host.isIntroOpen()) return host.superDispatchTouch(ev);
        // Mode resize widget tarik tepi (v1.56): overlay resize yang
        // punya seluruh sentuhan. Swipe halaman/drawer, cubit, dan
        // tekan lama beranda tidak boleh ikut jalan, termasuk saat
        // handle ditarik melewati ambang swipe.
        if (host.widgetController().isResizeActive()) {
            resizeStreamSwallow = true;
            host.handler().removeCallbacks(longPressRunnable);
            return host.superDispatchTouch(ev);
        }
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            resizeStreamSwallow = false;
        } else if (resizeStreamSwallow) {
            // Resize berakhir di tengah stream (Back): sisa
            // sentuhan jangan jatuh ke swipe halaman/drawer.
            if (ev.getActionMasked() == MotionEvent.ACTION_UP
                    || ev.getActionMasked()
                            == MotionEvent.ACTION_CANCEL) {
                resizeStreamSwallow = false;
            }
            return true;
        }
        // Jari kedua saat drag ikon: batalkan drag dengan aman dan
        // telan sentuhannya, supaya tidak mengetuk ikon lain /
        // meninggalkan overlay + host.isDraggingIcon() nyangkut (v1.23).
        if (host.isDraggingIcon() && ev.getActionMasked()
                == MotionEvent.ACTION_POINTER_DOWN) {
            host.cancelIconDrag();
            swipeHandled = true;
            host.handler().removeCallbacks(longPressRunnable);
            return true;
        }
        if (host.settingsScreens().isOpen() || host.isHomeMenuOpen() || host.isAppMenuOpen() || host.isFolderOpen()
                || host.isDraggingIcon()) {
            // Aksi gestur/pinch/tekan lama membuka overlay di
            // tengah stream: sisa sentuhan (termasuk UP terakhir)
            // ditelan, jangan jatuh ke sel ikon di belakangnya
            // (launch ganda di belakang Settings/drawer/folder).
            if ((swipeHandled || longPressFired)
                    && ev.getActionMasked()
                            != MotionEvent.ACTION_DOWN) {
                if (ev.getActionMasked() == MotionEvent.ACTION_UP
                        || ev.getActionMasked()
                                == MotionEvent.ACTION_CANCEL) {
                    swipeHandled = false;
                    longPressFired = false;
                    multiActive = false;
                    multiFired = false;
                    touchStreamActive = false;
                }
                return true;
            }
            return host.superDispatchTouch(ev);
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cacheThresholds();
                // Pemulihan: ACTION_DOWN baru berarti stream lama
                // sudah berakhir; scrubber yang masih aktif berarti
                // UP/CANCEL-nya hilang (power/telepon/gesture sistem),
                // jangan sampai MOVE berikutnya selalu dilewati.
                if (host.drawerController().isScrubberActive()) {
                    host.drawerController().forceEndScrub();
                }
                // Pemulihan: drag lama yang UP-nya hilang (gesture sistem)
                // jangan sampai mengunci swipe berikutnya.
                if (host.isStatsDragging()) {
                    host.settleStats(host.statsProgress() > 0.35f, 2.2f);
                }
                if (host.drawerController().isDragging()) {
                    host.drawerController().settleDrawer(host.drawerController().drawerProgress() > 0.35f, 2.2f);
                }
                host.widgetController().setTouchActive(!host.drawerController().isOpen() && !host.isStatsOpen()
                        && host.widgetController().hitsWidget(ev));
                downX = ev.getX();
                downY = ev.getY();
                lastTouchY = ev.getY();
                lastTouchX = ev.getX();
                lastTouchTime = ev.getEventTime();
                velocityY = 0f;
                velocityX = 0f;
                swipeHandled = false;
                longPressFired = false;
                multiActive = false;
                multiFired = false;
                touchStreamActive = true;
                folderSwipeId = host.folderSwipeTarget(ev);
                edgeZone = -1;
                if (!host.drawerController().isOpen()
                        && !host.isStatsOpen()
                        && host.pref("edgeGestures", false)
                        && host.homeView() != null) {
                    int zoneDp = Math.max(8, Math.min(32,
                            host.prefs().getInt("edgeZoneDp", 16)));
                    edgeZone = CoreLogic.edgeZoneIndex(
                            ev.getX(), ev.getY(),
                            host.homeView().getWidth(),
                            host.homeView().getHeight(),
                            host.dp(zoneDp));
                }
                String igTarget = host.drawerController().isOpen()
                        || host.isStatsOpen() ? null
                        : host.iconGestureTarget(ev);
                if (igTarget != null && igTarget.length() > 1) {
                    iconGestureHasUp = igTarget.charAt(0) == 'U'
                            || igTarget.charAt(0) == 'B';
                    iconGestureHasDown = igTarget.charAt(0) == 'D'
                            || igTarget.charAt(0) == 'B';
                    iconGestureKey = igTarget.substring(1);
                } else {
                    iconGestureKey = null;
                    iconGestureHasUp = false;
                    iconGestureHasDown = false;
                }
                host.handler().removeCallbacks(longPressRunnable);
                // Input tanpa buffering: drag terasa 1:1 di 120Hz.
                if (host.drawerController().isOpen() && host.drawerController().drawerView() != null) host.drawerController().drawerView().requestUnbufferedDispatch(ev);
                else if (host.isStatsOpen() && host.statsPageView() != null) host.statsPageView().requestUnbufferedDispatch(ev);
                else if (host.homeView() != null) host.homeView().requestUnbufferedDispatch(ev);
                if (!host.drawerController().isOpen() && !host.isStatsOpen() && !host.settingsScreens().isOpen() && host.pref("gestureLongPress", true)
                        && !hitsAppCell(ev)) {
                    longPressScheduled = true;
                    host.handler().postDelayed(longPressRunnable,
                            host.prefs().getInt("longPressMs", 450));
                }
                break;
            case MotionEvent.ACTION_MOVE: {
                // Sentuhan mulai di widget: widget yang punya gestur
                // (scroll/ketuk/geser tekan lama), bukan drawer/halaman.
                if (host.widgetController().isTouchActive()) break;
                // Jari di scrubber huruf drawer (v1.49): scrubber yang
                // punya gestur, jangan drag tutup drawer/scroll.
                if (host.drawerController().isScrubberActive()) break;
                if (edgeZone >= 0 && (host.isDraggingIcon()
                        || longPressFired)) {
                    // Drag ikon / menu tekan lama sudah mengambil
                    // alih: aksi tepi tidak boleh menimpanya.
                    edgeZone = -1;
                }
                if (edgeZone >= 0 && ev.getPointerCount() == 1
                        && !host.widgetController().isTouchActive()) {
                    float edx = ev.getX() - downX;
                    float edy = ev.getY() - downY;
                    if (CoreLogic.edgeGestureTriggered(edgeZone,
                            edx, edy, dp36)) {
                        int zone = edgeZone;
                        edgeZone = -1;
                        iconGestureKey = null;
                        folderSwipeId = null;
                        swipeHandled = true;
                        host.handler()
                                .removeCallbacks(longPressRunnable);
                        sendCancel(ev);
                        performGestureAction(host.prefs().getString(
                                CoreLogic.EDGE_ACTION_KEYS[zone],
                                CoreLogic.EDGE_ACTION_DEFAULTS[zone]));
                        return true;
                    }
                    if (CoreLogic.edgeGestureRelease(edgeZone,
                            edx, edy, dp24)) {
                        // Bukan swipe tepi: gestur ikon/folder/
                        // halaman/drawer berjalan pada MOVE ini.
                        edgeZone = -1;
                    } else {
                        // Masih mungkin swipe tepi: halaman/stats
                        // jangan mulai, sel tetap terima MOVE
                        // (tekan lama tetap bisa jalan).
                        break;
                    }
                }
                if (iconGestureKey != null
                        && ev.getPointerCount() == 1) {
                    float igdx = ev.getX() - downX;
                    float igdy = ev.getY() - downY;
                    int igDir = CoreLogic.iconGestureDirection(
                            igdx, igdy, dp36);
                    if ((igDir < 0 && iconGestureHasUp)
                            || (igDir > 0 && iconGestureHasDown)) {
                        String key = iconGestureKey;
                        boolean up = igDir < 0;
                        iconGestureKey = null;
                        folderSwipeId = null;
                        swipeHandled = true;
                        host.handler()
                                .removeCallbacks(longPressRunnable);
                        sendCancel(ev);
                        host.performIconGesture(key, up);
                        return true;
                    }
                    if (CoreLogic.iconGestureRelease(igdx, igdy,
                            dp24, iconGestureHasUp,
                            iconGestureHasDown)) {
                        // Lepas ke gestur halaman/drawer/notifikasi
                        // pada MOVE yang sama di bawah.
                        iconGestureKey = null;
                    } else {
                        // Masih mungkin gestur ikon: drawer/halaman
                        // jangan mulai, sel tetap terima MOVE
                        // (tekan lama drag/menu tetap bisa jalan).
                        break;
                    }
                }
                if (folderSwipeId != null && ev.getPointerCount() == 1) {
                    float fdx = ev.getX() - downX;
                    float fdy = ev.getY() - downY;
                    if (CoreLogic.isFolderSwipeUp(fdx, fdy, dp36)) {
                        String id = folderSwipeId;
                        folderSwipeId = null;
                        swipeHandled = true;
                        host.handler().removeCallbacks(longPressRunnable);
                        sendCancel(ev);
                        host.openFolderById(id);
                        return true;
                    }
                    // Gerak menyamping/bawah jelas: lepas kepemilikan,
                    // gestur halaman/notifikasi berjalan seperti biasa.
                    if (Math.abs(fdx) > dp24
                            && Math.abs(fdx) > Math.abs(fdy)
                            || fdy > dp24) {
                        folderSwipeId = null;
                    } else {
                        // Masih mungkin swipe-up folder: drawer jangan
                        // mulai drag, sel folder tetap terima MOVE
                        // (tekan lama folder tetap bisa jalan).
                        break;
                    }
                }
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
                            action = host.prefs().getString(
                                    "gesturePinchInAction", "settings");
                        } else if (ratio > 1.38f) {
                            action = host.prefs().getString(
                                    "gesturePinchOutAction", "drawer");
                        } else if (centroidY - multiCentroidY0 > dp56) {
                            action = host.prefs().getString(
                                    "gestureTwoDownAction", "notifications");
                        } else if (multiCentroidY0 - centroidY > dp56) {
                            action = host.prefs().getString(
                                    "gestureTwoUpAction", "search");
                        }
                        if (action != null) {
                            multiFired = true;
                            swipeHandled = true;
                            host.handler().removeCallbacks(longPressRunnable);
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
                if (longPressScheduled
                        && (Math.abs(dx) > dp8
                                || Math.abs(dy) > dp8)) {
                    longPressScheduled = false;
                    host.handler().removeCallbacks(longPressRunnable);
                }
                if (longPressFired) return true;
                if (host.isStatsDragging()) {
                    host.dragStatsTo(dx);
                    return true;
                }
                if (host.drawerController().isDragging()) {
                    host.drawerController().dragDrawerTo(dy);
                    return true;
                }
                if (swipeHandled) return true;
                // Geser kiri dari beranda = halaman statistik,
                // geser kanan di statistik = kembali, mengikuti jari.
                boolean horizontal = Math.abs(dx) > Math.abs(dy) * 1.2f;
                // Halaman >1 -> geser kanan kembali halaman sebelumnya.
                if (horizontal && !host.drawerController().isOpen() && !host.isStatsOpen()
                        && host.currentHomePage() > 0 && dx > dp56) {
                    host.setHomePage(host.currentHomePage() - 1, true);
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                // Geser kiri: halaman berikutnya dulu; dari halaman
                // terakhir geser kiri lagi baru Statistik.
                if (horizontal && !host.drawerController().isOpen() && !host.isStatsOpen()
                        && host.currentHomePage() < host.homePageCount() - 1
                        && dx < -dp56
                        && "stats".equals(host.prefs().getString(
                                "gestureSwipeLeftAction", "stats"))) {
                    host.setHomePage(host.currentHomePage() + 1, true);
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                // Geser kanan dari beranda: aksi pilihan user
                // (default pencarian aplikasi).
                if (horizontal && !host.drawerController().isOpen() && !host.isStatsOpen() && dx > dp56
                        && host.pref("gestureSwipeRight", true)) {
                    performGestureAction(host.prefs().getString(
                            "gestureSwipeRightAction", "none"));
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                // Geser kiri selain Statistik: tunggu ambang, lalu aksi.
                if (horizontal && !host.drawerController().isOpen() && !host.isStatsOpen() && dx < -dp56
                        && !"stats".equals(host.prefs().getString(
                                "gestureSwipeLeftAction", "stats"))) {
                    performGestureAction(host.prefs().getString(
                            "gestureSwipeLeftAction", "stats"));
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                if (horizontal && !host.drawerController().isOpen() && host.pref("drawerAnim", true)) {
                    if (!host.isStatsOpen()
                            && host.currentHomePage() >= host.homePageCount() - 1
                            && dx < -dp10
                            && "stats".equals(host.prefs().getString(
                                    "gestureSwipeLeftAction", "stats"))) {
                        host.beginStatsDrag(dx);
                        host.dragStatsTo(dx);
                        swipeHandled = true;
                        sendCancel(ev);
                        return true;
                    }
                    if (host.isStatsOpen() && dx > dp10) {
                        host.beginStatsDrag(dx);
                        host.dragStatsTo(dx);
                        swipeHandled = true;
                        sendCancel(ev);
                        return true;
                    }
                }
                if (horizontal && !host.drawerController().isOpen() && !host.pref("drawerAnim", true)
                        && Math.abs(dx) > dp56) {
                    if (!host.isStatsOpen() && dx < 0) {
                        if (host.currentHomePage() < host.homePageCount() - 1
                                && "stats".equals(host.prefs().getString(
                                "gestureSwipeLeftAction", "stats"))) {
                            host.setHomePage(host.currentHomePage() + 1, true);
                        } else {
                            host.openStats();
                        }
                    }
                    else if (host.isStatsOpen() && dx > 0) host.closeStats();
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                boolean vertical = Math.abs(dy) > Math.abs(dx) * 1.15f;
                if (!vertical) break;
                // Buka drawer: drag mengikuti jari sejak slop kecil,
                // seperti Lawnchair, bukan menunggu ambang besar.
                if (!host.drawerController().isOpen() && !host.isStatsOpen() && dy < -dp10
                        && host.pref("gestureSwipeUp", true)
                        && host.pref("drawerAnim", true)) {
                    host.drawerController().beginDrawerDrag(dy);
                    host.drawerController().dragDrawerTo(dy);
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                if (!host.drawerController().isOpen() && !host.isStatsOpen() && dy < -dp48
                        && host.pref("gestureSwipeUp", true)) {
                    host.drawerController().openDrawer(false);
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                // Tutup drawer: tarik ke bawah saat di paling atas.
                // Tarikan kecil lalu lepas = kembali terbuka (settle),
                // jadi tidak sensitif seperti keluhan sebelumnya.
                if (host.drawerController().isOpen() && dy > dp10 && host.drawerController().drawerAtTop()
                        && host.pref("drawerAnim", true)) {
                    if (host.drawerController().searchActive()) {
                        if (dy > dp24) {
                            host.drawerController().cancelSearch();
                            swipeHandled = true;
                            sendCancel(ev);
                            return true;
                        }
                    } else {
                        host.drawerController().beginDrawerDrag(dy);
                        host.drawerController().dragDrawerTo(dy);
                        swipeHandled = true;
                        sendCancel(ev);
                        return true;
                    }
                }
                // v1.91: drawerAnim mati tetap bisa tarik-tutup.
                if (host.drawerController().isOpen() && dy > dp48
                        && host.drawerController().drawerAtTop()
                        && !host.pref("drawerAnim", true)) {
                    host.drawerController().closeDrawer();
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                if (!host.drawerController().isOpen() && !host.isStatsOpen() && dy > dp48
                        && host.pref("gestureSwipeDown", true)
                        && downY < host.homeView().getHeight() * 0.4f) {
                    expandNotifications();
                    swipeHandled = true;
                    sendCancel(ev);
                    return true;
                }
                break;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                folderSwipeId = null;
                iconGestureKey = null;
                edgeZone = -1;
                if (host.widgetController().isTouchActive()) break;
                if (host.drawerController().isScrubberActive()) break;
                // Jari kedua: akhiri drag dengan settle, jangan stuck.
                host.handler().removeCallbacks(longPressRunnable);
                // Jari ketiga / pinch menyusul swipe yang sudah
                // jalan: telan, jangan reset multiFired (aksi cubit
                // bisa jalan dua kali) dan jangan mulai pinch baru.
                if (multiActive || swipeHandled || longPressFired) {
                    swipeHandled = true;
                    return true;
                }
                if (!host.drawerController().isOpen() && !host.isStatsOpen()
                        && ev.getPointerCount() >= 2) {
                    // Gestur cubit / dua jari ala Nova di beranda.
                    // Batalkan target sel dulu: tanpa ini timer
                    // tekan lama drag/menu ikon tetap jalan di
                    // tengah cubit dan UP terakhir bisa launch.
                    multiActive = true;
                    multiFired = false;
                    swipeHandled = true;
                    multiSpan0 = (float) Math.hypot(
                            ev.getX(0) - ev.getX(1),
                            ev.getY(0) - ev.getY(1));
                    multiCentroidY0 = (ev.getY(0) + ev.getY(1)) / 2f;
                    sendCancel(ev);
                    return true;
                }
                if (host.isStatsDragging()) {
                    host.settleStats(host.statsProgress()
                            > (host.statsDragWasOpen() ? 0.65f : 0.28f), 2.2f);
                    // Sisa stream ditelan sampai UP final: jari sisa
                    // tidak boleh memulai drag/swipe baru dari
                    // titik DOWN lama.
                    swipeHandled = true;
                    return true;
                }
                if (host.drawerController().isDragging()) {
                    host.drawerController().settleDrawer(host.drawerController().drawerProgress()
                            > (host.drawerController().dragWasOpen() ? 0.65f : 0.28f), 2.2f);
                    swipeHandled = true;
                    return true;
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (multiActive) {
                    // Satu jari lepas bukan akhir stream: tetap
                    // telan sampai UP/CANCEL final.
                    multiActive = false;
                    return true;
                }
                if (swipeHandled) return true;
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                folderSwipeId = null;
                iconGestureKey = null;
                edgeZone = -1;
                touchStreamActive = false;
                if (host.widgetController().isTouchActive()) {
                    host.widgetController().setTouchActive(false);
                    host.handler().removeCallbacks(longPressRunnable);
                    break;
                }
                multiActive = false;
                multiFired = false;
                host.handler().removeCallbacks(longPressRunnable);
                boolean cancelled =
                        ev.getActionMasked() == MotionEvent.ACTION_CANCEL;
                // Jari berhenti sebelum lepas: kecepatan lama tidak
                // boleh melempar halaman sendiri.
                if (cancelled
                        || ev.getEventTime() - lastTouchTime > 90L) {
                    velocityX = 0f;
                    velocityY = 0f;
                }
                if (host.isStatsDragging()) {
                    boolean open;
                    if (velocityX < -0.35f) open = true;
                    else if (velocityX > 0.35f) open = false;
                    else open = host.statsProgress()
                            > (host.statsDragWasOpen() ? 0.65f : 0.28f);
                    host.settleStats(open, Math.abs(velocityX) + 1.2f);
                    swipeHandled = false;
                    longPressFired = false;
                    return true;
                }
                if (host.drawerController().isDragging()) {
                    // Keputusan dari kecepatan lemparan + progress,
                    // sama seperti fling Lawnchair.
                    boolean open;
                    if (velocityY < -0.35f) open = true;
                    else if (velocityY > 0.35f) open = false;
                    else open = host.drawerController().drawerProgress()
                            > (host.drawerController().dragWasOpen() ? 0.65f : 0.28f);
                    if (!open) {
                        host.drawerController().hideKeyboard();
                        host.drawerController().hideWebSuggestions();
                    }
                    host.drawerController().settleDrawer(open, Math.abs(velocityY) + 1.2f);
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
        return host.superDispatchTouch(ev);
    }

    private void sendCancel(MotionEvent ev) {
        MotionEvent cancel = MotionEvent.obtain(ev);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        host.superDispatchTouch(cancel);
        cancel.recycle();
    }

    private void expandNotifications() {
        try {
            Object sb = host.activity().getSystemService("statusbar");
            sb.getClass().getMethod("expandNotificationsPanel").invoke(sb);
        } catch (Exception e) {
            host.toast("Panel notifikasi tidak bisa dibuka dari sini");
        }
    }

    private void doubleTapSleep() {
        try {
            Object pm = host.activity().getSystemService(Activity.POWER_SERVICE);
            pm.getClass().getMethod("goToSleep", long.class)
                    .invoke(pm, System.currentTimeMillis());
        } catch (Exception e) {
            // ROM menolak API sistem: bila root launcher sudah pernah
            // diizinkan (Ekosistem Mora / clear cache), pakai keyevent
            // sleep lewat root. Tanpa root jangan memunculkan prompt
            // tiba-tiba hanya karena ketuk dua kali.
            if (host.settingsScreens().rootGranted()) {
                host.settingsScreens().runRoot("input keyevent 223", (ok, out) -> {
                    if (!ok) {
                        host.toast("Ketuk dua kali untuk tidur gagal");
                    }
                });
            } else {
                host.toast("Ketuk dua kali untuk tidur butuh izin sistem/root di ROM ini");
            }
        }
    }
}
