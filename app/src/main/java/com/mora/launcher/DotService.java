package com.mora.launcher;

import android.app.Notification;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.HashMap;
import java.util.Map;

/**
 * Notification dots + counts for Mora Launcher.
 * Optional; user enables notification listener access.
 * Counts every clearable notification per package, skipping group
 * summaries so a grouped chat is not counted twice. A notification
 * that itself carries a number (e.g. unread messages) contributes
 * that number.
 */
public class DotService extends NotificationListenerService {
    static final Map<String, Integer> COUNTS = new HashMap<>();
    static volatile Runnable listener;

    private void refresh() {
        try {
            Map<String, Integer> now = new HashMap<>();
            StatusBarNotification[] all = getActiveNotifications();
            if (all != null) {
                for (StatusBarNotification sbn : all) {
                    if (sbn == null || !sbn.isClearable()) continue;
                    Notification n = sbn.getNotification();
                    if (n != null
                            && (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
                        continue;
                    }
                    int add = 1;
                    if (n != null && n.number > 1) add = n.number;
                    Integer cur = now.get(sbn.getPackageName());
                    now.put(sbn.getPackageName(), (cur == null ? 0 : cur) + add);
                }
            }
            synchronized (COUNTS) {
                COUNTS.clear();
                COUNTS.putAll(now);
            }
        } catch (Exception ignored) {
        }
        Runnable r = listener;
        if (r != null) r.run();
    }

    @Override public void onListenerConnected() { refresh(); }
    @Override public void onNotificationPosted(StatusBarNotification sbn) { refresh(); }
    @Override public void onNotificationRemoved(StatusBarNotification sbn) { refresh(); }

    static int countFor(String pkg) {
        synchronized (COUNTS) {
            Integer c = COUNTS.get(pkg);
            return c == null ? 0 : c;
        }
    }

    static boolean hasDot(String pkg) { return countFor(pkg) > 0; }
}
