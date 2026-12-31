package com.mora.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.AlarmClock;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pembuka aplikasi jam dari widget jam Mora Launcher (v3.2).
 *
 * Jalur utama memakai intent standar AlarmClock.ACTION_SHOW_ALARMS,
 * sehingga aplikasi jam default sistem yang dibuka. Bila Android
 * belum punya default (resolver sistem) atau intent itu gagal,
 * fallback-nya jujur: cari aplikasi jam yang benar-benar terpasang
 * (penangan SHOW_ALARMS/SET_ALARM dan ikon launcher berlabel/paket
 * jam), satu langsung dibuka, banyak ditawarkan sebagai pilihan,
 * tidak ada diberi tahu lewat toast. Tidak ada pref baru dan tidak
 * ada kerja latar: pencarian hanya saat widget diketuk.
 */
final class ClockAppLauncher {

    private ClockAppLauncher() { }

    private static final class Candidate {
        final String label;
        final String pkg;
        final String cls;
        final boolean showAlarms;
        final int priority;

        Candidate(String label, String pkg, String cls,
                  boolean showAlarms) {
            this.label = label;
            this.pkg = pkg;
            this.cls = cls;
            this.showAlarms = showAlarms;
            this.priority = packagePriority(pkg);
        }
    }

    /** Ketuk widget jam: haptic ringan lalu buka aplikasi jam. */
    static void open(Activity activity, View anchor) {
        if (anchor != null) {
            anchor.performHapticFeedback(
                    HapticFeedbackConstants.VIRTUAL_KEY);
        }
        Intent showAlarms = new Intent(AlarmClock.ACTION_SHOW_ALARMS);
        showAlarms.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        ResolveInfo resolved = null;
        try {
            resolved = activity.getPackageManager().resolveActivity(
                    showAlarms, PackageManager.MATCH_DEFAULT_ONLY);
        } catch (Exception ignored) { }
        String resolvedPkg = resolved == null
                || resolved.activityInfo == null
                ? null : resolved.activityInfo.packageName;
        if (resolvedPkg != null && !isResolverPackage(resolvedPkg)
                && !resolvedPkg.equals(activity.getPackageName())) {
            try {
                activity.startActivity(showAlarms);
                return;
            } catch (Exception ignored) {
                // Jatuh ke fallback pilihan aplikasi terpasang.
            }
        }
        openFallback(activity);
    }

