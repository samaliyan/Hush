package io.github.samaliyan.hush;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

/** Hush's own few notifications: it can no longer work, or a text looks like a fraud. */
final class Notices {
    private static final String CHANNEL = "status";
    private static final int STOPPED = 1, FRAUD = 2;

    private Notices() {
    }

    static boolean allowed(Context c) {
        return Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    /** Hush worked before and a permission is gone: tell the user once (Android can take permissions back by itself). */
    static void checkHealth(Context c) {
        Prefs p = new Prefs(c);
        SmsStore store = new SmsStore(c);
        boolean works = store.canRead() && store.canWrite();
        if (works || !p.enabled()) {
            if (p.stopNoticeShown()) {
                p.setStopNoticeShown(false);
                NotificationManager nm = c.getSystemService(NotificationManager.class);
                if (nm != null) nm.cancel(STOPPED);
            }
            return;
        }
        if (p.activeSince() == 0 || p.stopNoticeShown() || !allowed(c)) return;
        Context t = Lang.wrap(c);
        show(c, STOPPED, t.getString(R.string.stopped_title), t.getString(R.string.stopped_text), MainActivity.class);
        p.setStopNoticeShown(true);
    }

    static void delayed(Context c){
        try{show(c,4,"Hush",Lang.persian(c)?"پیام در انتظار حذف":"Text awaiting removal",MainActivity.class);}
        catch(RuntimeException ignored){}
    }

    static void review(Context c) {
        Context t = Lang.wrap(c);
        try { show(c, 3, t.getString(R.string.quarantine), t.getString(R.string.new_pending), ReviewActivity.class); }
        catch (RuntimeException ignored) { /* Notification permission may have changed. */ }
    }

    static void suspicious(Context c, String from) {
        Context t = Lang.wrap(c);
        show(c, FRAUD, t.getString(R.string.fraud_title), t.getString(R.string.fraud_text, from), ActivityActivity.class);
    }

    private static void show(Context c, int id, String title, String text, Class<?> screen) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || !allowed(c)) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, Lang.wrap(c).getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open = PendingIntent.getActivity(c, id, new Intent(c, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        nm.notify(id, new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notice)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build());
    }
}
