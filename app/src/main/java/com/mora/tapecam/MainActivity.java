package com.mora.tapecam;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Mora TapeCam - retro VHS camcorder camera.
 * Preview overlay imitates a tape camcorder (REC, timestamp, tape counter,
 * scanlines, noise). Photos are post-processed with a tape filter and a
 * burned-in timestamp. Video is recorded clean to a temp file, then
 * transcoded (TapeTranscoder) so the tape effect, REC, counter and
 * timestamp are burned into the saved file; on transcode failure the
 * clean original is saved instead so a recording is never lost.
 */
public class MainActivity extends Activity {
    private static final String TAG = "MoraTapeCam";
    private static final int REQ_PERMS = 7;

    private static final String[] FILTERS = {
            "VHS 1984", "Hi8", "Betacam", "Mono CRT", "Sepia Tape", "Clean"
    };

    private TextureView preview;
    private OverlayView overlay;
    private TextView filterLabel;
    private Button recButton;

    private HandlerThread camThread;
    private Handler camHandler;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private CaptureRequest.Builder previewBuilder;
    private ImageReader imageReader;
    private Size previewSize = new Size(1280, 720);
    private Size photoSize = new Size(1920, 1080);
    private Size videoSize = new Size(1920, 1080);
    private String cameraId;
    private boolean frontCamera = false;
    private boolean torchOn = false;
    private boolean hasFlash = false;
    private float maxZoom = 1f;
    private float zoom = 1f;
    private int sensorOrientation = 90;

    private int filterIndex = 0;
    private boolean showTimestamp = true;

    private MediaRecorder recorder;
    private boolean recording = false;
    private boolean processing = false;
    private long recordStartMs = 0;
    private File tempVideoFile;
    private String videoName;
    private int lockedFilter = 0;
    private boolean lockedTimestamp = true;
    private long recordStartWallMs = 0;
    private Runnable pendingRecordStart;
    private TextView statusLabel;

