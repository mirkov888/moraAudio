package com.mora.launcher;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Kartu media player di At a Glance (N1, v1.84): sampul kecil,
 * judul, artis, tombol sebelumnya/putar-jeda/berikutnya, dan bar
 * progres tipis dari sesi media aktif, memakai notification
 * listener yang sudah ada (DotService) sebagai komponen akses
 * MediaSessionManager. Ketuk kartu membuka aplikasi pemutarnya
 * (sessionActivity); tanpa sesi aktif kartu tidak tampil sama
 * sekali dan tidak memakan ruang.
 *
 * Toggle "Kartu media" (glanceMedia, default mati): class ini
 * hanya dibuat/dipasang saat toggle menyala, jadi toggle mati =
 * beranda identik sebelumnya (tanpa listener, tanpa alokasi,
 * tanpa izin baru yang diminta). Bila akses notifikasi belum
 * diberikan, satu baris "Aktifkan akses notifikasi untuk kartu
 * media" membuka pengaturan listener; baris itu hanya tampil
 * saat toggle menyala.
 *
 * Tanpa polling: perubahan sesi lewat
 * OnActiveSessionsChangedListener + MediaController.Callback.
 * Progres hanya diperbarui selama kartu terlihat dan musik
 * sedang diputar; berhenti saat launcher background (onPause),
 * kartu hilang, atau toggle dimatikan. Sampul di-scale kecil di
 * background, disimpan satu bitmap saja, dilepas saat kartu
 * hilang atau trim memory. Judul/artis tidak disimpan ke prefs
 * dan tidak dicatat ke log.
 */
final class GlanceMediaCard {

    interface Host {
        Activity activity();
        int dp(float v);
        TextView text(String s, float sp, int color, boolean bold);
        GradientDrawable glass(int alpha, float radiusDp);
        int accentColor();
        void toast(String s);
        /** Beranda benar-benar terlihat (drawer/settings/
         *  statistik tertutup): progres hanya jalan saat ini. */
        boolean homeVisible();
    }

