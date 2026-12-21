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
 *    membuang bubble (aplikasinya tidak dibunuh). Ketuk di luar
 *    jendela freeform adalah perilaku sistem; bubble tetap di
 *    tepi layar untuk dibuka lagi.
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
        launchBubble(b);
    }

    private View makeBubbleView(Bubble b) {
        FrameLayout wrap = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.rgb(22, 52, 58));
        bg.setStroke(dp(2), Color.rgb(255, 92, 138));
        wrap.setBackground(bg);
        wrap.setElevation(dp(8));
        wrap.setContentDescription("Bubble " + b.label
                + ", ketuk untuk membuka, seret ke X untuk membuang");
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
                        v.setScaleX(1.12f);
                        v.setScaleY(1.12f);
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
                        updateView(b);
                        highlightDismiss(b);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setScaleX(1f);
                    v.setScaleY(1f);
                    hideDismissZone();
                    if (!dragged[0]) {
                        if (ev.getActionMasked()
                                == MotionEvent.ACTION_UP) {
                            launchBubble(b);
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
        anim.setDuration(180);
        anim.setInterpolator(new android.view.animation
                .DecelerateInterpolator());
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
        try { wm.addView(dismissZone, dismissLp); }
        catch (Exception ignored) { dismissZone = null; }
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
        float s = overDismiss(b) ? 1.25f : 1f;
        dismissZone.setScaleX(s);
        dismissZone.setScaleY(s);
    }

    private void hideDismissZone() {
        if (dismissZone == null) return;
        try { wm.removeView(dismissZone); } catch (Exception ignored) { }
        dismissZone = null;
    }

    private void removeBubble(Bubble b, boolean announce) {
        bubbles.remove(b);
        try { wm.removeView(b.view); } catch (Exception ignored) { }
        if (announce) toast("Bubble " + b.label + " dibuang");
        if (bubbles.isEmpty()) stopSelf();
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
                    toast(b.label + " terbuka melayang");
                } else if ("fullscreen".equals(marker)) {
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

    private void toast(String s) {
        handler.post(() ->
                Toast.makeText(this, s, Toast.LENGTH_SHORT).show());
    }

    @Override public void onDestroy() {
        hideDismissZone();
        for (Bubble b : new ArrayList<>(bubbles)) {
            try { wm.removeView(b.view); } catch (Exception ignored) { }
        }
        bubbles.clear();
        super.onDestroy();
    }
}
