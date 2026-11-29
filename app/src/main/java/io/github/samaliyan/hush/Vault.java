package io.github.samaliyan.hush;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Copies of the removed messages, kept for {@link #KEEP_DAYS} days so a wrong removal can be undone.
 * Stored only inside the app (no internet permission is used for them).
 */
final class Vault extends SQLiteOpenHelper {
    static final int KEEP_DAYS = 7;
    private static final long KEEP_MS = KEEP_DAYS * 24L * 3600_000L;

    static final class Item {
        long id;
        String sender, body, reason;
        long date, removedAt;
    }

    private static Vault instance;

    static synchronized Vault get(Context c) {
        if (instance == null) instance = new Vault(c.getApplicationContext());
        return instance;
    }

    private Vault(Context c) {
        super(c, "vault.db", null, 2);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE removed (_id INTEGER PRIMARY KEY AUTOINCREMENT, sender TEXT NOT NULL, body TEXT NOT NULL,"
                + " date INTEGER NOT NULL, reason TEXT NOT NULL, removed_at INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX removed_at ON removed(removed_at)");
        createActivity(db);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
        if (oldV < 2) createActivity(db);
    }

    private static void createActivity(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE activity (_id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, "
                + "title TEXT NOT NULL, detail TEXT NOT NULL, problem INTEGER NOT NULL DEFAULT 0)");
    }

    // ------------------------------------------------------------------ activity log
    // What Hush did with each incoming text and each cleaning pass, newest first, last ACTIVITY_MAX entries.
    // Shown on the Activity screen so a missed text can be explained from one screenshot.

    static final int ACTIVITY_MAX = 300;

    static final class Event {
        long time;
        String title, detail;
        boolean problem;
    }

    synchronized void log(String title, String detail, boolean problem) {
        try {
            ContentValues v = new ContentValues();
            v.put("time", System.currentTimeMillis());
            v.put("title", title);
            v.put("detail", detail == null ? "" : detail);
            v.put("problem", problem ? 1 : 0);
            SQLiteDatabase db = getWritableDatabase();
            db.insert("activity", null, v);
            db.execSQL("DELETE FROM activity WHERE _id NOT IN (SELECT _id FROM activity ORDER BY _id DESC LIMIT " + ACTIVITY_MAX + ")");
        } catch (Exception ignored) {
            // the log is only a help
        }
    }

    List<Event> events() {
        List<Event> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("activity", new String[]{"time", "title", "detail", "problem"},
                null, null, null, null, "_id DESC", String.valueOf(ACTIVITY_MAX))) {
            while (c.moveToNext()) {
                Event e = new Event();
                e.time = c.getLong(0);
                e.title = c.getString(1);
                e.detail = c.getString(2);
                e.problem = c.getInt(3) != 0;
                out.add(e);
            }
        }
        return out;
    }

    void clearEvents() {
        getWritableDatabase().delete("activity", null, null);
    }

    /**
     * @return the copy's id
     * @throws RuntimeException when the copy could not be written (storage full, database broken): the caller
     *                          must then not remove the text
     */
    long add(String sender, String body, long date, String reason) {
        return add(sender, body, date, reason, System.currentTimeMillis());
    }

    long add(String sender, String body, long date, String reason, long removedAt) {
        ContentValues v = new ContentValues();
        v.put("sender", sender == null ? "" : sender);
        v.put("body", body == null ? "" : body);
        v.put("date", date);
        v.put("reason", reason);
        v.put("removed_at", removedAt);
        return getWritableDatabase().insertOrThrow("removed", null, v);
    }

    /** Newest first; entries older than the keep time are dropped first. */
    List<Item> list() {
        purge();
        List<Item> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("removed", null, null, null, null, null, "removed_at DESC, _id DESC", "1000")) {
            while (c.moveToNext()) {
                Item i = new Item();
                i.id = c.getLong(0);
                i.sender = c.getString(1);
                i.body = c.getString(2);
                i.date = c.getLong(3);
                i.reason = c.getString(4);
                i.removedAt = c.getLong(5);
                out.add(i);
            }
        }
        return out;
    }

    int countSince(long t) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM removed WHERE removed_at >= ?", new String[]{Long.toString(t)})) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    /** @return true when the copy was there (and is now deleted) */
    boolean delete(long id) {
        try {
            return getWritableDatabase().delete("removed", "_id = ?", new String[]{Long.toString(id)}) > 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    void clear() {
        getWritableDatabase().delete("removed", null, null);
    }

    void purge() {
        getWritableDatabase().delete("removed", "removed_at < ?", new String[]{Long.toString(System.currentTimeMillis() - KEEP_MS)});
    }
}
