package com.mora.launcher;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Snapshot Recent asli (opsional, user mengaktifkan sendiri di
 * Settings > Accessibility). Saat aplikasi lain dibuka, pratinjau
 * layarnya disimpan lokal di filesDir/recents/<pkg>.jpg supaya kartu
 * Recent Mora Launcher berisi screenshot asli seperti recents sistem.
 * Data tidak dikirim ke mana pun. Aplikasi dengan FLAG_SECURE tidak
 * bisa ditangkap sistem dan akan memakai fallback ikon.
 */
public class SnapshotService extends AccessibilityService {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "mora-snapshot");
        t.setDaemon(true);
        return t;
    });
    private String currentPkg = null;
    private final Runnable captureRunnable = this::capture;

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType()
                != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkgCs = event.getPackageName();
        if (pkgCs == null) return;
        String pkg = pkgCs.toString();
        if (pkg.equals(getPackageName())
                || pkg.equals("com.android.systemui")
                || pkg.equals("android")) {
            handler.removeCallbacks(captureRunnable);
            currentPkg = null;
            return;
        }
        if (pkg.equals(currentPkg)) return;
        currentPkg = pkg;
        handler.removeCallbacks(captureRunnable);
        // Tunggu aplikasi selesai render, lalu tangkap sekali lagi
        // beberapa detik kemudian (video/feed yang baru termuat).
        handler.postDelayed(captureRunnable, 1200);
        handler.postDelayed(captureRunnable, 7000);
    }

    private void capture() {
        final String pkg = currentPkg;
        if (pkg == null || Build.VERSION.SDK_INT < 30) return;
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, io,
                    new TakeScreenshotCallback() {
                        @Override public void onSuccess(
                                ScreenshotResult result) {
                            save(pkg, result);
                        }
                        @Override public void onFailure(int errorCode) { }
                    });
        } catch (Exception ignored) { }
    }

    private void save(String pkg, ScreenshotResult result) {
        HardwareBuffer buffer = result.getHardwareBuffer();
        try {
            Bitmap hw = Bitmap.wrapHardwareBuffer(buffer,
                    result.getColorSpace());
            if (hw == null) return;
            Bitmap copy = hw.copy(Bitmap.Config.ARGB_8888, false);
            if (copy == null) return;
            int targetW = 360;
            int targetH = Math.max(1,
                    copy.getHeight() * targetW / copy.getWidth());
            Bitmap scaled = Bitmap.createScaledBitmap(copy, targetW,
                    targetH, true);
            File dir = new File(getFilesDir(), "recents");
            if (!dir.exists()) dir.mkdirs();
            File out = new File(dir, pkg + ".jpg");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                scaled.compress(Bitmap.CompressFormat.JPEG, 72, fos);
            }
            if (scaled != copy) scaled.recycle();
            copy.recycle();
        } catch (Exception ignored) {
        } finally {
            try { buffer.close(); } catch (Exception ignored) { }
        }
    }

    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