    private final Host host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    // Scale sampul di thread sendiri; dibuat saat class dibuat
    // (toggle menyala), dimatikan di destroy().
    private final ExecutorService coverExecutor =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "mora-glance-media");
                t.setDaemon(true);
                return t;
            });

    private LinearLayout root;
    private TextView accessRow;
    private LinearLayout mediaRow;
    private ImageView coverView;
    private TextView titleView, artistView;
    private ControlButton prevBtn, playBtn, nextBtn;
    private LinearLayout progressBar;
    private View progressFill, progressSpacer;

    private MediaSessionManager sessionManager;
    private ComponentName listenerComponent;
    private boolean listening = false;
    private boolean resumed = false;
    private boolean destroyed = false;
    private boolean progressScheduled = false;

    private MediaController controller;
    private boolean callbackRegistered = false;
    private boolean playing = false;
    private long durationMs = -1L;
    private long basePositionMs = -1L;
    private long baseElapsedMs = 0L;
    private float playbackSpeed = 1f;

    // Satu bitmap sampul saja (hasil scale milik sendiri).
    private Bitmap coverBitmap;
    private String coverKey;
    private int coverGen = 0;

    private final MediaSessionManager.OnActiveSessionsChangedListener
            sessionsListener = controllers -> refreshSessions();

    private final MediaController.Callback controllerCallback =
            new MediaController.Callback() {
                @Override public void onPlaybackStateChanged(
                        PlaybackState state) {
                    refreshFromController();
                }
                @Override public void onMetadataChanged(
                        MediaMetadata metadata) {
                    refreshFromController();
                }
                @Override public void onSessionDestroyed() {
                    // Sesi yang sedang ditampilkan mati: pilih
                    // ulang dari daftar aktif (atau sembunyi).
                    refreshSessions();
                }
            };

    private final Runnable progressRunnable = new Runnable() {
        @Override public void run() {
            progressScheduled = false;
            if (!shouldTickProgress()) return;
            updateProgress();
            handler.postDelayed(this, 500L);
            progressScheduled = true;
        }
    };

    private void stopProgress() {
        handler.removeCallbacks(progressRunnable);
        progressScheduled = false;
    }

    /** Dipanggil tickClock MainActivity (termasuk saat drawer/
     *  settings/statistik ditutup): segarkan progres sekali dan
     *  hidupkan lagi ticker bila beranda kembali terlihat. */
    void syncProgress() {
        if (destroyed || root == null) return;
        if (shouldTickProgress()) {
            updateProgress();
            syncProgressTicker();
        } else {
            stopProgress();
        }
    }

    GlanceMediaCard(Host host) {
        this.host = host;
    }

    // ---------- Pasang / lepas ----------

    /** Buat view kartu (GONE) dan pasang ke beranda sesudah
     *  kartu At a Glance. Dipanggil sekali saat toggle menyala. */
    void attach(LinearLayout parent, int index) {
        if (root != null) return;
        Activity a = host.activity();
        root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(host.glass(90, 20));
        root.setPadding(host.dp(12), host.dp(10),
                host.dp(12), host.dp(10));
        root.setVisibility(View.GONE);
        root.setContentDescription("Kartu media");
        root.setOnClickListener(v -> openPlayer());

        accessRow = host.text(
                "Aktifkan akses notifikasi untuk kartu media",
                13, Color.argb(220, 255, 255, 255), false);
        accessRow.setGravity(Gravity.CENTER_VERTICAL);
        accessRow.setMinHeight(host.dp(44));
        accessRow.setContentDescription(
                "Aktifkan akses notifikasi untuk kartu media");
        accessRow.setOnClickListener(v -> {
            try {
                a.startActivity(new Intent(
                        "android.settings."
                                + "ACTION_NOTIFICATION_LISTENER_SETTINGS"));
            } catch (Exception e) {
                host.toast("Pengaturan akses notifikasi "
                        + "tidak tersedia");
            }
        });
        root.addView(accessRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        mediaRow = new LinearLayout(a);
        mediaRow.setOrientation(LinearLayout.HORIZONTAL);
        mediaRow.setGravity(Gravity.CENTER_VERTICAL);

        coverView = new ImageView(a);
        coverView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable coverBg = new GradientDrawable();
        coverBg.setColor(Color.argb(70, 255, 255, 255));
        coverBg.setCornerRadius(host.dp(12));
        coverView.setBackground(coverBg);
        final int coverRadius = host.dp(12);
        coverView.setClipToOutline(true);
        coverView.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(),
                        view.getHeight(), coverRadius);
            }
        });
        coverView.setContentDescription("Sampul");
        mediaRow.addView(coverView, new LinearLayout.LayoutParams(
                host.dp(48), host.dp(48)));

        LinearLayout texts = new LinearLayout(a);
        texts.setOrientation(LinearLayout.VERTICAL);
        titleView = host.text("", 15, Color.WHITE, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(titleView);
        artistView = host.text("", 13,
                Color.argb(190, 255, 255, 255), false);
        artistView.setSingleLine(true);
        artistView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(artistView);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = host.dp(12);
        textsLp.rightMargin = host.dp(4);
        mediaRow.addView(texts, textsLp);

        prevBtn = controlButton(0, "Sebelumnya", v -> {
            if (controller != null) {
                try {
                    controller.getTransportControls()
                            .skipToPrevious();
                } catch (Exception ignored) { }
            }
        });
        playBtn = controlButton(1, "Putar", v -> togglePlay());
        nextBtn = controlButton(2, "Berikutnya", v -> {
            if (controller != null) {
                try {
                    controller.getTransportControls().skipToNext();
                } catch (Exception ignored) { }
            }
        });
        mediaRow.addView(prevBtn);
        mediaRow.addView(playBtn);
        mediaRow.addView(nextBtn);
        root.addView(mediaRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        progressBar = new LinearLayout(a);
        progressBar.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(Color.argb(70, 0, 0, 0));
        barBg.setCornerRadius(host.dp(999));
        progressBar.setBackground(barBg);
        progressFill = new View(a);
        GradientDrawable fillBg = new GradientDrawable();
        fillBg.setColor(host.accentColor());
        fillBg.setCornerRadius(host.dp(999));
        progressFill.setBackground(fillBg);
        progressBar.addView(progressFill, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 0f));
        progressSpacer = new View(a);
        progressBar.addView(progressSpacer,
                new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(4));
        barLp.topMargin = host.dp(10);
        root.addView(progressBar, barLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = host.dp(12);
        parent.addView(root, index, lp);
    }

    // v1.85: tombol lingkaran aksen + ikon vektor digambar
    // sendiri (tanpa glyph font), target sentuh besar:
    // putar/jeda 56dp lingkaran aksen penuh, sebelum/berikut
    // 48dp lingkaran translusen. Tekan = mengecil halus.
    private ControlButton controlButton(int kind, String desc,
            View.OnClickListener click) {
        ControlButton b = new ControlButton(host.activity(), kind);
        b.setContentDescription(desc);
        b.setOnClickListener(click);
        int size = host.dp(kind == 1 ? 56 : 48);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(size, size);
        lp.leftMargin = host.dp(kind == 0 ? 2 : 6);
        b.setLayoutParams(lp);
        return b;
    }

    private final class ControlButton extends View {
        private final int kind; // 0 sebelum, 1 putar/jeda, 2 berikut
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private boolean playingIcon = false;

        ControlButton(Context ctx, int kind) {
            super(ctx);
            this.kind = kind;
            setClickable(true);
            setFocusable(true);
        }

        void setPlaying(boolean p) {
            if (playingIcon != p) { playingIcon = p; invalidate(); }
        }

        @Override public boolean onTouchEvent(
                android.view.MotionEvent e) {
            if (isEnabled()) {
                if (e.getActionMasked()
                        == android.view.MotionEvent.ACTION_DOWN) {
                    animate().scaleX(0.9f).scaleY(0.9f)
                            .setDuration(90).start();
                } else if (e.getActionMasked()
                        == android.view.MotionEvent.ACTION_UP
                        || e.getActionMasked()
                        == android.view.MotionEvent.ACTION_CANCEL) {
                    animate().scaleX(1f).scaleY(1f)
                            .setDuration(140).start();
                }
            }
            return super.onTouchEvent(e);
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float r = Math.min(cx, cy);
            // Lingkaran: aksen penuh untuk putar/jeda,
            // translusen untuk sebelum/berikut.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(kind == 1 ? host.accentColor()
                    : Color.argb(46, 255, 255, 255));
            c.drawCircle(cx, cy, r, paint);
            if (kind != 1) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(host.dp(1));
                paint.setColor(Color.argb(70, 255, 255, 255));
                c.drawCircle(cx, cy, r - host.dp(0.5f), paint);
                paint.setStyle(Paint.Style.FILL);
            }
            paint.setColor(Color.WHITE);
            float u = r / 28f; // satuan ikon relatif jari-jari
            if (kind == 1 && playingIcon) {
                // Jeda: dua balok membulat.
                float bw = 5.5f * u, bh = 17f * u, gap = 4.5f * u;
                c.drawRoundRect(cx - gap - bw, cy - bh / 2,
                        cx - gap, cy + bh / 2, 2.5f * u, 2.5f * u,
                        paint);
                c.drawRoundRect(cx + gap, cy - bh / 2,
                        cx + gap + bw, cy + bh / 2, 2.5f * u,
                        2.5f * u, paint);
            } else if (kind == 1) {
                // Putar: segitiga sedikit digeser kanan (optik).
                path.reset();
                path.moveTo(cx - 6.5f * u, cy - 10f * u);
                path.lineTo(cx - 6.5f * u, cy + 10f * u);
                path.lineTo(cx + 10.5f * u, cy);
                path.close();
                c.drawPath(path, paint);
            } else {
                // Sebelum/berikut: balok + segitiga menghadap arah.
                float dir = kind == 0 ? -1f : 1f;
                float barX = cx + dir * 9f * u;
                c.drawRoundRect(Math.min(barX, barX + dir * 4f * u),
                        cy - 9f * u,
                        Math.max(barX, barX + dir * 4f * u),
                        cy + 9f * u, 2f * u, 2f * u, paint);
                path.reset();
                path.moveTo(cx + dir * 6f * u, cy - 9.5f * u);
                path.lineTo(cx + dir * 6f * u, cy + 9.5f * u);
                path.lineTo(cx - dir * 8.5f * u, cy);
                path.close();
                c.drawPath(path, paint);
            }
        }
    }

    /** Toggle dimatikan / activity hancur: lepas semua listener,
     *  hentikan progres, lepas bitmap, buang view. */
    void destroy() {
        destroyed = true;
        stopListening();
        stopProgress();
        releaseCover();
        if (root != null && root.getParent() instanceof ViewGroup) {
            ((ViewGroup) root.getParent()).removeView(root);
        }
        root = null;
        coverExecutor.shutdownNow();
    }

    // ---------- Lifecycle dari MainActivity ----------

    void onResume() {
        resumed = true;
        startListening();
        refreshSessions();
    }

    void onPause() {
        resumed = false;
        stopProgress();
        // Lepas listener + callback selama background (progres
        // berhenti, tidak ada update); controller/sampul tetap
        // supaya resume tidak berkedip, didaftarkan lagi di
        // onResume lewat refreshSessions.
        if (listening && sessionManager != null) {
            try {
                sessionManager.removeOnActiveSessionsChangedListener(
                        sessionsListener);
            } catch (Exception ignored) { }
        }
        listening = false;
        unregisterCallback();
    }

    /** Trim memory: lepas bitmap sampul; dimuat lagi dari
     *  metadata saat kartu berikutnya di-refresh. */
    void onTrimMemory() {
        releaseCover();
        coverKey = null;
        if (coverView != null) coverView.setImageBitmap(null);
    }

    // ---------- Listener sesi ----------

    private boolean hasNotificationAccess() {
        try {
            String enabled = Settings.Secure.getString(
                    host.activity().getContentResolver(),
                    "enabled_notification_listeners");
            if (enabled == null) return false;
            ComponentName mine = new ComponentName(
                    host.activity(), DotService.class);
            for (String part : enabled.split(":")) {
                ComponentName cn = ComponentName
                        .unflattenFromString(part);
                if (mine.equals(cn)) return true;
            }
        } catch (Exception ignored) { }
        return false;
    }

    private void startListening() {
        if (listening || destroyed) return;
        if (!hasNotificationAccess()) return;
        try {
            if (sessionManager == null) {
                sessionManager = (MediaSessionManager) host.activity()
                        .getSystemService(
                                Context.MEDIA_SESSION_SERVICE);
                listenerComponent = new ComponentName(
                        host.activity(), DotService.class);
            }
            if (sessionManager == null) return;
            sessionManager.addOnActiveSessionsChangedListener(
                    sessionsListener, listenerComponent);
            listening = true;
        } catch (Exception ignored) {
            // Akses dicabut di tengah jalan: baris akses yang
            // jujur tampil lewat refreshSessions, bukan crash.
            listening = false;
        }
    }

    private void stopListening() {
        if (listening && sessionManager != null) {
            try {
                sessionManager.removeOnActiveSessionsChangedListener(
                        sessionsListener);
            } catch (Exception ignored) { }
        }
        listening = false;
        setController(null);
    }

    /** Pilih sesi aktif terbaik, atau tampilkan baris akses /
     *  sembunyikan kartu sama sekali. */
    private void refreshSessions() {
        if (destroyed || root == null) return;
        if (!hasNotificationAccess()) {
            setController(null);
            showAccessRow();
            return;
        }
        startListening();
        List<MediaController> controllers = null;
        try {
            if (sessionManager != null) {
                controllers = sessionManager
                        .getActiveSessions(listenerComponent);
            }
        } catch (Exception ignored) {
            controllers = null;
        }
        MediaController best = pickBest(controllers);
        if (best == null) {
            setController(null);
            hideCard();
            return;
        }
        setController(best);
        registerCallbackIfNeeded();
        refreshFromController();
    }

    /** Sesi yang sedang diputar menang; kalau tidak ada, sesi
     *  pertama yang punya metadata. */
    private static MediaController pickBest(
            List<MediaController> controllers) {
        if (controllers == null) return null;
        MediaController firstWithMeta = null;
        for (MediaController c : controllers) {
            if (c == null) continue;
            try {
                PlaybackState st = c.getPlaybackState();
                if (st != null && isPlayingState(st.getState())) {
                    return c;
                }
                if (firstWithMeta == null
                        && c.getMetadata() != null) {
                    firstWithMeta = c;
                }
            } catch (Exception ignored) { }
        }
        return firstWithMeta;
    }

    private void setController(MediaController next) {
        if (controller == next) return;
        unregisterCallback();
        controller = next;
        // Ganti pemutar: sampul lama tidak berlaku lagi.
        coverKey = null;
        releaseCover();
        if (coverView != null) coverView.setImageBitmap(null);
        registerCallbackIfNeeded();
    }

    private void registerCallbackIfNeeded() {
        if (controller == null || callbackRegistered || !resumed) {
            return;
        }
        try {
            controller.registerCallback(controllerCallback, handler);
            callbackRegistered = true;
        } catch (Exception ignored) { }
    }

    private void unregisterCallback() {
        if (controller != null && callbackRegistered) {
            try {
                controller.unregisterCallback(controllerCallback);
            } catch (Exception ignored) { }
        }
        callbackRegistered = false;
    }

    // ---------- Isi kartu ----------

    private void refreshFromController() {
        if (destroyed || root == null || controller == null) return;
        MediaMetadata meta = null;
        PlaybackState state = null;
        try { meta = controller.getMetadata(); }
        catch (Exception ignored) { }
        try { state = controller.getPlaybackState(); }
        catch (Exception ignored) { }
        if (meta == null && state == null) {
            // Sesi tanpa data apa pun: anggap tidak ada sesi.
            setController(null);
            hideCard();
            return;
        }
        String title = meta == null ? null : firstText(meta,
                MediaMetadata.METADATA_KEY_DISPLAY_TITLE,
                MediaMetadata.METADATA_KEY_TITLE);
        String artist = meta == null ? null : firstText(meta,
                MediaMetadata.METADATA_KEY_ARTIST,
                MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        titleView.setText(title == null || title.isEmpty()
                ? "Sedang diputar" : title);
        artistView.setText(artist == null ? "" : artist);
        artistView.setVisibility(artist == null || artist.isEmpty()
                ? View.GONE : View.VISIBLE);
        durationMs = meta == null ? -1L
                : meta.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (state != null) {
            playing = isPlayingState(state.getState());
            basePositionMs = state.getPosition();
            baseElapsedMs = state.getLastPositionUpdateTime();
            playbackSpeed = state.getPlaybackSpeed();
            long actions = state.getActions();
            setButtonEnabled(prevBtn,
                    (actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                            != 0);
            setButtonEnabled(nextBtn,
                    (actions & PlaybackState.ACTION_SKIP_TO_NEXT) != 0);
            setButtonEnabled(playBtn,
                    (actions & (PlaybackState.ACTION_PLAY
                            | PlaybackState.ACTION_PAUSE
                            | PlaybackState.ACTION_PLAY_PAUSE)) != 0);
        } else {
            playing = false;
            basePositionMs = -1L;
        }
        playBtn.setPlaying(playing);
        playBtn.setContentDescription(playing ? "Jeda" : "Putar");
        loadCover(meta, title, artist);
        showMedia();
        updateProgress();
        syncProgressTicker();
    }

    private static String firstText(MediaMetadata meta, String... keys) {
        for (String k : keys) {
            CharSequence v = meta.getText(k);
            if (v != null && v.length() > 0) return v.toString();
        }
        return null;
    }

    private static void setButtonEnabled(ControlButton b, boolean enabled) {
        b.setEnabled(enabled);
        b.setAlpha(enabled ? 1f : 0.35f);
    }

    private void showAccessRow() {
        stopProgress();
        accessRow.setVisibility(View.VISIBLE);
        mediaRow.setVisibility(View.GONE);
        progressBar.setVisibility(View.GONE);
        root.setVisibility(View.VISIBLE);
    }

    private void showMedia() {
        accessRow.setVisibility(View.GONE);
        mediaRow.setVisibility(View.VISIBLE);
        progressBar.setVisibility(
                durationMs > 0 ? View.VISIBLE : View.GONE);
        root.setVisibility(View.VISIBLE);
    }

    private void hideCard() {
        stopProgress();
        playing = false;
        releaseCover();
        coverKey = null;
        if (coverView != null) coverView.setImageBitmap(null);
        root.setVisibility(View.GONE);
    }

    // ---------- Kontrol ----------

    private void togglePlay() {
        if (controller == null) return;
        try {
            if (playing) controller.getTransportControls().pause();
            else controller.getTransportControls().play();
        } catch (Exception ignored) { }
    }

    private void openPlayer() {
        if (controller == null) return;
        try {
            PendingIntent pi = controller.getSessionActivity();
            if (pi != null) {
                pi.send();
                return;
            }
        } catch (Exception ignored) { }
        // Fallback: buka aplikasi pemutarnya dari paket sesi.
        try {
            String pkg = controller.getPackageName();
            Intent launch = host.activity().getPackageManager()
                    .getLaunchIntentForPackage(pkg);
            if (launch != null) host.activity().startActivity(launch);
        } catch (Exception ignored) { }
    }

    // ---------- Progres ----------

    private boolean shouldTickProgress() {
        return !destroyed && resumed && host.homeVisible()
                && playing && controller != null
                && root != null
                && root.getVisibility() == View.VISIBLE
                && durationMs > 0;
    }

    private void syncProgressTicker() {
        if (!shouldTickProgress()) {
            stopProgress();
        } else if (!progressScheduled) {
            handler.postDelayed(progressRunnable, 500L);
            progressScheduled = true;
        }
    }

    private void updateProgress() {
        if (progressFill == null) return;
        long pos = currentPositionMs(basePositionMs, playbackSpeed,
                SystemClock.elapsedRealtime() - baseElapsedMs, playing);
        float frac = progressFraction(pos, durationMs);
        LinearLayout.LayoutParams fillLp =
                (LinearLayout.LayoutParams) progressFill
                        .getLayoutParams();
        LinearLayout.LayoutParams spacerLp =
                (LinearLayout.LayoutParams) progressSpacer
                        .getLayoutParams();
        fillLp.weight = frac;
        spacerLp.weight = 1f - frac;
        progressFill.setLayoutParams(fillLp);
        progressSpacer.setLayoutParams(spacerLp);
    }

    // ---------- Sampul ----------

    private void loadCover(MediaMetadata meta, String title,
            String artist) {
        if (meta == null) return;
        String key = controller.getPackageName() + "|"
                + (title == null ? "" : title) + "|"
                + (artist == null ? "" : artist) + "|" + durationMs;
        if (key.equals(coverKey) && coverBitmap != null) return;
        Bitmap src = null;
        try {
            src = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (src == null) {
                src = meta.getBitmap(MediaMetadata.METADATA_KEY_ART);
            }
            if (src == null) {
                src = meta.getBitmap(
                        MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            }
        } catch (Exception ignored) { }
        if (src == null || src.isRecycled()) {
            coverKey = key;
            releaseCover();
            coverView.setImageBitmap(null);
            return;
        }
        coverKey = key;
        final int gen = ++coverGen;
        final Bitmap source = src;
        final int target = host.dp(48) * 2;
        try {
            coverExecutor.execute(() -> {
                Bitmap scaled = scaleCover(source, target);
                handler.post(() -> {
                    if (destroyed || gen != coverGen) {
                        if (scaled != null && !scaled.isRecycled()) {
                            scaled.recycle();
                        }
                        return;
                    }
                    releaseCover();
                    coverBitmap = scaled;
                    if (coverView != null) {
                        coverView.setImageBitmap(scaled);
                    }
                });
            });
        } catch (Exception ignored) { }
    }

    /** Scale ke kotak kecil; hasil selalu bitmap milik sendiri
     *  (bukan bitmap metadata) supaya aman di-recycle. */
    private static Bitmap scaleCover(Bitmap src, int target) {
        try {
            int w = src.getWidth(), h = src.getHeight();
            if (w <= 0 || h <= 0) return null;
            if (w <= target && h <= target) {
                return Bitmap.createBitmap(src);
            }
            float scale = Math.min((float) target / w,
                    (float) target / h);
            return Bitmap.createScaledBitmap(src,
                    Math.max(1, Math.round(w * scale)),
                    Math.max(1, Math.round(h * scale)), true);
        } catch (Exception e) {
            return null;
        }
    }

    private void releaseCover() {
        coverGen++;
        if (coverBitmap != null && !coverBitmap.isRecycled()) {
            coverBitmap.recycle();
        }
        coverBitmap = null;
    }

    // ---------- Logika murni (diuji unit test) ----------

    static boolean isPlayingState(int state) {
        return state == PlaybackState.STATE_PLAYING
                || state == PlaybackState.STATE_BUFFERING;
    }

    /** Posisi sekarang dari posisi dasar + ekstrapolasi kecepatan
     *  selama diputar; -1 bila posisi dasar tidak diketahui. */
    static long currentPositionMs(long baseMs, float speed,
            long elapsedMs, boolean playing) {
        if (baseMs < 0) return -1L;
        if (!playing || elapsedMs <= 0) return baseMs;
        return baseMs + Math.round(elapsedMs * speed);
    }

    /** Fraksi progres 0..1; 0 bila durasi/posisi tidak diketahui. */
    static float progressFraction(long positionMs, long durationMs) {
        if (positionMs < 0 || durationMs <= 0) return 0f;
        float f = (float) positionMs / (float) durationMs;
        return Math.max(0f, Math.min(1f, f));
    }
}
