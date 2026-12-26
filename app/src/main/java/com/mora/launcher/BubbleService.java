package com.mora.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * App Bubbles ala Android 17 (v1.65) untuk LineageOS Android 16.
 *
 * Batas jujurnya: launcher biasa tidak bisa menjalankan aplikasi
 * lain melayang, dan Android 16 tidak punya App Bubbles sistem.
 * Yang nyata di sini ada dua lapis:
 * 1. Jendela melayang = freeform windowing sistem, dibuka lewat
 *    root (CoreLogic.bubbleLaunchScript: enable_freeform_support
 *    + am start --windowingMode 5, diverifikasi dumpsys task
 *    mode=freeform). ROM yang menolak freeform membuka aplikasi
 *    fullscreen dan toast bilang apa adanya, bukan UI palsu.
 * 2. Bubble melayang = overlay TYPE_APPLICATION_OVERLAY milik
 *    Mora sendiri (izin tampil di atas aplikasi lain): maks 5,
 *    yang keenam menggantikan yang tertua seperti Android 17,
 *    ketuk membuka lagi jendelanya, seret ke X di bawah untuk
 *    membuang bubble (aplikasinya tidak dibunuh). v1.71:
 *    ketuk ikon bubble = toggle buka/minimize panel
 *    (minimize lewat HOME + verifikasi dumpsys, ketuk lagi
 *    membuka lagi), handle overlay di atas panel untuk
 *    menyeret jendela freeform (am task resize, diverifikasi
 *    bounds dumpsys). Sedekat mungkin dengan Bubble Apps
 *    Android 17; batasnya: ini bukan fitur sistem, panel
 *    adalah jendela freeform ROM dan minimize HOME ikut
 *    meminimize bubble lain yang terbuka.
 *
 * v1.72 animasi ala Android 17: bubble morph membesar saat
 * panel buka, menyusut saat minimize, snap tepi elastis
 * (overshoot), zona X membesar + tarikan magnetik saat bubble
 * dekat, handle/menu fade-scale. Semua ViewPropertyAnimator/
 * ValueAnimator vsync (mengikuti refresh 120Hz), transform/
 * alpha saja, tanpa alokasi per frame; panel tetap jendela
 * freeform nyata lewat root, bukan gambar panel palsu.
 *
 * v1.75: tumpukan tepi = SATU window overlay container
 * berisi semua bubble + badge plus. Drag menggerakkan satu
 * window saja per frame vsync, jadi semua ikon mengikuti
 * bersama real-time (sebelumnya tiap bubble window sendiri
 * dan hanya yang diseret yang bergerak) dan tanpa IPC
 * WindowManager berulang yang bikin lag di 120Hz.
 *
 * Service foreground khusus supaya bubble tidak dibunuh sistem
 * saat launcher ke background; berhenti sendiri saat bubble
 * terakhir dibuang. Tanpa timer/background berkala: root hanya
 * jalan saat bubble ditambah/diketuk.
 */
public class BubbleService extends Service {

    static final String ACTION_ADD = "com.mora.launcher.BUBBLE_ADD";
    private static final int MAX_BUBBLES = 5;
    private static final int NOTIF_ID = 1651;
    private static final String CHANNEL = "mora_bubbles";

    private static class Bubble {
        String pkg, cls, label;
        View view;
        WindowManager.LayoutParams lp;
        GradientDrawable bg;
        // v1.71 toggle + handle geser panel.
        boolean expanded;
        int taskId = -1;
        int[] bounds; // l,t,r,b jendela freeform, null bila ?
        View handle;
        WindowManager.LayoutParams handleLp;
        boolean resizeBusy;
        // Patch audit v1.71: bubble sudah dibuang, callback
        // launch/restore yang telat tidak boleh memunculkan
        // handle yatim lagi.
        boolean removed;
        // v1.81 guard race tap: naik tiap toggle, callback
        // root generasi lama diabaikan.
        int toggleGen;
        View menu;
        int[] pendingBounds;
        long lastResizeMs;
    }

