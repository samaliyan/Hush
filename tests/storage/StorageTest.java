package io.github.samaliyan.hush;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

class Lang { static Context wrap(Context c) { return c; } }
class Notices { static void delayed(Context c) {} static void review(Context c) {} }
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
        // The large-inbox fixture uses synthetic future dates. Isolate time-boundary cases.
        c.inbox.execSQL("DELETE FROM sms");
        long start = System.currentTimeMillis();
        prefs.pauseUntil(start + 3600000);
        Prefs reopened = new Prefs(c);
        check(!reopened.enabledAt(start) && reopened.enabledAt(start + 3600000), "timer survives reopen");
        check(Cleaner.autoPass(c,1).removed == 0, "paused pass");
        prefs.pauseUntil(start - 200);
        prefs.setActive(start - 5000, store.maxId());
        send(c,start-500,ad);
        send(c,start+1,ad);
        check(Cleaner.autoPass(c,1).removed==1 && count(c.inbox,"sms WHERE date="+(start-500))==1, "resume protects pause interval");
        prefs.setEnabled(false);
        check(!prefs.enabledAt(Long.MAX_VALUE) && prefs.pauseUntil()==0, "manual pause has no expiry");
        prefs.setEnabled(true);
        prefs.setActive(start+2,store.maxId());
        send(c,start+3,ad);
        send(c,start+4,ad);
        c.inbox.execSQL("UPDATE sms SET sub_id=5 WHERE date=?",start+4);
        prefs.protectSims(java.util.Set.of(2));
        check(store.subscriptions().containsAll(java.util.Set.of(2,5)), "both subscriptions");
        check(Cleaner.autoPass(c,1).removed==1 && count(c.inbox,"sms WHERE date="+(start+3))==1, "exclude one SIM");
        check(!new Prefs(c).accepts(store.newest(1).get(0)), "SIM choice persists");
        check(Cleaner.find(c, start+3, 10).size()==1, "manual preview includes excluded SIM");
        prefs.sensitivity(Rules.GENTLE);
        check(!reopened.rules().check("30001234","sale",false).remove, "sensitivity persists");
        check(prefs.retention()==7, "default retention");
        long oldId = v.latestCopy();
        db.execSQL("UPDATE removed SET removed_at=? WHERE _id=?",start-10*86400000L,oldId);
        prefs.setRetention(14);
        v.purge();
        check(v.contains(oldId), "keep 10 days with 14-day period");
        prefs.setRetention(7);
        v.purge();
        check(!v.contains(oldId), "expire after shortening");
        prefs.setRetention(30);
        check(reopened.retention()==30, "extended retention persists");
        v.log("old event", "", false);
        db.execSQL("UPDATE activity SET time=? WHERE title='old event'", start-31*86400000L);
        check(v.events().stream().noneMatch(e -> e.title.equals("old event")), "activity age limit");
        prefs.protectSims(java.util.Set.of());
        prefs.sensitivity(Rules.BALANCED);
        prefs.thresholds(35, 80);
        check(reopened.reviewAt()==35 && reopened.removeAt()==80, "persistent thresholds");
        v.clearReport();
        v.forget();
        c.inbox.execSQL("DELETE FROM sms");
        long reviewStart = System.currentTimeMillis();
        prefs.setActive(reviewStart, 0);
        send(c,reviewStart+1,"Sale item 42");
        check(Cleaner.autoPass(c,1).removed==0 && v.waiting()==1, "quarantine leaves original");
        Cleaner.autoPass(c,1);
        check(v.report(7).get("queued")[6]==1, "idempotent queue");
        SmsStore.Msg first = v.waiting(store,30).get(0).msg;
        prefs.thresholds(35,60);
        check(Cleaner.autoPass(c,1).removed==0 && Cleaner.find(c,0,50).isEmpty(), "pending decision sticky");
        check(Cleaner.decide(c,first,false) && v.waiting()==0 && v.protectedSms(first), "keep decision");
        check(!Cleaner.decide(c,first,true), "reject second decision");
        check(v.adjustment("10001234","SALE item 77")==-10, "generalize numbers");
        check(v.adjustment("10001235","SALE item 77")==0, "sender isolation");
        send(c,reviewStart+2,"Sale item 85");
        check(Cleaner.autoPass(c,1).removed==0 && v.waiting()==1, "learned review");
        SmsStore.Msg second = v.waiting(store,30).get(0).msg;
        c.unavailable=true;
        check(!Cleaner.decide(c,second,true) && v.waiting()==1, "provider failure preserves queue");
        c.unavailable=false;
        check(Cleaner.decide(c,second,true) && v.waiting()==0 && v.find(second)>0, "confirmed removal has backup");
        check(v.report(30).get("confirmed")[29]==1 && v.report(30).get("removed")[29]==1, "daily counts");
        check(v.report(90).get("saved")[89]==1, "saved count");
        for (int i=0;i<8;i++) v.learn("Shop","sale 87",1);
        check(v.adjustment("Shop","sale 99")==30, "bounded learning");
        prefs.learning(false);
        v.learn("Shop","sale 87",-1);
        check(v.adjustment("Shop","sale 99")==30, "learning disabled");
        check(prefs.assess(prefs.rules(),v,"Shop","sale 99",false).adjustment==0, "no disabled influence");
        v.forget();
        check(v.learned()==0, "reset learning");
        prefs.setReviewWords(java.util.List.of("orange"));
        send(c,reviewStart+3,"orange sample");
        Cleaner.autoPass(c,1);
        check(v.waiting()==1, "personal review word");
        c.inbox.execSQL("UPDATE sms SET body='replacement' WHERE date=?",reviewStart+3);
        check(v.waiting(store,10).isEmpty() && v.waiting()==0, "prune changed row");
        check(count(c.inbox,"sms WHERE body='replacement'")==1, "replacement safe");
        db.execSQL("INSERT OR REPLACE INTO daily VALUES(?,?,?)", Vault.today()-90,"received",3);
        v.purge();
        check(count(db,"daily WHERE kind='received'")==0, "report expiry");
        v.clearReport();
        check(v.report(90).isEmpty(), "reset stats");
        SQLiteDatabase v4 = new SQLiteDatabase();
        v.onUpgrade(v4,4,5);
        check(count(v4,"review")==0 && count(v4,"feedback")==0 && count(v4,"daily")==0, "v4 migration");
        // 2.1: actual inbox and recovery path with isolated timestamps.
        c.inbox.execSQL("DELETE FROM sms");
        v.clear(Long.MAX_VALUE);
        prefs.learning(true);
        prefs.setReviewWords(java.util.List.of());
        prefs.setActive(System.currentTimeMillis()-10000,0);
        long stamp=System.currentTimeMillis()+1000;
        send(c,stamp,"duplicate sale");
        send(c,stamp,"duplicate sale");
        check(Cleaner.autoPass(c,1).removed==2 && v.countSince(0)==2, "independent backups");
        for(Vault.Item i:v.list(10)) check(Restorer.one(c,i,false),"restore individual duplicate");
        check(count(c.inbox,"sms")==2 && v.countSince(0)==0,"both copies restored");
        send(c,stamp+86400000,"sale");
        Cleaner.startFromNow(c);
        check(Cleaner.autoPass(c,1).removed==0,"future-dated existing row");
        send(c,stamp+5,"fresh sale");
        java.util.List<Cleaner.Found> preview=Cleaner.find(c,stamp+5,10);
        prefs.setAllowNumbers(java.util.List.of("10001234"));
        check(Cleaner.remove(c,preview).removed==0,"stale manual selection veto");
        prefs.setAllowNumbers(java.util.List.of());
        c.inbox.execSQL("UPDATE sms SET read=1,seen=1 WHERE date=?",stamp+5);
        check(Cleaner.autoPass(c,1).removed==1 && v.list(1).get(0).read==1,"latest metadata");
        prefs.thresholds(35,90);
        send(c,stamp+6,"pending sale");
        Cleaner.autoPass(c,1);
        SmsStore.Msg pending=store.newest(1).get(0);
        check(v.pending(pending),"review setup");
        db.execSQL("CREATE TRIGGER broken BEFORE DELETE ON review BEGIN SELECT RAISE(FAIL,'busy'); END");
        check(Cleaner.decide(c,pending,true),"provider operation completed");
        check(v.pending(pending) && v.find(pending)>0,"retained journal");
        db.execSQL("DROP TRIGGER broken");
        int confirmations=v.sum("confirmed",7);
        Cleaner.maintenance(c);
        Cleaner.maintenance(c);
        check(!v.pending(pending) && v.sum("confirmed",7)==confirmations+1,"recovered exactly once");
        send(c,stamp+7,"another sale");
        Cleaner.autoPass(c,1);
        c.inbox.execSQL("DELETE FROM sms WHERE date=?",stamp+7);
        Cleaner.autoPass(c,1);
        check(v.waiting()==0,"store change prunes queue");
        send(c,stamp+8,"manual sale");
        Cleaner.Scan scan=Cleaner.scan(c,100);
        check(!scan.review.isEmpty() && !scan.kept.isEmpty(),"manual categories");
        prefs.thresholds(35,60);
        Cleaner.startFromNow(c);
        prefs.trialUntil(System.currentTimeMillis()+3600000);
        send(c,stamp+9,"trial sale");
        send(c,stamp+10,"your verification code is 48213");
        Cleaner.autoPass(c,1);
        Cleaner.autoPass(c,1);
        check(v.simulated("REMOVE")==1 && v.simulated("KEEP")==1,"trial counts once");
        check(Cleaner.remove(c,Cleaner.find(c,0,100)).removed==0,"manual blocked in trial");
        prefs.trialUntil(1);
        check(Cleaner.autoPass(c,1).removed==0 && prefs.trial(),"expired trial stays read only");
        Cleaner.startFromNow(c);
        prefs.trialUntil(0);
        check(Cleaner.autoPass(c,1).removed==0,"no replay on exit");
        send(c,stamp+11,"after trial sale");
        check(Cleaner.autoPass(c,1).removed==1,"post trial removal");
        int beforeClear=v.sum("removed",1);
        v.clear(Long.MAX_VALUE);
        check(v.sum("removed",1)==beforeClear,"trash independent of daily counts");
        v.forget();
        for(int i=0;i<3;i++) v.learn("Shop","sale https://shop.example/p"+i,1,1);
        check(v.adjustment("Shop","sale https://other.example/status",1)==0,"domain isolation");
        check(v.adjustment("Shop","sale https://shop.example/news",1)==30,"same domain");
        prefs.splitSim(true);
        v.learn("Shop","sale https://shop.example/item",1,2);
        check(v.adjustment("Shop","sale https://shop.example/item",1)==0,"sim isolation");
        check(v.adjustment("Shop","sale https://shop.example/item",2)==10,"sim feedback");
        prefs.mute("Shop",true);
        check(v.adjustment("Shop","sale https://shop.example/item",2)==0,"sender mute");
        prefs.mute("Shop",false);
        for(Vault.PatternInfo info:v.patterns()) {
            v.correct(info.key,-1);
            v.forget(info.key);
        }
        check(v.learned()==0,"pattern correction and forget");
        for(int day=0;day<=200;day+=5) {
            int pct=day<30?100:day<60?75:day<90?50:day<180?25:0;
            check(Vault.decayed(3,day*86400000L)==3*pct/10,"decay day "+day);
            check(Vault.decayed(-3,day*86400000L)==-3*pct/10,"negative decay day "+day);
        }
        prefs.pauseUntil(System.currentTimeMillis()-2000);
        send(c,System.currentTimeMillis()-8000,"delayed sale");
        prefs.arrival("10001234","delayed sale");
        check(Cleaner.autoPass(c,1).removed==1,"late broadcast after resume");
        c.inbox.execSQL("DELETE FROM sms");
        prefs.pauseUntil(0);
        prefs.setEnabled(true);
        prefs.thresholds(35,60);
        send(c,System.currentTimeMillis()+86400000,"existing sale");
        send(c,System.currentTimeMillis(),"manual sale");
        Cleaner.startFromNow(c);
        long reusedId=store.maxId();
        check(Cleaner.remove(c,Cleaner.find(c,0,10).stream().filter(f->f.msg.id==reusedId).toList()).removed==1,"manual cleanup at baseline");
        send(c,System.currentTimeMillis(),"Big sale today only");
        c.inbox.execSQL("UPDATE sms SET _id=? WHERE body='Big sale today only'",reusedId);
        check(Cleaner.autoPass(c,1).removed==1 && count(c.inbox,"sms WHERE body='existing sale'")==1,"reuse after manual cleanup preserves future row");
        SQLiteDatabase v5=new SQLiteDatabase();
        v5.execSQL("CREATE TABLE removed (_id INTEGER PRIMARY KEY, body TEXT)");
        v5.execSQL("INSERT INTO removed VALUES(1,'old')");
        v5.execSQL("CREATE TABLE feedback (pattern TEXT PRIMARY KEY,balance INTEGER,touched INTEGER)");
        v5.execSQL("INSERT INTO feedback VALUES('legacy',2,1)");
        v5.execSQL("CREATE TABLE activity (detail TEXT)");
        v5.execSQL("INSERT INTO activity VALUES('private')");
        v.onUpgrade(v5,5,6);
        check(count(v5,"removed WHERE body='old' AND source=-1")==1,"migration preserves copies");
        check(count(v5,"feedback WHERE disabled=1")==1,"legacy learning disabled");
        check(count(v5,"activity WHERE detail='private'")==0,"old snippets scrubbed");
        System.out.println("StorageTest: "+cases+" passed");
    }
}
