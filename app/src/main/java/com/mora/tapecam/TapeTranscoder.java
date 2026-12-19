package com.mora.tapecam;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.opengl.Matrix;
import android.util.Log;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import java.util.Queue;

/**
 * Post-process transcode: decode the clean recording, burn the tape effect
 * (color filter, scanlines, moving grain, chromatic shift, vignette,
 * occasional tracking glitch) plus REC / tape counter / timestamp into the
 * pixels with an OpenGL ES shader, re-encode H.264, and copy the AAC audio
 * track through untouched so A/V sync is preserved.
 *
 * Runs entirely on the caller's background thread. Throws on any failure;
 * the caller then falls back to publishing the original clean recording.
 */
final class TapeTranscoder {
    private static final String TAG = "MoraTapeCam";
    private static final int EGL_RECORDABLE_ANDROID = 0x3142;
    private static final long NO_PROGRESS_LIMIT_MS = 12_000;

    private final File input;
    private final File output;
    private final int filterIndex;
    private final boolean showTimestamp;
    private final long recordStartWallMs;

    TapeTranscoder(File input, File output, int filterIndex,
                   boolean showTimestamp, long recordStartWallMs) {
        this.input = input;
        this.output = output;
        this.filterIndex = filterIndex;
        this.showTimestamp = showTimestamp;
        this.recordStartWallMs = recordStartWallMs;
    }

    // ---------------- EGL ----------------

    private EGLDisplay eglDisplay = EGL14.EGL_NO_DISPLAY;
    private EGLContext eglContext = EGL14.EGL_NO_CONTEXT;
    private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;