    private WindowManager wm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Bubble> bubbles = new ArrayList<>();
    private View dismissZone;
    private WindowManager.LayoutParams dismissLp;
    private boolean handleWatchBusy;
    // v1.73: metrik di-cache, drag di-coalesce per frame
    // Choreographer (120Hz), tanpa root/getResources per MOVE.
    private int screenW, screenH, bubbleSizePx;
    private float densityF = 1f;
    private Bubble activeBubble;
    private View barView;
    private WindowManager.LayoutParams barLp;
    private boolean edgeHidden;
    // v1.74 tumpukan tepi: semua bubble minimize bergabung
    // jadi 1 tumpukan, plus badge untuk tambah bubble.
    private int stackX = -1, stackY = -1;
    private View plusView;
    // v1.75 container tumpukan: satu window untuk semua
    // bubble tepi + badge plus.
    private FrameLayout stackView;
    private WindowManager.LayoutParams stackLp;
    private android.animation.ValueAnimator stackAnimator;
    private static final android.view.animation.Interpolator
            DECELERATE = new android.view.animation.DecelerateInterpolator();
    private static final android.view.animation.Interpolator
            DECELERATE_16 = new android.view.animation.DecelerateInterpolator(1.6f);
    private float dismissScaleTarget = 1f;
    private View outlineView;
    private WindowManager.LayoutParams outlineLp;
    private boolean bubbleFramePending;
    private boolean handleFramePending;
    // v1.76 anti-lag buka/tutup: shell root persisten (su
    // tidak di-spawn ulang tiap ketuk), ikon di-cache (bar
    // tidak query PackageManager tiap tampil), settings
    // freeform hanya ditulis sekali per proses.
    private final java.util.Map<String, Drawable> iconCache =
            new java.util.HashMap<>();
    private boolean freeformSettingsDone;
    private Process rootProc;
    private BufferedWriter rootIn;
    private final java.util.ArrayDeque<RootCallback> rootQueue =
            new java.util.ArrayDeque<>();
    private RootCallback rootCurrent;
    private int rootSeq;
    private final StringBuilder rootBuf = new StringBuilder();

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        refreshMetrics();
        startForegroundWithNotification();
    }

    private void startForegroundWithNotification() {
        try {
            NotificationManager nm = (NotificationManager)
                    getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL, "App Bubbles",
                        NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
            Intent open = new Intent(this, MainActivity.class);
            PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL)
                    : new Notification.Builder(this);
            Notification n = b
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Mora App Bubbles")
                    .setContentText("Bubble melayang aktif · "
                            + "seret ke X untuk membuang")
                    .setContentIntent(pi)
                    .setOngoing(true)
                    .build();
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n,
                        android.content.pm.ServiceInfo
                                .FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception ignored) {
            // Tanpa foreground service bubble tetap dicoba; sistem
            // bisa membunuh service lebih cepat, bukan crash.
        }
    }

    @Override public int onStartCommand(Intent intent, int flags,
                                        int startId) {
        if (intent != null && ACTION_ADD.equals(intent.getAction())) {
            String pkg = intent.getStringExtra("pkg");
            String cls = intent.getStringExtra("cls");
            String label = intent.getStringExtra("label");
            if (pkg != null && cls != null) {
                addBubble(pkg, cls, label == null ? pkg : label);
            }
        }
        if (bubbles.isEmpty()) stopSelf();
        return START_NOT_STICKY;
    }

    private int dp(float v) {
        return Math.round(v * densityF);
    }

    /** v1.98: panel bubble ikut Glass frosted Monet bila
     *  toggle menyala; mati = warna persis lama. Dibaca
     *  hanya saat permukaan dibuat, bukan per frame. */
    /** v2.1 kaca es putih: teks panel bubble gelap. */
    private int panelText() {
        try {
            FrostedMonet.resolveStyle(getSharedPreferences(
                    "mora_launcher", MODE_PRIVATE));
            if (getSharedPreferences("mora_launcher",
                    MODE_PRIVATE).getBoolean(
                            "frostedMonet", true)) {
                return FrostedMonet.from(this, FrostedMonet.resolveStyle(getSharedPreferences("mora_launcher", MODE_PRIVATE)), getSharedPreferences("mora_launcher", MODE_PRIVATE)).text;
            }
        } catch (Exception ignored) { }
        return Color.WHITE;
    }

    private GradientDrawable panelBg(int color, float radiusDp,
            int strokeColor) {
        try {
            FrostedMonet.resolveStyle(getSharedPreferences(
                    "mora_launcher", MODE_PRIVATE));
            if (getSharedPreferences("mora_launcher",
                    MODE_PRIVATE).getBoolean(
                            "frostedMonet", true)) {
                android.util.DisplayMetrics dm =
                        getResources().getDisplayMetrics();
                return FrostedMonet.drawable(
                        FrostedMonet.from(this, FrostedMonet.resolveStyle(getSharedPreferences("mora_launcher", MODE_PRIVATE)), getSharedPreferences("mora_launcher", MODE_PRIVATE)), dp(radiusDp),
                        dp(1), 1.6f,
                        FrostedMonet.clampIntensity(
                                getSharedPreferences(
                                        "mora_launcher",
                                        MODE_PRIVATE).getInt(
                                        "frostedIntensity",
                                        FrostedMonet
                                                .INTENSITY_DEFAULT)),
                        FrostedMonet.backdrop(this, FrostedMonet.resolveStyle(getSharedPreferences("mora_launcher", MODE_PRIVATE))),
                        dm.widthPixels, dm.heightPixels);
            }
        } catch (Exception ignored) { }
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(dp(radiusDp));
        bg.setColor(color);
        if (strokeColor != 0) bg.setStroke(dp(1), strokeColor);
        return bg;
    }

    private void refreshMetrics() {
        android.util.DisplayMetrics dm =
                getResources().getDisplayMetrics();
        densityF = dm.density;
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
        bubbleSizePx = dp(56);
    }

    /** Bounds panel ala video Android 17: kartu besar membulat
     *  di bawah bubble bar atas, hampir selebar layar. */
    private int[] defaultBounds() {
        int m = dp(12);
        return new int[]{m, dp(96), screenW - m,
                screenH - dp(28)};
    }

    private void addBubble(String pkg, String cls, String label) {
        if (!Settings.canDrawOverlays(this)) {
            toast("Izin bubble melayang belum diberikan");
            stopSelf();
            return;
        }
        // Sudah ada: pindah ke urutan terbaru, buka lagi saja.
        for (Bubble b : bubbles) {
            if (b.pkg.equals(pkg) && b.cls.equals(cls)) {
                bubbles.remove(b);
                bubbles.add(b);
                launchBubble(b);
                return;
            }
        }
        // Maks 5 seperti Android 17: keenam menggantikan tertua.
        while (bubbles.size() >= MAX_BUBBLES) {
            removeBubble(bubbles.get(0), false);
        }
        Bubble b = new Bubble();
        b.pkg = pkg;
        b.cls = cls;
        b.label = label;
        b.view = makeBubbleView(b);
        refreshMetrics();
        int size = bubbleSizePx;
        b.lp = new WindowManager.LayoutParams(size, size,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams
                                .TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        b.lp.gravity = Gravity.TOP | Gravity.START;
        if (stackX < 0) {
            stackX = screenW - size - dp(6);
            stackY = dp(140);
        }
        b.lp.x = stackX;
        b.lp.y = stackY;
        bubbles.add(b);
        if (!edgeHidden) {
            layoutStack(false);
            if (stackView == null
                    || stackView.getParent() == null) {
                bubbles.remove(b);
                toast("Bubble tidak bisa ditampilkan");
                if (bubbles.isEmpty()) stopSelf();
                return;
            }
        }
        popIn(b);
        launchBubble(b);
    }

    private Drawable bubbleIcon(Bubble b) {
        String key = b.pkg + "/" + b.cls;
        Drawable d = iconCache.get(key);
        if (d != null) return d;
        try {
            d = getPackageManager().getActivityIcon(
                    new ComponentName(b.pkg, b.cls));
        } catch (Exception ignored) {
            try {
                d = getPackageManager()
                        .getApplicationIcon(b.pkg);
            } catch (Exception ignored2) { }
        }
        if (d != null) iconCache.put(key, d);
        return d;
    }

    private View makeBubbleView(Bubble b) {
        FrameLayout wrap = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.rgb(22, 52, 58));
        bg.setStroke(dp(2), Color.rgb(255, 92, 138));
        b.bg = bg;
        wrap.setBackground(bg);
        wrap.setElevation(dp(8));
        wrap.setContentDescription("Bubble " + b.label
                + ", ketuk untuk membuka atau menyembunyikan "
                + "panel, seret ke X untuk membuang");
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(bubbleIcon(b));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                dp(40), dp(40));
        ilp.gravity = Gravity.CENTER;
        // Ikon anak tidak boleh menelan sentuhan (v1.69): semua
        // sentuhan milik wrap supaya drag bubble selalu jalan.
        icon.setClickable(false);
        icon.setFocusable(false);
        icon.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        wrap.setClickable(true);
        wrap.setFocusable(false);
        wrap.addView(icon, ilp);
        attachBubbleTouch(wrap, b);
        return wrap;
    }

    private void attachBubbleTouch(View view, Bubble b) {
        final float[] down = new float[2];
        final int[] start = new int[2];
        final boolean[] dragged = new boolean[1];
        // v1.76 animasi seret ala video: kecepatan jari
        // menggerakkan stretch, miring, dan ekor tumpukan.
        final float[] lastPos = new float[2];
        final float[] vel = new float[2];
        final long[] lastT = new long[1];
        view.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    // Batalkan snap/gather yang jalan supaya
                    // tumpukan langsung mengikuti jari.
                    if (stackAnimator != null) {
                        stackAnimator.cancel();
                        stackAnimator = null;
                    }
                    for (Bubble o : bubbles) {
                        if (o.view != null) {
                            o.view.animate().cancel();
                            o.view.setTranslationX(0f);
                            o.view.setTranslationY(0f);
                        }
                    }
                    if (stackView != null) {
                        stackView.animate().cancel();
                        stackView.animate().scaleX(0.94f)
                                .scaleY(0.94f)
                                .setDuration(90).start();
                    }
                    down[0] = ev.getRawX();
                    down[1] = ev.getRawY();
                    lastPos[0] = down[0]; lastPos[1] = down[1];
                    vel[0] = 0f; vel[1] = 0f;
                    lastT[0] = ev.getEventTime();
                    // Jangkar tumpukan, bukan posisi bubble ini:
                    // semua ikon bergerak bersama (v1.75).
                    start[0] = stackX;
                    start[1] = stackY;
                    dragged[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = ev.getRawX() - down[0];
                    float dy = ev.getRawY() - down[1];
                    float slop = dp(6);
                    if (!dragged[0]
                            && dx * dx + dy * dy > slop * slop) {
                        dragged[0] = true;
                        v.performHapticFeedback(
                                android.view.HapticFeedbackConstants
                                        .LONG_PRESS);
                        if (stackView != null) {
                            stackView.animate().cancel();
                            stackView.animate().scaleX(1.1f)
                                    .scaleY(1.1f)
                                    .setDuration(140)
                                    .setInterpolator(new android.view
                                            .animation
                                            .OvershootInterpolator(2f))
                                    .start();
                        }
                        showDismissZone();
                    }
                    if (dragged[0]) {
                        // Kecepatan terhaluskan (px/ms).
                        long now = ev.getEventTime();
                        long dt = Math.max(1L, now - lastT[0]);
                        float ivx = (ev.getRawX() - lastPos[0]) / dt;
                        float ivy = (ev.getRawY() - lastPos[1]) / dt;
                        vel[0] += (ivx - vel[0]) * 0.45f;
                        vel[1] += (ivy - vel[1]) * 0.45f;
                        lastPos[0] = ev.getRawX();
                        lastPos[1] = ev.getRawY();
                        lastT[0] = now;
                        int sw = screenW;
                        int sh = screenH;
                        int size = bubbleSizePx;
                        // Jangkar tumpukan mengikuti jari 1:1;
                        // semua ikon di container ikut karena
                        // yang pindah satu window saja.
                        stackX = Math.max(0, Math.min(
                                start[0] + Math.round(dx),
                                sw - size));
                        stackY = Math.max(0, Math.min(
                                start[1] + Math.round(dy),
                                sh - size));
                        syncStackLogical();
                        // Tarikan magnetik ke X: makin dekat,
                        // tumpukan makin tertarik + menyusut
                        // ke arah X seperti Android 17.
                        boolean overX = overDismiss(b);
                        if (overX) {
                            int zx = sw / 2 - size / 2;
                            int zy = sh - dp(36) - dp(36)
                                    - size / 2;
                            stackX += Math.round(
                                    (zx - b.lp.x) * 0.22f);
                            stackY += Math.round(
                                    (zy - b.lp.y) * 0.22f);
                            syncStackLogical();
                        }
                        applyDragStretch(vel[0], vel[1], overX);
                        scheduleStackFrame();
                        highlightDismiss(b);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    settleDragStretch();
                    if (stackView != null) {
                        stackView.animate().cancel();
                        stackView.animate().scaleX(1f).scaleY(1f)
                                .rotation(0f)
                                .setDuration(260)
                                .setInterpolator(new android.view
                                        .animation
                                        .OvershootInterpolator(2.2f))
                                .start();
                    }
                    hideDismissZone();
                    if (!dragged[0]) {
                        if (ev.getActionMasked()
                                == MotionEvent.ACTION_UP) {
                            toggleBubble(b);
                        }
                    } else if (ev.getActionMasked()
                            == MotionEvent.ACTION_UP
                            && overDismiss(b)) {
                        removeBubble(b, true);
                    } else {
                        snapToEdge(b);
                    }
                    return true;
                default:
                    return false;
            }
        });
    }


    /** v1.76 stretch seret ala video Android 17: tumpukan
     *  memanjang searah gerak, miring mengikuti kecepatan
     *  horizontal, ikon belakang tertinggal (ekor) dan
     *  menyebar seperti kipas. Transform saja, tanpa
     *  alokasi, dipanggil per MOVE yang sudah di-coalesce
     *  ke frame container. */
    private void applyDragStretch(float vx, float vy,
                                  boolean overX) {
        if (stackView == null) return;
        float speed = (float) Math.sqrt(vx * vx + vy * vy);
        float stretch = Math.min(0.34f, speed * 0.16f);
        float base = overX ? 0.88f : 1.1f;
        // Memanjang di sumbu gerak dominan, menyempit tegak
        // lurusnya (squash-and-stretch).
        float ax = Math.abs(vx), ay = Math.abs(vy);
        float sx = base * (1f + stretch * (ax / (ax + ay + 0.001f))
                - stretch * 0.45f * (ay / (ax + ay + 0.001f)));
        float sy = base * (1f + stretch * (ay / (ax + ay + 0.001f))
                - stretch * 0.45f * (ax / (ax + ay + 0.001f)));
        stackView.setScaleX(sx);
        stackView.setScaleY(sy);
        stackView.setRotation(Math.max(-14f,
                Math.min(14f, vx * 7f)));
        int n = bubbles.size();
        for (int i = 0; i < n; i++) {
            Bubble o = bubbles.get(i);
            if (o.view == null) continue;
            int depth = n - 1 - i;
            if (depth == 0) {
                o.view.setTranslationX(0f);
                o.view.setTranslationY(0f);
                continue;
            }
            // Ekor: makin belakang makin tertinggal dan
            // menyebar menjauhi arah gerak.
            float lag = depth * dp(7);
            o.view.setTranslationX(Math.max(-dp(34),
                    Math.min(dp(34), -vx * lag)));
            o.view.setTranslationY(Math.max(-dp(34),
                    Math.min(dp(34), -vy * lag))
                    + depth * dp(2));
            float sc = 1f - depth * 0.05f
                    + Math.min(0.1f, speed * 0.04f);
            o.view.setScaleX(sc);
            o.view.setScaleY(sc);
        }
    }

    /** Lepas seret: ekor/kipas berkumpul lagi elastis. */
    private void settleDragStretch() {
        for (Bubble o : bubbles) {
            if (o.view == null) continue;
            o.view.animate().cancel();
            o.view.animate().translationX(0f).translationY(0f)
                    .scaleX(1f).scaleY(1f)
                    .setDuration(300)
                    .setInterpolator(new android.view.animation
                            .OvershootInterpolator(1.9f))
                    .start();
        }
    }

    // ---- Animasi v1.72 (transform/alpha, vsync) ----

    /** Morph membesar: bubble memantul membesar saat panel
     *  buka, lalu menetap. OvershootInterpolator = elastis. */
    private void morphExpand(Bubble b) {
        if (b.view == null) return;
        b.view.animate().cancel();
        b.view.setScaleX(0.72f);
        b.view.setScaleY(0.72f);
        b.view.setAlpha(0.6f);
        b.view.animate().scaleX(1.18f).scaleY(1.18f).alpha(1f)
                .setDuration(220)
                .setInterpolator(new android.view.animation
                        .OvershootInterpolator(2.2f))
                .withEndAction(() -> {
                    if (b.view != null) b.view.animate()
                            .scaleX(1f).scaleY(1f)
                            .setDuration(160)
                            .setInterpolator(new android.view
                                    .animation
                                    .DecelerateInterpolator())
                            .start();
                }).start();
    }

    /** Menyusut saat minimize: bubble mengecil lalu kembali
     *  ke ukuran tepi dengan pantulan kecil. */
    private void morphShrink(Bubble b) {
        if (b.view == null) return;
        b.view.animate().cancel();
        b.view.animate().scaleX(0.68f).scaleY(0.68f)
                .alpha(0.55f).setDuration(190)
                .setInterpolator(new android.view.animation
                        .AccelerateInterpolator())
                .withEndAction(() -> {
                    if (b.view != null) b.view.animate()
                            .scaleX(1f).scaleY(1f).alpha(0.85f)
                            .setDuration(260)
                            .setInterpolator(new android.view
                                    .animation
                                    .OvershootInterpolator(1.8f))
                            .start();
                }).start();
    }

    /** Pop masuk bubble baru dari tepi. */
    private void popIn(Bubble b) {
        if (b.view == null) return;
        b.view.setScaleX(0.3f);
        b.view.setScaleY(0.3f);
        b.view.setAlpha(0f);
        b.view.animate().scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(340)
                .setInterpolator(new android.view.animation
                        .OvershootInterpolator(2.4f)).start();
    }

    /** Fade+scale masuk untuk handle/menu overlay. */
    private void fadeScaleIn(View v) {
        if (v == null) return;
        v.animate().cancel();
        v.setAlpha(0f);
        v.setScaleX(0.86f);
        v.setScaleY(0.86f);
        v.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(200)
                .setInterpolator(new android.view.animation
                        .DecelerateInterpolator()).start();
    }

    // ---- Container tumpukan tepi (v1.75) ----
    // Satu window overlay berisi semua bubble + badge plus.
    // stackX/stackY = posisi logis bubble teratas; bubble
    // lain offset diagonal kecil ke arah tengah layar.
    // Drag/snap hanya menggerakkan container ini, jadi
    // semua ikon mengikuti bersama real-time dengan satu
    // updateViewLayout per frame vsync (120Hz), bukan satu
    // IPC WindowManager per bubble per MOVE.

    private int stackPad() { return dp(14); }

    private boolean stackRight() {
        return stackX + bubbleSizePx / 2 >= screenW / 2;
    }

    /** Posisi logis tiap bubble dari jangkar tumpukan. */
    private void syncStackLogical() {
        boolean right = stackRight();
        int n = bubbles.size();
        for (int i = 0; i < n; i++) {
            Bubble o = bubbles.get(i);
            if (o.lp == null) continue;
            int depth = n - 1 - i;
            o.lp.x = stackX + (right ? -1 : 1) * depth * dp(4);
            o.lp.y = stackY + depth * dp(4);
        }
    }

    private void ensureStackView() {
        if (stackView != null) return;
        stackView = new FrameLayout(this);
        // Anak boleh menggambar melewati batasnya sendiri
        // (skala morph/shadow) tanpa terpotong container.
        stackView.setClipChildren(false);
        stackView.setClipToPadding(false);
        stackLp = new WindowManager.LayoutParams(
                bubbleSizePx, bubbleSizePx,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams
                                .TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams
                                .FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams
                                .FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        stackLp.gravity = Gravity.TOP | Gravity.START;
    }

    /** Tata container + anak-anaknya dari stackX/stackY.
     *  gather=true: anak meluncur dari posisi logis lama ke
     *  slot tumpukan (transform saja, tanpa IPC tambahan). */
    private void layoutStack(boolean gather) {
        if (edgeHidden || bubbles.isEmpty()) return;
        refreshMetrics();
        ensureStackView();
        int size = bubbleSizePx;
        int pad = stackPad();
        if (stackX < 0) stackX = screenW - size - dp(6);
        if (stackY < 0) stackY = dp(140);
        stackX = Math.max(dp(6),
                Math.min(stackX, screenW - size - dp(6)));
        stackY = Math.max(dp(48),
                Math.min(stackY, screenH - size - dp(48)));
        boolean right = stackRight();
        int n = bubbles.size();
        int maxDepth = Math.max(0, n - 1);
        int off = maxDepth * dp(4);
        // Posisi logis lama untuk animasi berkumpul.
        int[] oldX = new int[n];
        int[] oldY = new int[n];
        for (int i = 0; i < n; i++) {
            Bubble o = bubbles.get(i);
            oldX[i] = o.lp != null ? o.lp.x : stackX;
            oldY[i] = o.lp != null ? o.lp.y : stackY;
        }
        syncStackLogical();
        stackLp.width = pad * 2 + size + off;
        stackLp.height = pad * 2 + size + off;
        stackLp.x = stackX - pad - (right ? off : 0);
        stackLp.y = stackY - pad;
        for (int i = 0; i < n; i++) {
            Bubble o = bubbles.get(i);
            if (o.removed || o.view == null) continue;
            int depth = n - 1 - i;
            FrameLayout.LayoutParams clp =
                    new FrameLayout.LayoutParams(size, size);
            clp.leftMargin = pad + (right
                    ? (maxDepth - depth) * dp(4)
                    : depth * dp(4));
            clp.topMargin = pad + depth * dp(4);
            if (o.view.getParent() != stackView) {
                if (o.view.getParent() instanceof android.view
                        .ViewGroup) {
                    ((android.view.ViewGroup) o.view.getParent())
                            .removeView(o.view);
                }
                stackView.addView(o.view, clp);
            } else {
                o.view.setLayoutParams(clp);
            }
            // Urutan gambar: tertua di bawah, terbaru di atas.
            stackView.bringChildToFront(o.view);
            if (gather) {
                float tx = oldX[i] - o.lp.x;
                float ty = oldY[i] - o.lp.y;
                if (tx != 0f || ty != 0f) {
                    o.view.animate().cancel();
                    o.view.setTranslationX(tx);
                    o.view.setTranslationY(ty);
                    o.view.animate().translationX(0f)
                            .translationY(0f)
                            .setDuration(300)
                            .setInterpolator(new android.view
                                    .animation
                                    .DecelerateInterpolator(1.6f))
                            .start();
                }
            }
        }
        showPlus();
        if (plusView != null) {
            stackView.bringChildToFront(plusView);
        }
        if (stackView.getParent() == null) {
            try { wm.addView(stackView, stackLp); }
            catch (Exception ignored) { }
        } else {
            try { wm.updateViewLayout(stackView, stackLp); }
            catch (Exception ignored) { }
        }
    }

    /** Pindahkan container mengikuti stackX/stackY sekarang
     *  (jalur drag/snap: satu update window saja). */
    private void moveStackWindow() {
        if (stackView == null || stackLp == null
                || stackView.getParent() == null) return;
        int pad = stackPad();
        int off = Math.max(0, bubbles.size() - 1) * dp(4);
        stackLp.x = stackX - pad - (stackRight() ? off : 0);
        stackLp.y = stackY - pad;
        try { wm.updateViewLayout(stackView, stackLp); }
        catch (Exception ignored) { }
    }

    private void hideStackWindow() {
        if (stackAnimator != null) {
            stackAnimator.cancel();
            stackAnimator = null;
        }
        if (stackView != null && stackView.getParent() != null) {
            try { wm.removeView(stackView); }
            catch (Exception ignored) { }
        }
    }

    private void snapToEdge(Bubble b) {
        int size = bubbleSizePx;
        int targetX = stackX + size / 2 < screenW / 2
                ? dp(6) : screenW - size - dp(6);
        int targetY = Math.max(dp(48),
                Math.min(stackY, screenH - size - dp(48)));
        int fromX = stackX;
        int fromY = stackY;
        if (stackAnimator != null) stackAnimator.cancel();
        android.animation.ValueAnimator anim =
                android.animation.ValueAnimator.ofFloat(0f, 1f);
        stackAnimator = anim;
        anim.setDuration(320);
        // Elastis: melewati tepi sedikit lalu kembali.
        anim.setInterpolator(new android.view.animation
                .OvershootInterpolator(1.6f));
        anim.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            stackX = Math.round(fromX + (targetX - fromX) * f);
            stackY = Math.round(fromY + (targetY - fromY) * f);
            syncStackLogical();
            moveStackWindow();
        });
        anim.addListener(new android.animation
                .AnimatorListenerAdapter() {
            private boolean cancelled = false;
            @Override public void onAnimationEnd(
                    android.animation.Animator a) {
                if (stackAnimator == a) stackAnimator = null;
                // v1.91: cancel (DOWN di tengah snap) tidak
                // teleport stack ke target di bawah jari.
                if (cancelled) return;
                stackX = targetX; stackY = targetY;
                layoutStack(false);
            }
            @Override public void onAnimationCancel(
                    android.animation.Animator a) {
                cancelled = true;
                if (stackAnimator == a) stackAnimator = null;
            }
        });
        anim.start();
    }

    /** Semua bubble tepi bergabung 1 tumpukan. */
    private void restackEdge(boolean animate) {
        layoutStack(animate);
    }

    private void showPlus() {
        if (edgeHidden || bubbles.isEmpty()) return;
        ensureStackView();
        if (plusView == null) {
            TextView t = new TextView(this);
            t.setText("+");
            t.setTextSize(20);
            t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            t.setTextColor(Color.WHITE);
            t.setGravity(Gravity.CENTER);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(Color.rgb(255, 92, 138));
            bg.setStroke(dp(2), Color.WHITE);
            t.setBackground(bg);
            t.setElevation(dp(12));
            t.setContentDescription("Tambah bubble");
            t.setOnClickListener(v -> {
                Intent i = new Intent(this, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { startActivity(i); }
                catch (Exception ignored) { }
                toast("Tekan lama aplikasi lalu Bubble");
            });
            plusView = t;
        }
        int sz = dp(30);
        int pad = stackPad();
        int off = Math.max(0, bubbles.size() - 1) * dp(4);
        FrameLayout.LayoutParams clp =
                new FrameLayout.LayoutParams(sz, sz);
        // Pojok atas tumpukan, sisi menghadap tengah layar.
        clp.leftMargin = stackRight()
                ? pad + off - dp(10)
                : pad + bubbleSizePx - dp(20);
        clp.topMargin = pad - dp(10);
        if (plusView.getParent() != stackView) {
            if (plusView.getParent() instanceof android.view
                    .ViewGroup) {
                ((android.view.ViewGroup) plusView.getParent())
                        .removeView(plusView);
            }
            stackView.addView(plusView, clp);
            fadeScaleIn(plusView);
        } else {
            plusView.setLayoutParams(clp);
        }
        plusView.setVisibility(View.VISIBLE);
    }

    private void hidePlus() {
        if (plusView != null) {
            plusView.setVisibility(View.GONE);
        }
    }


    /** Angkat bubble ke lapisan teratas overlay (v1.69): jendela
     *  freeform yang baru muncul bisa menutupi bubble sehingga
     *  sentuhan drag tidak sampai. Remove+add memindahkannya ke
     *  urutan window paling atas. */
    private void bringBubbleToFront(Bubble b) {
        if (!bubbles.contains(b)) return;
        if (edgeHidden) {
            // Mode bubble bar: yang diangkat bar + handle,
            // bubble tepi tetap tersembunyi seperti video.
            if (barView != null && barView.getParent() != null) {
                try {
                    wm.removeView(barView);
                    wm.addView(barView, barLp);
                } catch (Exception ignored) { }
            }
        } else if (stackView != null
                && stackView.getParent() != null) {
            try {
                wm.removeView(stackView);
                wm.addView(stackView, stackLp);
            } catch (Exception ignored) { }
        }
        if (b.handle != null && b.expanded
                && (activeBubble == null || b == activeBubble)
                && b.handle.getParent() != null) {
            try {
                wm.removeView(b.handle);
                wm.addView(b.handle, b.handleLp);
            } catch (Exception ignored) { }
        }
    }

    private void showDismissZone() {
        if (dismissZone != null) return;
        TextView x = new TextView(this);
        x.setText("✕");
        x.setTextSize(28);
        x.setTextColor(Color.WHITE);
        x.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.argb(200, 176, 48, 48));
        x.setBackground(bg);
        x.setContentDescription("Buang bubble");
        int size = dp(72);
        dismissLp = new WindowManager.LayoutParams(size, size,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams
                                .TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        dismissLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        dismissLp.y = dp(36);
        dismissZone = x;
        x.setScaleX(0.4f);
        x.setScaleY(0.4f);
        x.setAlpha(0f);
        try { wm.addView(dismissZone, dismissLp); }
        catch (Exception ignored) { dismissZone = null; }
        if (dismissZone != null) dismissZone.animate()
                .scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(220)
                .setInterpolator(new android.view.animation
                        .OvershootInterpolator(2.4f)).start();
    }

    private boolean overDismiss(Bubble b) {
        int cx = b.lp.x + bubbleSizePx / 2;
        int cy = b.lp.y + bubbleSizePx / 2;
        int zx = screenW / 2;
        int zy = screenH - dp(72);
        int dx = cx - zx, dy = cy - zy, r = dp(64);
        return dx * dx + dy * dy < r * r;
    }

    /** Coalesce updateViewLayout container: maks sekali per
     *  frame vsync, MOVE sentuh 120Hz+ tidak menumpuk IPC
     *  WindowManager. Callback membaca stackX/stackY
     *  terbaru, jadi tidak ada posisi basi yang tertinggal. */
    private void scheduleStackFrame() {
        if (bubbleFramePending) return;
        bubbleFramePending = true;
        Choreographer.getInstance().postFrameCallback(t -> {
            bubbleFramePending = false;
            if (!edgeHidden) moveStackWindow();
        });
    }

    private void highlightDismiss(Bubble b) {
        if (dismissZone == null) return;
        // X membesar halus saat bubble di atasnya.
        float s = overDismiss(b) ? 1.38f : 1f;
        if (dismissScaleTarget != s) {
            dismissScaleTarget = s;
            dismissZone.animate().cancel();
            dismissZone.animate().scaleX(s).scaleY(s)
                    .setDuration(150)
                    .setInterpolator(new android.view.animation
                            .OvershootInterpolator(2f)).start();
        }
    }

    private void hideDismissZone() {
        dismissScaleTarget = 1f;
        if (dismissZone == null) return;
        try { wm.removeView(dismissZone); } catch (Exception ignored) { }
        dismissZone = null;
    }

    private void removeBubble(Bubble b, boolean announce) {
        b.removed = true;
        b.expanded = false;
        bubbles.remove(b);
        hideHandle(b);
        if (activeBubble == b) {
            activeBubble = null;
            hideBubbleBar(true);
        } else if (barView != null && activeBubble != null) {
            showBubbleBar(activeBubble);
        }
        if (announce && b.view != null) {
            // Menyusut hilang ke X.
            View v = b.view;
            v.animate().cancel();
            v.animate().scaleX(0.1f).scaleY(0.1f).alpha(0f)
                    .setDuration(200)
                    .setInterpolator(new android.view.animation
                            .AccelerateInterpolator())
                    .withEndAction(() -> {
                        if (stackView != null) {
                            stackView.removeView(v);
                        }
                        if (!bubbles.isEmpty() && !edgeHidden) {
                            layoutStack(true);
                        }
                    }).start();
            toast("Bubble " + b.label + " dibuang");
        } else {
            if (stackView != null) stackView.removeView(b.view);
            if (!bubbles.isEmpty() && !edgeHidden) {
                layoutStack(true);
            }
        }
        if (bubbles.isEmpty()) {
            hidePlus();
            hideStackWindow();
        }
        if (bubbles.isEmpty() && !announce) stopSelf();
        else if (bubbles.isEmpty()) {
            handler.postDelayed(() -> {
                if (bubbles.isEmpty()) stopSelf();
            }, 240);
        }
    }

    /** Buka jendela freeform lewat root. v1.76: UI
     *  optimistis SEKETIKA (morph + bar + handle dari
     *  bounds cache) tanpa menunggu root/dumpsys; am start
     *  jalan di shell root persisten, verifikasi freeform/
     *  bounds menyusul di background. Itu yang membuang
     *  lag buka yang terasa. */
    private void launchBubble(Bubble b) {
        // v1.81: tanpa launchingKeys, ketuk buka-tutup-buka
        // cepat tidak kehilangan ketukan terakhir; script
        // root antre serial, callback basi dijaga toggleGen.
        final int gen = ++b.toggleGen;
        boolean enable = !freeformSettingsDone;
        String script = CoreLogic.bubbleLaunchScript(
                b.pkg, b.cls, enable);
        if (script == null) {
            toast("Bubble tidak valid untuk " + b.label);
            return;
        }
        freeformSettingsDone = true;
        // Optimistis: animasi jalan sekarang juga.
        b.expanded = true;
        activeBubble = b;
        for (Bubble o : bubbles) {
            if (o != b) { o.expanded = false; hideHandle(o); }
        }
        if (b.bounds == null) {
            int[] saved = savedBounds(b);
            b.bounds = saved != null ? saved : defaultBounds();
        }
        updateBubbleState(b);
        morphExpand(b);
        showBubbleBar(b);
        showHandle(b);
        handler.postDelayed(() -> bringBubbleToFront(b), 650);
        runRoot(script, out -> {
            if (b.removed || !bubbles.contains(b)
                    || gen != b.toggleGen) return;
            String marker = CoreLogic.profileMarker(out, "BUBBLE");
            if ("fail".equals(marker)) {
                b.expanded = false;
                if (activeBubble == b) activeBubble = null;
                hideHandle(b);
                hideBubbleBar(true);
                updateBubbleState(b);
                toast("Bubble gagal dibuka · root ditolak/gagal");
                return;
            }
            // Verifikasi menyusul: bounds/taskId asli untuk
            // handle + deteksi ROM menolak freeform.
            handler.postDelayed(() -> {
                if (!b.removed && b.expanded
                        && gen == b.toggleGen) {
                    restoreBounds(b, gen);
                }
            }, 420);
        });
    }


    /** Toggle ala Android 17 v1.76: keputusan dari state
     *  cache, TANPA dumpsys dulu (itu lag tutup/buka).
     *  UI berubah seketika, root menyusul. */
    private void toggleBubble(Bubble b) {
        if (b.expanded) minimizeBubble(b);
        else launchBubble(b);
    }

    /** Minimize per-task TANPA HOME: panel task ini saja
     *  digeser keluar layar, aplikasi foreground lain
     *  tidak tertutup. UI optimistis seketika; bila ROM
     *  menjepit bounds, coba sliver 1px; bila tetap
     *  gagal, UI dikembalikan dan dilaporkan jujur,
     *  tidak pernah jatuh ke HOME. */
    private void minimizeBubble(Bubble b) {
        final int gen = ++b.toggleGen;
        if (b.bounds != null
                && b.bounds[2] - b.bounds[0] > dp(80)) {
            saveBounds(b);
        }
        int[] saved = savedBounds(b);
        final int[] restore = saved != null ? saved : defaultBounds();
        b.bounds = restore;
        // Optimistis: bar/handle hilang, tumpukan kembali,
        // morph menyusut, semua sekarang juga.
        b.expanded = false;
        hideHandle(b);
        if (activeBubble == b) activeBubble = null;
        hideBubbleBar(true);
        updateBubbleState(b);
        morphShrink(b);
        if (b.taskId <= 0) {
            // TaskId belum tercache: baca sekali di
            // background lalu minimize, UI sudah berubah.
            String q = CoreLogic.bubbleTaskScript(b.pkg);
            if (q == null) {
                failMinimize(b, restore, gen);
                return;
            }
            runRoot(q, out -> {
                if (b.removed || gen != b.toggleGen) return;
                int[] task = CoreLogic.parseBubbleTask(out, b.pkg);
                if (task != null && task[0] > 0) {
                    b.taskId = task[0];
                    minimizeTaskOffscreen(b, restore, 0, gen);
                } else {
                    // Minimize sangat cepat sesudah buka
                    // pertama: task belum terbaca, pulihkan
                    // UI + toast, jangan gagal diam-diam.
                    failMinimize(b, restore, gen);
                }
            });
            return;
        }
        minimizeTaskOffscreen(b, restore, 0, gen);
    }

    /** Minimize gagal: UI dipulihkan utuh + toast jujur. */
    private void failMinimize(Bubble b, int[] restore, int gen) {
        if (b.removed || gen != b.toggleGen) return;
        b.expanded = true;
        activeBubble = b;
        b.bounds = restore;
        showBubbleBar(b);
        showHandle(b);
        updateBubbleState(b);
        toast("Minimize " + b.label
                + " gagal, panel tetap tampil");
    }

    private void minimizeTaskOffscreen(Bubble b, int[] restore,
                                       int attempt, int gen) {
        String script = CoreLogic.bubbleMinimizeAttemptScript(
                b.pkg, b.taskId, attempt, screenW, screenH,
                restore[0], restore[1], restore[2], restore[3]);
        if (script == null) {
            failMinimize(b, restore, gen);
            return;
        }
        runRoot(script, out -> {
            if (b.removed || b.expanded
                    || gen != b.toggleGen) return;
            int[] task = CoreLogic.parseBubbleTask(out, b.pkg);
            if (CoreLogic.bubbleBoundsHidden(task, screenW,
                    screenH)) {
                return; // tersembunyi total, terverifikasi
            }
            if (attempt < 7) {
                minimizeTaskOffscreen(b, restore, attempt + 1, gen);
                return;
            }
            // ROM menolak semua: pulihkan bounds asli dulu
            // (jangan tinggalkan panel bergeser sebagian
            // terlihat, bug screenshot v1.77), baru UI.
            String back = CoreLogic.bubbleResizeScript(
                    b.taskId, restore[0], restore[1],
                    restore[2], restore[3]);
            if (back != null) runRoot(back, o -> { });
            b.expanded = true;
            activeBubble = b;
            b.bounds = restore;
            showBubbleBar(b);
            showHandle(b);
            updateBubbleState(b);
            toast("ROM menolak minimize per-task " + b.label
                    + ", panel tetap tampil");
        });
    }

    /** Baca taskId+bounds nyata lalu tampilkan handle. */
    private void queryTask(Bubble b, boolean showHandle) {
        String script = CoreLogic.bubbleTaskScript(b.pkg);
        if (script == null) return;
        runRoot(script, out -> {
            if (b.removed) return;
            int[] task = CoreLogic.parseBubbleTask(out, b.pkg);
            if (task != null && task[0] > 0 && task[3] > task[1]) {
                b.taskId = task[0];
                b.bounds = new int[]{task[1], task[2],
                        task[3], task[4]};
                saveBounds(b);
                if (showHandle && b.expanded) showHandle(b);
            } else if (showHandle) {
                // Bounds tidak terbaca: handle tidak ditampilkan
                // daripada handle palsu yang tidak menggeser apa
                // pun. Toggle minimize tetap jalan.
                toast("Handle geser tidak tersedia: bounds "
                        + "jendela " + b.label
                        + " tidak terbaca dari ROM");
            }
            bringBubbleToFront(b);
        });
    }

    private void updateBubbleState(Bubble b) {
        if (b.bg != null) {
            b.bg.setStroke(dp(2), b.expanded
                    ? Color.rgb(255, 92, 138)
                    : Color.rgb(140, 160, 165));
        }
        if (b.view != null) {
            b.view.setAlpha(b.expanded ? 1f : 0.85f);
        }
    }


    /** Patch audit v1.71: panel ditutup lewat Back/recents
     *  tidak memberi callback ke launcher, jadi selama handle
     *  tampil keadaan task dicek berkala ringan (1,5 dtk,
     *  hanya saat panel terbuka, berhenti sendiri saat tidak
     *  ada handle). Panel tidak visible lagi = handle+menu
     *  disembunyikan, state bubble disamakan. */
    private final Runnable handleWatch = new Runnable() {
        @Override public void run() {
            Bubble target = null;
            for (Bubble b : bubbles) {
                if (!b.removed && b.expanded
                        && b.handle != null
                        && b.handle.getParent() != null) {
                    target = b;
                    break;
                }
            }
            if (target == null) return;
            final Bubble b = target;
            final int gen = b.toggleGen;
            if (!handleWatchBusy) {
                String script = CoreLogic.bubbleTaskScript(b.pkg);
                if (script != null) {
                    handleWatchBusy = true;
                    runRoot(script, out -> {
                        handleWatchBusy = false;
                        // v1.82: minimize lalu buka lagi cepat,
                        // hasil watch lama tidak collapse panel baru.
                        if (b.removed || !b.expanded
                                || gen != b.toggleGen) return;
                        int[] task = CoreLogic
                                .parseBubbleTask(out, b.pkg);
                        // Ketat v1.81: hanya visible=false
                        // eksplisit level Task, bukan tebakan
                        // bukan-topResumed (panel bisa tetap
                        // tampil di atas aplikasi lain).
                        // v1.91: task null = parse/root gagal
                        // sesaat, bukan bukti panel tertutup.
                        if (task != null && task.length > 6
                                && task[6] == 0) {
                            b.expanded = false;
                            if (activeBubble == b) {
                                activeBubble = null;
                            }
                            hideHandle(b);
                            hideBubbleBar(true);
                            updateBubbleState(b);
                            morphShrink(b);
                        }
                    });
                }
            }
            handler.postDelayed(this, 2500);
        }
    };

    private void startHandleWatch() {
        handler.removeCallbacks(handleWatch);
        handler.postDelayed(handleWatch, 2500);
    }

    /** Handle overlay di atas panel: seret = pindah jendela
     *  freeform sungguhan lewat am task resize (throttle
     *  130ms, coalesce), lepas = resize final + verifikasi
     *  bounds dumpsys, handle mengikuti bounds nyata. */
    private void showHandle(Bubble b) {
        if (b.removed || !bubbles.contains(b)) return;
        if (!b.expanded) return;
        if (activeBubble != null && b != activeBubble) return;
        if (b.bounds == null) return;
        startHandleWatch();
        if (b.handle == null) {
            TextView h = new TextView(this);
            h.setText("⠿  " + b.label + "  ·  geser");
            h.setTextSize(13);
            h.setTextColor(panelText());
            h.setGravity(Gravity.CENTER);
            h.setSingleLine(true);
            h.setBackground(panelBg(
                    Color.argb(225, 22, 52, 58), 15,
                    Color.rgb(255, 92, 138)));
            h.setElevation(dp(8));
            h.setContentDescription("Handle geser panel "
                    + b.label);
            b.handle = h;
            attachHandleTouch(h, b);
        }
        positionHandle(b);
        if (b.handle.getParent() == null) {
            try { wm.addView(b.handle, b.handleLp); }
            catch (Exception ignored) { }
            fadeScaleIn(b.handle);
        } else {
            try { wm.updateViewLayout(b.handle, b.handleLp); }
            catch (Exception ignored) { }
        }
    }

    private void positionHandle(Bubble b) {
        int winW = b.bounds[2] - b.bounds[0];
        int w = Math.max(dp(140), Math.min(winW, dp(240)));
        int h = dp(30);
        if (b.handleLp == null) {
            b.handleLp = new WindowManager.LayoutParams(w, h,
                    Build.VERSION.SDK_INT >= 26
                            ? WindowManager.LayoutParams
                                    .TYPE_APPLICATION_OVERLAY
                            : WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams
                                    .FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            b.handleLp.gravity = Gravity.TOP | Gravity.START;
        }
        b.handleLp.width = w;
        b.handleLp.height = h;
        int cx = (b.bounds[0] + b.bounds[2]) / 2;
        b.handleLp.x = Math.max(0,
                Math.min(cx - w / 2, screenW - w));
        // v1.74: handle tidak boleh menutupi bubble bar
        // atas (bar y=34dp tinggi 60dp). Bila bar tampil,
        // handle di dalam tepi atas panel, di bawah bar.
        if (barView != null) {
            // Di bawah panel, jauh dari bubble bar atas.
            b.handleLp.y = Math.max(dp(100),
                    b.bounds[3] - dp(38));
        } else {
            b.handleLp.y = b.bounds[1] >= dp(38)
                    ? b.bounds[1] - dp(34) : b.bounds[1] + dp(4);
        }
    }

    private void hideHandle(Bubble b) {
        hideMenu(b);
        if (b.handle != null && b.handle.getParent() != null) {
            try { wm.removeView(b.handle); }
            catch (Exception ignored) { }
        }
    }

    private void attachHandleTouch(View view, Bubble b) {
        final float[] down = new float[2];
        final int[] startBounds = new int[4];
        final int[] startHandle = new int[2];
        final boolean[] dragged = new boolean[1];
        view.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (b.bounds == null) return false;
                    down[0] = ev.getRawX();
                    down[1] = ev.getRawY();
                    System.arraycopy(b.bounds, 0, startBounds, 0, 4);
                    startHandle[0] = b.handleLp.x;
                    startHandle[1] = b.handleLp.y;
                    dragged[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = ev.getRawX() - down[0];
                    float dy = ev.getRawY() - down[1];
                    float slop = dp(4);
                    if (!dragged[0]
                            && dx * dx + dy * dy > slop * slop) {
                        dragged[0] = true;
                        v.performHapticFeedback(
                                android.view.HapticFeedbackConstants
                                        .LONG_PRESS);
                        // v1.73 anti-lag: selama seret TIDAK ada
                        // root/am task resize (itu sumber lag
                        // 130ms). Yang bergerak hanya handle +
                        // outline pratinjau, di-coalesce per
                        // frame; panel asli dipindah sekali
                        // saat lepas.
                        showOutline(b.bounds);
                    }
                    if (dragged[0]) {
                        int[] nb = movedBounds(startBounds,
                                Math.round(dx), Math.round(dy));
                        b.bounds = nb;
                        b.handleLp.x = startHandle[0]
                                + (nb[0] - startBounds[0]);
                        b.handleLp.y = startHandle[1]
                                + (nb[1] - startBounds[1]);
                        scheduleHandleFrame(b);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    hideOutline();
                    if (dragged[0] && b.bounds != null
                            && ev.getActionMasked()
                                    == MotionEvent.ACTION_CANCEL) {
                        // v1.91: cancel sistem membatalkan, bukan
                        // commit posisi pratinjau.
                        b.bounds = startBounds.clone();
                        b.handleLp.x = startHandle[0];
                        b.handleLp.y = startHandle[1];
                        scheduleHandleFrame(b);
                    } else if (dragged[0] && b.bounds != null) {
                        applyResize(b, b.bounds, true);
                    } else if (ev.getActionMasked()
                            == MotionEvent.ACTION_UP) {
                        // Ketuk handle = menu cepat tata jendela
                        // (perilaku Bubbleapps_Z, implementasi
                        // sendiri): kiri/kanan/atas/bawah/penuh.
                        toggleMenu(b);
                    }
                    return true;
                default:
                    return false;
            }
        });
    }

    /** Bounds baru dijepit supaya minimal 80dp panel tetap
     *  terlihat di layar. */
    private int[] movedBounds(int[] s, int dx, int dy) {
        int w = s[2] - s[0];
        int h = s[3] - s[1];
        int l = Math.max(dp(80) - w,
                Math.min(s[0] + dx, screenW - dp(80)));
        int t = Math.max(0,
                Math.min(s[1] + dy, screenH - dp(80)));
        return new int[]{l, t, l + w, t + h};
    }

    private void applyResize(Bubble b, int[] nb, boolean finalMove) {
        if (b.taskId <= 0) return;
        if (b.resizeBusy) {
            b.pendingBounds = nb;
            if (finalMove) {
                handler.postDelayed(
                        () -> applyResize(b, nb, true), 150);
            }
            return;
        }
        String script = CoreLogic.bubbleResizeScript(
                b.taskId, nb[0], nb[1], nb[2], nb[3]);
        if (script == null) return;
        b.resizeBusy = true;
        runRoot(script, out -> {
            b.resizeBusy = false;
            if (b.pendingBounds != null && !finalMove) {
                int[] pb = b.pendingBounds;
                b.pendingBounds = null;
                applyResize(b, pb, false);
            } else if (finalMove) {
                b.pendingBounds = null;
                verifyMoved(b, nb);
            }
        });
    }

    /** Sesudah lepas handle: baca bounds nyata, handle
     *  mengikuti posisi sebenarnya, gagal dilaporkan. */
    private void verifyMoved(Bubble b, int[] want) {
        String script = CoreLogic.bubbleTaskScript(b.pkg);
        if (script == null) return;
        runRoot(script, out -> {
            if (b.removed) return;
            int[] task = CoreLogic.parseBubbleTask(out, b.pkg);
            if (task != null && task[0] > 0 && task[3] > task[1]) {
                b.taskId = task[0];
                b.bounds = new int[]{task[1], task[2],
                        task[3], task[4]};
                saveBounds(b);
                if (b.expanded) showHandle(b);
                if (Math.abs(task[1] - want[0]) > dp(24)
                        || Math.abs(task[2] - want[1]) > dp(24)) {
                    toast("Panel " + b.label + " digeser ROM "
                            + "ke posisi terdekat yang diizinkan");
                }
            } else {
                toast("Geser panel " + b.label
                        + " tidak terverifikasi di ROM ini");
            }
            bringBubbleToFront(b);
        });
    }


    /** Ingat ukuran/posisi tiap aplikasi (perilaku
     *  Bubbleapps_Z): bounds terakhir disimpan per paket,
     *  dipulihkan sesudah jendela freeform terbuka lagi. */
    private void saveBounds(Bubble b) {
        if (b.bounds == null) return;
        // Bounds minimize per-task (luar layar/sliver)
        // tidak boleh menimpa bounds asli tersimpan.
        if (b.bounds[0] >= screenW - 2
                || b.bounds[2] - b.bounds[0] <= dp(80)) return;
        getSharedPreferences("mora_bubbles", MODE_PRIVATE)
                .edit().putString(b.pkg,
                        b.bounds[0] + "," + b.bounds[1] + ","
                                + b.bounds[2] + "," + b.bounds[3])
                .apply();
    }

    private int[] savedBounds(Bubble b) {
        String v = getSharedPreferences("mora_bubbles",
                MODE_PRIVATE).getString(b.pkg, null);
        if (v == null) return null;
        try {
            String[] p = v.split(",");
            int[] r = new int[4];
            for (int i = 0; i < 4; i++) {
                r[i] = Integer.parseInt(p[i].trim());
            }
            return r[2] > r[0] && r[3] > r[1] ? r : null;
        } catch (Exception e) {
            return null;
        }
    }

    private void restoreBounds(Bubble b, int gen) {
        String script = CoreLogic.bubbleTaskScript(b.pkg);
        if (script == null) return;
        runRoot(script, out -> {
            // v1.82: callback basi sesudah minimize/toggle
            // tidak boleh resize panel kembali tampil.
            if (b.removed || !b.expanded
                    || gen != b.toggleGen) return;
            int[] task = CoreLogic.parseBubbleTask(out, b.pkg);
            if (task != null && task[0] < 0 && task[5] == 1) {
                // ROM menolak freeform: fullscreen nyata,
                // bar/handle optimistis ditarik, jujur.
                hideHandle(b);
                hideBubbleBar(true);
                toast("ROM menolak freeform: " + b.label
                        + " terbuka fullscreen, bubble tetap "
                        + "di tepi");
                bringBubbleToFront(b);
                return;
            }
            if (task == null || task[0] <= 0 || task[3] <= task[1]) {
                toast("Handle geser tidak tersedia: bounds "
                        + "jendela " + b.label
                        + " tidak terbaca dari ROM");
                bringBubbleToFront(b);
                return;
            }
            b.taskId = task[0];
            b.bounds = new int[]{task[1], task[2],
                    task[3], task[4]};
            int[] saved = savedBounds(b);
            if (saved == null) saved = defaultBounds();
            if (saved != null
                    && (Math.abs(saved[0] - b.bounds[0]) > dp(8)
                    || Math.abs(saved[1] - b.bounds[1]) > dp(8)
                    || Math.abs(saved[2] - b.bounds[2]) > dp(8)
                    || Math.abs(saved[3] - b.bounds[3]) > dp(8))) {
                b.bounds = saved;
                applyResize(b, saved, true);
            } else {
                saveBounds(b);
                if (b.expanded) showHandle(b);
            }
            bringBubbleToFront(b);
        });
    }

    /** Menu cepat overlay dari ketuk handle: tata jendela
     *  kiri/kanan/atas/bawah/penuh + sembunyikan. */
    private void toggleMenu(Bubble b) {
        if (b.menu != null) { hideMenu(b); return; }
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(8), dp(8), dp(8), dp(8));
        col.setBackground(panelBg(Color.argb(240, 22, 52, 58),
                16, Color.rgb(255, 92, 138)));
        col.setElevation(dp(10));
        String[] labels = {"Kiri", "Kanan", "Atas", "Bawah",
                "Penuh", "Sembunyikan panel"};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView row = new TextView(this);
            row.setText(labels[i]);
            row.setTextSize(15);
            row.setTextColor(panelText());
            row.setGravity(Gravity.CENTER);
            row.setPadding(dp(16), dp(10), dp(16), dp(10));
            row.setOnClickListener(v -> {
                hideMenu(b);
                if (idx == 5) minimizeBubble(b);
                else tileWindow(b, idx);
            });
            col.addView(row);
        }
        int w = dp(190);
        WindowManager.LayoutParams lp =
                new WindowManager.LayoutParams(w,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        Build.VERSION.SDK_INT >= 26
                                ? WindowManager.LayoutParams
                                        .TYPE_APPLICATION_OVERLAY
                                : WindowManager.LayoutParams
                                        .TYPE_PHONE,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams
                                        .FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        lp.x = Math.max(dp(8), Math.min(
                b.handleLp.x + b.handleLp.width / 2 - w / 2,
                screenW - w - dp(8)));
        // Jepit layar: menu tidak keluar bawah/atas layar.
        int screenH = getResources().getDisplayMetrics()
                .heightPixels;
        int menuH = dp(16) + labels.length * dp(44);
        lp.y = Math.max(dp(8), Math.min(
                b.handleLp.y + dp(36),
                screenH - menuH - dp(8)));
        b.menu = col;
        try { wm.addView(col, lp); }
        catch (Exception e) { b.menu = null; }
        if (b.menu != null) fadeScaleIn(col);
    }

    private void hideMenu(Bubble b) {
        if (b.menu != null) {
            try { wm.removeView(b.menu); }
            catch (Exception ignored) { }
            b.menu = null;
        }
    }


    // ---- Bubble bar atas ala video Android 17 (v1.73) ----
    // Panel terbuka: deretan ikon bubble + X + plus di bar
    // pill atas, bubble tepi disembunyikan. Minimize: bar
    // hilang, bubble tepi kembali. Ketuk ikon lain = ganti
    // panel, ketuk ikon aktif/X = minimize, plus = launcher.

    private void showBubbleBar(Bubble active) {
        refreshMetrics();
        edgeHidden = true;
        hidePlus();
        hideStackWindow();
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(10), dp(6), dp(10), dp(6));
        bar.setBackground(panelBg(Color.argb(235, 24, 34, 40),
                28, Color.argb(90, 255, 255, 255)));
        bar.setElevation(dp(10));
        // v1.74: 5 bubble + X + plus harus muat layar.
        // Sel menyusut merata bila perlu, plus tidak
        // terpotong keluar layar.
        int slots = bubbles.size() + 2;
        int avail = screenW - dp(16) - dp(20);
        int cellPx = Math.min(dp(48),
                avail / slots - dp(6));
        cellPx = Math.max(dp(36), cellPx);
        int iconPx = cellPx * 34 / 48;
        for (Bubble o : bubbles) {
            FrameLayout cell = new FrameLayout(this);
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setColor(o == active
                    ? Color.argb(70, 255, 92, 138)
                    : Color.TRANSPARENT);
            ring.setStroke(dp(2), o == active
                    ? Color.rgb(255, 92, 138)
                    : Color.argb(70, 255, 255, 255));
            cell.setBackground(ring);
            ImageView icon = new ImageView(this);
            icon.setImageDrawable(bubbleIcon(o));
            icon.setClickable(false);
            FrameLayout.LayoutParams ilp =
                    new FrameLayout.LayoutParams(iconPx, iconPx);
            ilp.gravity = Gravity.CENTER;
            cell.addView(icon, ilp);
            cell.setContentDescription("Bubble " + o.label
                    + (o == active ? ", aktif, ketuk untuk "
                    + "menyembunyikan" : ", ketuk untuk membuka"));
            final Bubble target = o;
            cell.setOnClickListener(v -> {
                v.animate().scaleX(0.88f).scaleY(0.88f)
                        .setDuration(80).withEndAction(() ->
                                v.animate().scaleX(1f).scaleY(1f)
                                        .setDuration(160)
                                        .start()).start();
                if (target == activeBubble) {
                    toggleBubble(target);
                } else {
                    launchBubble(target);
                }
            });
            LinearLayout.LayoutParams clp =
                    new LinearLayout.LayoutParams(cellPx, cellPx);
            clp.setMargins(dp(3), 0, dp(3), 0);
            bar.addView(cell, clp);
        }
        bar.addView(barButton("✕", cellPx, "Sembunyikan panel", v -> {
            if (activeBubble != null) toggleBubble(activeBubble);
        }));
        TextView plusBtn = barButton("+", cellPx,
                "Tambah bubble dari launcher",
                v -> {
                    Intent i = new Intent(this, MainActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try { startActivity(i); }
                    catch (Exception ignored) { }
                });
        GradientDrawable plusBg = new GradientDrawable();
        plusBg.setShape(GradientDrawable.OVAL);
        plusBg.setColor(Color.rgb(255, 92, 138));
        plusBg.setStroke(dp(2), Color.WHITE);
        plusBtn.setBackground(plusBg);
        plusBtn.setTextColor(Color.WHITE);
        plusBtn.setTypeface(
                android.graphics.Typeface.DEFAULT_BOLD);
        plusBtn.setTextSize(24);
        bar.addView(plusBtn);
        int w = dp(20) + slots * (cellPx + dp(6));
        if (barLp == null) {
            barLp = new WindowManager.LayoutParams(w, dp(60),
                    Build.VERSION.SDK_INT >= 26
                            ? WindowManager.LayoutParams
                                    .TYPE_APPLICATION_OVERLAY
                            : WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams
                                    .FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            barLp.gravity = Gravity.TOP | Gravity.START;
        }
        barLp.width = Math.min(w, screenW - dp(16));
        barLp.height = cellPx + dp(12);
        barLp.x = Math.max(dp(8), (screenW - barLp.width) / 2);
        barLp.y = dp(34);
        View old = barView;
        barView = bar;
        try { wm.addView(bar, barLp); }
        catch (Exception e) { barView = old; return; }
        if (old != null && old.getParent() != null) {
            try { wm.removeView(old); } catch (Exception ignored) { }
        }
        bar.setAlpha(0f);
        bar.setTranslationY(-dp(24));
        bar.setScaleX(0.82f); bar.setScaleY(0.82f);
        bar.animate().alpha(1f).translationY(0f)
                .scaleX(1f).scaleY(1f)
                .setDuration(320)
                .setInterpolator(new android.view.animation
                        .OvershootInterpolator(1.5f)).start();
        // Ikon bar pop berurutan seperti video.
        for (int i = 0; i < bar.getChildCount(); i++) {
            View c = bar.getChildAt(i);
            c.setScaleX(0.4f); c.setScaleY(0.4f); c.setAlpha(0f);
            c.animate().scaleX(1f).scaleY(1f).alpha(1f)
                    .setStartDelay(i * 28L)
                    .setDuration(260)
                    .setInterpolator(new android.view.animation
                            .OvershootInterpolator(2.2f)).start();
        }
    }

    private TextView barButton(String text, int cellPx,
            String desc,
            View.OnClickListener click) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(20);
        t.setTextColor(panelText());
        t.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.argb(45, 20, 28, 36));
        t.setBackground(bg);
        t.setContentDescription(desc);
        t.setOnClickListener(click);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(cellPx, cellPx);
        lp.setMargins(dp(3), 0, dp(3), 0);
        t.setLayoutParams(lp);
        return t;
    }

    private void hideBubbleBar(boolean restoreEdge) {
        if (barView != null) {
            View bar = barView;
            barView = null;
            bar.animate().cancel();
            bar.animate().alpha(0f).translationY(-dp(24))
                    .setDuration(200)
                    .withEndAction(() -> {
                        try { wm.removeView(bar); }
                        catch (Exception ignored) { }
                    }).start();
        }
        edgeHidden = false;
        if (restoreEdge) restackEdge(true);
    }

    // Outline pratinjau panel selama handle diseret: satu
    // window border, digerakkan per frame, tanpa root.
    private void showOutline(int[] bounds) {
        if (bounds == null) return;
        if (outlineView == null) {
            View v = new View(this);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(dp(24));
            bg.setColor(Color.argb(28, 255, 92, 138));
            bg.setStroke(dp(2), Color.rgb(255, 92, 138));
            v.setBackground(bg);
            outlineView = v;
            outlineLp = new WindowManager.LayoutParams(
                    bounds[2] - bounds[0], bounds[3] - bounds[1],
                    Build.VERSION.SDK_INT >= 26
                            ? WindowManager.LayoutParams
                                    .TYPE_APPLICATION_OVERLAY
                            : WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams
                                    .FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams
                                    .FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            outlineLp.gravity = Gravity.TOP | Gravity.START;
        }
        outlineLp.x = bounds[0];
        outlineLp.y = bounds[1];
        outlineLp.width = bounds[2] - bounds[0];
        outlineLp.height = bounds[3] - bounds[1];
        if (outlineView.getParent() == null) {
            try { wm.addView(outlineView, outlineLp); }
            catch (Exception ignored) { }
        }
    }

    private void hideOutline() {
        if (outlineView != null
                && outlineView.getParent() != null) {
            try { wm.removeView(outlineView); }
            catch (Exception ignored) { }
        }
    }

    private void scheduleHandleFrame(Bubble b) {
        if (handleFramePending) return;
        handleFramePending = true;
        Choreographer.getInstance().postFrameCallback(t -> {
            handleFramePending = false;
            if (b.removed) return;
            try {
                wm.updateViewLayout(b.handle, b.handleLp);
            } catch (Exception ignored) { }
            if (outlineView != null
                    && outlineView.getParent() != null
                    && b.bounds != null) {
                outlineLp.x = b.bounds[0];
                outlineLp.y = b.bounds[1];
                try {
                    wm.updateViewLayout(outlineView, outlineLp);
                } catch (Exception ignored) { }
            }
        });
    }

    private void tileWindow(Bubble b, int idx) {
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        int m = dp(8);
        int top = dp(48);
        int[] nb;
        switch (idx) {
            case 0: nb = new int[]{m, top, sw / 2 - m / 2, sh - dp(90)}; break;
            case 1: nb = new int[]{sw / 2 + m / 2, top, sw - m, sh - dp(90)}; break;
            case 2: nb = new int[]{m, top, sw - m, sh / 2}; break;
            case 3: nb = new int[]{m, sh / 2, sw - m, sh - dp(90)}; break;
            default: nb = new int[]{m, top, sw - m, sh - dp(90)}; break;
        }
        b.bounds = nb;
        applyResize(b, nb, true);
    }

    private interface RootCallback { void onDone(String out); }

    /** Shell root persisten v1.76: satu proses su hidup
     *  selama service, perintah antre berurutan dengan
     *  penanda selesai. Spawn su + prompt KazeSU tiap
     *  ketuk adalah lag buka/tutup yang terasa; sekarang
     *  hanya ketuk pertama yang membayarnya. */
    private synchronized void runRoot(String script,
                                      RootCallback cb) {
        rootQueue.add(cb);
        if (rootCurrent != null) {
            rootScripts.add(script);
            return;
        }
        rootScripts.add(script);
        pumpRoot();
    }

    private final java.util.ArrayDeque<String> rootScripts =
            new java.util.ArrayDeque<>();

    private synchronized void pumpRoot() {
        if (rootCurrent != null || rootScripts.isEmpty()) return;
        String script = rootScripts.poll();
        rootCurrent = rootQueue.poll();
        try {
            if (rootProc == null || !rootProc.isAlive()) {
                rootProc = new ProcessBuilder("su")
                        .redirectErrorStream(true).start();
                rootIn = new BufferedWriter(new OutputStreamWriter(
                        rootProc.getOutputStream()));
                final Process proc = rootProc;
                new Thread(() -> readRoot(proc),
                        "mora-bubble-root-read").start();
            }
            int id = ++rootSeq;
            rootIn.write(script);
            rootIn.write("\necho __MORA_DONE_" + id + "__\n");
            rootIn.flush();
        } catch (Exception e) {
            RootCallback cb = rootCurrent;
            rootCurrent = null;
            rootProc = null;
            if (cb != null) handler.post(() -> cb.onDone(""));
            pumpRoot();
        }
    }

    private void readRoot(Process proc) {
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(proc.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) {
                synchronized (this) {
                    if (line.startsWith("__MORA_DONE_")) {
                        String out = rootBuf.toString();
                        rootBuf.setLength(0);
                        RootCallback cb = rootCurrent;
                        rootCurrent = null;
                        if (cb != null) {
                            handler.post(() -> cb.onDone(out));
                        }
                        pumpRoot();
                    } else {
                        rootBuf.append(line).append('\n');
                    }
                }
            }
        } catch (Exception ignored) { }
        synchronized (this) {
            if (rootProc == proc) {
                rootProc = null;
                RootCallback cb = rootCurrent;
                rootCurrent = null;
                rootBuf.setLength(0);
                if (cb != null) handler.post(() -> cb.onDone(""));
                pumpRoot();
            }
        }
    }

    private void toast(String s) {
        handler.post(() ->
                Toast.makeText(this, s, Toast.LENGTH_SHORT).show());
    }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (rootProc != null) {
            try { rootProc.destroy(); } catch (Exception ignored) { }
            rootProc = null;
        }
        hideDismissZone();
        hideOutline();
        hidePlus();
        if (barView != null) {
            try { wm.removeView(barView); }
            catch (Exception ignored) { }
            barView = null;
        }
        for (Bubble b : new ArrayList<>(bubbles)) {
            hideHandle(b);
        }
        hideStackWindow();
        bubbles.clear();
        super.onDestroy();
    }
}
