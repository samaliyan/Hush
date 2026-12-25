package io.github.samaliyan.hush;

import android.Manifest;
import android.app.AppOpsManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.provider.ContactsContract;
import android.provider.Telephony;

import java.util.ArrayList;
import java.util.List;

/**
 * Access to the phone's message store (the same store Google Messages shows).
 *
 * <p>Reading needs the normal SMS permission. Removing needs the hidden "write SMS" switch, which Android
 * gives only to the default messaging app — unless it is set once from a computer:
 * {@code adb shell appops set io.github.samaliyan.hush WRITE_SMS allow}. Without it Android ignores a
 * delete without an error (it returns 0), so the switch is checked first and the result of every delete is
 * checked too.
 */
final class SmsStore {
    static final String OP_WRITE_SMS = "android:write_sms";
    private static final Uri INBOX = Telephony.Sms.Inbox.CONTENT_URI;

    static final class Msg {
        long id;
        String sender, body;
        long date;
    }

    private final Context ctx;

    SmsStore(Context c) {
        ctx = c.getApplicationContext();
    }

    static String adbCommand(Context c) {
        return "adb shell appops set " + c.getPackageName() + " WRITE_SMS allow";
    }

    boolean canRead() {
        return granted(Manifest.permission.READ_SMS) && granted(Manifest.permission.RECEIVE_SMS);
    }

    boolean canReadContacts() {
        return granted(Manifest.permission.READ_CONTACTS);
    }

