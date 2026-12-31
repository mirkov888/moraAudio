package com.mora.launcher;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.view.animation.DecelerateInterpolator;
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
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.Rating;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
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
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Kartu media player di At a Glance (N1, v1.84): sampul kecil,
 * judul, artis, tombol sebelumnya/putar-jeda/berikutnya, dan bar
 * progres tipis dari sesi media aktif, memakai notification
 * listener yang sudah ada (DotService) sebagai komponen akses
 * MediaSessionManager. Ketuk kartu membuka kontrol tambahan
 * (shuffle, repeat, seek, favorit, mute, buka pemutar), ketuk
 * lagi menciutkan; tekan lama membuka aplikasi pemutarnya.
 * Tanpa sesi aktif kartu tidak tampil sama sekali.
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
        // v1.98: null = frosted Monet mati (tampilan lama).
        FrostedMonet.Palette frostedPalette();
        int mediaAccentColor();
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
    private FlatProgressView progressBar;

    /** Progress media lurus datar (v3.1): track rounded,
     *  isian aksen, thumb lingkaran kecil. Tanpa gelombang,
     *  tanpa alokasi per draw; hanya invalidate saat fraksi
     *  berubah pada tick progres yang sudah ada. */
    private final class FlatProgressView extends View {
        private final Paint trackPaint = new Paint(
                Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(
                Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF trackRect =
                new android.graphics.RectF();
        private final android.graphics.RectF fillRect =
                new android.graphics.RectF();
        private float fraction = 0f;
        private float trackHeightPx, thumbRadiusPx;
        @Override protected void onSizeChanged(int w, int h,
                int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            trackHeightPx = Math.min(host.dp(4), h);
            thumbRadiusPx = Math.min(host.dp(6), h / 2f);
        }
        FlatProgressView(android.content.Context c) {
            super(c);
            trackPaint.setStyle(Paint.Style.FILL);
            fillPaint.setStyle(Paint.Style.FILL);
        }
        void setFraction(float f) {
            float next = Math.max(0f, Math.min(1f, f));
            if (Math.abs(next - fraction) > 0.001f) {
                fraction = next;
                invalidate();
            }
        }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cy = h / 2f;
            float radius = trackHeightPx / 2f;
            FrostedMonet.Palette p = host.frostedPalette();
            trackPaint.setColor(p != null
                    ? FrostedMonet.withAlpha(p.text, 70)
                    : Color.argb(70, 255, 255, 255));
            trackRect.set(0, cy - radius, w, cy + radius);
            c.drawRoundRect(trackRect, radius, radius,
                    trackPaint);
            float thumbX = Math.max(thumbRadiusPx,
                    Math.min(w - thumbRadiusPx,
                            w * fraction));
            fillPaint.setColor(host.mediaAccentColor());
            fillRect.set(0, cy - radius, thumbX,
                    cy + radius);
            c.drawRoundRect(fillRect, radius, radius,
                    fillPaint);
            c.drawCircle(thumbX, cy, thumbRadiusPx,
                    fillPaint);
        }
    }
    // Ekspansi v1.86: kontrol tambahan, hanya tampil saat
    // kartu diketuk; ketuk lagi menciutkan.
    private LinearLayout extraRow;
    private SeekBar seekBar;
    private TextView seekPosView, seekDurView;
    private ControlButton shuffleBtn, repeatBtn, favoriteBtn,
            muteBtn, openBtn;
    private boolean expanded = false;
    private ValueAnimator expandAnimator;
    private final DecelerateInterpolator DECELERATE =
            new DecelerateInterpolator();
    private boolean seekDragging = false;
    // Mode shuffle/repeat tidak terbaca dari framework
    // MediaController (hanya MediaControllerCompat); ikon
    // mengikuti ketukan terakhir di kartu ini.
    private int shuffleMode = 0; // 0 mati, 1 semua
    private int repeatMode = 0; // 0 mati, 2 semua, 1 satu lagu
    private boolean favoriteOn = false;
    private PlaybackState.CustomAction shuffleAction,
            repeatAction, favoriteAction;
    private boolean shuffleSupported = false,
            repeatSupported = false, favoriteSupported = false;

    private MediaSessionManager sessionManager;
    private ComponentName listenerComponent;
    private boolean listening = false;
    private boolean resumed = false;
    private boolean destroyed = false;
    private boolean progressScheduled = false;
    private long lastProgressSecond = -1L;
    private long lastDurationSecond = -1L;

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
        root.setContentDescription(
                "Kartu media, ketuk untuk kontrol tambahan");
        root.setOnClickListener(v -> toggleExpanded());
        root.setOnLongClickListener(v -> {
            openPlayer();
            return true;
        });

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

        progressBar = new FlatProgressView(a);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(12));
        barLp.topMargin = host.dp(10);
        root.addView(progressBar, barLp);

        // Ekspansi v1.86: seek + shuffle/repeat/favorit/mute/
        // buka pemutar. Awalnya ciut (GONE), ketuk kartu untuk
        // membuka, ketuk lagi untuk menciutkan.
        extraRow = new LinearLayout(a);
        extraRow.setOrientation(LinearLayout.VERTICAL);
        extraRow.setVisibility(View.GONE);

        LinearLayout seekRow = new LinearLayout(a);
        seekRow.setOrientation(LinearLayout.HORIZONTAL);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);
        seekPosView = host.text("0:00", 12,
                Color.argb(200, 255, 255, 255), false);
        seekDurView = host.text("0:00", 12,
                Color.argb(200, 255, 255, 255), false);
        seekBar = new SeekBar(a);
        seekBar.setMax(1000);
        seekBar.setContentDescription("Geser posisi lagu");
        try {
            seekBar.getProgressDrawable().setTint(
                    host.mediaAccentColor());
            seekBar.getThumb().setTint(host.mediaAccentColor());
        } catch (Exception ignored) { }
        seekBar.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(
                    SeekBar bar, int progress, boolean fromUser) {
                if (fromUser && durationMs > 0) {
                    seekPosView.setText(formatTime(
                            seekPositionMs(progress, durationMs)));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {
                seekDragging = true;
            }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                seekDragging = false;
                if (controller != null && durationMs > 0) {
                    try {
                        controller.getTransportControls().seekTo(
                                seekPositionMs(bar.getProgress(),
                                        durationMs));
                    } catch (Exception ignored) { }
                }
            }
        });
        seekRow.addView(seekPosView);
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        seekLp.leftMargin = host.dp(8);
        seekLp.rightMargin = host.dp(8);
        seekRow.addView(seekBar, seekLp);
        seekRow.addView(seekDurView);
        extraRow.addView(seekRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout extraBtns = new LinearLayout(a);
        extraBtns.setOrientation(LinearLayout.HORIZONTAL);
        extraBtns.setGravity(Gravity.CENTER);
        shuffleBtn = extraButton(3, "Shuffle (acak)",
                v -> toggleShuffle());
        repeatBtn = extraButton(4, "Ulangi",
                v -> cycleRepeat());
        favoriteBtn = extraButton(5, "Favorit",
                v -> toggleFavorite());
        muteBtn = extraButton(6, "Bisukan suara",
                v -> toggleMute());
        openBtn = extraButton(7, "Buka pemutar",
                v -> openPlayer());
        extraBtns.addView(shuffleBtn);
        extraBtns.addView(repeatBtn);
        extraBtns.addView(favoriteBtn);
        extraBtns.addView(muteBtn);
        extraBtns.addView(openBtn);
        LinearLayout.LayoutParams btnsLp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        btnsLp.topMargin = host.dp(6);
        extraRow.addView(extraBtns, btnsLp);
        root.addView(extraRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = host.dp(12);
        parent.addView(root, index, lp);
    }

    // Tombol media simple (v1.86): ikon vektor bersih tanpa
    // lingkaran besar mencolok; putar/jeda aksen kecil 44dp,
    // sebelum/berikut 40dp ikon saja. Tekan = mengecil halus.
    private ControlButton controlButton(int kind, String desc,
            View.OnClickListener click) {
        ControlButton b = new ControlButton(host.activity(), kind);
        b.setContentDescription(desc);
        b.setOnClickListener(click);
        int size = host.dp(kind == 1 ? 44 : 40);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(size, size);
        lp.leftMargin = host.dp(kind == 0 ? 2 : 6);
        b.setLayoutParams(lp);
        return b;
    }

    // Tombol ekspansi 44dp ikon saja; aktif = ikon aksen +
    // titik kecil di bawah (setActive di ControlButton).
    private ControlButton extraButton(int kind, String desc,
            View.OnClickListener click) {
        ControlButton b = new ControlButton(host.activity(), kind);
        b.setContentDescription(desc);
        b.setOnClickListener(click);
        int size = host.dp(44);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(size, size);
        lp.leftMargin = host.dp(4);
        lp.rightMargin = host.dp(4);
        b.setLayoutParams(lp);
        return b;
    }

    private final class ControlButton extends View {
        private final int kind; // 0 sebelum, 1 putar/jeda, 2 berikut
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private boolean playingIcon = false;
        private boolean activeIcon = false;
        private boolean badgeOne = false;
        private boolean mutedIcon = false;

        ControlButton(Context ctx, int kind) {
            super(ctx);
            this.kind = kind;
            setClickable(true);
            setFocusable(true);
        }

        void setPlaying(boolean p) {
            if (playingIcon != p) { playingIcon = p; invalidate(); }
        }
        void setActive(boolean a) {
            if (activeIcon != a) { activeIcon = a; invalidate(); }
        }
        void setBadgeOne(boolean b) {
            if (badgeOne != b) { badgeOne = b; invalidate(); }
        }
        void setMuted(boolean m) {
            if (mutedIcon != m) { mutedIcon = m; invalidate(); }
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
            float u = r / 22f; // satuan ikon relatif
            FrostedMonet.Palette fp = host.frostedPalette();
            int iconColor = activeIcon ? host.mediaAccentColor()
                    : fp != null ? fp.text : Color.WHITE;
            if (kind == 1) {
                // Putar/jeda Material 3 Expressive: filled
                // tonal squircle organik, bukan lingkaran
                // aksen polos.
                FrostedMonet.Palette mp = host.frostedPalette();
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(mp != null
                        && mp.style
                                == FrostedMonet.STYLE_GLASS_DARK
                        ? mp.accent
                        : mp != null
                        && FrostedMonet.solidStyle(mp.style)
                        ? mp.primaryContainer
                        : host.mediaAccentColor());
                float inset = host.dp(2);
                c.drawRoundRect(inset, inset,
                        getWidth() - inset,
                        getHeight() - inset,
                        r * 0.72f, r * 0.72f, paint);
                paint.setColor(mp != null
                        && mp.style
                                == FrostedMonet.STYLE_GLASS_DARK
                        ? 0xFFFFFFFF
                        : mp != null
                        && FrostedMonet.solidStyle(mp.style)
                        ? mp.onPrimaryContainer
                        : mp != null ? mp.onAccent
                        : Color.WHITE);
                if (playingIcon) {
                    float bw = 4.5f * u, bh = 14f * u, gap = 3.5f * u;
                    c.drawRoundRect(cx - gap - bw, cy - bh / 2,
                            cx - gap, cy + bh / 2, 2f * u, 2f * u,
                            paint);
                    c.drawRoundRect(cx + gap, cy - bh / 2,
                            cx + gap + bw, cy + bh / 2, 2f * u,
                            2f * u, paint);
                } else {
                    path.reset();
                    path.moveTo(cx - 5.5f * u, cy - 8.5f * u);
                    path.lineTo(cx - 5.5f * u, cy + 8.5f * u);
                    path.lineTo(cx + 9f * u, cy);
                    path.close();
                    c.drawPath(path, paint);
                }
                return;
            }
            paint.setColor(iconColor);
            paint.setStyle(Paint.Style.FILL);
            if (kind == 0 || kind == 2) {
                // Sebelum/berikut: balok + segitiga, tanpa lingkaran.
                float dir = kind == 0 ? -1f : 1f;
                float barX = cx + dir * 9.5f * u;
                c.drawRoundRect(barX - 1.75f * u, cy - 8f * u,
                        barX + 1.75f * u, cy + 8f * u,
                        1.8f * u, 1.8f * u, paint);
                path.reset();
                path.moveTo(cx - dir * 6f * u, cy - 8.5f * u);
                path.lineTo(cx - dir * 6f * u, cy + 8.5f * u);
                path.lineTo(cx + dir * 6.5f * u, cy);
                path.close();
                c.drawPath(path, paint);
            } else if (kind == 3) {
                // Shuffle: dua panah bersilang.
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.4f * u);
                paint.setStrokeCap(Paint.Cap.ROUND);
                path.reset();
                path.moveTo(cx - 10f * u, cy - 6f * u);
                path.cubicTo(cx - 2f * u, cy - 6f * u,
                        cx + 2f * u, cy + 6f * u,
                        cx + 8f * u, cy + 6f * u);
                c.drawPath(path, paint);
                path.reset();
                path.moveTo(cx - 10f * u, cy + 6f * u);
                path.cubicTo(cx - 2f * u, cy + 6f * u,
                        cx + 2f * u, cy - 6f * u,
                        cx + 8f * u, cy - 6f * u);
                c.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
                arrowHead(c, cx + 11f * u, cy + 6f * u, u);
                arrowHead(c, cx + 11f * u, cy - 6f * u, u);
            } else if (kind == 4) {
                // Repeat: dua panah membentuk lingkaran.
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.4f * u);
                paint.setStrokeCap(Paint.Cap.ROUND);
                path.reset();
                path.moveTo(cx - 9f * u, cy + 2f * u);
                path.cubicTo(cx - 9f * u, cy - 7f * u,
                        cx - 3f * u, cy - 9f * u,
                        cx + 6f * u, cy - 9f * u);
                c.drawPath(path, paint);
                path.reset();
                path.moveTo(cx + 9f * u, cy - 2f * u);
                path.cubicTo(cx + 9f * u, cy + 7f * u,
                        cx + 3f * u, cy + 9f * u,
                        cx - 6f * u, cy + 9f * u);
                c.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
                arrowHead(c, cx + 10f * u, cy - 9f * u, u);
                // Panah bawah menghadap kiri.
                path.reset();
                path.moveTo(cx - 11f * u, cy + 9f * u);
                path.lineTo(cx - 5f * u, cy + 5.5f * u);
                path.lineTo(cx - 5f * u, cy + 12.5f * u);
                path.close();
                c.drawPath(path, paint);
                if (badgeOne) {
                    paint.setTextSize(11f * u);
                    paint.setFakeBoldText(true);
                    paint.setTextAlign(Paint.Align.CENTER);
                    c.drawText("1", cx, cy + 4f * u, paint);
                    paint.setFakeBoldText(false);
                }
            } else if (kind == 5) {
                // Favorit: hati, terisi bila aktif.
                path.reset();
                path.moveTo(cx, cy + 10f * u);
                path.cubicTo(cx - 13f * u, cy + 1f * u,
                        cx - 10f * u, cy - 10f * u,
                        cx - 4.5f * u, cy - 10f * u);
                path.cubicTo(cx - 1.5f * u, cy - 10f * u,
                        cx, cy - 7f * u, cx, cy - 5f * u);
                path.cubicTo(cx, cy - 7f * u,
                        cx + 1.5f * u, cy - 10f * u,
                        cx + 4.5f * u, cy - 10f * u);
                path.cubicTo(cx + 10f * u, cy - 10f * u,
                        cx + 13f * u, cy + 1f * u,
                        cx, cy + 10f * u);
                path.close();
                if (activeIcon) {
                    c.drawPath(path, paint);
                } else {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(2.2f * u);
                    paint.setStrokeJoin(Paint.Join.ROUND);
                    c.drawPath(path, paint);
                    paint.setStyle(Paint.Style.FILL);
                }
            } else if (kind == 6) {
                // Mute/unmute: speaker + gelombang atau silang.
                path.reset();
                path.moveTo(cx - 10f * u, cy - 3.5f * u);
                path.lineTo(cx - 5f * u, cy - 3.5f * u);
                path.lineTo(cx + 1f * u, cy - 9f * u);
                path.lineTo(cx + 1f * u, cy + 9f * u);
                path.lineTo(cx - 5f * u, cy + 3.5f * u);
                path.lineTo(cx - 10f * u, cy + 3.5f * u);
                path.close();
                c.drawPath(path, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.2f * u);
                paint.setStrokeCap(Paint.Cap.ROUND);
                if (mutedIcon) {
                    c.drawLine(cx + 5f * u, cy - 5f * u,
                            cx + 11f * u, cy + 5f * u, paint);
                    c.drawLine(cx + 11f * u, cy - 5f * u,
                            cx + 5f * u, cy + 5f * u, paint);
                } else {
                    path.reset();
                    path.moveTo(cx + 5f * u, cy - 5f * u);
                    path.cubicTo(cx + 8f * u, cy - 2f * u,
                            cx + 8f * u, cy + 2f * u,
                            cx + 5f * u, cy + 5f * u);
                    c.drawPath(path, paint);
                    path.reset();
                    path.moveTo(cx + 8.5f * u, cy - 8f * u);
                    path.cubicTo(cx + 12.5f * u, cy - 3f * u,
                            cx + 12.5f * u, cy + 3f * u,
                            cx + 8.5f * u, cy + 8f * u);
                    c.drawPath(path, paint);
                }
                paint.setStyle(Paint.Style.FILL);
            } else if (kind == 7) {
                // Buka pemutar: panah keluar kotak.
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.4f * u);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                path.reset();
                path.moveTo(cx + 3f * u, cy - 10f * u);
                path.lineTo(cx + 10f * u, cy - 10f * u);
                path.lineTo(cx + 10f * u, cy - 3f * u);
                c.drawPath(path, paint);
                c.drawLine(cx + 10f * u, cy - 10f * u,
                        cx - 1f * u, cy + 1f * u, paint);
                path.reset();
                path.moveTo(cx + 6f * u, cy + 4f * u);
                path.lineTo(cx + 6f * u, cy + 10f * u);
                path.lineTo(cx - 10f * u, cy + 10f * u);
                path.lineTo(cx - 10f * u, cy - 6f * u);
                path.lineTo(cx - 4f * u, cy - 6f * u);
                c.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            if (activeIcon && kind >= 3 && kind <= 5) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(host.mediaAccentColor());
                c.drawCircle(cx, getHeight() - host.dp(5),
                        host.dp(2), paint);
            }
        }

        private void arrowHead(Canvas c, float tipX, float tipY,
                float u) {
            path.reset();
            path.moveTo(tipX, tipY);
            path.lineTo(tipX - 6f * u, tipY - 3.5f * u);
            path.lineTo(tipX - 6f * u, tipY + 3.5f * u);
            path.close();
            c.drawPath(path, paint);
        }
    }

    /**
     * v1.98: terapkan/lepas frosted Monet. Hanya dipanggil
     * saat attach, toggle berubah, resume, restore; progres
     * tick tidak menyentuh latar, jadi tidak ada re-blur/
     * alokasi per frame. Mati = persis tampilan lama.
     */
    void refreshStyle() {
        if (root == null) return;
        FrostedMonet.Palette p = host.frostedPalette();
        if (p != null) {
            root.setBackground(host.glass(90, 20));
            root.setElevation(host.dp(2.5f));
            if (accessRow != null) accessRow.setTextColor(p.text);
            if (titleView != null) titleView.setTextColor(p.text);
            if (artistView != null) {
                artistView.setTextColor(p.subText);
            }
            if (seekPosView != null) {
                seekPosView.setTextColor(p.subText);
            }
            if (seekDurView != null) {
                seekDurView.setTextColor(p.subText);
            }
        } else {
            root.setBackground(host.glass(90, 20));
            root.setElevation(0f);
            if (accessRow != null) {
                accessRow.setTextColor(
                        Color.argb(220, 255, 255, 255));
            }
            if (titleView != null) {
                titleView.setTextColor(Color.WHITE);
            }
            if (artistView != null) {
                artistView.setTextColor(
                        Color.argb(190, 255, 255, 255));
            }
            if (seekPosView != null) {
                seekPosView.setTextColor(
                        Color.argb(200, 255, 255, 255));
            }
            if (seekDurView != null) {
                seekDurView.setTextColor(
                        Color.argb(200, 255, 255, 255));
            }
        }
        if (progressBar != null) progressBar.invalidate();
        if (seekBar != null) {
            try {
                seekBar.getProgressDrawable().setTint(
                        host.mediaAccentColor());
                seekBar.getThumb().setTint(
                        host.mediaAccentColor());
            } catch (Exception ignored) { }
        }
        if (prevBtn != null) prevBtn.invalidate();
        if (playBtn != null) playBtn.invalidate();
        if (nextBtn != null) nextBtn.invalidate();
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
        refreshStyle();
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
        // v1.91: getActiveSessions membuat objek baru tiap
        // panggilan; sesi sama dikenali dari token, bukan ==,
        // supaya expanded/shuffle/sampul tidak reset tiap resume.
        if (controller != null && next != null) {
            try {
                if (controller.getSessionToken() != null
                        && controller.getSessionToken().equals(
                                next.getSessionToken())) {
                    registerCallbackIfNeeded();
                    return;
                }
            } catch (Exception ignored) { }
        }
        if (controller == next) return;
        unregisterCallback();
        controller = next;
        expanded = false;
        shuffleMode = 0;
        repeatMode = 0;
        favoriteOn = false;
        if (extraRow != null) extraRow.setVisibility(View.GONE);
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
        refreshExtraSupport(state, meta);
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
        expanded = false;
        accessRow.setVisibility(View.VISIBLE);
        mediaRow.setVisibility(View.GONE);
        progressBar.setVisibility(View.GONE);
        if (extraRow != null) extraRow.setVisibility(View.GONE);
        root.setVisibility(View.VISIBLE);
    }

    private void showMedia() {
        accessRow.setVisibility(View.GONE);
        mediaRow.setVisibility(View.VISIBLE);
        // Satu bar saja: saat expand seek bar menggantikan
        // progress tipis, tidak tampil double.
        progressBar.setVisibility(
                durationMs > 0 && !expanded
                        ? View.VISIBLE : View.GONE);
        root.setVisibility(View.VISIBLE);
    }

    private void hideCard() {
        stopProgress();
        playing = false;
        expanded = false;
        if (extraRow != null) extraRow.setVisibility(View.GONE);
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


    // ---------- Ekspansi v1.86 ----------

    private void toggleExpanded() {
        if (controller == null || extraRow == null) return;
        expanded = !expanded;
        if (expandAnimator != null) expandAnimator.cancel();
        int width = extraRow.getWidth() > 0 ? extraRow.getWidth()
                : root.getWidth() - root.getPaddingLeft()
                        - root.getPaddingRight();
        extraRow.measure(
                View.MeasureSpec.makeMeasureSpec(
                        Math.max(1, width),
                        View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(
                        0, View.MeasureSpec.UNSPECIFIED));
        int targetH = extraRow.getMeasuredHeight();
        int startH = extraRow.getVisibility() == View.VISIBLE
                ? extraRow.getHeight() : 0;
        if (expanded) {
            refreshMuteIcon();
            progressBar.setVisibility(View.GONE);
            extraRow.setVisibility(View.VISIBLE);
            updateProgress();
        }
        extraRow.getLayoutParams().height = startH;
        extraRow.requestLayout();
        expandAnimator = ValueAnimator.ofInt(startH,
                expanded ? targetH : 0);
        expandAnimator.setDuration(260);
        expandAnimator.setInterpolator(DECELERATE);
        expandAnimator.addUpdateListener(anim -> {
            int h = (Integer) anim.getAnimatedValue();
            extraRow.getLayoutParams().height = h;
            extraRow.setAlpha(targetH == 0 ? 1f
                    : Math.min(1f, h / (float) targetH));
            extraRow.requestLayout();
        });
        expandAnimator.addListener(
                new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(
                    android.animation.Animator animation) {
                if (expanded) {
                    extraRow.getLayoutParams().height =
                            ViewGroup.LayoutParams.WRAP_CONTENT;
                    extraRow.setAlpha(1f);
                } else {
                    extraRow.setVisibility(View.GONE);
                    extraRow.getLayoutParams().height =
                            ViewGroup.LayoutParams.WRAP_CONTENT;
                    extraRow.setAlpha(1f);
                    progressBar.setVisibility(durationMs > 0
                            ? View.VISIBLE : View.GONE);
                }
                extraRow.requestLayout();
            }
        });
        expandAnimator.start();
    }

    /** Deteksi dukungan shuffle/repeat/favorit dari action bit
     *  compat + custom action sesi; tidak didukung = tombol
     *  redup nonaktif, jujur. */
    private void refreshExtraSupport(PlaybackState state,
            MediaMetadata meta) {
        long actions = state == null ? 0L : state.getActions();
        shuffleAction = repeatAction = favoriteAction = null;
        if (state != null) {
            try {
                for (PlaybackState.CustomAction ca
                        : state.getCustomActions()) {
                    if (ca == null) continue;
                    String id = ca.getAction() == null ? ""
                            : ca.getAction();
                    String name = ca.getName() == null ? ""
                            : ca.getName().toString();
                    if (shuffleAction == null
                            && isShuffleAction(id, name)) {
                        shuffleAction = ca;
                    } else if (repeatAction == null
                            && isRepeatAction(id, name)) {
                        repeatAction = ca;
                    } else if (favoriteAction == null
                            && isFavoriteAction(id, name)) {
                        favoriteAction = ca;
                    }
                }
            } catch (Exception ignored) { }
        }
        // Bit compat PlaybackStateCompat: shuffle 2097152,
        // repeat 262144 (framework tidak punya konstanta ini).
        shuffleSupported = shuffleAction != null
                || (actions & 2097152L) != 0
                || (actions & 524288L) != 0;
        repeatSupported = repeatAction != null
                || (actions & 262144L) != 0;
        boolean ratingSupported = (actions
                & PlaybackState.ACTION_SET_RATING) != 0;
        favoriteSupported = favoriteAction != null
                || ratingSupported;
        if (meta != null) {
            try {
                Rating r = meta.getRating(
                        MediaMetadata.METADATA_KEY_USER_RATING);
                if (r == null) {
                    r = meta.getRating(
                            MediaMetadata.METADATA_KEY_RATING);
                }
                if (r != null && r.isRated()) {
                    favoriteOn = r.hasHeart() || r.isThumbUp();
                }
            } catch (Exception ignored) { }
        }
        if (shuffleBtn != null) {
            setButtonEnabled(shuffleBtn, shuffleSupported);
            shuffleBtn.setActive(shuffleMode != 0);
            setButtonEnabled(repeatBtn, repeatSupported);
            repeatBtn.setActive(repeatMode != 0);
            repeatBtn.setBadgeOne(repeatMode == 1);
            setButtonEnabled(favoriteBtn, favoriteSupported);
            favoriteBtn.setActive(favoriteOn);
            boolean seekOk = durationMs > 0 && (actions
                    & PlaybackState.ACTION_SEEK_TO) != 0;
            seekBar.setEnabled(seekOk);
            seekBar.setAlpha(seekOk ? 1f : 0.35f);
            seekDurView.setText(formatTime(durationMs));
            refreshMuteIcon();
        }
    }

    private void toggleShuffle() {
        if (controller == null || !shuffleSupported) return;
        shuffleMode = nextShuffleMode(shuffleMode);
        try {
            if (shuffleAction != null) {
                controller.getTransportControls()
                        .sendCustomAction(shuffleAction, null);
            } else {
                Bundle b = new Bundle();
                b.putInt("android.support.v4.media.session.action"
                        + ".ARGUMENT_SHUFFLE_MODE", shuffleMode);
                controller.getTransportControls().sendCustomAction(
                        "android.support.v4.media.session.action"
                                + ".SET_SHUFFLE_MODE", b);
            }
        } catch (Exception ignored) { }
        shuffleBtn.setActive(shuffleMode != 0);
        shuffleBtn.setContentDescription(shuffleMode != 0
                ? "Shuffle aktif" : "Shuffle mati");
    }

    private void cycleRepeat() {
        if (controller == null || !repeatSupported) return;
        repeatMode = nextRepeatMode(repeatMode);
        try {
            if (repeatAction != null) {
                controller.getTransportControls()
                        .sendCustomAction(repeatAction, null);
            } else {
                Bundle b = new Bundle();
                b.putInt("android.support.v4.media.session.action"
                        + ".ARGUMENT_REPEAT_MODE", repeatMode);
                controller.getTransportControls().sendCustomAction(
                        "android.support.v4.media.session.action"
                                + ".SET_REPEAT_MODE", b);
            }
        } catch (Exception ignored) { }
        repeatBtn.setActive(repeatMode != 0);
        repeatBtn.setBadgeOne(repeatMode == 1);
        repeatBtn.setContentDescription(repeatMode == 2
                ? "Ulangi semua" : repeatMode == 1
                ? "Ulangi satu lagu" : "Ulangi mati");
    }

    private void toggleFavorite() {
        if (controller == null || !favoriteSupported) return;
        favoriteOn = !favoriteOn;
        try {
            if (favoriteAction != null) {
                controller.getTransportControls()
                        .sendCustomAction(favoriteAction, null);
            } else {
                int type = controller.getRatingType();
                Rating r = type == Rating.RATING_THUMB_UP_DOWN
                        ? Rating.newThumbRating(favoriteOn)
                        : Rating.newHeartRating(favoriteOn);
                controller.getTransportControls().setRating(r);
            }
        } catch (Exception ignored) { }
        favoriteBtn.setActive(favoriteOn);
        favoriteBtn.setContentDescription(favoriteOn
                ? "Favorit aktif" : "Favorit");
    }

    private AudioManager audioManager() {
        try {
            return (AudioManager) host.activity()
                    .getSystemService(Context.AUDIO_SERVICE);
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isMutedNow() {
        AudioManager am = audioManager();
        if (am == null) return false;
        try {
            return am.isStreamMute(AudioManager.STREAM_MUSIC)
                    || am.getStreamVolume(
                            AudioManager.STREAM_MUSIC) == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private void refreshMuteIcon() {
        if (muteBtn == null) return;
        boolean muted = isMutedNow();
        muteBtn.setMuted(muted);
        muteBtn.setActive(muted);
        muteBtn.setContentDescription(muted
                ? "Nyalakan suara" : "Bisukan suara");
    }

    private void toggleMute() {
        AudioManager am = audioManager();
        if (am == null) return;
        try {
            if (am.isStreamMute(AudioManager.STREAM_MUSIC)) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_UNMUTE, 0);
            } else if (am.getStreamVolume(
                    AudioManager.STREAM_MUSIC) == 0) {
                int max = am.getStreamMaxVolume(
                        AudioManager.STREAM_MUSIC);
                am.setStreamVolume(AudioManager.STREAM_MUSIC,
                        Math.max(1, max / 4), 0);
            } else {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_MUTE, 0);
            }
        } catch (Exception ignored) { }
        refreshMuteIcon();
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
        if (progressBar == null) return;
        long pos = currentPositionMs(basePositionMs, playbackSpeed,
                SystemClock.elapsedRealtime() - baseElapsedMs, playing);
        float frac = progressFraction(pos, durationMs);
        progressBar.setFraction(frac);
        if (expanded && seekBar != null && !seekDragging) {
            seekBar.setProgress(Math.round(frac * 1000f));
            // v3.7: ticker 500ms tidak lagi format+setText
            // dua kali untuk detik yang sama.
            long posSec = Math.max(0L, pos) / 1000L;
            if (posSec != lastProgressSecond) {
                lastProgressSecond = posSec;
                seekPosView.setText(formatTime(Math.max(0L, pos)));
            }
            long durSec = durationMs / 1000L;
            if (durSec != lastDurationSecond) {
                lastDurationSecond = durSec;
                seekDurView.setText(formatTime(durationMs));
            }
        }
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

    static int nextShuffleMode(int mode) {
        return mode == 0 ? 1 : 0;
    }

    /** Siklus repeat: mati -> semua -> satu lagu -> mati. */
    static int nextRepeatMode(int mode) {
        if (mode == 0) return 2;
        if (mode == 2) return 1;
        return 0;
    }

    static long seekPositionMs(int progress1000, long durationMs) {
        if (durationMs <= 0) return 0L;
        int p = Math.max(0, Math.min(1000, progress1000));
        return durationMs * p / 1000L;
    }

    static String formatTime(long ms) {
        if (ms <= 0) return "0:00";
        long totalSec = ms / 1000L;
        long h = totalSec / 3600L;
        long m = (totalSec % 3600L) / 60L;
        long sec = totalSec % 60L;
        if (h > 0) {
            return h + ":" + (m < 10 ? "0" : "") + m + ":"
                    + (sec < 10 ? "0" : "") + sec;
        }
        return m + ":" + (sec < 10 ? "0" : "") + sec;
    }

    private static boolean containsAny(String hay, String... needles) {
        String h = hay == null ? "" : hay.toLowerCase();
        for (String n : needles) if (h.contains(n)) return true;
        return false;
    }

    static boolean isShuffleAction(String id, String name) {
        return containsAny(id, "shuffle")
                || containsAny(name, "shuffle", "acak");
    }

    static boolean isRepeatAction(String id, String name) {
        return containsAny(id, "repeat")
                || containsAny(name, "repeat", "ulangi");
    }

    static boolean isFavoriteAction(String id, String name) {
        return containsAny(id, "favorite", "favourite", "like",
                "heart", "rating")
                || containsAny(name, "favorite", "favourite",
                        "like", "suka", "favorit");
    }
}
