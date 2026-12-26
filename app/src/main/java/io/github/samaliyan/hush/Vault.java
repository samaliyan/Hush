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
        long id, source;
        String sender, body, reason;
        long date, removedAt, sent;
        int sub, read, seen, pending, restoreBase, pinned;
    }

    private static Vault instance;

    static synchronized Vault get(Context c) {
        if (instance == null) instance = new Vault(c.getApplicationContext());
        return instance;
    }

    private Vault(Context c) {
        super(c, "vault.db", null, 8);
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
        upgradeSafety(db);
        upgradeSeven(db);
        upgradeEight(db);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
        if(oldV==6 && newV>=7) upgradeSeven(db);
        if (oldV < 2) createActivity(db);
        if (oldV < 3) {
            db.execSQL("ALTER TABLE removed ADD COLUMN batch INTEGER NOT NULL DEFAULT 0");
            // up to 1.5 this list held the start of every kept text, login codes and bank texts included
            db.execSQL("DELETE FROM activity");
        }
        if (oldV < 4) upgradeCopies(db);
        if (oldV < 5 && newV >= 5) createInsights(db);
        if (oldV < 6 && newV >= 6) {
            upgradeSafety(db);
            if(newV>=7) upgradeSeven(db);
            // Old ad snippets may contain sensitive text. Keep titles and timestamps only.
            db.execSQL("UPDATE activity SET detail=''");
        }
        if(oldV<8&&newV>=8)upgradeEight(db);
    }

    private static void upgradeEight(SQLiteDatabase db){
        db.execSQL("CREATE TABLE kept_rows(sms INTEGER PRIMARY KEY,stamp INTEGER,sub INTEGER,digest TEXT)");
        db.execSQL("CREATE TABLE campaigns(shape TEXT,sender TEXT,at INTEGER)");
        db.execSQL("CREATE INDEX campaign_key ON campaigns(shape,at)");
        db.execSQL("CREATE TABLE rules_used(code TEXT PRIMARY KEY,n INTEGER,at INTEGER)");
        db.execSQL("CREATE TABLE decisions(id INTEGER PRIMARY KEY,code TEXT,action TEXT,at INTEGER)");
        db.execSQL("CREATE TABLE journal(id INTEGER PRIMARY KEY,name TEXT,at INTEGER,settings TEXT)");
        db.execSQL("CREATE TABLE variants(pattern TEXT PRIMARY KEY,variant TEXT,kind TEXT)");
        db.execSQL("CREATE INDEX variant_lookup ON variants(variant,kind)");
        db.execSQL("CREATE TABLE keep_undo(sms INTEGER PRIMARY KEY,stamp INTEGER,sub INTEGER,digest TEXT,at INTEGER)");
        db.execSQL("CREATE TABLE votes(id INTEGER PRIMARY KEY,pattern TEXT,vote INTEGER,at INTEGER)");
        db.execSQL("ALTER TABLE history ADD COLUMN actual TEXT");
        db.execSQL("ALTER TABLE history ADD COLUMN category TEXT");
    }
    static String shape(String body){
        String text=URL.matcher(Rules.normalizeText(body)).replaceAll(" link ").replaceAll("[0-9]+","#").replaceAll("[\\p{Punct}،؛]+"," ");
        java.util.Set<String> terms=new java.util.TreeSet<>();
        for(String term:text.split("\\s+"))if(term.length()>1&&!java.util.Arrays.asList("از","در","به","با","برای","the","and").contains(term))terms.add(term);
        return MessageIdentity.fingerprint(domain(body),terms.isEmpty()?Rules.normalizeText(body):String.join(" ",terms));
    }
    boolean held(String body){return settings.p.getBoolean("hold_"+shape(body),false);}
    boolean repeated(String sender,String body){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM campaigns WHERE shape=? AND at>?",
                new String[]{shape(body),Long.toString(System.currentTimeMillis()-604800000L)})){
            return c.moveToFirst()&&c.getInt(0)>=2;
        }
    }
    static final ThreadLocal<Long> group=new ThreadLocal<>();
    void reopen(SmsStore store,long groupId){
        SQLiteDatabase db=getWritableDatabase();
        try(Cursor c=db.rawQuery("SELECT sms,stamp,sub,digest FROM keep_undo WHERE at=?",new String[]{Long.toString(groupId)})){
            while(c.moveToNext()){
                List<SmsStore.Msg> found=store.byId(c.getLong(0));
                if(found==null||found.isEmpty())continue;
                SmsStore.Msg m=found.get(0);
                if(c.getLong(1)!=m.date||c.getInt(2)!=m.sub||!identity(m)[3].equals(c.getString(3)))continue;
                db.beginTransaction();
                try{
                    enqueue(m,settings.at(settings.rules(),this,m,false,settings.plans()));
                    db.delete("kept_rows",SAME,identity(m));
                    db.delete("keep_undo",SAME,identity(m));
                    db.setTransactionSuccessful();
                }finally{db.endTransaction();}
            }
        }
    }
    void protectRow(SmsStore.Msg m){
        getWritableDatabase().execSQL("INSERT OR REPLACE INTO kept_rows VALUES(?,?,?,?)",(Object[])identity(m));
    }
    private static void upgradeSeven(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE removed ADD COLUMN receipt INTEGER NOT NULL DEFAULT -1");
        db.execSQL("ALTER TABLE removed ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE review ADD COLUMN evidence TEXT");
        db.execSQL("ALTER TABLE simulation ADD COLUMN evidence TEXT");
        db.execSQL("ALTER TABLE feedback ADD COLUMN positives INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE feedback ADD COLUMN negatives INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE feedback ADD COLUMN stamps TEXT NOT NULL DEFAULT ''");
        db.execSQL("CREATE TABLE undo AS SELECT * FROM feedback WHERE 0");
        db.execSQL("CREATE TABLE delay (sms INTEGER PRIMARY KEY,stamp INTEGER,digest TEXT,sub INTEGER,due INTEGER)");
        db.execSQL("CREATE TABLE history (id INTEGER PRIMARY KEY,sender TEXT,sub INTEGER,kind TEXT,at INTEGER)");
        db.execSQL("CREATE INDEX history_time ON history(at)");
        db.execSQL("CREATE INDEX history_sender ON history(sender,id)");
    }

    private static void upgradeSafety(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE removed ADD COLUMN source INTEGER NOT NULL DEFAULT -1");
        db.execSQL("ALTER TABLE removed ADD COLUMN pending INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE removed ADD COLUMN restore_base INTEGER NOT NULL DEFAULT -1");
        db.execSQL("CREATE INDEX recovery ON removed(pending,restore_base)");
        db.execSQL("ALTER TABLE feedback ADD COLUMN sender TEXT NOT NULL DEFAULT ''");
        db.execSQL("ALTER TABLE feedback ADD COLUMN domain TEXT NOT NULL DEFAULT ''");
        db.execSQL("ALTER TABLE feedback ADD COLUMN sub INTEGER NOT NULL DEFAULT -1");
        db.execSQL("ALTER TABLE feedback ADD COLUMN votes INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE feedback ADD COLUMN disabled INTEGER NOT NULL DEFAULT 0");
        // Generic 2.0 link hashes cannot be assigned a verified host. Retain them only for inspection.
        db.execSQL("UPDATE feedback SET disabled=1");
        db.execSQL("CREATE TABLE simulation (sms INTEGER PRIMARY KEY,stamp INTEGER,digest TEXT,action TEXT,score INTEGER)");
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
        v.put("source",m.id);
        v.put("pending",m.id > 0 ? 1 : 0);
        return getWritableDatabase().insertOrThrow("removed", null, v);
    }

    long find(SmsStore.Msg m) { return find(m,false); }
    long find(SmsStore.Msg m,boolean incompleteOnly) {
        try (Cursor c = getReadableDatabase().query("removed", new String[]{"_id"},
                "date = ? AND sender = ? AND body = ? AND sub = ? AND source = ?" + (incompleteOnly?" AND pending=1":""),
                new String[]{Long.toString(m.date), m.sender == null ? "" : m.sender,
                        m.body == null ? "" : m.body, Integer.toString(m.sub), Long.toString(m.id)}, null, null, null, "1")) {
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
        try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM kept_rows WHERE "+SAME,identity(m))){
            if(c.moveToFirst())return true;
        }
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

    List<Item> items(String where, String[] args, String order, int limit) {
        List<Item> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("removed", new String[]{"_id", "sender", "body", "date", "reason", "removed_at", "sent", "sub", "was_read", "seen", "source", "pending", "restore_base","pinned"},
                where, args, null, null, order, limit==0?null:Integer.toString(limit))) {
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
                i.source = c.getLong(10);
                i.pending = c.getInt(11);
                i.restoreBase = c.getInt(12);
                i.pinned=c.getInt(13);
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
        getWritableDatabase().delete("removed", "pinned=0 AND pending=0 AND restore_base<0 AND _id <= ?", new String[]{Long.toString(through)});
    }

    /** Deletes expired copies and activity entries older than 30 days. */
    void purge() {
        long now = System.currentTimeMillis();
        SQLiteDatabase db = getWritableDatabase();
        db.execSQL("DELETE FROM variants WHERE pattern NOT IN (SELECT pattern FROM feedback)");
        db.delete("removed", "pinned=0 AND pending=0 AND restore_base<0 AND removed_at < ?", new String[]{Long.toString(now - settings.retention() * 86_400_000L)});
        long cutoff=now-settings.p.getLong("history_days",90)*86400000L;
        for(String table:new String[]{"history","campaigns","decisions","votes","journal","keep_undo"})
            db.delete(table,"at<?",new String[]{Long.toString(cutoff)});
        settings.p.edit().putLong("last_cleanup",now).apply();
        db.delete("undo","touched<?",new String[]{Long.toString(now-180*86400000L)});
        db.delete("feedback","touched<?",new String[]{Long.toString(now-180*86400000L)});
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
        Rules.Assessment decision;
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

    private static String snapshot(Rules.Assessment a){
        StringBuilder b=new StringBuilder(a.action.name()+","+a.verdict.reason.name()+","+a.raw+","+a.adjustment);
        for(int n:a.parts)b.append(",").append(n);
        b.append(",").append(a.reviewThreshold).append(",").append(a.removeThreshold).append(",").append(a.original).append(",").append(a.category).append(",").append(a.rule);
        return b.toString();
    }
    private static Pending saved(SmsStore.Msg m,int score,int adjustment,String data){
        Pending row=new Pending(m,score,adjustment);
        if(data!=null){
            String[] f=data.split(",");
            int[] parts=new int[8];
            for(int i=0;i<8;i++)parts[i]=Integer.parseInt(f[4+i]);
            row.decision=new Rules.Assessment(Rules.Action.valueOf(f[0]),Rules.Reason.valueOf(f[1]),score,
                Integer.parseInt(f[3])).evidence(parts,Integer.parseInt(f[2]));
            if(f.length>=16){
                row.decision.reviewThreshold=Integer.parseInt(f[12]);row.decision.removeThreshold=Integer.parseInt(f[13]);
                row.decision.original=Rules.Action.valueOf(f[14]);row.decision.category=Rules.Category.valueOf(f[15]);
                if(f.length>16)row.decision.rule=f[16];
            }
        }
        return row;
    }
    void enqueue(SmsStore.Msg m, Rules.Assessment a) {
        if (pending(m)) return;
        if(a.action==Rules.Action.REMOVE){
            Rules.Assessment review=new Rules.Assessment(Rules.Action.REVIEW,Rules.Reason.REVIEW,a.score,a.adjustment).evidence(a.parts,a.raw);
            review.original=a.action;review.category=a.category;review.rule=a.rule;
            review.reviewThreshold=a.reviewThreshold;review.removeThreshold=a.removeThreshold;a=review;
        }
        getWritableDatabase().execSQL("INSERT OR REPLACE INTO review VALUES(?,?,?,?,?,?,?)",
                new Object[]{m.id, m.date, m.sub, MessageIdentity.fingerprint(m.sender,m.body), a.score, a.adjustment,snapshot(a)});
        record("queued");
    }

    void resolve(SmsStore.Msg m) {
        getWritableDatabase().delete("review", SAME, identity(m));
    }

    private long checkedSms;
    void syncQueue(SmsStore store) {
        List<String[]> refs=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT sms,stamp,sub,digest FROM review WHERE sms>? ORDER BY sms LIMIT 64",
                new String[]{Long.toString(checkedSms)})) {
            while(c.moveToNext()) refs.add(new String[]{Long.toString(c.getLong(0)),Long.toString(c.getLong(1)),
                    Integer.toString(c.getInt(2)),c.getString(3)});
        }
        if(refs.isEmpty()) { checkedSms=0; return; }
        java.util.Map<Long,SmsStore.Msg> live=store.batchRows(refs);
        if(live==null) return;
        for(String[] ref:refs) {
            checkedSms=Long.parseLong(ref[0]);
            SmsStore.Msg row=live.get(checkedSms);
            if(row==null || !java.util.Arrays.equals(identity(row),ref) || settings.protectedSims().contains(row.sub)
                    || Prefs.shield(settings.at(settings.rules(),this,row,false,settings.plans()))
                    || store.contact(row.sender)==SmsStore.Contact.YES)
                getWritableDatabase().delete("review",SAME,ref);
        }
        if(refs.size()<64) checkedSms=0;
    }

    int waiting() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM review", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    /** Read actual text only on demand. A failed provider query must not discard a decision. */
    List<Pending> waiting(SmsStore store, int limit) {
        return page(store,limit,0,false,false,x->true);
    }

    List<Pending> page(SmsStore store,int limit,int skip,boolean oldest,boolean score,java.util.function.Predicate<Pending> filter){
        List<Pending> rows=new ArrayList<>();
        String order=score?"score DESC, stamp DESC":oldest?"stamp ASC":"stamp DESC";
        try(Cursor c=getReadableDatabase().rawQuery("SELECT sms,stamp,sub,digest,score,adjustment,evidence FROM review ORDER BY "+order+",sms DESC",null)){
            while(rows.size()<limit){
                List<String[]> refs=new ArrayList<>();
                while(refs.size()<64 && c.moveToNext())refs.add(new String[]{c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4),c.getString(5),c.getString(6)});
                if(refs.isEmpty())break;
                java.util.Map<Long,SmsStore.Msg> found=store.batchRows(refs);
                if(found==null)throw new IllegalStateException("SMS unavailable");
                for(String[] ref:refs){
                    SmsStore.Msg m=found.get(Long.parseLong(ref[0]));
                    String[] key=java.util.Arrays.copyOf(ref,4);
                    if(m==null||!java.util.Arrays.equals(identity(m),key)||protectedSms(m)){
                        getWritableDatabase().delete("review",SAME,key);continue;
                    }
                    Pending item=saved(m,Integer.parseInt(ref[4]),Integer.parseInt(ref[5]),ref[6]);
                    if(filter.test(item)&&skip--<=0)rows.add(item);
                    if(rows.size()==limit)break;
                }
                if(refs.size()<64)break;
            }
        }
        return rows;
    }

    static final class PatternInfo {
        String key, sender, domain;
        int balance, sub, votes, positives, negatives, effect;
        long touched;
        boolean disabled;
    }

    private static final java.util.regex.Pattern URL = java.util.regex.Pattern.compile(
            "(?i)(?:https?://|www\\.)[^\\s]+|\\b[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.[a-z]{2,}(?:/\\S*)?");
    static String domain(String body) {
        java.util.regex.Matcher m = URL.matcher(Rules.normalizeText(body));
        java.util.Set<String> hosts = new java.util.TreeSet<>();
        while (m.find()) {
            String link = m.group();
            try {
                String host = java.net.URI.create(link.contains("://") ? link : "https://" + link).getHost();
                hosts.add(host == null ? MessageIdentity.fingerprint("",link) : host);
            } catch (IllegalArgumentException ex) { hosts.add(MessageIdentity.fingerprint("",link)); }
        }
        return String.join(", ", hosts);
    }

    static String pattern(String sender, String body) { return pattern(sender,body,-1); }
    private static String pattern(String sender,String body,int sub) {
        String number = Rules.normalizeNumber(sender);
        String shape = URL.matcher(Rules.normalizeText(body)).replaceAll("<link>").replaceAll("[0-9]+","#");
        return MessageIdentity.fingerprint((number.isEmpty() ? Rules.nameKey(sender) : number) + "|" + sub,
                domain(body) + "|" + shape);
    }

    static int decayed(int balance,long age) {
        long days = Math.max(0,age)/86400000L;
        int percent = days < 30 ? 100 : days < 60 ? 75 : days < 90 ? 50 : days < 180 ? 25 : 0;
        return balance * percent / 10;
    }

    private static List<Long> timestamps(int balance,long touched,String stamps){
        List<Long> out=new ArrayList<>();
        if(stamps!=null&&!stamps.isEmpty())for(String stamp:stamps.split(","))out.add(Math.min(touched,Long.parseLong(stamp)));
        while(out.size()<Math.abs(balance))out.add(touched);
        return out;
    }
    private static int effect(int balance,long touched,String stamps){
        long now=System.currentTimeMillis();int weight=0;
        for(long stamp:timestamps(balance,touched,stamps))weight+=decayed(10,now-stamp);
        return Integer.signum(balance)*weight/10;
    }
    int adjustment(String sender,String body) { return adjustment(sender,body,-1); }
    int adjustment(String sender,String body,int sub) {
        if (settings.muted(sender)) return 0;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT balance,touched,stamps FROM feedback WHERE pattern=? AND disabled=0",
                new String[]{pattern(sender,body,settings.splitSim()?sub:-1)})) {
            if(c.moveToFirst())return effect(c.getInt(0),c.getLong(1),c.getString(2));
        }
        // Similarity can reduce the score, never promote automatic deletion.
        if(!settings.p.getBoolean("variants",true))return 0;
        String variant=MessageIdentity.fingerprint(Prefs.canonical(sender)+"|"+(settings.splitSim()?sub:-1),shape(body));
        try(Cursor c=getReadableDatabase().rawQuery("SELECT balance,touched,stamps FROM variants JOIN feedback USING(pattern) WHERE variant=? AND kind=? AND disabled=0 ORDER BY touched DESC LIMIT 1",
                new String[]{variant,Rules.protectedPart(body).name()})){
            return c.moveToFirst()?Math.max(-10,Math.min(0,effect(c.getInt(0),c.getLong(1),c.getString(2)))):0;
        }
    }

    void learn(String sender,String body,int vote) { learn(sender,body,vote,-1); }
    static final ThreadLocal<Boolean> suppress=new ThreadLocal<>();
    void learn(String sender,String body,int vote,int sub) {
        if(Boolean.TRUE.equals(suppress.get()))return;
        if(Rules.protectedPart(body)!=Rules.Category.UNKNOWN||Rules.risk(body))return;
        if (!settings.learning() || settings.muted(sender)) return;
        try { updatePattern(sender,body,vote,sub); }
        catch (RuntimeException unavailable) { android.util.Log.w("Hush","Could not save local feedback"); }
    }

    private void updatePattern(String sender,String body,int vote,int sub) {
        SQLiteDatabase db = getWritableDatabase();
        int slot = settings.splitSim()?sub:-1;
        String key = pattern(sender,body,slot);
        long now = System.currentTimeMillis();
        db.execSQL("INSERT OR IGNORE INTO feedback(pattern,balance,touched,sender,domain,sub) VALUES(?,0,?,?,?,?)",
                new Object[]{key,now,sender==null?"":sender,domain(body),slot});
        db.execSQL("INSERT OR REPLACE INTO variants VALUES(?,?,?)",new Object[]{key,
                MessageIdentity.fingerprint(Prefs.canonical(sender)+"|"+slot,shape(body)),Rules.protectedPart(body).name()});
        vote(db,key,vote,now);
    }
    private void vote(SQLiteDatabase db,String key,int vote,long now){
        boolean own=!db.inTransaction();
        if(own)db.beginTransaction();
        try{
        db.delete("undo",null,null);
        db.execSQL("INSERT INTO votes(pattern,vote,at) VALUES(?,?,?)",new Object[]{key,vote,now});
        db.execSQL("DELETE FROM votes WHERE id IN (SELECT id FROM votes WHERE pattern=? ORDER BY id DESC LIMIT -1 OFFSET 30)",new Object[]{key});
        db.execSQL("INSERT INTO undo SELECT * FROM feedback WHERE pattern=?",new Object[]{key});
        db.execSQL("UPDATE feedback SET positives=positives+?, negatives=negatives+? WHERE pattern=? AND disabled=0",
            new Object[]{vote>0?1:0,vote<0?1:0,key});
        try(Cursor row=db.rawQuery("SELECT balance,touched,stamps FROM undo WHERE disabled=0",null)){
            if(row.moveToFirst()){
                int balance=row.getInt(0);
                List<Long> stamps=timestamps(balance,row.getLong(1),row.getString(2));
                stamps.removeIf(stamp->now-stamp>=180*86400000L);
                if(!stamps.isEmpty()&&Integer.signum(balance)!=vote)stamps.remove(stamps.size()-1);
                else{
                    if(stamps.size()==3)stamps.remove(0);
                    stamps.add(now);balance=vote;
                }
                StringBuilder encoded=new StringBuilder();
                for(long stamp:stamps){if(encoded.length()>0)encoded.append(",");encoded.append(stamp);}
                db.execSQL("UPDATE feedback SET balance=?,stamps=?,votes=votes+1,touched=? WHERE pattern=?",
                    new Object[]{Integer.signum(balance)*stamps.size(),encoded.toString(),now,key});
            }
        }
        db.execSQL("DELETE FROM feedback WHERE rowid IN (SELECT rowid FROM feedback ORDER BY touched DESC,rowid DESC LIMIT -1 OFFSET 2000)");
        if(own)db.setTransactionSuccessful();
        }finally{if(own)db.endTransaction();}
    }

    void undo(){
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            db.execSQL("DELETE FROM votes WHERE id=(SELECT MAX(id) FROM votes WHERE pattern IN (SELECT pattern FROM undo))");
            db.execSQL("INSERT OR REPLACE INTO feedback SELECT * FROM undo WHERE votes>0");
            db.execSQL("DELETE FROM feedback WHERE pattern IN (SELECT pattern FROM undo WHERE votes=0)");
            db.delete("undo",null,null);db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }

    List<PatternInfo> patterns() {
        List<PatternInfo> out = new ArrayList<>();
        try (Cursor c=getReadableDatabase().rawQuery("SELECT pattern,sender,domain,sub,balance,votes,touched,disabled,positives,negatives,stamps FROM feedback ORDER BY touched DESC",null)) {
            while(c.moveToNext()) {
                PatternInfo p=new PatternInfo();
                p.key=c.getString(0); p.sender=c.getString(1); p.domain=c.getString(2); p.sub=c.getInt(3);
                p.balance=c.getInt(4); p.votes=c.getInt(5); p.touched=c.getLong(6); p.disabled=c.getInt(7)!=0;p.positives=c.getInt(8);p.negatives=c.getInt(9);p.effect=effect(p.balance,p.touched,c.getString(10));
                out.add(p);
            }
        }
        return out;
    }

    void correct(String key,int vote) {
        vote(getWritableDatabase(),key,vote,System.currentTimeMillis());
    }

    void forget(String key) {
        SQLiteDatabase db=getWritableDatabase();
        String sender=null;
        try(Cursor c=db.rawQuery("SELECT sender FROM feedback WHERE pattern=?",new String[]{key})) {
            if(c.moveToFirst()) sender=c.getString(0);
        }
        db.delete("variants","pattern=?",new String[]{key});
        db.delete("votes","pattern=?",new String[]{key});
        db.delete("undo","pattern=?",new String[]{key});
        db.delete("feedback","pattern=?",new String[]{key});
        if(sender!=null && settings.muted(sender)) {
            try(Cursor c=db.rawQuery("SELECT 1 FROM feedback WHERE sender=?",new String[]{sender})) {
                if(!c.moveToFirst()) settings.mute(sender,false);
            }
        }
    }

    void forget() {
        for (PatternInfo item:patterns()) if(settings.muted(item.sender)) settings.mute(item.sender,false);
        getWritableDatabase().delete("variants",null,null);
        getWritableDatabase().delete("votes",null,null);
        getWritableDatabase().delete("undo",null,null);
        getWritableDatabase().delete("feedback", null, null);
    }

    int learned() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM feedback WHERE balance<>0 AND disabled=0", null)) {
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

    void event(SmsStore.Msg m,String action){
        if(!settings.p.getBoolean("history_enabled",true))return;
        try{
            getWritableDatabase().execSQL("INSERT INTO decisions(code,action,at) VALUES(?,?,?)",
                new Object[]{MessageIdentity.fingerprint(m.sender,""),action,System.currentTimeMillis()});
        }catch(RuntimeException ignored){}
    }
    void observe(String sender,String body,int sub,Rules.Assessment a){
        long now=System.currentTimeMillis();
        SQLiteDatabase db=getWritableDatabase();
        if(settings.p.getBoolean("history_enabled",true)&&!Prefs.shield(a)&&a.action!=Rules.Action.KEEP){
            db.execSQL("INSERT INTO campaigns VALUES(?,?,?)",new Object[]{shape(body),MessageIdentity.fingerprint(sender,""),now});
        }
        if(settings.p.getBoolean("history_enabled",true)&&!a.rule.isEmpty())db.execSQL("INSERT OR REPLACE INTO rules_used VALUES(?,COALESCE((SELECT n FROM rules_used WHERE code=?),0)+1,?)",
            new Object[]{a.rule,a.rule,now});
        history(sender,sub,a);
    }
    void history(String sender,int sub,Rules.Assessment a){
        if(!settings.p.getBoolean("history_enabled",true))return;
        getWritableDatabase().execSQL("INSERT INTO history(sender,sub,kind,at,actual,category) VALUES(?,?,?,?,?,?)",
            new Object[]{sender,sub,a.action.name(),System.currentTimeMillis(),
                settings.trial()?"TRIAL":!settings.enabled()||settings.protectedSims().contains(sub)?"KEEP":
                a.action!=Rules.Action.REMOVE?a.action.name():settings.delay()<0?"REVIEW":settings.delay()>0?"DELAY":"CANDIDATE",a.category.name()});
    }
    int delayCount(){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM delay",null)){return c.moveToFirst()?c.getInt(0):0;}
    }
    List<SmsStore.Msg> due(SmsStore store,long now){
        List<String[]> refs=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT sms,stamp,sub,digest FROM delay WHERE due<=? ORDER BY due LIMIT 100",
                new String[]{Long.toString(now)})){
            while(c.moveToNext())refs.add(new String[]{c.getString(0),c.getString(1),c.getString(2),c.getString(3)});
        }
        List<SmsStore.Msg> result=new ArrayList<>();
        if(refs.isEmpty())return result;
        java.util.Map<Long,SmsStore.Msg> found=store.batchRows(refs);
        if(found==null)return null;
        for(String[] ref:refs){
            SmsStore.Msg m=found.get(Long.parseLong(ref[0]));
            if(m!=null&&java.util.Arrays.equals(identity(m),ref))result.add(m);
            else getWritableDatabase().delete("delay",SAME,ref);
        }
        return result;
    }
    long nextDelay(){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT due FROM delay ORDER BY due LIMIT 1",null)){
            return c.moveToFirst()?Math.max(1000,c.getLong(0)-System.currentTimeMillis()):-1;
        }
    }
    void postpone(SmsStore.Msg m,long ms){
        String[] ref=identity(m);
        getWritableDatabase().execSQL("UPDATE delay SET due=? WHERE "+SAME,
            new Object[]{System.currentTimeMillis()+ms,ref[0],ref[1],ref[2],ref[3]});
    }
    void closeAmbiguous(long id){
        getWritableDatabase().execSQL("UPDATE removed SET pinned=1,restore_base=-1,receipt=-1 WHERE _id=? AND restore_base>=0",new Object[]{id});
    }
    boolean delayed(SmsStore.Msg m){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM delay WHERE "+SAME,identity(m))){return c.moveToFirst();}
    }
    long defer(SmsStore.Msg m,long ms){
        String[] ref=identity(m);
        try(Cursor c=getReadableDatabase().rawQuery("SELECT due FROM delay WHERE "+SAME,ref)){
            if(c.moveToFirst())return c.getLong(0)-System.currentTimeMillis();
        }
        getWritableDatabase().execSQL("INSERT OR REPLACE INTO delay(sms,stamp,sub,digest,due) VALUES(?,?,?,?,?)",
            new Object[]{m.id,m.date,m.sub,ref[3],System.currentTimeMillis()+ms});
        return ms;
    }
    void cancelDelay(SmsStore.Msg m){getWritableDatabase().delete("delay",SAME,identity(m));}
    void clearHistory(){
        for(String t:new String[]{"history","campaigns","decisions","rules_used"})getWritableDatabase().delete(t,null,null);
    }
    void clearReport() { clearHistory(); getWritableDatabase().delete("daily", null, null); }

    void simulate(SmsStore.Msg m, Rules.Assessment a) {
        getWritableDatabase().execSQL("INSERT OR IGNORE INTO simulation VALUES(?,?,?,?,?,?)",
                new Object[]{m.id,m.date,MessageIdentity.fingerprint(m.sender,m.body),a.action.name(),a.score,snapshot(a)});
    }

    int simulated(String action) {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM simulation WHERE action=?",new String[]{action})) {
            return c.moveToFirst()?c.getInt(0):0;
        }
    }

    void clearSimulation() { getWritableDatabase().delete("simulation",null,null); }

    List<Pending> simulatedRows(SmsStore store,String action,int limit) {
        List<Pending> rows=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT sms,stamp,digest,score,evidence FROM simulation WHERE action=? ORDER BY stamp DESC",new String[]{action})){
            while(rows.size()<limit){
                List<String[]> refs=new ArrayList<>();
                while(refs.size()<64&&c.moveToNext())refs.add(new String[]{c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4)});
                if(refs.isEmpty())break;
                java.util.Map<Long,SmsStore.Msg> found=store.batchRows(refs);
                if(found==null)throw new IllegalStateException("SMS unavailable");
                for(String[] ref:refs){
                    SmsStore.Msg m=found.get(Long.parseLong(ref[0]));
                    if(m!=null&&m.date==Long.parseLong(ref[1])&&ref[2].equals(MessageIdentity.fingerprint(m.sender,m.body)))
                        rows.add(saved(m,Integer.parseInt(ref[3]),0,ref[4]));
                    if(rows.size()==limit)break;
                }
                if(refs.size()<64)break;
            }
        }
        return rows;
    }

    int sum(String kind,int days) {
        int n=0;
        int[] counts=report(days).get(kind);
        if(counts!=null) for(int x:counts) n+=x;
        return n;
    }

    void finishRemoval(long id,SmsStore.Msg m,String reason) {
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            db.execSQL("UPDATE removed SET pending=0 WHERE _id=?",new Object[]{id});
            if ("REVIEW".equals(reason)) {
                resolve(m);
                record("confirmed");
                learn(m.sender,m.body,1,m.sub);
            }
            settings.p.edit().putLong("last_removed",System.currentTimeMillis()).apply();
            event(m,"REMOVED");
            record("removed");
            record("reason."+reason);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    void keep(SmsStore.Msg m,Item item) {
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            protectRow(m);
            if(group.get()!=null)db.execSQL("INSERT OR REPLACE INTO keep_undo VALUES(?,?,?,?,?)",
                new Object[]{m.id,m.date,m.sub,identity(m)[3],group.get()});
            resolve(m);
            event(m,"KEPT");
            record("saved");
            learn(m.sender,m.body,-1,m.sub);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    int prepareRestore(Item i,int matches) {
        SQLiteDatabase db=getWritableDatabase();
        db.execSQL("UPDATE removed SET restore_base=? WHERE _id=? AND restore_base<0 AND pending=0",
                new Object[]{matches,i.id});
        try(Cursor c=db.rawQuery("SELECT restore_base FROM removed WHERE _id=?",new String[]{Long.toString(i.id)})) {
            return c.moveToFirst()?c.getInt(0):-1;
        }
    }

    boolean confirmed(Item i,SmsStore store) {
        long row;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT receipt FROM removed WHERE _id=?",new String[]{Long.toString(i.id)})){
            if(!c.moveToFirst() || (row=c.getLong(0))<0) return false;
        }
        List<SmsStore.Msg> found=store.byId(row);
        return found!=null && !found.isEmpty() && Cleaner.same(found.get(0),i.sender,i.body,i.date,i.sub<0?found.get(0).sub:i.sub);
    }
    void receipt(Item i,long row) {
        getWritableDatabase().execSQL("UPDATE removed SET receipt=? WHERE _id=?",new Object[]{row,i.id});
    }

    boolean finishRestore(Item i) {
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            if(!delete(i.id)) return false;
            settings.p.edit().putLong("last_restored",System.currentTimeMillis()).apply();
            record("restored");
            learn(i.sender,i.body,-1,i.sub);
            db.setTransactionSuccessful();
            return true;
        } finally { db.endTransaction(); }
    }

    // Only reconcile observed provider effects. Never replay a destructive operation after restart.
    void reconcile(SmsStore store) {
        for(Item i:items("pending=1 OR restore_base>=0",null,"_id",Integer.MAX_VALUE)) {
            if(i.pending==1) {
                List<SmsStore.Msg> current=store.byId(i.source);
                if(current==null) continue;
                if(!current.isEmpty() && Cleaner.same(current.get(0),i.sender,i.body,i.date,i.sub)) {
                    delete(i.id);
                    continue;
                }
                SmsStore.Msg m=new SmsStore.Msg();
                m.id=i.source; m.sender=i.sender; m.body=i.body; m.date=i.date; m.sub=i.sub;
                finishRemoval(i.id,m,i.reason);
            } else {
                if(confirmed(i,store)) finishRestore(i);
            }
        }
    }
}