    /** The "write SMS" switch is on for this app (set from a computer, see the class comment). */
    @SuppressWarnings("deprecation")
    boolean canWrite() {
        try {
            AppOpsManager ops = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
            int mode = Build.VERSION.SDK_INT >= 29
                    ? ops.unsafeCheckOpNoThrow(OP_WRITE_SMS, Process.myUid(), ctx.getPackageName())
                    : ops.checkOpNoThrow(OP_WRITE_SMS, Process.myUid(), ctx.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    /** Package of the default messaging app (Google Messages, Samsung Messages …), or null. */
    String defaultSmsApp() {
        try {
            return Telephony.Sms.getDefaultSmsPackage(ctx);
        } catch (Exception e) {
            return null;
        }
    }

    String defaultSmsAppName() {
        String pkg = defaultSmsApp();
        if (pkg == null) return Lang.wrap(ctx).getString(R.string.your_sms_app);
        try {
            PackageManager pm = ctx.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return Lang.wrap(ctx).getString(R.string.your_sms_app);
        }
    }

    /**
     * The newest received messages by storage order, whatever date they carry. Advertising from bulk lines is
     * often delivered long after it was sent, and the store may date it by the sending time — so a search by
     * date can miss a text that has only just arrived.
     */
    List<Msg> newest(int limit) {
        return query(null, null, Telephony.Sms._ID + " DESC", limit);
    }

    /** Received messages newer than {@code since} (ms), newest first, at most {@code limit}. */
    List<Msg> inbox(long since, int limit) {
        return query(Telephony.Sms.DATE + " >= ?", new String[]{Long.toString(since)}, Telephony.Sms.DATE + " DESC", limit);
    }

    /** Texts stored after {@code id} or received since {@code since}, newest first by storage order. */
    List<Msg> after(long id, long since, int limit) {
        return query(Telephony.Sms._ID + " > ? OR " + Telephony.Sms.DATE + " >= ?",
                new String[]{Long.toString(id), Long.toString(since)}, Telephony.Sms._ID + " DESC", limit);
    }

    /** The highest number of a received text (0 = none). */
    long maxId() {
        List<Msg> l = newest(1);
        return l.isEmpty() ? 0 : l.get(0).id;
    }

    private List<Msg> query(String where, String[] args, String order, int limit) {
        List<Msg> out = new ArrayList<>();
        if (!canRead()) return out;
        String[] cols = {Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE};
        try (Cursor c = ctx.getContentResolver().query(INBOX, cols, where, args, order)) {
            if (c == null) return out;
            while (c.moveToNext() && out.size() < limit) {
                Msg m = new Msg();
                m.id = c.getLong(0);
                m.sender = c.getString(1);
                m.body = c.getString(2);
                m.date = c.getLong(3);
                out.add(m);
            }
        } catch (Exception e) {
            // provider not available (no SIM support, permission revoked meanwhile)
        }
        return out;
    }

    enum Deleted { REMOVED, STILL_THERE, WAS_GONE, UNKNOWN }

    /**
     * Removes the message, but only if the store still has this very message under its number: the store may
     * give the number of a removed text to a new one, and a list (as in "Clean up") can be minutes old.
     *
     * <p>Android can remove the text and still report an error (its process may end in between), so after a
     * failure the store is asked again. UNKNOWN: it could not be asked; the caller must keep its copy.
     */
    Deleted delete(Msg m) {
        // Android's message store ignores a condition on content://sms/<id>, and a condition on content://sms
        // would leave the conversation list unchanged; so the message is checked first and then removed by its
        // number (under Cleaner's lock, a few milliseconds later).
        Boolean before = exists(m);
        if (before == null) return Deleted.UNKNOWN;
        if (!before) return Deleted.WAS_GONE;
        try {
            if (ctx.getContentResolver().delete(Uri.withAppendedPath(Telephony.Sms.CONTENT_URI, Long.toString(m.id)), null, null) > 0) {
                return Deleted.REMOVED;
            }
        } catch (Exception e) {
            // look below what really happened
        }
        Boolean after = exists(m);
        return after == null ? Deleted.UNKNOWN : after ? Deleted.STILL_THERE : Deleted.REMOVED;
    }

    /** The message (same number, date and text) is still in the store; null when the store could not be asked. */
    private Boolean exists(Msg m) {
        try (Cursor c = ctx.getContentResolver().query(Uri.withAppendedPath(Telephony.Sms.CONTENT_URI, Long.toString(m.id)),
                new String[]{Telephony.Sms._ID}, same(m), sameArgs(m), null)) {
            return c == null ? null : (Boolean) c.moveToFirst();
        } catch (Exception e) {
            return null;
        }
    }

    private static String same(Msg m) {
        return Telephony.Sms.DATE + " = ? AND " + (m.body == null ? Telephony.Sms.BODY + " IS NULL" : Telephony.Sms.BODY + " = ?");
    }

    private static String[] sameArgs(Msg m) {
        return m.body == null ? new String[]{Long.toString(m.date)} : new String[]{Long.toString(m.date), m.body};
    }

    /** Puts a removed message back into the inbox (as read). */
    boolean restore(String sender, String body, long date) {
        try {
            ContentValues v = new ContentValues();
            v.put(Telephony.Sms.ADDRESS, sender);
            v.put(Telephony.Sms.BODY, body);
            v.put(Telephony.Sms.DATE, date);
            v.put(Telephony.Sms.DATE_SENT, date);
            v.put(Telephony.Sms.READ, 1);
            v.put(Telephony.Sms.SEEN, 1);
            v.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX);
            return ctx.getContentResolver().insert(INBOX, v) != null;
        } catch (Exception e) {
            return false;
        }
    }

    /** NO_ACCESS: the contacts permission is missing. FAILED: the phone did not answer, so nobody can tell. */
    enum Contact { YES, NO, NO_ACCESS, FAILED }

    Contact contact(String sender) {
        if (sender == null || Rules.normalizeNumber(sender).isEmpty()) return Contact.NO;
        if (!canReadContacts()) return Contact.NO_ACCESS;
        Uri u = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(sender));
        try (Cursor c = ctx.getContentResolver().query(u, new String[]{ContactsContract.PhoneLookup._ID}, null, null, null)) {
            if (c == null) return Contact.FAILED;
            return c.moveToFirst() ? Contact.YES : Contact.NO;
        } catch (Exception e) {
            return Contact.FAILED;
        }
    }

    private boolean granted(String perm) {
        return ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }
}
