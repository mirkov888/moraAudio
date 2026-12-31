package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Logika murni pembuka aplikasi jam dari widget jam (v3.2). */
public class ClockAppLauncherTest {

    @Test public void deteksiAplikasiJam() {
        assertTrue(ClockAppLauncher.isClockCandidate(
                "Jam", "com.android.deskclock",
                "com.android.deskclock.DeskClock"));
        assertTrue(ClockAppLauncher.isClockCandidate(
                "Clock", "com.google.android.deskclock",
                "com.android.deskclock.DeskClock"));
        assertTrue(ClockAppLauncher.isClockCandidate(
                "Fossify Clock", "org.fossify.clock",
                "org.fossify.clock.activities.MainActivity"));
        assertTrue(ClockAppLauncher.isClockCandidate(
                "Alarm", "com.example.alarm",
                "com.example.alarm.MainActivity"));
        assertFalse(ClockAppLauncher.isClockCandidate(
                "WhatsApp", "com.whatsapp",
                "com.whatsapp.Main"));
        assertFalse(ClockAppLauncher.isClockCandidate(
                "Kamera", "org.lineageos.aperture",
                "org.lineageos.aperture.CameraActivity"));
        assertFalse(ClockAppLauncher.isClockCandidate(
                null, null, null));
    }

    @Test public void resolverBukanDefault() {
        assertTrue(ClockAppLauncher.isResolverPackage("android"));
        assertTrue(ClockAppLauncher.isResolverPackage(
                "com.android.internal.app"));
        assertTrue(ClockAppLauncher.isResolverPackage(null));
        assertFalse(ClockAppLauncher.isResolverPackage(
                "com.android.deskclock"));
    }

    @Test public void prioritasPaketJam() {
        assertEquals(0, ClockAppLauncher.packagePriority(
                "com.google.android.deskclock"));
        assertEquals(0, ClockAppLauncher.packagePriority(
                "com.android.deskclock"));
        assertEquals(10, ClockAppLauncher.packagePriority(
                "org.fossify.clock"));
        assertTrue(ClockAppLauncher.packagePriority(
                "com.example.clock")
                > ClockAppLauncher.packagePriority(
                        "org.fossify.clock"));
    }
}
