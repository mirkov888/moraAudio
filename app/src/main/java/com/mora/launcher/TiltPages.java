package com.mora.launcher;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/**
 * v2.3 tilt ganti halaman (adopsi Lawnchair, dibersihkan):
 * miringkan HP kiri/kanan untuk pindah halaman beranda.
 * Default mati; sensor accelerometer hanya terdaftar saat
 * toggle nyala DAN launcher resumed, dilepas di onPause.
 * Accelerometer tidak butuh izin khusus. Ambang + cooldown
 * mencegah lompat beruntun; posisi netral wajib dilewati
 * lagi sebelum tilt berikutnya diterima.
 */
final class TiltPages implements SensorEventListener {

    interface Host {
        boolean tiltEnabled();
        void tiltPage(int dir);
    }

    private final Context ctx;
    private final Host host;
    private SensorManager sm;
    private Sensor accel;
    private boolean listening;
    private boolean armed = true;
    private long lastAtMs;

    TiltPages(Context ctx, Host host) {
        this.ctx = ctx;
        this.host = host;
    }

    /** Panggil dari onResume/onPause dan saat toggle berubah. */
    void sync(boolean resumed) {
        boolean want = resumed && host.tiltEnabled();
        if (want == listening) return;
        if (want) {
            if (sm == null) {
                sm = (SensorManager) ctx.getSystemService(
                        Context.SENSOR_SERVICE);
                if (sm != null) {
                    accel = sm.getDefaultSensor(
                            Sensor.TYPE_ACCELEROMETER);
                }
            }
            if (sm == null || accel == null) return;
            armed = true;
            listening = sm.registerListener(this, accel,
                    SensorManager.SENSOR_DELAY_UI);
        } else if (sm != null) {
            sm.unregisterListener(this);
            listening = false;
        }
    }

    @Override public void onSensorChanged(SensorEvent e) {
        if (!listening || e.values.length < 1) return;
        float x = e.values[0]; // miring kanan: x negatif
        if (Math.abs(x) < 1.6f) {
            armed = true;
            return;
        }
        if (!armed || Math.abs(x) < 4.2f) return;
        long now = System.currentTimeMillis();
        if (now - lastAtMs < 700) return;
        lastAtMs = now;
        armed = false;
        host.tiltPage(x < 0 ? 1 : -1);
    }

    @Override public void onAccuracyChanged(Sensor s, int a) { }
}