    private final Handler ui = new Handler();
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (overlay != null) overlay.invalidate();
            ui.postDelayed(this, 250);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, REQ_PERMS);
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private Button tapeButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(13);
        b.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        b.setBackgroundColor(0x66000000);
        b.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(48));
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        b.setLayoutParams(lp);
        return b;
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        preview = new TextureView(this);
        root.addView(preview, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        overlay = new OverlayView(this);
        root.addView(overlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        statusLabel = new TextView(this);
        statusLabel.setTextColor(0xFFFFD24A);
        statusLabel.setTextSize(17);
        statusLabel.setTypeface(android.graphics.Typeface.MONOSPACE,
                android.graphics.Typeface.BOLD);
        statusLabel.setBackgroundColor(0xAA000000);
        statusLabel.setPadding(dp(16), dp(12), dp(16), dp(12));
        statusLabel.setVisibility(View.GONE);
        FrameLayout.LayoutParams statusLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        statusLp.gravity = Gravity.CENTER;
        root.addView(statusLabel, statusLp);

        // Top row: filter name + timestamp toggle
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        filterLabel = new TextView(this);
        filterLabel.setText(FILTERS[filterIndex]);
        filterLabel.setTextColor(0xFFFFD24A);
        filterLabel.setTextSize(15);
        filterLabel.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        filterLabel.setPadding(dp(12), dp(8), dp(12), dp(8));
        filterLabel.setBackgroundColor(0x66000000);
        filterLabel.setOnClickListener(v -> cycleFilter());
        top.addView(filterLabel);
        Button tsBtn = tapeButton("DATE");
        tsBtn.setOnClickListener(v -> {
            if (recording || processing) { toast("DATE terkunci saat REC"); return; }
            showTimestamp = !showTimestamp;
            toast(showTimestamp ? "Timestamp ON" : "Timestamp OFF");
        });
        top.addView(tsBtn);
        Button trackBtn = tapeButton("TRACKING");
        trackBtn.setOnClickListener(v -> overlay.triggerGlitch());
        top.addView(trackBtn);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        topLp.topMargin = dp(52);
        root.addView(top, topLp);

        // Bottom controls
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        bottom.setPadding(dp(8), dp(6), dp(8), dp(14));
        bottom.setBackgroundColor(0x55000000);

        LinearLayout row1 = new LinearLayout(this);
        row1.setGravity(Gravity.CENTER);
        Button wBtn = tapeButton("W -");
        wBtn.setOnClickListener(v -> setZoom(zoom / 1.4f));
        Button tBtn = tapeButton("T +");
        tBtn.setOnClickListener(v -> setZoom(zoom * 1.4f));
        Button flipBtn = tapeButton("FLIP");
        flipBtn.setOnClickListener(v -> flipCamera());
        Button torchBtn = tapeButton("LIGHT");
        torchBtn.setOnClickListener(v -> toggleTorch());
        row1.addView(wBtn); row1.addView(tBtn); row1.addView(flipBtn); row1.addView(torchBtn);
        bottom.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setGravity(Gravity.CENTER);
        Button photoBtn = tapeButton("PHOTO");
        photoBtn.setOnClickListener(v -> takePhoto());
        recButton = tapeButton("● REC");
        recButton.setTextColor(0xFFFF4444);
        recButton.setTextSize(17);
        recButton.setOnClickListener(v -> toggleRecording());
        Button filterBtn = tapeButton("FILTER");
        filterBtn.setOnClickListener(v -> cycleFilter());
        row2.addView(photoBtn); row2.addView(recButton); row2.addView(filterBtn);
        bottom.addView(row2);

        FrameLayout.LayoutParams botLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        botLp.gravity = Gravity.BOTTOM;
        root.addView(bottom, botLp);

        setContentView(root);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void cycleFilter() {
        if (recording || processing) { toast("Filter terkunci saat REC"); return; }
        filterIndex = (filterIndex + 1) % FILTERS.length;
        filterLabel.setText(FILTERS[filterIndex]);
        overlay.invalidate();
    }

    // ---------- lifecycle ----------

    @Override
    protected void onResume() {
        super.onResume();
        camThread = new HandlerThread("tapecam");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());
        ui.post(ticker);
        if (preview.isAvailable()) {
            openCamera();
        } else {
            preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { openCamera(); }
                @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {}
                @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { return true; }
                @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}
            });
        }
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(ticker);
        if (recording) stopRecording();
        closeCamera();
        if (camThread != null) {
            camThread.quitSafely();
            try { camThread.join(500); } catch (InterruptedException ignored) {}
            camThread = null;
        }
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_PERMS && results.length > 0
                && results[0] == PackageManager.PERMISSION_GRANTED && preview.isAvailable()) {
            openCamera();
        }
    }

    // ---------- camera ----------

    private void openCamera() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        try {
            String chosen = null;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics cc = cm.getCameraCharacteristics(id);
                Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
                int want = frontCamera ? CameraCharacteristics.LENS_FACING_FRONT
                        : CameraCharacteristics.LENS_FACING_BACK;
                if (facing != null && facing == want) { chosen = id; break; }
                if (chosen == null) chosen = id;
            }
            if (chosen == null) { toast("Kamera tidak ditemukan"); return; }
            cameraId = chosen;
            CameraCharacteristics cc = cm.getCameraCharacteristics(cameraId);
            Boolean flash = cc.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            hasFlash = flash != null && flash;
            Integer so = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOrientation = so == null ? 90 : so;
            Float mz = cc.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
            maxZoom = mz == null ? 1f : Math.min(mz, 8f);
            zoom = 1f;

            StreamConfigurationMap map = cc.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map != null) {
                previewSize = chooseSize(map.getOutputSizes(SurfaceTexture.class), 1920, 1080);
                photoSize = chooseSize(map.getOutputSizes(ImageFormat.JPEG), 4000, 3000);
                videoSize = chooseSize(map.getOutputSizes(MediaRecorder.class), 1280, 720);
            }
            if (imageReader != null) imageReader.close();
            imageReader = ImageReader.newInstance(photoSize.getWidth(), photoSize.getHeight(),
                    ImageFormat.JPEG, 2);
            imageReader.setOnImageAvailableListener(reader -> {
                Image img = reader.acquireLatestImage();
                if (img == null) return;
                try {
                    ByteBuffer buf = img.getPlanes()[0].getBuffer();
                    byte[] bytes = new byte[buf.remaining()];
                    buf.get(bytes);
                    processAndSavePhoto(bytes);
                } finally {
                    img.close();
                }
            }, camHandler);

            cm.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice cam) {
                    camera = cam;
                    startPreview(null);
                }
                @Override public void onDisconnected(CameraDevice cam) { cam.close(); camera = null; }
                @Override public void onError(CameraDevice cam, int err) {
                    cam.close(); camera = null;
                    runOnUiThread(() -> toast("Kamera error " + err));
                }
            }, camHandler);
        } catch (CameraAccessException | SecurityException e) {
            Log.e(TAG, "openCamera", e);
            toast("Gagal membuka kamera");
        }
    }

    private Size chooseSize(Size[] sizes, int maxW, int maxH) {
        if (sizes == null || sizes.length == 0) return new Size(1280, 720);
        List<Size> ok = new ArrayList<>();
        for (Size s : sizes) {
            if (s.getWidth() <= maxW && s.getHeight() <= maxH) ok.add(s);
        }
        if (ok.isEmpty()) ok.addAll(Arrays.asList(sizes));
        // Prefer 16:9-ish, largest area.
        return Collections.max(ok, Comparator.comparingLong(s -> {
            double ratio = (double) s.getWidth() / s.getHeight();
            long area = (long) s.getWidth() * s.getHeight();
            return Math.abs(ratio - 16.0 / 9.0) < 0.25 ? area * 2 : area;
        }));
    }

    private Rect zoomRect() {
        // Filled from characteristics crop region in applyZoom.
        return null;
    }

    private void applyZoomAndTorch(CaptureRequest.Builder b) {
        try {
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            CameraCharacteristics cc = cm.getCameraCharacteristics(cameraId);
            Rect active = cc.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            if (active != null && zoom > 1f) {
                float ratio = 1f / zoom;
                int w = (int) (active.width() * ratio);
                int h = (int) (active.height() * ratio);
                int x = active.left + (active.width() - w) / 2;
                int y = active.top + (active.height() - h) / 2;
                b.set(CaptureRequest.SCALER_CROP_REGION, new Rect(x, y, x + w, y + h));
            } else if (active != null) {
                b.set(CaptureRequest.SCALER_CROP_REGION, active);
            }
        } catch (Exception ignored) {}
        if (hasFlash) {
            b.set(CaptureRequest.FLASH_MODE,
                    torchOn ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
        }
    }

    private void setZoom(float z) {
        zoom = Math.max(1f, Math.min(maxZoom, z));
        if (session != null && previewBuilder != null && camera != null) {
            applyZoomAndTorch(previewBuilder);
            try { session.setRepeatingRequest(previewBuilder.build(), null, camHandler); }
            catch (CameraAccessException ignored) {}
        }
        overlay.invalidate();
    }

    private void toggleTorch() {
        if (!hasFlash) { toast("Tidak ada flash"); return; }
        torchOn = !torchOn;
        setZoom(zoom);
    }

    private void flipCamera() {
        if (recording || processing) { toast("Stop rekaman dulu"); return; }
        frontCamera = !frontCamera;
        torchOn = false;
        closeCamera();
        openCamera();
    }

    private void startPreview(Surface extraSurface) {
        if (camera == null || !preview.isAvailable()) return;
        SurfaceTexture st = preview.getSurfaceTexture();
        if (st == null) return;
        st.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
        Surface previewSurface = new Surface(st);
        try {
            int template = extraSurface != null
                    ? CameraDevice.TEMPLATE_RECORD : CameraDevice.TEMPLATE_PREVIEW;
            previewBuilder = camera.createCaptureRequest(template);
            previewBuilder.addTarget(previewSurface);
            List<Surface> surfaces = new ArrayList<>();
            surfaces.add(previewSurface);
            surfaces.add(imageReader.getSurface());
            if (extraSurface != null) {
                previewBuilder.addTarget(extraSurface);
                surfaces.add(extraSurface);
            }
            applyZoomAndTorch(previewBuilder);
            previewBuilder.set(CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
            camera.createCaptureSession(surfaces, new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    session = s;
                    try {
                        s.setRepeatingRequest(previewBuilder.build(), null, camHandler);
                    } catch (CameraAccessException e) {
                        Log.e(TAG, "repeating", e);
                    }
                    if (pendingRecordStart != null) {
                        Runnable r = pendingRecordStart;
                        pendingRecordStart = null;
                        camHandler.post(r);
                    }
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) {
                    runOnUiThread(() -> toast("Sesi kamera gagal"));
                }
            }, camHandler);
        } catch (CameraAccessException e) {
            Log.e(TAG, "startPreview", e);
        }
    }

    private void closeCamera() {
        if (session != null) { session.close(); session = null; }
        if (camera != null) { camera.close(); camera = null; }
        if (imageReader != null) { imageReader.close(); imageReader = null; }
    }

    // ---------- photo ----------

    private void takePhoto() {
        if (camera == null || session == null) { toast("Kamera belum siap"); return; }
        try {
            CaptureRequest.Builder b = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            b.addTarget(imageReader.getSurface());
            applyZoomAndTorch(b);
            b.set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation());
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            session.capture(b.build(), new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureCompleted(CameraCaptureSession s,
                        CaptureRequest r, TotalCaptureResult result) {
                    // Image arrives via ImageReader.
                }
            }, camHandler);
        } catch (CameraAccessException e) {
            Log.e(TAG, "takePhoto", e);
            toast("Gagal memotret");
        }
    }

    private int jpegOrientation() {
        int rotation = getWindowManager().getDefaultDisplay().getRotation();
        int degrees = 0;
        if (rotation == Surface.ROTATION_90) degrees = 90;
        else if (rotation == Surface.ROTATION_180) degrees = 180;
        else if (rotation == Surface.ROTATION_270) degrees = 270;
        if (frontCamera) {
            return (sensorOrientation + degrees) % 360;
        }
        return (sensorOrientation - degrees + 360) % 360;
    }

    private void processAndSavePhoto(byte[] jpeg) {
        new Thread(() -> {
            try {
                Bitmap src = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
                if (src == null) return;
                // Downscale to tape-ish resolution, max width 1600.
                float scale = Math.min(1f, 1600f / src.getWidth());
                int w = Math.round(src.getWidth() * scale);
                int h = Math.round(src.getHeight() * scale);
                Bitmap scaled = Bitmap.createScaledBitmap(src, w, h, true);
                if (scaled != src) src.recycle();
                Bitmap out = applyTapeFilter(scaled);
                if (showTimestamp) drawTimestamp(out);
                saveBitmap(out);
                runOnUiThread(() -> toast("Foto tersimpan: Pictures/MoraTapeCam"));
            } catch (Exception e) {
                Log.e(TAG, "photo", e);
                runOnUiThread(() -> toast("Gagal menyimpan foto"));
            }
        }).start();
    }

    private Bitmap applyTapeFilter(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        ColorMatrix cm = new ColorMatrix();
        switch (filterIndex) {
            case 0: // VHS 1984: warm, saturated, lifted blacks
                cm.setSaturation(1.25f);
                cm.postConcat(new ColorMatrix(new float[]{
                        1.08f, 0, 0, 0, 12,
                        0, 1.0f, 0, 0, 6,
                        0, 0, 0.88f, 0, 0,
                        0, 0, 0, 1, 0}));
                break;
            case 1: // Hi8: cooler, softer
                cm.setSaturation(1.05f);
                cm.postConcat(new ColorMatrix(new float[]{
                        0.96f, 0, 0, 0, 8,
                        0, 1.0f, 0, 0, 8,
                        0, 0, 1.10f, 0, 10,
                        0, 0, 0, 1, 0}));
                break;
            case 2: // Betacam: contrasty broadcast
                cm.setSaturation(1.15f);
                cm.postConcat(new ColorMatrix(new float[]{
                        1.12f, 0, 0, 0, -12,
                        0, 1.12f, 0, 0, -12,
                        0, 0, 1.12f, 0, -12,
                        0, 0, 0, 1, 0}));
                break;
            case 3: // Mono CRT
                cm.setSaturation(0f);
                cm.postConcat(new ColorMatrix(new float[]{
                        1.1f, 0, 0, 0, 4,
                        0, 1.1f, 0, 0, 4,
                        0, 0, 1.1f, 0, 4,
                        0, 0, 0, 1, 0}));
                break;
            case 4: // Sepia Tape
                cm.set(new float[]{
                        0.393f, 0.769f, 0.189f, 0, 10,
                        0.349f, 0.686f, 0.168f, 0, 6,
                        0.272f, 0.534f, 0.131f, 0, 0,
                        0, 0, 0, 1, 0});
                break;
            default: // Clean
                break;
        }
        paint.setColorFilter(new ColorMatrixColorFilter(cm));

        if (filterIndex == 5) {
            canvas.drawBitmap(src, 0, 0, paint);
            return out;
        }
        // Chromatic shift: draw red-ish and blue-ish copies offset horizontally.
        int shift = Math.max(2, w / 320);
        Paint ghost = new Paint(paint);
        ghost.setAlpha(90);
        canvas.drawBitmap(src, -shift, 0, ghost);
        canvas.drawBitmap(src, shift, 0, ghost);
        paint.setAlpha(235);
        canvas.drawBitmap(src, 0, 0, paint);

        // Scanlines
        Paint line = new Paint();
        line.setColor(0x2A000000);
        int step = Math.max(3, h / 240);
        for (int y = 0; y < h; y += step) {
            canvas.drawRect(0, y, w, y + 1, line);
        }
        // Grain
        Random rnd = new Random();
        Paint grain = new Paint();
        int dots = w * h / 900;
        for (int i = 0; i < dots; i++) {
            int g = rnd.nextInt(255);
            grain.setColor(Color.argb(38, g, g, g));
            float x = rnd.nextFloat() * w;
            float y = rnd.nextFloat() * h;
            canvas.drawRect(x, y, x + 2, y + 2, grain);
        }
        // Vignette
        Paint vig = new Paint();
        android.graphics.RadialGradient grad = new android.graphics.RadialGradient(
                w / 2f, h / 2f, Math.max(w, h) * 0.72f,
                0x00000000, 0x66000000, android.graphics.Shader.TileMode.CLAMP);
        vig.setShader(grad);
        canvas.drawRect(0, 0, w, h, vig);
        return out;
    }

    private void drawTimestamp(Bitmap bmp) {
        Canvas canvas = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(android.graphics.Typeface.MONOSPACE);
        p.setTextSize(Math.max(22f, bmp.getWidth() / 26f));
        p.setShadowLayer(3f, 2f, 2f, Color.BLACK);
        String date = new SimpleDateFormat("MMM dd yyyy", Locale.US)
                .format(new Date()).toUpperCase(Locale.US);
        String time = new SimpleDateFormat("a hh:mm", Locale.US).format(new Date());
        p.setColor(0xFFFFC94A);
        float x = bmp.getWidth() * 0.05f;
        float y = bmp.getHeight() * 0.93f;
        canvas.drawText(time, x, y, p);
        canvas.drawText(date, x, y - p.getTextSize() * 1.25f, p);
        p.setColor(Color.WHITE);
        canvas.drawText("PLAY ▶", x, bmp.getHeight() * 0.08f, p);
    }

    private void saveBitmap(Bitmap bmp) throws IOException {
        String name = "TAPE_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date()) + ".jpg";
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH,
                Environment.DIRECTORY_PICTURES + "/MoraTapeCam");
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = getContentResolver().insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("MediaStore insert failed");
        try (OutputStream os = getContentResolver().openOutputStream(uri)) {
            if (os == null) throw new IOException("openOutputStream null");
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, os);
        }
        values.clear();
        values.put(MediaStore.Images.Media.IS_PENDING, 0);
        getContentResolver().update(uri, values, null, null);
    }

    // ---------- video ----------

    private void toggleRecording() {
        if (processing) { toast("Memproses tape, tunggu sebentar"); return; }
        if (recording) stopRecording();
        else startRecording();
    }

    private void startRecording() {
        if (camera == null) { toast("Kamera belum siap"); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            toast("Izin mikrofon dibutuhkan");
            return;
        }
        try {
            lockedFilter = filterIndex;
            lockedTimestamp = showTimestamp;
            videoName = "TAPE_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                    .format(new Date()) + ".mp4";
            tempVideoFile = new File(getCacheDir(), "tapecam_raw.mp4");
            if (tempVideoFile.exists()) tempVideoFile.delete();

            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setOutputFile(tempVideoFile.getAbsolutePath());
            recorder.setVideoEncodingBitRate(8_000_000);
            recorder.setVideoFrameRate(30);
            recorder.setVideoSize(videoSize.getWidth(), videoSize.getHeight());
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioEncodingBitRate(128_000);
            recorder.setAudioSamplingRate(44100);
            recorder.setOrientationHint(jpegOrientation());
            recorder.prepare();
            Surface recSurface = recorder.getSurface();
            if (session != null) { session.close(); session = null; }
            // Start only once the record session is actually configured
            // (v1.0 used a fixed 350 ms delay, which could start the
            // recorder before the session was ready).
            pendingRecordStart = () -> {
                try {
                    recorder.start();
                    recording = true;
                    recordStartMs = SystemClock.elapsedRealtime();
                    recordStartWallMs = System.currentTimeMillis();
                    runOnUiThread(() -> {
                        recButton.setText("■ STOP");
                        overlay.triggerGlitch();
                    });
                } catch (Exception e) {
                    Log.e(TAG, "recorder.start", e);
                    runOnUiThread(() -> toast("Gagal merekam"));
                    cleanupRecorder();
                    if (tempVideoFile != null) tempVideoFile.delete();
                    startPreview(null);
                }
            };
            startPreview(recSurface);
        } catch (Exception e) {
            Log.e(TAG, "startRecording", e);
            toast("Gagal merekam: " + e.getMessage());
            pendingRecordStart = null;
            cleanupRecorder();
        }
    }

    private void stopRecording() {
        if (!recording || recorder == null) return;
        recording = false;
        boolean ok = true;
        try {
            recorder.stop();
        } catch (Exception e) {
            ok = false;
            Log.e(TAG, "recorder.stop", e);
        }
        cleanupRecorder();
        recButton.setText("● REC");
        if (session != null) { session.close(); session = null; }
        startPreview(null);
        overlay.triggerGlitch();
        if (!ok || tempVideoFile == null || !tempVideoFile.exists()
                || tempVideoFile.length() == 0) {
            if (tempVideoFile != null) tempVideoFile.delete();
            toast("Rekaman terlalu pendek");
            return;
        }
        processVideo();
    }

    private void cleanupRecorder() {
        if (recorder != null) {
            try { recorder.reset(); } catch (Exception ignored) {}
            recorder.release();
            recorder = null;
        }
    }

    /** Burn the tape effect into the recording, or publish it directly. */
    private void processVideo() {
        final File raw = tempVideoFile;
        final String name = videoName;
        final int filter = lockedFilter;
        final boolean ts = lockedTimestamp;
        final long startWall = recordStartWallMs;
        if (filter == 5 && !ts) {
            // Clean + DATE off: nothing to burn, save as recorded.
            new Thread(() -> {
                boolean saved = publishVideo(raw, name);
                raw.delete();
                runOnUiThread(() -> toast(saved
                        ? "Video tersimpan: Movies/MoraTapeCam"
                        : "Gagal menyimpan video"));
            }).start();
            return;
        }
        processing = true;
        statusLabel.setText("Memproses tape...");
        statusLabel.setVisibility(View.VISIBLE);
        recButton.setEnabled(false);
        new Thread(() -> {
            File out = new File(getCacheDir(), "tapecam_out.mp4");
            if (out.exists()) out.delete();
            boolean burned = false;
            try {
                new TapeTranscoder(raw, out, filter, ts, startWall).transcode();
                burned = out.exists() && out.length() > 0;
            } catch (Exception e) {
                Log.e(TAG, "transcode", e);
            }
            boolean saved;
            if (burned) {
                saved = publishVideo(out, name);
                if (!saved) saved = publishVideo(raw, name);
            } else {
                // Never lose the recording: fall back to the clean original.
                saved = publishVideo(raw, name);
            }
            raw.delete();
            out.delete();
            final boolean fBurned = burned, fSaved = saved;
            runOnUiThread(() -> {
                processing = false;
                statusLabel.setVisibility(View.GONE);
                recButton.setEnabled(true);
                if (!fSaved) toast("Gagal menyimpan video");
                else if (fBurned) toast("Video tape tersimpan: Movies/MoraTapeCam");
                else toast("Proses tape gagal, video asli tersimpan");
                if (overlay != null) overlay.invalidate();
            });
        }).start();
    }

    private boolean publishVideo(File src, String name) {
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Video.Media.DISPLAY_NAME, name);
            values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            values.put(MediaStore.Video.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_MOVIES + "/MoraTapeCam");
            values.put(MediaStore.Video.Media.IS_PENDING, 1);
            Uri uri = getContentResolver().insert(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) return false;
            try (java.io.InputStream in = new java.io.FileInputStream(src);
                 OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null) return false;
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
            values.clear();
            values.put(MediaStore.Video.Media.IS_PENDING, 0);
            getContentResolver().update(uri, values, null, null);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "publishVideo", e);
            return false;
        }
    }

    // ---------- overlay ----------

    private class OverlayView extends View {
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint line = new Paint();
        private final Random rnd = new Random();
        private long glitchUntil = 0;

        OverlayView(Context c) {
            super(c);
            setClickable(false);
            text.setTypeface(android.graphics.Typeface.MONOSPACE);
            text.setShadowLayer(3f, 2f, 2f, Color.BLACK);
        }

        void triggerGlitch() {
            glitchUntil = SystemClock.elapsedRealtime() + 450;
            invalidate();
        }

        private int batteryPct() {
            IntentFilter f = new IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED);
            android.content.Intent i = registerReceiver(null, f);
            if (i == null) return -1;
            int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            return scale > 0 ? level * 100 / scale : -1;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            long now = SystemClock.elapsedRealtime();
            boolean glitch = now < glitchUntil;

            // Filter tint
            int tint = 0;
            switch (filterIndex) {
                case 0: tint = 0x14FF9A3C; break;
                case 1: tint = 0x123C7BFF; break;
                case 2: tint = 0x0AFFFFFF; break;
                case 3: tint = 0x33000000; break;
                case 4: tint = 0x22B07A2A; break;
                default: tint = 0; break;
            }
            if (tint != 0) canvas.drawColor(tint);

            // Scanlines
            if (filterIndex != 5) {
                line.setColor(0x1E000000);
                line.setStrokeWidth(1f);
                for (int y = 0; y < h; y += 4) canvas.drawLine(0, y, w, y, line);
                // Noise specks
                line.setColor(0x30FFFFFF);
                for (int i = 0; i < 90; i++) {
                    float x = rnd.nextFloat() * w;
                    float y = rnd.nextFloat() * h;
                    canvas.drawRect(x, y, x + 2, y + 1, line);
                }
            }

            // Tracking glitch band
            if (glitch) {
                float gy = rnd.nextFloat() * h;
                line.setColor(0x55FFFFFF);
                canvas.drawRect(0, gy, w, gy + dp(26), line);
                line.setColor(0x66000000);
                canvas.drawRect(0, gy + dp(26), w, gy + dp(34), line);
                postInvalidateDelayed(60);
            }

            float ts = Math.max(dp(16), w / 20f);
            text.setTextSize(ts);
            float pad = dp(18);
            float top = dp(44);

            // PLAY / REC top-left
            if (recording) {
                boolean blink = (now / 500) % 2 == 0;
                if (blink) {
                    text.setColor(0xFFFF3B30);
                    canvas.drawCircle(pad + ts * 0.35f, top - ts * 0.35f, ts * 0.32f, text);
                }
                text.setColor(Color.WHITE);
                canvas.drawText("REC", pad + ts * 0.9f, top, text);
            } else {
                text.setColor(Color.WHITE);
                canvas.drawText("PLAY ▶", pad, top, text);
            }

            // SP + tape counter top-right
            long elapsed = recording ? (now - recordStartMs) / 1000 : 0;
            String counter = String.format(Locale.US, "SP %d:%02d:%02d",
                    elapsed / 3600, (elapsed % 3600) / 60, elapsed % 60);
            text.setColor(Color.WHITE);
            float cw = text.measureText(counter);
            canvas.drawText(counter, w - pad - cw, top, text);

            // Battery
            int pct = batteryPct();
            if (pct >= 0) {
                String bat = "▭ " + pct + "%";
                float bw = text.measureText(bat);
                text.setColor(pct <= 15 ? 0xFFFF3B30 : Color.WHITE);
                canvas.drawText(bat, w - pad - bw, top + ts * 1.5f, text);
            }

            // Zoom indicator
            if (zoom > 1.01f) {
                text.setColor(0xFFFFD24A);
                String z = String.format(Locale.US, "ZOOM %.1fx", zoom);
                canvas.drawText(z, pad, top + ts * 1.5f, text);
            }

            // Timestamp bottom-left
            if (showTimestamp) {
                text.setColor(0xFFFFC94A);
                String date = new SimpleDateFormat("MMM dd yyyy", Locale.US)
                        .format(new Date()).toUpperCase(Locale.US);
                String time = new SimpleDateFormat("a hh:mm:ss", Locale.US).format(new Date());
                float y = h - dp(150);
                canvas.drawText(date, pad, y - ts * 1.3f, text);
                canvas.drawText(time, pad, y, text);
            }

            // Corner brackets (viewfinder)
            line.setColor(0xAAFFFFFF);
            line.setStrokeWidth(dp(2));
            int m = dp(14), len = dp(26), topY = dp(96), botY = h - dp(170);
            canvas.drawLine(m, topY, m + len, topY, line);
            canvas.drawLine(m, topY, m, topY + len, line);
            canvas.drawLine(w - m - len, topY, w - m, topY, line);
            canvas.drawLine(w - m, topY, w - m, topY + len, line);
            canvas.drawLine(m, botY, m + len, botY, line);
            canvas.drawLine(m, botY, m, botY - len, line);
            canvas.drawLine(w - m - len, botY, w - m, botY, line);
            canvas.drawLine(w - m, botY, w - m, botY - len, line);
        }
    }
}
