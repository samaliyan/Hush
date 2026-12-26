package io.github.samaliyan.hush;

import android.content.Context;
import java.util.*;

public final class Release22Test {
    static Context c=new Context();
    static Vault v=Vault.get(c);
    static Prefs p=new Prefs(c);
    static SmsStore s=new SmsStore(c);
    static String sender="10001234",ad="Big sale today only";
    static int checks;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
    static void send(long stamp,String body){
        c.inbox.execSQL("INSERT INTO sms(address,body,date,date_sent,sub_id,read,seen,type) VALUES(?,?,?,?,2,0,0,1)",sender,body,stamp,stamp);
    }
    static void reset(){
        c.inbox.execSQL("DELETE FROM sms");p.setEnabled(true);Cleaner.startFromNow(c);
    }
    static int pass(){return Cleaner.autoPass(c,1).removed;}
    static Rules.Action classify(String t){return p.assess(p.rules(),v,sender,t,false,2).action;}
    static void samples(int count,Rules.Action expected,String...texts){
        for(int i=0;i<count;i++){
            String t=texts[i%texts.length].replace("@",""+(12000+i));
            if(i%3==1)for(int j=0;j<10;j++)t=t.replace((char)('0'+j),(char)('۰'+j));
            if(i%3==2)t=t.replace("ی","ي").replace("ک","ك");
            check(classify(t)==expected,t+" "+classify(t));
        }
    }
    public static void main(String[] args)throws Exception{
        p.setBlockNumbers(List.of(sender));
        samples(500,Rules.Action.KEEP,"واریز به حساب شما @ تومان","انتقال وجه @ ریال","مانده حساب شما @","برداشت از کارت @ ریال","موجودی حساب @ تومان");
        samples(400,Rules.Action.KEEP,"کد ورود شما @","رمز یکبار مصرف @","Your recovery code is AB@","کد بازیابی شما @","Your OTP: @");
        samples(400,Rules.Action.KEEP,"کد تحویل مرسوله: @","Your order #@ has shipped","نسخه الکترونیک @","بیمه نامه @ صادر شد","ابلاغیه @","نوبت شما @ ثبت شد");
        p.setBlockNumbers(List.of());
        samples(600,Rules.Action.REMOVE,"حراج ویژه @ لغو11","تخفیف ویژه @ لغو11","جشنواره فروش با تخفیف @ لغو11");
        samples(300,Rules.Action.REMOVE,"تـخفیف ویژه @ لغو۱۱","حراج\u200cویژه @ لغو11","فروش\nویژه تخفیف @ لغو11");
        samples(300,Rules.Action.KEEP,"کد ورود @ تخفیف ویژه لغو11","کد تحویل سفارش @ حراج لغو11","واریز به حساب @ تخفیف ویژه لغو11");
        long now=System.currentTimeMillis();
        p.learning(false);
        for(int i=0;i<250;i++){
            reset();send(now+i,ad);send(now+i,ad);
            int deleted=pass();List<Vault.Item> pair=v.list(2);
            c.refuse=true;boolean first=Restorer.one(c,pair.get(0),false);
            c.refuse=false;boolean second=Restorer.one(c,pair.get(1),false);
            Cleaner.maintenance(c);
            check(deleted==2&&!first&&second&&v.contains(pair.get(0).id)&&Restorer.one(c,pair.get(0),false)&&s.newest(3).size()==2,"duplicate retry "+i);
        }
        for(int i=0;i<150;i++){
            reset();long end=System.currentTimeMillis()-1000;
            p.p.edit().putLong("pause_start",end-10000).putLong("pause_until",end).apply();
            send(end-i-1,ad);send(end+i,ad);p.arrival(sender,ad);
            check(pass()==1&&s.newest(1).get(0).date==end-i-1,"pause duplicate "+i);
        }
        v.forget();p.learning(true);
        for(int i=0;i<300;i++){
            String name="S"+i;
            v.learn(name,ad,1);v.learn(name,ad,1);v.learn(name,ad,1);
            int age=90+i%90;
            v.getWritableDatabase().execSQL("UPDATE feedback SET touched=? WHERE sender=?",new Object[]{now-86400000L*age,name});
            v.learn(name,ad,1);
            int weight=v.adjustment(name,ad);v.undo();
            check(weight==15&&v.adjustment(name,ad)==7,"decay and undo "+i);
        }
        p.setEnabled(true);p.splitSim(true);
        for(int i=0;i<150;i++){
            String name="SIM"+i;v.learn(name,ad,1,i);
            check(v.adjustment(name,ad,i)==10&&v.adjustment(name,ad,i+1)==0,"sim "+i);
        }
        for(int i=0;i<300;i++){
            String[] f={"REVIEW","","1000","sale,حراج","order","shop.example","2","0","0","23","1",""};
            p.plans(List.of(String.join("|",f)));
            String text="sale https://shop.example/"+i;
            check(classify(text)==Rules.Action.REVIEW&&classify("کد تحویل مرسوله 1234 "+text)==Rules.Action.KEEP
                &&classify(text+" order")!=Rules.Action.REVIEW,"combined rules "+i);
        }
        System.out.println("Parameterized 2.2 checks: "+checks);
        p.plans(List.of());reset();send(now,ad);Cleaner.startFromNow(c);long id=s.maxId();
        c.inbox.execSQL("DELETE FROM sms");send(p.activeSince()+100,ad);c.inbox.execSQL("UPDATE sms SET _id=?",id);
        check(pass()==1,"reused ID outside app");
        reset();p.p.edit().putLong("delay",30000).apply();send(now,ad);
        check(pass()==0&&s.newest(1).size()==1,"defer");
        v.getWritableDatabase().execSQL("UPDATE delay SET due=0");
        check(pass()==1,"due");
        p.p.edit().putLong("delay",-1).apply();send(now+300,ad);
        check(pass()==0&&v.waiting()==1,"manual mode");
        p.setAllowNumbers(List.of(sender));pass();check(v.waiting()==0,"allow sync");
        p.setAllowNumbers(List.of());p.p.edit().putLong("delay",0).apply();
        reset();p.trialUntil(now+3600000);send(now,ad);pass();
        check(v.simulatedRows(s,"REMOVE",2).get(0).decision!=null,"snapshot");
        c.inbox.execSQL("DELETE FROM sms");
        check(v.simulated("REMOVE")==1&&v.simulatedRows(s,"REMOVE",2).isEmpty(),"historical tally");
        p.trialUntil(0);reset();
        for(int size:new int[]{10000,50000,100000}){
            c.inbox.execSQL("DELETE FROM sms");
            c.inbox.execSQL("WITH RECURSIVE seq(x) AS (SELECT 1 UNION ALL SELECT x+1 FROM seq WHERE x<?) INSERT INTO sms(address,body,date,date_sent,sub_id,read,seen,type) SELECT '10001234','old sale',x,x,2,1,1,1 FROM seq",size);
            Cleaner.startFromNow(c);send(System.currentTimeMillis(),ad);
            long start=System.nanoTime();
            check(pass()==1&&s.newest(1).get(0).date==size,"large inbox "+size);
            System.out.println("Inbox "+size+" sweep ms "+(System.nanoTime()-start)/1000000);
        }
        android.net.Uri file=new android.net.Uri("settings");
        p.setAllowNumbers(List.of("10004567"));
        Transfer.run(c,file,"sample test passphrase",true);
        p.setAllowNumbers(List.of());
        try {Transfer.run(c,file,"incorrect test passphrase",false);throw new AssertionError();}
        catch(javax.crypto.AEADBadTagException expected){check(p.allowNumbers().isEmpty(),"wrong passphrase preserves settings");}
        Transfer.run(c,file,"sample test passphrase",false);
        check(p.allowNumbers().equals(List.of("10004567")),"settings round trip");
        android.database.sqlite.SQLiteDatabase prior=new android.database.sqlite.SQLiteDatabase();
        prior.execSQL("CREATE TABLE removed (_id INTEGER PRIMARY KEY,body TEXT)");
        prior.execSQL("CREATE TABLE review(sms INTEGER PRIMARY KEY)");
        prior.execSQL("CREATE TABLE simulation(sms INTEGER PRIMARY KEY)");
        prior.execSQL("CREATE TABLE feedback(pattern TEXT PRIMARY KEY,balance INTEGER,touched INTEGER)");
        prior.execSQL("INSERT INTO removed VALUES(1,'saved')");
        v.onUpgrade(prior,6,7);
        try(android.database.Cursor row=prior.rawQuery("SELECT body,pinned,receipt FROM removed",null)){
            check(row.moveToFirst()&&row.getString(0).equals("saved")&&row.getInt(1)==0&&row.getLong(2)==-1,"upgrade from 2.1");
        }
        reset();p.setAllowNumbers(List.of());v.clear(Long.MAX_VALUE);v.clearSimulation();
        send(System.currentTimeMillis(),ad);
        check(pass()==1,"backup for pin test");
        Vault.Item pinned=v.list(1).get(0);
        v.getWritableDatabase().execSQL("UPDATE removed SET pinned=1,removed_at=1 WHERE _id=?",pinned.id);
        v.purge();v.clear(Long.MAX_VALUE);
        check(v.contains(pinned.id),"pin survives purge and clear");
        p.setReviewWords(List.of("sale"));p.learning(false);
        for(int i=0;i<75;i++)send(System.currentTimeMillis()+i,"sale "+i);
        pass();
        List<Vault.Pending> page=v.page(s,30,30,false,false,x->true);
        check(page.size()==30&&page.get(0).decision!=null&&v.page(s,30,60,false,false,x->true).size()==15,"paged evidence");
        check(v.page(s,30,0,false,false,x->x.msg.body.equals("sale 1")).size()==1,"filter beyond page");
        System.out.println("Release22Test: "+checks+" passed");
    }
}
