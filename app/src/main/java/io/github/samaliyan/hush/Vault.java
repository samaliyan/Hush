package io.github.samaliyan.hush;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Copies of the removed messages, kept for the chosen period so a wrong removal can be undone.
 * Stored only inside the app (no internet permission is used for them).
 */
final class Vault extends SQLiteOpenHelper {
    static final int KEEP_DAYS = 7;
    private final Prefs settings;

    static final class Item {
        long id;
        String sender, body, reason;
        long date, removedAt, sent;
        int sub, read, seen;
    }

    private static Vault instance;

    static synchronized Vault get(Context c) {
        if (instance == null) instance = new Vault(c.getApplicationContext());
        return instance;
    }

    private Vault(Context c) {
        super(c, "vault.db", null, 5);
        settings = new Prefs(c);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE removed (_id INTEGER PRIMARY KEY AUTOINCREMENT, sender TEXT NOT NULL, body TEXT NOT NULL,"
                + " date INTEGER NOT NULL, reason TEXT NOT NULL, removed_at INTEGER NOT NULL,"
                + " batch INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX removed_at ON removed(removed_at)");
        createActivity(db);
        upgradeCopies(db);
        createInsights(db);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
        if (oldV < 2) createActivity(db);
        if (oldV < 3) {
            db.execSQL("ALTER TABLE removed ADD COLUMN batch INTEGER NOT NULL DEFAULT 0");
            // up to 1.5 this list held the start of every kept text, login codes and bank texts included
            db.execSQL("DELETE FROM activity");
        }
        if (oldV < 4) upgradeCopies(db);
        if (oldV < 5) createInsights(db);
    }

    private static void upgradeCopies(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE removed ADD COLUMN sent INTEGER");
        db.execSQL("ALTER TABLE removed ADD COLUMN sub INTEGER NOT NULL DEFAULT -1");
        db.execSQL("ALTER TABLE removed ADD COLUMN was_read INTEGER NOT NULL DEFAULT 1");
        db.execSQL("ALTER TABLE removed ADD COLUMN seen INTEGER NOT NULL DEFAULT 1");
        db.execSQL("CREATE INDEX copy_date ON removed(date)");
        db.execSQL("CREATE TABLE protected_sms (date INTEGER, fingerprint TEXT, sub INTEGER,"
                + " PRIMARY KEY(date,fingerprint,sub))");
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
        long cutoff = System.currentTimeMillis() - 30 * 86_400_000L;
        try (Cursor c = getReadableDatabase().query("activity", new String[]{"time", "title", "detail", "problem"},
                null, null, null, null, "_id DESC", String.valueOf(ACTIVITY_MAX))) {
            while (c.moveToNext()) {
                Event e = new Event();
                e.time = c.getLong(0);
                e.title = c.getString(1);
                e.detail = c.getString(2);
                e.problem = c.getInt(3) != 0;
                if (e.time >= cutoff) out.add(e);
            }
        }
        return out;
    }

    void clearEvents() {
        getWritableDatabase().delete("activity", null, null);
    }

    /**
     * @param batch 0, or the number of the "Clean up" that removed it (all texts of one clean-up can be restored together)
     * @return the copy's id
     * @throws RuntimeException when the copy could not be written (storage full, database broken): the caller
     *                          must then not remove the text
     */
    long add(SmsStore.Msg m, String reason, long batch) {
        ContentValues v = new ContentValues();
        v.put("sender", m.sender == null ? "" : m.sender);
        v.put("body", m.body == null ? "" : m.body);
        v.put("date", m.date);
        v.put("sent", m.sent);
        v.put("sub", m.sub);
        v.put("was_read", m.read);
        v.put("seen", m.seen);
        v.put("reason", reason);
        v.put("removed_at", System.currentTimeMillis());
        v.put("batch", batch);
        return getWritableDatabase().insertOrThrow("removed", null, v);
    }

    long find(SmsStore.Msg m) {
        try (Cursor c = getReadableDatabase().query("removed", new String[]{"_id"},
                "date = ? AND sender = ? AND body = ? AND sub = ?",
                new String[]{Long.toString(m.date), m.sender == null ? "" : m.sender,
                        m.body == null ? "" : m.body, Integer.toString(m.sub)}, null, null, null, "1")) {
            return c.moveToFirst() ? c.getLong(0) : -1;
        }
    }

