package com.mora.launcher;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.HashSet;
import java.util.Set;

/** Notification dots for Mora Launcher. Optional; user enables access. */
public class DotService extends NotificationListenerService {
    static final Set<String> PACKAGES = new HashSet<>();
    static volatile Runnable listener;

    private void refresh() {
        try {
            Set<String> now = new HashSet<>();
            StatusBarNotification[] all = getActiveNotifications();
            if (all != null) {
                for (StatusBarNotification sbn : all) {
                    if (sbn != null && sbn.isClearable()) now.add(sbn.getPackageName());
                }
            }
            synchronized (PACKAGES) {
                PACKAGES.clear();
                PACKAGES.addAll(now);
            }
        } catch (Exception ignored) {
        }
        Runnable r = listener;
        if (r != null) r.run();
    }

    @Override public void onListenerConnected() { refresh(); }
    @Override public void onNotificationPosted(StatusBarNotification sbn) { refresh(); }
    @Override public void onNotificationRemoved(StatusBarNotification sbn) { refresh(); }

    static boolean hasDot(String pkg) {
        synchronized (PACKAGES) { return PACKAGES.contains(pkg); }
    }
}