    private void eglInit(Surface encoderSurface) {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) throw new RuntimeException("eglGetDisplay");
        int[] version = new int[2];
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
            throw new RuntimeException("eglInitialize");
        }
        int[] attribs = {
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] num = new int[1];
        if (!EGL14.eglChooseConfig(eglDisplay, attribs, 0, configs, 0, 1, num, 0)
                || num[0] == 0) {
            throw new RuntimeException("eglChooseConfig");
        }
        int[] ctxAttribs = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
        eglContext = EGL14.eglCreateContext(eglDisplay, configs[0],
                EGL14.EGL_NO_CONTEXT, ctxAttribs, 0);
        if (eglContext == EGL14.EGL_NO_CONTEXT) throw new RuntimeException("eglCreateContext");
        int[] surfAttribs = {EGL14.EGL_NONE};
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0],
                encoderSurface, surfAttribs, 0);
        if (eglSurface == EGL14.EGL_NO_SURFACE) throw new RuntimeException("eglCreateWindowSurface");
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            throw new RuntimeException("eglMakeCurrent");
        }
    }

    private void eglRelease() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface);
            if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext);
            EGL14.eglTerminate(eglDisplay);
        }
        eglDisplay = EGL14.EGL_NO_DISPLAY;
        eglContext = EGL14.EGL_NO_CONTEXT;
        eglSurface = EGL14.EGL_NO_SURFACE;
    }

    // ---------------- GL program ----------------

    private static final String VERT =
            "attribute vec4 aPos;\n" +
            "attribute vec2 aTex;\n" +
            "uniform mat4 uTexMatrix;\n" +
            "varying vec2 vTex;\n" +
            "varying vec2 vOut;\n" +
            "void main(){\n" +
            "  gl_Position = aPos;\n" +
            "  vTex = (uTexMatrix * vec4(aTex, 0.0, 1.0)).xy;\n" +
            "  vOut = aTex;\n" +
            "}\n";

    private static final String FRAG =
            "#extension GL_OES_EGL_image_external : require\n" +
            "precision mediump float;\n" +
            "uniform samplerExternalOES uVideo;\n" +
            "uniform sampler2D uOverlay;\n" +
            "uniform int uFilter;\n" +
            "uniform float uTime;\n" +
            "uniform vec2 uShift;\n" +
            "varying vec2 vTex;\n" +
            "varying vec2 vOut;\n" +
            "float hash(vec2 p){ return fract(sin(dot(p, vec2(127.1,311.7))) * 43758.5453); }\n" +
            "void main(){\n" +
            "  vec2 uv = vTex;\n" +
            // occasional tracking glitch band
            "  float slot = floor(uTime * 1.7);\n" +
            "  float gOn = step(0.90, hash(vec2(slot, 7.0)));\n" +
            "  float bandY = hash(vec2(slot, 13.0));\n" +
            "  float inBand = gOn * step(abs(vOut.y - bandY), 0.035);\n" +
            "  uv += uShift * (inBand * 9.0);\n" +
            "  vec3 col;\n" +
            "  if (uFilter == 5) {\n" +
            "    col = texture2D(uVideo, uv).rgb;\n" +
            "  } else {\n" +
            "    float r = texture2D(uVideo, uv + uShift).r;\n" +
            "    float g = texture2D(uVideo, uv).g;\n" +
            "    float b = texture2D(uVideo, uv - uShift).b;\n" +
            "    col = vec3(r, g, b);\n" +
            "  }\n" +
            "  float luma = dot(col, vec3(0.299, 0.587, 0.114));\n" +
            "  if (uFilter == 0) {          // VHS 1984: warm, saturated, lifted blacks\n" +
            "    col = mix(vec3(luma), col, 1.25) * vec3(1.08, 1.0, 0.88) + vec3(0.05, 0.025, 0.0);\n" +
            "  } else if (uFilter == 1) {   // Hi8: cooler, softer\n" +
            "    col = mix(vec3(luma), col, 1.05) * vec3(0.96, 1.0, 1.10) + vec3(0.03);\n" +
            "  } else if (uFilter == 2) {   // Betacam: contrasty broadcast\n" +
            "    col = mix(vec3(luma), col, 1.15);\n" +
            "    col = (col - 0.5) * 1.12 + 0.5 - 0.02;\n" +
            "  } else if (uFilter == 3) {   // Mono CRT\n" +
            "    col = vec3((luma - 0.5) * 1.10 + 0.5 + 0.015);\n" +
            "  } else if (uFilter == 4) {   // Sepia Tape\n" +
            "    col = vec3(dot(col, vec3(0.393,0.769,0.189)) + 0.04,\n" +
            "               dot(col, vec3(0.349,0.686,0.168)) + 0.025,\n" +
            "               dot(col, vec3(0.272,0.534,0.131)));\n" +
            "  }\n" +
            // burned overlay (REC / counter / timestamp)
            "  vec4 ov = texture2D(uOverlay, vec2(vOut.x, 1.0 - vOut.y));\n" +
            "  col = mix(col, ov.rgb, ov.a);\n" +
            "  if (uFilter != 5) {\n" +
            // scanlines
            "    float scanAmt = (uFilter == 2) ? 0.08 : 0.16;\n" +
            "    col *= 1.0 - scanAmt * step(0.5, fract(gl_FragCoord.y / 3.0));\n" +
            // moving grain
            "    float grainAmt = (uFilter == 2) ? 0.03 : 0.07;\n" +
            "    col += (hash(gl_FragCoord.xy + fract(uTime) * 371.0) - 0.5) * grainAmt;\n" +
            // tracking band noise
            "    col = mix(col, vec3(hash(gl_FragCoord.xy * 0.5 + uTime)), inBand * 0.55);\n" +
            // vignette
            "    float d = distance(vOut, vec2(0.5));\n" +
            "    col *= 1.0 - 0.42 * smoothstep(0.45, 0.85, d);\n" +
            "  }\n" +
            "  gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);\n" +
            "}\n";

    private int program;
    private int aPos, aTex, uTexMatrix, uVideo, uOverlay, uFilter, uTime, uShift;
    private int videoTex, overlayTex;
    private FloatBuffer quadPos, quadTex;

    private int compileShader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(s);
            GLES20.glDeleteShader(s);
            throw new RuntimeException("shader: " + log);
        }
        return s;
    }

    private void glInit() {
        program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, compileShader(GLES20.GL_VERTEX_SHADER, VERT));
        GLES20.glAttachShader(program, compileShader(GLES20.GL_FRAGMENT_SHADER, FRAG));
        GLES20.glLinkProgram(program);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("link: " + GLES20.glGetProgramInfoLog(program));
        aPos = GLES20.glGetAttribLocation(program, "aPos");
        aTex = GLES20.glGetAttribLocation(program, "aTex");
        uTexMatrix = GLES20.glGetUniformLocation(program, "uTexMatrix");
        uVideo = GLES20.glGetUniformLocation(program, "uVideo");
        uOverlay = GLES20.glGetUniformLocation(program, "uOverlay");
        uFilter = GLES20.glGetUniformLocation(program, "uFilter");
        uTime = GLES20.glGetUniformLocation(program, "uTime");
        uShift = GLES20.glGetUniformLocation(program, "uShift");

        int[] tex = new int[2];
        GLES20.glGenTextures(2, tex, 0);
        videoTex = tex[0];
        overlayTex = tex[1];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTex);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTex);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        float[] pos = {-1, -1, 1, -1, -1, 1, 1, 1};
        float[] tc = {0, 0, 1, 0, 0, 1, 1, 1};
        quadPos = ByteBuffer.allocateDirect(pos.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        quadPos.put(pos).position(0);
        quadTex = ByteBuffer.allocateDirect(tc.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        quadTex.put(tc).position(0);
    }

    // ---------------- overlay bitmap ----------------

    private int overlayBucket = -1;

    private void uploadOverlay(int outW, int outH, long elapsedUs) {
        int bucket = (int) (elapsedUs / 500_000L); // refresh 2x/sec (REC blink)
        if (bucket == overlayBucket) return;
        overlayBucket = bucket;
        int w = Math.max(2, outW / 2), h = Math.max(2, outH / 2);
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(android.graphics.Typeface.create(
                android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD));
        float ts = Math.max(18f, w / 18f);
        p.setTextSize(ts);
        p.setShadowLayer(3f, 2f, 2f, Color.BLACK);
        float pad = w * 0.05f;
        float top = h * 0.07f;
        long elapsedSec = elapsedUs / 1_000_000L;

        if (bucket % 2 == 0) {
            p.setColor(0xFFFF3B30);
            canvas.drawCircle(pad + ts * 0.35f, top - ts * 0.35f, ts * 0.32f, p);
        }
        p.setColor(Color.WHITE);
        canvas.drawText("REC", pad + ts * 0.9f, top, p);

        String counter = String.format(Locale.US, "SP %d:%02d:%02d",
                elapsedSec / 3600, (elapsedSec % 3600) / 60, elapsedSec % 60);
        canvas.drawText(counter, w - pad - p.measureText(counter), top, p);

        if (showTimestamp) {
            Date when = new Date(recordStartWallMs + elapsedSec * 1000L);
            String date = new SimpleDateFormat("MMM dd yyyy", Locale.US)
                    .format(when).toUpperCase(Locale.US);
            String time = new SimpleDateFormat("a hh:mm:ss", Locale.US).format(when);
            p.setColor(0xFFFFC94A);
            float y = h * 0.94f;
            canvas.drawText(date, pad, y - ts * 1.3f, p);
            canvas.drawText(time, pad, y, p);
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTex);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
        bmp.recycle();
    }

    // ---------------- audio passthrough queue ----------------

    private static final class AudioSample {
        byte[] data; long ptsUs; int flags;
    }

    private final Queue<AudioSample> audioQueue = new ArrayDeque<>();
    private boolean audioEos = false;

    private void pumpAudio(MediaExtractor ex, long upToPtsUs) {
        while (!audioEos) {
            long pts = ex.getSampleTime();
            if (pts < 0) { audioEos = true; break; }
            if (pts > upToPtsUs + 500_000L && audioQueue.size() > 8) break;
            int size = (int) ex.getSampleSize();
            if (size < 0) { audioEos = true; break; }
            ByteBuffer buf = ByteBuffer.allocate(size);
            int read = ex.readSampleData(buf, 0);
            if (read < 0) { audioEos = true; break; }
            AudioSample s = new AudioSample();
            s.data = new byte[read];
            buf.position(0);
            buf.get(s.data);
            s.ptsUs = pts;
            s.flags = ex.getSampleFlags();
            audioQueue.add(s);
            if (!ex.advance()) { audioEos = true; }
        }
    }

    private void writeAudio(MediaMuxer muxer, int track, long upToPtsUs) {
        while (!audioQueue.isEmpty()) {
            AudioSample s = audioQueue.peek();
            if (s.ptsUs > upToPtsUs && upToPtsUs >= 0) break;
            audioQueue.poll();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            info.set(0, s.data.length, s.ptsUs,
                    (s.flags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                            ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
            muxer.writeSampleData(track, ByteBuffer.wrap(s.data), info);
        }
    }

    // ---------------- main ----------------

    void transcode() throws Exception {
        int rotation = 0;
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(input.getAbsolutePath());
            String rot = mmr.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (rot != null) rotation = Integer.parseInt(rot);
        } catch (Exception e) {
            Log.w(TAG, "rotation read", e);
        } finally {
            try { mmr.release(); } catch (Exception ignored) {}
        }

        MediaExtractor videoEx = new MediaExtractor();
        MediaExtractor audioEx = new MediaExtractor();
        MediaCodec decoder = null, encoder = null;
        MediaMuxer muxer = null;
        SurfaceTexture decoderTexture = null;
        Surface decoderSurface = null, encoderSurface = null;
        boolean muxerStarted = false;
        try {
            videoEx.setDataSource(input.getAbsolutePath());
            audioEx.setDataSource(input.getAbsolutePath());
            int videoTrack = -1, audioTrack = -1;
            MediaFormat videoFormat = null, audioFormat = null;
            for (int i = 0; i < videoEx.getTrackCount(); i++) {
                MediaFormat f = videoEx.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/") && videoTrack < 0) {
                    videoTrack = i; videoFormat = f;
                } else if (mime != null && mime.startsWith("audio/") && audioTrack < 0) {
                    audioTrack = i; audioFormat = f;
                }
            }
            if (videoTrack < 0 || videoFormat == null) {
                throw new RuntimeException("no video track");
            }
            videoEx.selectTrack(videoTrack);
            if (audioTrack >= 0) audioEx.selectTrack(audioTrack);
            else audioEos = true;

            int inW = videoFormat.getInteger(MediaFormat.KEY_WIDTH);
            int inH = videoFormat.getInteger(MediaFormat.KEY_HEIGHT);
            boolean swap = rotation == 90 || rotation == 270;
            int outW = swap ? inH : inW;
            int outH = swap ? inW : inH;
            outW -= outW % 2;
            outH -= outH % 2;
            if (outW < 2 || outH < 2) throw new RuntimeException("bad size");

            // Encoder first: its input surface is the EGL window.
            MediaFormat encFormat = MediaFormat.createVideoFormat(
                    MediaFormat.MIMETYPE_VIDEO_AVC, outW, outH);
            encFormat.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            encFormat.setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000);
            encFormat.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
            encFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoderSurface = encoder.createInputSurface();
            encoder.start();

            eglInit(encoderSurface);
            glInit();
            GLES20.glViewport(0, 0, outW, outH);

            decoderTexture = new SurfaceTexture(videoTex);
            decoderTexture.setDefaultBufferSize(inW, inH);
            final Object frameLock = new Object();
            final boolean[] frameReady = {false};
            decoderTexture.setOnFrameAvailableListener(st -> {
                synchronized (frameLock) {
                    frameReady[0] = true;
                    frameLock.notifyAll();
                }
            });
            decoderSurface = new Surface(decoderTexture);
            String mime = videoFormat.getString(MediaFormat.KEY_MIME);
            decoder = MediaCodec.createDecoderByType(mime);
            decoder.configure(videoFormat, decoderSurface, null, 0);
            decoder.start();

            muxer = new MediaMuxer(output.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int muxerAudioTrack = -1;
            if (audioFormat != null) muxerAudioTrack = muxer.addTrack(audioFormat);
            int muxerVideoTrack = -1;

            // Texture matrix: SurfaceTexture transform * rotation-about-center.
            float[] rotM = new float[16];
            Matrix.setIdentityM(rotM, 0);
            if (rotation == 90) {
                // src = (1-y, x)
                rotM[0] = 0; rotM[1] = 1; rotM[4] = -1; rotM[5] = 0; rotM[12] = 1;
            } else if (rotation == 270) {
                // src = (y, 1-x)
                rotM[0] = 0; rotM[1] = -1; rotM[4] = 1; rotM[5] = 0; rotM[13] = 1;
            } else if (rotation == 180) {
                rotM[0] = -1; rotM[5] = -1; rotM[12] = 1; rotM[13] = 1;
            }
            float shiftPx = filterIndex == 0 ? 2.5f : filterIndex == 2 ? 1.0f : 1.8f;
            float sx = 0, sy = 0;
            if (rotation == 90 || rotation == 270) sy = shiftPx / inH;
            else sx = shiftPx / inW;

            MediaCodec.BufferInfo decInfo = new MediaCodec.BufferInfo();
            MediaCodec.BufferInfo encInfo = new MediaCodec.BufferInfo();
            boolean inputEos = false, decoderEos = false, encoderEos = false;
            long lastProgressMs = System.currentTimeMillis();
            long lastVideoPtsUs = 0;

            while (!encoderEos) {
                if (System.currentTimeMillis() - lastProgressMs > NO_PROGRESS_LIMIT_MS) {
                    throw new RuntimeException("transcode stalled");
                }
                // Feed decoder.
                if (!inputEos) {
                    int inIdx = decoder.dequeueInputBuffer(10_000);
                    if (inIdx >= 0) {
                        ByteBuffer buf = decoder.getInputBuffer(inIdx);
                        int size = videoEx.readSampleData(buf, 0);
                        if (size < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputEos = true;
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, size,
                                    videoEx.getSampleTime(), 0);
                            videoEx.advance();
                        }
                    }
                }
                // Drain decoder -> GL -> encoder surface.
                if (!decoderEos) {
                    int outIdx = decoder.dequeueOutputBuffer(decInfo, 10_000);
                    if (outIdx >= 0) {
                        lastProgressMs = System.currentTimeMillis();
                        boolean eos = (decInfo.flags
                                & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                        if (decInfo.size > 0) {
                            synchronized (frameLock) {
                                frameReady[0] = false;
                            }
                            decoder.releaseOutputBuffer(outIdx, true);
                            synchronized (frameLock) {
                                long deadline = System.currentTimeMillis() + 3000;
                                while (!frameReady[0]) {
                                    long wait = deadline - System.currentTimeMillis();
                                    if (wait <= 0) throw new RuntimeException("frame timeout");
                                    frameLock.wait(wait);
                                }
                            }
                            decoderTexture.updateTexImage();
                            float[] stM = new float[16];
                            decoderTexture.getTransformMatrix(stM);
                            float[] texM = new float[16];
                            Matrix.multiplyMM(texM, 0, stM, 0, rotM, 0);

                            uploadOverlay(outW, outH, decInfo.presentationTimeUs);
                            GLES20.glUseProgram(program);
                            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTex);
                            GLES20.glUniform1i(uVideo, 0);
                            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
                            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTex);
                            GLES20.glUniform1i(uOverlay, 1);
                            GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, texM, 0);
                            GLES20.glUniform1i(uFilter, filterIndex);
                            GLES20.glUniform1f(uTime,
                                    decInfo.presentationTimeUs / 1_000_000f);
                            GLES20.glUniform2f(uShift, sx, sy);
                            GLES20.glEnableVertexAttribArray(aPos);
                            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT,
                                    false, 0, quadPos);
                            GLES20.glEnableVertexAttribArray(aTex);
                            GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT,
                                    false, 0, quadTex);
                            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
                            GLES20.glDisableVertexAttribArray(aPos);
                            GLES20.glDisableVertexAttribArray(aTex);
                            EGLExtCompat.setPresentationTime(eglDisplay, eglSurface,
                                    decInfo.presentationTimeUs * 1000L);
                            EGL14.eglSwapBuffers(eglDisplay, eglSurface);
                            lastVideoPtsUs = decInfo.presentationTimeUs;
                        } else {
                            decoder.releaseOutputBuffer(outIdx, false);
                        }
                        if (eos) {
                            decoderEos = true;
                            encoder.signalEndOfInputStream();
                        }
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        // Decoder format change: SurfaceTexture handles size.
                    }
                }
                // Audio passthrough, interleaved by PTS.
                if (audioTrack >= 0) pumpAudio(audioEx, lastVideoPtsUs);
                // Drain encoder -> muxer.
                int encIdx = encoder.dequeueOutputBuffer(encInfo, 10_000);
                if (encIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (muxerStarted) throw new RuntimeException("format changed twice");
                    muxerVideoTrack = muxer.addTrack(encoder.getOutputFormat());
                    muxer.start();
                    muxerStarted = true;
                    lastProgressMs = System.currentTimeMillis();
                } else if (encIdx >= 0) {
                    lastProgressMs = System.currentTimeMillis();
                    ByteBuffer buf = encoder.getOutputBuffer(encIdx);
                    if ((encInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        encInfo.size = 0;
                    }
                    if (encInfo.size > 0 && muxerStarted) {
                        buf.position(encInfo.offset);
                        buf.limit(encInfo.offset + encInfo.size);
                        muxer.writeSampleData(muxerVideoTrack, buf, encInfo);
                        if (muxerAudioTrack >= 0) {
                            writeAudio(muxer, muxerAudioTrack, encInfo.presentationTimeUs);
                        }
                    }
                    boolean eos = (encInfo.flags
                            & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    encoder.releaseOutputBuffer(encIdx, false);
                    if (eos) encoderEos = true;
                }
            }
            // Flush remaining audio.
            if (audioTrack >= 0 && muxerStarted && muxerAudioTrack >= 0) {
                pumpAudio(audioEx, Long.MAX_VALUE);
                writeAudio(muxer, muxerAudioTrack, -1);
            }
            if (!muxerStarted) throw new RuntimeException("muxer never started");
        } finally {
            if (decoder != null) {
                try { decoder.stop(); } catch (Exception ignored) {}
                decoder.release();
            }
            if (encoder != null) {
                try { encoder.stop(); } catch (Exception ignored) {}
                encoder.release();
            }
            if (muxer != null) {
                if (muxerStarted) {
                    try { muxer.stop(); } catch (Exception ignored) {}
                }
                muxer.release();
            }
            if (decoderSurface != null) decoderSurface.release();
            if (decoderTexture != null) decoderTexture.release();
            if (encoderSurface != null) encoderSurface.release();
            eglRelease();
            videoEx.release();
            audioEx.release();
        }
    }

    /** eglPresentationTimeANDROID via EGLExt (API 17+). */
    private static final class EGLExtCompat {
        static void setPresentationTime(EGLDisplay d, EGLSurface s, long ns) {
            android.opengl.EGLExt.eglPresentationTimeANDROID(d, s, ns);
        }
    }
}
