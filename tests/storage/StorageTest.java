package io.github.samaliyan.hush;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

class Lang { static Context wrap(Context c) { return c; } }
class NotifListener { static void cancelMatching() {} }
class R {
    static class string { static int log_found_by, log_could_not, your_sms_app; }
    static class plurals { static int log_refused, log_removed, log_cleaned; }
}

public final class StorageTest {
    private static int cases;
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        cases++;
    }
    private static long count(SQLiteDatabase db, String table) {
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + table, null)) {
            c.moveToFirst();
            return c.getLong(0);
        }
    }
    private static void send(Context c, long date, String text) {
        c.inbox.execSQL("INSERT INTO sms(address,body,date,date_sent,sub_id,read,seen,type)"
                + " VALUES('10001234',?,?,?,2,0,0,1)", text, date, date-12);
    }

    public static void main(String[] args) throws Exception {
        Context c = new Context();
        Vault v = Vault.get(c);
        Prefs prefs = new Prefs(c);
        SmsStore store = new SmsStore(c);
        SQLiteDatabase db = v.getWritableDatabase();
        check(store.maxId() == 0, "verified empty inbox");
        String ad = "حراج ویژه لغو11";
        long old = System.currentTimeMillis() - 15000;
        send(c, old, ad);
        c.read = false;
        Cleaner.startFromNow(c);
        check(prefs.activeSince()==0 && store.maxId()<0, "no read access");
        c.read = true;
        c.unavailable = true;
        Cleaner.startFromNow(c);
        check(prefs.activeSince()==0 && store.maxId()<0, "null cursor");
        c.unavailable = false;
        check(Cleaner.autoPass(c,1).removed==0 && prefs.baselineId()==1, "retry baseline");
        long now = System.currentTimeMillis()+10;
        send(c,now,ad);
        for (int n=1;n<=2200;n++) send(c,now+n,"hello");
        check(Cleaner.autoPass(c,1).removed==0 && prefs.scanBefore()!=Long.MAX_VALUE, "save page cursor");
        check(Cleaner.autoPass(c,1).removed==1, "reach advertisement behind 2200 kept messages");
        check(count(c.inbox,"sms WHERE _id=1")==1, "pre-activation message untouched");
        String hidden = "Sensitive notification content hidden";
        check(Cleaner.hiddenRemoved(c, "Messages", hidden, now), "hidden notification confirmed");
        send(c,now,"retained");
        check(!Cleaner.hiddenRemoved(c, "Messages", hidden, now), "same-time retained text veto");
        c.inbox.execSQL("DELETE FROM sms WHERE body='retained'");
        Vault.Item copy = v.list(1).get(0);
        check(copy.date==now && copy.sent==now-12 && copy.read==0 && copy.seen==0 && copy.sub==2, "copy metadata");
        db.execSQL("CREATE TRIGGER refuse BEFORE DELETE ON removed BEGIN SELECT RAISE(FAIL,'busy'); END");
        check(!Restorer.one(c,copy,false), "failed vault delete reported");
        check(v.contains(copy.id) && count(c.inbox,"sms")==2202, "recoverable insert");
        db.execSQL("DROP TRIGGER refuse");
        check(Restorer.one(c,copy,false) && count(c.inbox,"sms")==2202, "retry without duplicate");
        check(!Restorer.one(c,copy,false), "stale item");
        SmsStore.Msg restored = store.newest(1).get(0);
        check(restored.date==now && restored.sent==now-12 && restored.sub==2 && restored.read==0 && restored.seen==0, "metadata restored");
        send(c,now+3000,ad);
        check(Cleaner.autoPass(c,1).removed==1 && count(c.inbox,"sms WHERE date="+now)==1, "protect only restored occurrence");
        c.unavailable = true;
        Cleaner.maintenance(c);
        check(v.protectedSms(restored), "keep protection on failed query");
        c.unavailable = false;
        c.inbox.execSQL("DELETE FROM sms WHERE date=?",now);
        Cleaner.maintenance(c);
        check(!v.protectedSms(restored), "prune stale protection");
        long boundary = Cleaner.clearBoundary(v);
        send(c,now+4000,ad);
        c.beforeDelete = () -> prefs.setEnabled(false);
        check(Cleaner.autoPass(c,1).removed==0 && v.countSince(0)==1, "pause before provider delete");
        c.beforeDelete = () -> {};
        prefs.setEnabled(true);
        check(Cleaner.autoPass(c,1).removed==1, "resume");
        Cleaner.clearCopies(v,boundary);
        check(v.countSince(0)==1, "new copy survives old confirmation");
        Cleaner.LOCK.lock();
        try {
            java.util.concurrent.FutureTask<Long> snapshot = new java.util.concurrent.FutureTask<>(() -> Cleaner.clearBoundary(v));
            new Thread(snapshot).start();
            check(snapshot.get(2, java.util.concurrent.TimeUnit.SECONDS)==-1, "lock excludes concurrent snapshot");
        } finally { Cleaner.LOCK.unlock(); }
        db.execSQL("CREATE TRIGGER full BEFORE INSERT ON removed BEGIN SELECT RAISE(FAIL,'full'); END");
        send(c,now+5000,ad);
        check(Cleaner.autoPass(c,1).denied==1 && count(c.inbox,"sms WHERE date="+(now+5000))==1, "backup failure");
        db.execSQL("DROP TRIGGER full");
        SmsStore.Msg retry = store.newest(1).get(0);
        long oldCopy = v.add(retry,"AD_LINE",0);
        check(Cleaner.autoPass(c,1).removed==1, "retry interrupted removal");
        Cleaner.clearCopies(v,oldCopy);
        check(v.find(retry)>oldCopy, "fresh backup survives previous clear dialog");
        for (int i=0;i<235;i++) {
            SmsStore.Msg m = new SmsStore.Msg();
            m.sender="1000"; m.date=old-i; m.body="sample "+i;
            v.add(m,"AD_LINE",88);
        }
        c.refuse=true;
        int[] failures=Restorer.batch(c,88);
        check(failures[0]==0 && failures[1]==235, "count all failed pages");
        c.refuse=false;
        int[] success=Restorer.batch(c,88);
        check(success[0]==235 && success[1]==0, "retry all pages");
        SmsStore.Msg stale = store.newest(1).get(0);
        c.inbox.execSQL("UPDATE sms SET address='other' WHERE _id=?",stale.id);
        check(store.delete(stale, () -> true)==SmsStore.Deleted.WAS_GONE, "id reused by another sender");
        check(count(c.inbox,"sms WHERE address='other'")==1, "replacement preserved");
        SQLiteDatabase legacy = new SQLiteDatabase();
        legacy.execSQL("CREATE TABLE removed (_id INTEGER PRIMARY KEY, date INTEGER, sender TEXT, body TEXT, batch INTEGER)");
        legacy.execSQL("INSERT INTO removed VALUES(1,100,'1000','old',0)");
        v.onUpgrade(legacy,3,4);
        check(count(legacy,"removed WHERE was_read=1 AND seen=1 AND sub=-1 AND sent IS NULL")==1, "schema upgrade");
        System.out.println("StorageTest: "+cases+" passed");
    }
}
