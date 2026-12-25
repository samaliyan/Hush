package io.github.samaliyan.hush;

import android.app.Notification;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Optional (Notification access): takes away the messaging app's notification of a removed message.
 * When the messaging app shows a new notification, the message is already stored, so a cleaning pass
 * runs first; then every notification whose text belongs to a removed message is cancelled.
 * Android has already played the sound by then — see the "Sound only for real texts" setting.
 */
public final class NotifListener extends NotificationListenerService {
    private static final Set<String> MESSAGING = new HashSet<>(Arrays.asList(
            "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.messaging"));
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static volatile NotifListener live;
    /** A cleaning pass for a notification is waiting to run: more notifications meanwhile need no extra pass. */
    private static final java.util.concurrent.atomic.AtomicBoolean PASS_QUEUED = new java.util.concurrent.atomic.AtomicBoolean();

    @Override public void onListenerConnected() {
        live = this;
        WORK.execute(this::cancelRemovedSafe);
    }

    @Override public void onListenerDisconnected() {
        if (live == this) live = null;
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (!isMessaging(sbn.getPackageName())) return;
            if (belongsToRemoved(sbn, false)) {
                cancel(sbn);
                return;
            }
        } catch (RuntimeException e) {
            android.util.Log.w("Hush", "notification: " + e);
            return;
        }
        if (!PASS_QUEUED.compareAndSet(false, true)) return;
        WORK.execute(() -> {
            PASS_QUEUED.set(false);
            try {
                Cleaner.autoPass(this, R.string.by_notification);
            } catch (RuntimeException ignored) {
                // permission taken away meanwhile
            }
            cancelRemovedSafe();
        });
    }

    /** Called after a cleaning pass removed messages. */
    static void cancelMatching() {
        final NotifListener l = live;
        if (l != null) WORK.execute(l::cancelRemovedSafe);
    }

    static boolean connected() {
        return live != null;
    }

    private void cancelRemovedSafe() {
        try {
            cancelRemoved();
        } catch (RuntimeException e) {
            android.util.Log.w("Hush", "cancel removed: " + e);
        }
    }

    private void cancelRemoved() {
        StatusBarNotification[] all;
        try {
            all = getActiveNotifications();
        } catch (Exception e) {
            android.util.Log.w("Hush", "active notifications: " + e);
            return;
        }
        if (all == null) return;
        for (StatusBarNotification sbn : all) {
            if (isMessaging(sbn.getPackageName()) && belongsToRemoved(sbn, true)) cancel(sbn);
        }
    }

    /** Never dismiss a group summary, an ambiguous notification, or a mixed conversation. */
    private boolean belongsToRemoved(StatusBarNotification sbn, boolean worker) {
        Notification n = sbn.getNotification();
        if (n == null || n.extras == null || (n.flags & (Notification.FLAG_GROUP_SUMMARY
                | Notification.FLAG_ONGOING_EVENT)) != 0) return false;
        CharSequence title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        Parcelable[] msgs = messages(n);
        // Android 15 synthesizes a MessagingStyle entry with an empty person and a NEW
        // timestamp. Only the outer notification retains the original SMS time.
        if (worker && android.os.Build.VERSION.SDK_INT >= 35 && n.number <= 1
                && Notification.CATEGORY_MESSAGE.equals(n.category)
                && (msgs == null || msgs.length == 0 || (msgs.length == 1 && msgs[0] instanceof Bundle
                && android.text.TextUtils.isEmpty(((Bundle) msgs[0]).getCharSequence("sender"))))
                && Cleaner.hiddenRemoved(this, title, lastText(n), n.when)) return true;
        if (msgs != null && msgs.length > 0) {
            for (Parcelable message : msgs) {
                if (!(message instanceof Bundle)) return false;
                Bundle item = (Bundle) message;
                CharSequence sender = item.getCharSequence("sender");
                if (sender == null && msgs.length == 1) sender = title;
                if (!Cleaner.wasRemoved(sender, item.getCharSequence("text"),
                        item.getLong("time", msgs.length == 1 ? n.when : 0))) return false;
            }
            return true;
        }
        return Cleaner.wasRemoved(title, lastText(n), n.when);
    }

    @SuppressWarnings("deprecation")
    private static Parcelable[] messages(Notification n) {
        return n.extras == null ? null : n.extras.getParcelableArray(Notification.EXTRA_MESSAGES);
    }

    private void cancel(StatusBarNotification sbn) {
        try {
            cancelNotification(sbn.getKey());
            android.util.Log.i("Hush", "notification cancelled: " + sbn.getKey());
        } catch (Exception e) {
            android.util.Log.w("Hush", "cancel failed: " + e);
        }
    }

    private boolean isMessaging(String pkg) {
        if (pkg == null) return false;
        if (MESSAGING.contains(pkg)) return true;
        String def = new SmsStore(this).defaultSmsApp();
        return pkg.equals(def);
    }

    /** The newest message text of a notification (messaging style first, then the plain text). */
    @SuppressWarnings("deprecation")
    static CharSequence lastText(Notification n) {
        if (n == null) return null;
        Bundle x = n.extras;
        if (x == null) return null;
        Parcelable[] msgs = x.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (msgs != null && msgs.length > 0 && msgs[msgs.length - 1] instanceof Bundle) {
            CharSequence t = ((Bundle) msgs[msgs.length - 1]).getCharSequence("text");
            if (t != null) return t;
        }
        CharSequence big = x.getCharSequence(Notification.EXTRA_BIG_TEXT);
        return big != null ? big : x.getCharSequence(Notification.EXTRA_TEXT);
    }
}