    boolean contains(long id) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT 1 FROM removed WHERE _id=?",
                new String[]{Long.toString(id)})) {
            return c.moveToFirst();
        }
    }

    // Commit protection before writing to the external provider, even if the process dies mid-restore.
    void protect(Item i) {
        getWritableDatabase().execSQL("INSERT OR IGNORE INTO protected_sms(date,fingerprint,sub) VALUES(?,?,?)",
                new Object[]{i.date, MessageIdentity.fingerprint(i.sender, i.body), i.sub});
    }

    boolean protectedSms(SmsStore.Msg m) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT fingerprint FROM protected_sms WHERE date=? AND (sub=-1 OR sub=?)",
                new String[]{Long.toString(m.date), Integer.toString(m.sub)})) {
            if (!c.moveToFirst()) return false;
            String value = MessageIdentity.fingerprint(m.sender, m.body);
            do {
                if (value.equals(c.getString(0))) return true;
            } while (c.moveToNext());
            return false;
        }
    }

    // Rotate through a bounded page. A failed provider query must never revoke protection.
    private long checkedRow;
    void pruneProtection(SmsStore store) {
        List<long[]> rows = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT rowid,date FROM protected_sms WHERE rowid>? ORDER BY rowid LIMIT 32",
                new String[]{Long.toString(checkedRow)})) {
            while (c.moveToNext()) rows.add(new long[]{c.getLong(0), c.getLong(1)});
        }
        for (long[] row : rows) {
            if (store.confirmedAbsent(row[1])) {
                getWritableDatabase().delete("protected_sms", "rowid=? AND date=?",
                        new String[]{Long.toString(row[0]), Long.toString(row[1])});
            }
            checkedRow = row[0];
        }
        if (rows.size() < 32) checkedRow = 0;
    }

    /** The newest {@code limit} copies; copies older than the keep time are dropped first. */
    List<Item> list(int limit) {
        Cleaner.tryPurge(this);
        return items(null, null, "removed_at DESC, _id DESC", limit);
    }

    /** Copies of one clean-up with an id above {@code afterId}, in order of id. */
    List<Item> ofBatch(long batch, long afterId, int limit) {
        return items("batch = ? AND _id > ?", new String[]{Long.toString(batch), Long.toString(afterId)}, "_id", limit);
    }

    private List<Item> items(String where, String[] args, String order, int limit) {
        List<Item> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("removed", new String[]{"_id", "sender", "body", "date", "reason", "removed_at", "sent", "sub", "was_read", "seen"},
                where, args, null, null, order, Integer.toString(limit))) {
            while (c.moveToNext()) {
                Item i = new Item();
                i.id = c.getLong(0);
                i.sender = c.getString(1);
                i.body = c.getString(2);
                i.date = c.getLong(3);
                i.reason = c.getString(4);
                i.removedAt = c.getLong(5);
                i.sent = c.isNull(6) ? i.date : c.getLong(6);
                i.sub = c.getInt(7);
                i.read = c.getInt(8);
                i.seen = c.getInt(9);
                out.add(i);
            }
        }
        return out;
    }

    /** The clean-ups that still have copies, newest first: {number, how many copies, time}. */
    List<long[]> batches() {
        List<long[]> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT batch, COUNT(*), MAX(removed_at) FROM removed WHERE batch > 0"
                + " GROUP BY batch ORDER BY batch DESC", null)) {
            while (c.moveToNext()) out.add(new long[]{c.getLong(0), c.getLong(1), c.getLong(2)});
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

    long latestCopy() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT MAX(_id) FROM removed", null)) {
            return c.moveToFirst() ? c.getLong(0) : 0;
        }
    }

    void clear(long through) {
        getWritableDatabase().delete("removed", "_id <= ?", new String[]{Long.toString(through)});
    }

    /** Deletes expired copies and activity entries older than 30 days. */
    void purge() {
        long now = System.currentTimeMillis();
        SQLiteDatabase db = getWritableDatabase();
        db.delete("removed", "removed_at < ?", new String[]{Long.toString(now - settings.retention() * 86_400_000L)});
        db.delete("daily", "day < ?", new String[]{Long.toString(today() - 89)});
        db.delete("activity", "time < ?", new String[]{Long.toString(now - 30 * 24L * 3600_000L)});
    }

    private static void createInsights(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE review (sms INTEGER PRIMARY KEY, stamp INTEGER NOT NULL, sub INTEGER NOT NULL,"
                + " digest TEXT NOT NULL, score INTEGER NOT NULL, adjustment INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE feedback (pattern TEXT PRIMARY KEY, balance INTEGER NOT NULL, touched INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE daily (day INTEGER, kind TEXT, n INTEGER NOT NULL, PRIMARY KEY(day,kind))");
    }

    static final class Pending {
        final SmsStore.Msg msg;
        final int score, adjustment;
        Pending(SmsStore.Msg m, int score, int adjustment) {
            this.msg = m;
            this.score = score;
            this.adjustment = adjustment;
        }
    }

    private static String[] identity(SmsStore.Msg m) {
        return new String[]{Long.toString(m.id), Long.toString(m.date), Integer.toString(m.sub),
                MessageIdentity.fingerprint(m.sender, m.body)};
    }

    private static final String SAME = "sms=? AND stamp=? AND sub=? AND digest=?";

    boolean pending(SmsStore.Msg m) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT 1 FROM review WHERE " + SAME, identity(m))) {
            return c.moveToFirst();
        }
    }

    void enqueue(SmsStore.Msg m, Rules.Assessment a) {
        if (pending(m)) return;
        getWritableDatabase().execSQL("INSERT OR REPLACE INTO review VALUES(?,?,?,?,?,?)",
                new Object[]{m.id, m.date, m.sub, MessageIdentity.fingerprint(m.sender,m.body), a.score, a.adjustment});
        record("queued");
    }

    void resolve(SmsStore.Msg m) {
        getWritableDatabase().delete("review", SAME, identity(m));
    }

    int waiting() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM review", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    /** Read actual text only on demand. A failed provider query must not discard a decision. */
    List<Pending> waiting(SmsStore store, int limit) {
        List<Pending> result = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT sms, stamp, sub, digest, score, adjustment FROM review ORDER BY stamp DESC,sms DESC", null)) {
            while (result.size() < limit && c.moveToNext()) {
                List<SmsStore.Msg> row = store.byId(c.getLong(0));
                if (row == null) throw new IllegalStateException("SMS unavailable");
                SmsStore.Msg m = row.isEmpty() ? null : row.get(0);
                if (m == null || m.date != c.getLong(1) || m.sub != c.getInt(2)
                        || !MessageIdentity.fingerprint(m.sender,m.body).equals(c.getString(3)) || protectedSms(m)) {
                    getWritableDatabase().delete("review", SAME, new String[]{Long.toString(c.getLong(0)),
                            Long.toString(c.getLong(1)), Integer.toString(c.getInt(2)), c.getString(3)});
                } else result.add(new Pending(m, c.getInt(4), c.getInt(5)));
            }
        }
        return result;
    }

    // One vote adjusts similar messages from this sender by ten points. Ignore variable digits and URLs.
    private static String pattern(String sender, String body) {
        String number = Rules.normalizeNumber(sender);
        String shape = Rules.normalizeText(body).replaceAll("https?://\\S+|www\\.\\S+", "<link>")
                .replaceAll("[0-9]+", "#").replaceAll("\\s+", " ").trim();
        return MessageIdentity.fingerprint(number.isEmpty() ? Rules.nameKey(sender) : number, shape);
    }

    int adjustment(String sender, String body) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT balance FROM feedback WHERE pattern=?",
                new String[]{pattern(sender,body)})) {
            return c.moveToFirst() ? c.getInt(0) * 10 : 0;
        }
    }

    void learn(String sender, String body, int vote) {
        if (!settings.learning()) return;
        try {
            updatePattern(sender, body, vote);
        } catch (RuntimeException unavailable) {
            // A completed restore or review must not be reported as failed because learning failed.
            android.util.Log.w("Hush", "Could not save local feedback");
        }
    }

    private void updatePattern(String sender, String body, int vote) {
        SQLiteDatabase db = getWritableDatabase();
        String key = pattern(sender,body);
        db.execSQL("INSERT OR REPLACE INTO feedback VALUES(?,MAX(-3,MIN(3,COALESCE("
                + "(SELECT balance FROM feedback WHERE pattern=?),0)+?)),?)",
                new Object[]{key,key,vote,System.currentTimeMillis()});
        db.execSQL("DELETE FROM feedback WHERE rowid IN (SELECT rowid FROM feedback ORDER BY touched DESC,rowid DESC LIMIT -1 OFFSET 2000)");
    }

    void forget() { getWritableDatabase().delete("feedback", null, null); }

    int learned() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM feedback WHERE balance<>0", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    static long today() { return java.time.LocalDate.now().toEpochDay(); }

    void record(String kind) {
        try {
            long day = today();
            getWritableDatabase().execSQL("INSERT OR REPLACE INTO daily VALUES(?,?,1+COALESCE("
                    + "(SELECT n FROM daily WHERE day=? AND kind=?),0))", new Object[]{day,kind,day,kind});
        } catch (RuntimeException ignored) {
            // Diagnostics must not interrupt a deletion or recovery.
        }
    }

    java.util.Map<String,int[]> report(int days) {
        long end = today(), start = end - days + 1;
        java.util.Map<String,int[]> result = new java.util.TreeMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT day,kind,n FROM daily WHERE day BETWEEN ? AND ?",
                new String[]{Long.toString(start),Long.toString(end)})) {
            while (c.moveToNext()) {
                result.computeIfAbsent(c.getString(1), k -> new int[days])[(int)(c.getLong(0)-start)] = c.getInt(2);
            }
        }
        return result;
    }

    void clearReport() { getWritableDatabase().delete("daily", null, null); }
}
