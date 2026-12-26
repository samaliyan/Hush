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
        long date, sent;
        int sub = -1, read = 1, seen = 1;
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

    /** Null is an unavailable provider, distinct from an empty page. */
    long latestDate() {
        List<Msg> rows=queryPage(null,null,"date DESC",1);
        return rows==null?Long.MAX_VALUE:rows.isEmpty()?0:rows.get(0).date;
    }
    List<Msg> after(long id,long date,long before,int limit) {
        return queryPage("(_id > ? OR date > ?) AND _id < ?",
                new String[]{Long.toString(id),Long.toString(date),Long.toString(before)}, "_id DESC", limit);
    }

    /** -1 means the baseline could not be established. Zero is a verified empty inbox. */
    long maxId() {
        if (!canRead()) return -1;
        try (Cursor c = ctx.getContentResolver().query(INBOX, new String[]{"_id"}, null, null, "_id DESC")) {
            if (c == null) return -1;
            return c.moveToFirst() ? c.getLong(0) : 0;
        } catch (RuntimeException unavailable) {
            return -1;
        }
    }

    private List<Msg> query(String where, String[] args, String order, int limit) {
        List<Msg> page = queryPage(where, args, order, limit);
        return page == null ? new ArrayList<>() : page;
    }

    private List<Msg> queryPage(String where, String[] args, String order, int limit) {
        if (!canRead()) return null;
        List<Msg> out = new ArrayList<>();
        String[] cols = {"_id", "address", "body", "date", "date_sent", "sub_id", "read", "seen"};
        try (Cursor c = ctx.getContentResolver().query(INBOX, cols, where, args, order)) {
            if (c == null) return null;
            while (out.size() < limit && c.moveToNext()) {
                Msg m = new Msg();
                m.id = c.getLong(0);
                m.sender = c.getString(1);
                m.body = c.getString(2);
                m.date = c.getLong(3);
                m.sent = c.isNull(4) ? m.date : c.getLong(4);
                m.sub = c.isNull(5) ? -1 : c.getInt(5);
                m.read = c.getInt(6);
                m.seen = c.getInt(7);
                out.add(m);
            }
            return out;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    enum Deleted { REMOVED, STILL_THERE, WAS_GONE, UNKNOWN }

    /**
     * Removes the message, but only if the store still has this very message under its number: the store may
     * give the number of a removed text to a new one, and a list (as in "Clean up") can be minutes old.
     *
     * <p>Android can remove the text and still report an error (its process may end in between), so after a
     * failure the store is asked again. UNKNOWN: it could not be asked; the caller must keep its copy.
     */
    Deleted delete(Msg m, java.util.function.BooleanSupplier allowed) {
        // Android's message store ignores a condition on content://sms/<id>, and a condition on content://sms
        // would leave the conversation list unchanged; so the message is checked first and then removed by its
        // number (under Cleaner's lock, a few milliseconds later).
        Boolean before = exists(m);
        if (before == null) return Deleted.UNKNOWN;
        if (!before || !allowed.getAsBoolean()) return Deleted.WAS_GONE;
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

    /** Re-read the row itself. Some providers ignore selection on an id URI. */
    private Boolean exists(Msg m) {
        try (Cursor c = ctx.getContentResolver().query(Uri.withAppendedPath(Telephony.Sms.CONTENT_URI, Long.toString(m.id)),
                new String[]{"_id", "date", "address", "body", "sub_id", "type"}, null, null, null)) {
            if (c == null) return null;
            return c.moveToFirst() && c.getLong(0) == m.id && c.getLong(1) == m.date
                    && java.util.Objects.equals(c.getString(2), m.sender)
                    && java.util.Objects.equals(c.getString(3), m.body)
                    && (c.isNull(4) ? -1 : c.getInt(4)) == m.sub
                    && c.getInt(5) == Telephony.Sms.MESSAGE_TYPE_INBOX;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Android subscription IDs are not slot numbers. Use only data readable with existing SMS access. */
    java.util.Set<Integer> subscriptions() {
        java.util.Set<Integer> ids = new java.util.TreeSet<>();
        if (!canRead()) return ids;
        try (Cursor c = ctx.getContentResolver().query(INBOX, new String[]{"sub_id"}, null, null, null)) {
            if (c != null) while (c.moveToNext()) ids.add(c.isNull(0) ? -1 : c.getInt(0));
        } catch (RuntimeException unavailable) {
            // Previously protected IDs are still available through Prefs.
        }
        return ids;
    }

    java.util.Map<Long,Msg> batchRows(List<String[]> refs) {
        String[] ids=new String[refs.size()];
        for(int i=0;i<ids.length;i++) ids[i]=refs.get(i)[0];
        String placeholders=String.join(",",java.util.Collections.nCopies(ids.length,"?"));
        List<Msg> rows=queryPage("_id IN ("+placeholders+")",ids,null,ids.length);
        if(rows==null) return null;
        java.util.Map<Long,Msg> out=new java.util.HashMap<>();
        for(Msg m:rows) out.put(m.id,m);
        return out;
    }

    List<Msg> byId(long id) {
        return queryPage("_id = ?", new String[]{Long.toString(id)}, null, 1);
    }

    boolean confirmedAbsent(long date) {
        if (!canRead()) return false;
        try (Cursor c = ctx.getContentResolver().query(INBOX, new String[]{"_id"}, "date=?",
                new String[]{Long.toString(date)}, null)) {
            return c != null && !c.moveToFirst();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /** Do not insert on an inconclusive lookup. A previous insert may already have succeeded. */
    int matches(Vault.Item i) {
        try {
            int matches = 0;
            try (Cursor c = ctx.getContentResolver().query(INBOX, new String[]{"address", "body", "sub_id"},
                    "date = ?", new String[]{Long.toString(i.date)}, null)) {
                if (c == null) return -1;
                while (c.moveToNext()) {
                    if (i.sender.equals(c.isNull(0) ? "" : c.getString(0))
                            && i.body.equals(c.isNull(1) ? "" : c.getString(1))
                            && (i.sub < 0 || (!c.isNull(2) && c.getInt(2) == i.sub))) matches++;
                }
            }
            return matches;
        } catch (RuntimeException unavailable) {
            return -1;
        }
    }

    long restore(Vault.Item i) {
        try {
            ContentValues v = new ContentValues();
            v.put(Telephony.Sms.ADDRESS, i.sender);
            v.put(Telephony.Sms.BODY, i.body);
            v.put(Telephony.Sms.DATE, i.date);
            v.put(Telephony.Sms.DATE_SENT, i.sent);
            if (i.sub >= 0) v.put(Telephony.Sms.SUBSCRIPTION_ID, i.sub);
            v.put(Telephony.Sms.READ, i.read);
            v.put(Telephony.Sms.SEEN, i.seen);
            v.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX);
            Uri row=ctx.getContentResolver().insert(INBOX,v);
            return row==null ? -1 : Long.parseLong(row.getLastPathSegment());
        } catch (RuntimeException unavailable) {
            return -1;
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
