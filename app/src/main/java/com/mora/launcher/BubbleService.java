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
import java.io.InputStreamReader;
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
        View menu;
        int[] pendingBounds;
        long lastResizeMs;
    }

    private WindowManager wm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Bubble> bubbles = new ArrayList<>();
    private View dismissZone;
    private WindowManager.LayoutParams dismissLp;
    private final java.util.Set<String> launchingKeys =
            new java.util.HashSet<>();

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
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
        return Math.round(v * getResources().getDisplayMetrics().density);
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
        int size = dp(56);
        b.lp = new WindowManager.LayoutParams(size, size,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams
                                .TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        b.lp.gravity = Gravity.TOP | Gravity.START;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        b.lp.x = screenW - size - dp(6);
        b.lp.y = dp(140 + bubbles.size() * 68);
        try {
            wm.addView(b.view, b.lp);
        } catch (Exception e) {
            toast("Bubble tidak bisa ditampilkan");
            if (bubbles.isEmpty()) stopSelf();
            return;
        }
        bubbles.add(b);
        popIn(b);
        launchBubble(b);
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
        try {
            PackageManager pm = getPackageManager();
            Drawable d = pm.getActivityIcon(
                    new ComponentName(b.pkg, b.cls));
            icon.setImageDrawable(d);
        } catch (Exception ignored) {
            try {
                icon.setImageDrawable(
                        getPackageManager().getApplicationIcon(b.pkg));
            } catch (Exception ignored2) { }
        }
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
        view.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.animate().cancel();
                    v.animate().scaleX(0.92f).scaleY(0.92f)
                            .setDuration(90).start();
                    down[0] = ev.getRawX();
                    down[1] = ev.getRawY();
                    start[0] = b.lp.x;
                    start[1] = b.lp.y;
                    dragged[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = ev.getRawX() - down[0];
                    float dy = ev.getRawY() - down[1];
                    if (!dragged[0]
                            && Math.hypot(dx, dy) > dp(6)) {
                        dragged[0] = true;
                        v.performHapticFeedback(
                                android.view.HapticFeedbackConstants
                                        .LONG_PRESS);
                        v.animate().cancel();
                        v.animate().scaleX(1.14f).scaleY(1.14f)
                                .setDuration(140)
                                .setInterpolator(new android.view
                                        .animation
                                        .OvershootInterpolator(2f))
                                .start();
                        showDismissZone();
                    }
                    if (dragged[0]) {
                        int sw = getResources().getDisplayMetrics()
                                .widthPixels;
                        int sh = getResources().getDisplayMetrics()
                                .heightPixels;
                        int size = dp(56);
                        b.lp.x = Math.max(0, Math.min(
                                start[0] + Math.round(dx),
                                sw - size));
                        b.lp.y = Math.max(0, Math.min(
                                start[1] + Math.round(dy),
                                sh - size));
                        // Tarikan magnetik ke X: makin dekat,
                        // bubble makin tertarik + menyusut ke
                        // arah X seperti Android 17.
                        if (overDismiss(b)) {
                            int zx = sw / 2 - size / 2;
                            int zy = sh - dp(36) - dp(36)
                                    - size / 2;
                            b.lp.x += Math.round(
                                    (zx - b.lp.x) * 0.22f);
                            b.lp.y += Math.round(
                                    (zy - b.lp.y) * 0.22f);
                            v.setScaleX(0.86f);
                            v.setScaleY(0.86f);
                        } else {
                            v.setScaleX(1.14f);
                            v.setScaleY(1.14f);
                        }
                        updateView(b);
                        highlightDismiss(b);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.animate().cancel();
                    v.animate().scaleX(1f).scaleY(1f)
                            .setDuration(200)
                            .setInterpolator(new android.view
                                    .animation
                                    .OvershootInterpolator(2f))
                            .start();
                    hideDismissZone();
                    if (!dragged[0]) {
                        if (ev.getActionMasked()
                                == MotionEvent.ACTION_UP) {
                            toggleBubble(b);
                        }
                    } else if (overDismiss(b)) {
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

    private void updateView(Bubble b) {
        try { wm.updateViewLayout(b.view, b.lp); }
        catch (Exception ignored) { }
    }

    private void snapToEdge(Bubble b) {
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int size = dp(56);
        int targetX = b.lp.x + size / 2 < screenW / 2
                ? dp(6) : screenW - size - dp(6);
        int targetY = Math.max(dp(48),
                Math.min(b.lp.y, screenH - size - dp(48)));
        int fromX = b.lp.x;
        int fromY = b.lp.y;
        android.animation.ValueAnimator anim =
                android.animation.ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(320);
        // Elastis: melewati tepi sedikit lalu kembali.
        anim.setInterpolator(new android.view.animation
                .OvershootInterpolator(1.6f));
        anim.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            b.lp.x = Math.round(fromX + (targetX - fromX) * f);
            b.lp.y = Math.round(fromY + (targetY - fromY) * f);
            updateView(b);
        });
        anim.start();
    }

    /** Angkat bubble ke lapisan teratas overlay (v1.69): jendela
     *  freeform yang baru muncul bisa menutupi bubble sehingga
     *  sentuhan drag tidak sampai. Remove+add memindahkannya ke
     *  urutan window paling atas. */
    private void bringBubbleToFront(Bubble b) {
        if (!bubbles.contains(b)) return;
        try {
            wm.removeView(b.view);
            wm.addView(b.view, b.lp);
        } catch (Exception ignored) { }
        if (b.handle != null) {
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
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int cx = b.lp.x + dp(28);
        int cy = b.lp.y + dp(28);
        int zx = screenW / 2;
        int zy = screenH - dp(36) - dp(36);
        return Math.hypot(cx - zx, cy - zy) < dp(64);
    }

    private void highlightDismiss(Bubble b) {
        if (dismissZone == null) return;
        // X membesar halus saat bubble di atasnya.
        float s = overDismiss(b) ? 1.38f : 1f;
        if (Math.abs(dismissZone.getScaleX() - s) > 0.01f) {
            dismissZone.animate().cancel();
            dismissZone.animate().scaleX(s).scaleY(s)
                    .setDuration(150)
                    .setInterpolator(new android.view.animation
                            .OvershootInterpolator(2f)).start();
        }
    }

    private void hideDismissZone() {
        if (dismissZone == null) return;
        try { wm.removeView(dismissZone); } catch (Exception ignored) { }
        dismissZone = null;
    }

    private void removeBubble(Bubble b, boolean announce) {
        bubbles.remove(b);
        hideHandle(b);
        if (announce && b.view != null) {
            // Menyusut hilang ke X.
            View v = b.view;
            v.animate().cancel();
            v.animate().scaleX(0.1f).scaleY(0.1f).alpha(0f)
                    .setDuration(200)
                    .setInterpolator(new android.view.animation
                            .AccelerateInterpolator())
                    .withEndAction(() -> {
                        try { wm.removeView(v); }
                        catch (Exception ignored) { }
                    }).start();
            toast("Bubble " + b.label + " dibuang");
        } else {
            try { wm.removeView(b.view); }
            catch (Exception ignored) { }
        }
        if (bubbles.isEmpty() && !announce) stopSelf();
        else if (bubbles.isEmpty()) {
            handler.postDelayed(() -> {
                if (bubbles.isEmpty()) stopSelf();
            }, 240);
        }
    }

    /** Buka jendela freeform lewat root, verifikasi dumpsys. */
    private void launchBubble(Bubble b) {
        if (!launchingKeys.add(b.pkg + "/" + b.cls)) return;
        String script = CoreLogic.bubbleLaunchScript(b.pkg, b.cls);
        if (script == null) {
            launchingKeys.remove(b.pkg + "/" + b.cls);
            toast("Bubble tidak valid untuk " + b.label);
            return;
        }
        // Jendela freeform muncul sesudah am start: angkat bubble
        // lagi supaya tetap bisa digeser di atas jendela itu.
        handler.postDelayed(() -> bringBubbleToFront(b), 700);
        handler.postDelayed(() -> bringBubbleToFront(b), 1600);
        new Thread(() -> {
            String out = "";
            boolean ok = false;
            try {
                Process proc = new ProcessBuilder("su", "-c", script)
                        .redirectErrorStream(true).start();
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(proc.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        sb.append(line).append('\n');
                    }
                }
                ok = proc.waitFor() == 0;
                out = sb.toString();
            } catch (Exception ignored) { }
            String marker = CoreLogic.profileMarker(out, "BUBBLE");
            final boolean rootOk = ok;
            handler.post(() -> {
                launchingKeys.remove(b.pkg + "/" + b.cls);
                bringBubbleToFront(b);
                if ("freeform".equals(marker)) {
                    b.expanded = true;
                    updateBubbleState(b);
                    morphExpand(b);
                    toast(b.label + " terbuka melayang · "
                            + "seret handle di atas panel, "
                            + "ketuk ikon untuk menyembunyikan");
                    restoreBounds(b);
                } else if ("fullscreen".equals(marker)) {
                    b.expanded = true;
                    updateBubbleState(b);
                    morphExpand(b);
                    toast("ROM menolak freeform: " + b.label
                            + " terbuka fullscreen, bubble tetap "
                            + "di tepi");
                } else {
                    toast("Bubble gagal dibuka"
                            + (rootOk ? "" : " · root ditolak/gagal"));
                }
            });
        }, "mora-bubble").start();
    }


    /** v1.71 toggle ala Android 17: ketuk ikon saat panel
     *  tampil = minimize, ketuk lagi = buka lagi. Keadaan
     *  nyata dicek dulu lewat dumpsys (root) supaya ketuk
     *  di luar panel yang sudah meminimize lewat sistem
     *  tidak salah arah. */
    private void toggleBubble(Bubble b) {
        String script = CoreLogic.bubbleTaskScript(b.pkg);
        if (script == null) { launchBubble(b); return; }
        runRoot(script, out -> {
            int[] task = CoreLogic.parseBubbleTask(out, b.pkg);
            if (task != null && task[5] == 1) {
                if (task[0] > 0) {
                    b.taskId = task[0];
                    if (task[3] > task[1]) {
                        b.bounds = new int[]{task[1], task[2],
                                task[3], task[4]};
                    }
                }
                minimizeBubble(b);
            } else {
                launchBubble(b);
            }
        });
    }

    private void minimizeBubble(Bubble b) {
        String script = CoreLogic.bubbleMinimizeScript(b.pkg);
        if (script == null) return;
        runRoot(script, out -> {
            int[] task = CoreLogic.parseBubbleTask(out, b.pkg);
            // Terverifikasi: task hilang dari daftar tampil
            // atau visible=0 sesudah HOME.
            if (task == null || task[5] == 0) {
                b.expanded = false;
                // HOME ikut meminimize bubble lain: samakan
                // state + handle mereka, jangan bohongi UI.
                for (Bubble o : bubbles) {
                    o.expanded = false;
                    hideHandle(o);
                    updateBubbleState(o);
                    morphShrink(o);
                }
                toast(b.label + " disembunyikan · ketuk "
                        + "bubble untuk membuka lagi");
            } else {
                toast("ROM menolak minimize " + b.label
                        + ", panel tetap tampil");
                bringBubbleToFront(b);
            }
        });
    }

    /** Baca taskId+bounds nyata lalu tampilkan handle. */
    private void queryTask(Bubble b, boolean showHandle) {
        String script = CoreLogic.bubbleTaskScript(b.pkg);
        if (script == null) return;
        runRoot(script, out -> {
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

    /** Handle overlay di atas panel: seret = pindah jendela
     *  freeform sungguhan lewat am task resize (throttle
     *  130ms, coalesce), lepas = resize final + verifikasi
     *  bounds dumpsys, handle mengikuti bounds nyata. */
    private void showHandle(Bubble b) {
        if (b.bounds == null) return;
        if (b.handle == null) {
            TextView h = new TextView(this);
            h.setText("⠿  " + b.label + "  ·  geser");
            h.setTextSize(13);
            h.setTextColor(Color.WHITE);
            h.setGravity(Gravity.CENTER);
            h.setSingleLine(true);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(dp(15));
            bg.setColor(Color.argb(225, 22, 52, 58));
            bg.setStroke(dp(1), Color.rgb(255, 92, 138));
            h.setBackground(bg);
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
        int screenW = getResources().getDisplayMetrics().widthPixels;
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
        // Di atas panel bila ada ruang, selain itu di dalam
        // tepi atas panel supaya selalu terjangkau.
        b.handleLp.y = b.bounds[1] >= dp(38)
                ? b.bounds[1] - dp(34) : b.bounds[1] + dp(4);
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
                    if (!dragged[0] && Math.hypot(dx, dy) > dp(4)) {
                        dragged[0] = true;
                        v.performHapticFeedback(
                                android.view.HapticFeedbackConstants
                                        .LONG_PRESS);
                    }
                    if (dragged[0]) {
                        int[] nb = movedBounds(startBounds,
                                Math.round(dx), Math.round(dy));
                        b.bounds = nb;
                        b.handleLp.x = startHandle[0]
                                + (nb[0] - startBounds[0]);
                        b.handleLp.y = startHandle[1]
                                + (nb[1] - startBounds[1]);
                        try {
                            wm.updateViewLayout(b.handle,
                                    b.handleLp);
                        } catch (Exception ignored) { }
                        long now = System.currentTimeMillis();
                        if (now - b.lastResizeMs >= 130) {
                            b.lastResizeMs = now;
                            applyResize(b, nb, false);
                        } else {
                            b.pendingBounds = nb;
                        }
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragged[0] && b.bounds != null) {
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
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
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

    private void restoreBounds(Bubble b) {
        String script = CoreLogic.bubbleTaskScript(b.pkg);
        if (script == null) return;
        runRoot(script, out -> {
            int[] task = CoreLogic.parseBubbleTask(out, b.pkg);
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
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(dp(16));
        bg.setColor(Color.argb(240, 22, 52, 58));
        bg.setStroke(dp(1), Color.rgb(255, 92, 138));
        col.setBackground(bg);
        col.setElevation(dp(10));
        String[] labels = {"Kiri", "Kanan", "Atas", "Bawah",
                "Penuh", "Sembunyikan panel"};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView row = new TextView(this);
            row.setText(labels[i]);
            row.setTextSize(15);
            row.setTextColor(Color.WHITE);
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
        lp.x = Math.max(0, Math.min(
                b.handleLp.x + b.handleLp.width / 2 - w / 2,
                screenW - w));
        lp.y = b.handleLp.y + dp(36);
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

    private void runRoot(String script, RootCallback cb) {
        new Thread(() -> {
            String out = "";
            try {
                Process proc = new ProcessBuilder("su", "-c", script)
                        .redirectErrorStream(true).start();
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(
                                proc.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        sb.append(line).append('\n');
                    }
                }
                proc.waitFor();
                out = sb.toString();
            } catch (Exception ignored) { }
            final String result = out;
            handler.post(() -> cb.onDone(result));
        }, "mora-bubble-root").start();
    }

    private void toast(String s) {
        handler.post(() ->
                Toast.makeText(this, s, Toast.LENGTH_SHORT).show());
    }

    @Override public void onDestroy() {
        hideDismissZone();
        for (Bubble b : new ArrayList<>(bubbles)) {
            hideHandle(b);
            try { wm.removeView(b.view); } catch (Exception ignored) { }
        }
        bubbles.clear();
        super.onDestroy();
    }
}