    private static void openFallback(Activity activity) {
        List<Candidate> candidates = findCandidates(activity);
        if (candidates.isEmpty()) {
            Toast.makeText(activity, "Aplikasi jam tidak ditemukan",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (candidates.size() == 1) {
            launch(activity, candidates.get(0));
            return;
        }
        String[] labels = new String[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            Candidate c = candidates.get(i);
            labels[i] = c.label + "\n" + c.pkg;
        }
        new AlertDialog.Builder(activity)
                .setTitle("Pilih aplikasi jam")
                .setItems(labels, (dialog, which) ->
                        launch(activity, candidates.get(which)))
                .setNegativeButton("Batal", null)
                .show();
    }

    private static void launch(Activity activity, Candidate c) {
        try {
            Intent intent;
            if (c.showAlarms) {
                intent = new Intent(AlarmClock.ACTION_SHOW_ALARMS);
                intent.setComponent(new ComponentName(c.pkg, c.cls));
            } else {
                intent = activity.getPackageManager()
                        .getLaunchIntentForPackage(c.pkg);
                if (intent == null) {
                    intent = new Intent(Intent.ACTION_MAIN);
                    intent.addCategory(Intent.CATEGORY_LAUNCHER);
                    intent.setComponent(new ComponentName(c.pkg, c.cls));
                }
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            activity.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(activity,
                    "Tidak bisa membuka " + c.label,
                    Toast.LENGTH_SHORT).show();
        }
    }

    private static List<Candidate> findCandidates(Activity activity) {
        PackageManager pm = activity.getPackageManager();
        Map<String, Candidate> byPackage = new LinkedHashMap<>();
        // Penangan intent alarm standar adalah bukti terkuat bahwa
        // aplikasi itu memang aplikasi jam/alarm.
        collect(activity, pm, byPackage,
                new Intent(AlarmClock.ACTION_SHOW_ALARMS), true, false);
        collect(activity, pm, byPackage,
                new Intent(AlarmClock.ACTION_SET_ALARM), true, false);
        // Aplikasi jam yang tidak menangani intent alarm tetap bisa
        // ditemukan dari ikon launcher berlabel/paket jam.
        Intent launcher = new Intent(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        collect(activity, pm, byPackage, launcher, false, true);
        List<Candidate> out = new ArrayList<>(byPackage.values());
        Collections.sort(out, (a, b) -> {
            int byPriority = Integer.compare(a.priority, b.priority);
            return byPriority != 0 ? byPriority
                    : a.label.compareToIgnoreCase(b.label);
        });
        return out;
    }

    private static void collect(Activity activity, PackageManager pm,
                                Map<String, Candidate> byPackage,
                                Intent intent, boolean showAlarms,
                                boolean requireClockName) {
        List<ResolveInfo> infos;
        try {
            infos = pm.queryIntentActivities(intent,
                    PackageManager.MATCH_DEFAULT_ONLY);
        } catch (Exception e) {
            return;
        }
        if (infos == null) return;
        for (ResolveInfo ri : infos) {
            if (ri == null || ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            String cls = ri.activityInfo.name;
            if (pkg == null || cls == null
                    || pkg.equals(activity.getPackageName())
                    || isResolverPackage(pkg)) {
                continue;
            }
            CharSequence labelSeq = ri.loadLabel(pm);
            String label = labelSeq == null || labelSeq.length() == 0
                    ? pkg : labelSeq.toString();
            if (requireClockName
                    && !isClockCandidate(label, pkg, cls)) {
                continue;
            }
            Candidate old = byPackage.get(pkg);
            // Satu entri per paket; jalur SHOW_ALARMS dipertahankan
            // bila ikon launcher paket yang sama juga ditemukan.
            if (old == null || (showAlarms && !old.showAlarms)) {
                byPackage.put(pkg,
                        new Candidate(label, pkg, cls, showAlarms));
            }
        }
    }

    /** Resolver sistem bukan aplikasi jam default. */
    static boolean isResolverPackage(String pkg) {
        return pkg == null || pkg.equals("android")
                || pkg.startsWith("com.android.internal");
    }

    /**
     * Deteksi aplikasi jam dari label/paket/kelas ikon launcher.
     * Kata utuh untuk label pendek ("Jam", "Clock") agar aplikasi
     * lain yang kebetulan mengandung potongan kata tidak ikut.
     */
    static boolean isClockCandidate(String label, String pkg,
                                    String cls) {
        String l = lower(label);
        String p = lower(pkg);
        String c = lower(cls);
        if (l.equals("jam") || l.equals("clock")
                || l.equals("alarm") || l.equals("deskclock")) {
            return true;
        }
        String[] words = {"clock", "deskclock", "alarm clock",
                "aplikasi jam", "jam alarm"};
        for (String w : words) {
            if (l.contains(w)) return true;
        }
        String[] pkgWords = {"deskclock", ".clock", "clockpackage",
                "alarmclock", ".alarm"};
        for (String w : pkgWords) {
            if (p.contains(w) || c.contains(w)) return true;
        }
        return p.endsWith("clock") || c.endsWith("clockactivity");
    }

    /** Paket jam sistem/umum didahulukan dalam daftar pilihan. */
    static int packagePriority(String pkg) {
        if (pkg == null) return 50;
        switch (pkg) {
            case "com.google.android.deskclock":
            case "com.android.deskclock":
            case "org.lineageos.deskclock":
                return 0;
            case "org.fossify.clock":
            case "com.sec.android.app.clockpackage":
            case "com.oneplus.deskclock":
            case "com.coloros.alarmclock":
            case "com.miui.clock":
                return 10;
            default:
                return pkg.startsWith("com.android.")
                        || pkg.startsWith("org.lineageos.") ? 20 : 50;
        }
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).trim();
    }
}
