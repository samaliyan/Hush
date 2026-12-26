package io.github.samaliyan.hush;

import static io.github.samaliyan.hush.Release22Test.*;
import java.util.*;

public final class Release23Test {
    static String plan(String action,String who,String word){
        return String.join("|",action,who,"",word,"","","","","","","","");
    }
    public static void main(String[] args)throws Exception{
        reset();
        long t=System.currentTimeMillis();
        String[] parts={"کد دریافت کالا ","Your code is AB","Your verification link: https://example.com/","شناسه پرداخت: ","کد فعالسازی شما: AB","کد تایید شما "};
        String[] ads={"\nتخفیف ویژه لغو11"," | حراج ویژه لغو۱۱","؛ فروش ویژه لغو11","! جشنواره فروش لغو11"};
        for(int i=0;i<1000;i++){
            String body=parts[i%6]+(1000+i)+ads[i/6%4];
            check(classify(body)==Rules.Action.KEEP,"mixed "+body);
            if(i<6)send(t+i,body);
        }
        check(pass()==0&&s.newest(10).size()==6,"six mixed messages");
        p.plans(List.of(plan("REMOVE",sender,"")));
        for(int i=0;i<600;i++){
            String body=new String[]{"شناسه پرداخت: ","واریز به حساب ","برداشت از کارت ","مانده حساب "}[i%4]+(10000+i)+ads[i/4%4];
            check(classify(body)==Rules.Action.KEEP,"payment "+body);
        }
        for(int i=0;i<500;i++){
            String body=parts[i%6]+(10000+i);
            check(classify(body)==Rules.Action.KEEP,"code "+body);
        }
        p.setReviewWords(List.of("sale"));
        for(int i=0;i<500;i++)check(classify(ad+i)==Rules.Action.REVIEW,"review priority");
        p.setReviewWords(List.of());
        p.plans(List.of(plan("REMOVE","09121234567","")));
        for(int i=0;i<200;i++){
            String who=new String[]{"+989121234567","00989121234567","۰۹۱۲۱۲۳۴۵۶۷","989121234567","0912-123-4567"}[i%5];
            check(p.assess(p.rules(),v,who,"hello "+i,false,2).action==Rules.Action.REMOVE,"sender format");
        }
        p.plans(List.of());p.voteSender(sender,true);p.voteSender(sender,false);
        check(classify(ad)==Rules.Action.REMOVE,"allow then block");
        p.setBlockNumbers(List.of());p.learning(false);reset();
        p.p.edit().putLong("delay",-1).apply();
        send(t,ad);send(t,ad);pass();
        var rows=v.waiting(s,10);
        check(rows.size()==2&&Cleaner.decide(c,rows.get(0).msg,false)&&v.waiting(s,10).size()==1,"keep only one duplicate");
        reset();c.unavailable=true;long last=p.p.getLong("last_check",0);Thread.sleep(10);pass();
        check(last==p.p.getLong("last_check",0),"failed reads are not healthy");c.unavailable=false;
        reset();p.p.edit().putLong("delay",0).apply();
        for(int i=0;i<400;i++){
            long stamp=t+i+1000;
            send(stamp,ad);
            int removed=pass();Vault.Item copy=v.list(1).get(0);
            v.prepareRestore(copy,0);v.protect(copy);
            long receipt=s.restore(copy);
            if(i%2==0)v.receipt(copy,receipt);
            v.reconcile(s);
            boolean valid=v.contains(copy.id)==(i%2!=0);
            if(i%2!=0){
                v.closeAmbiguous(copy.id);v.clear(Long.MAX_VALUE);
                valid&=v.contains(copy.id);v.delete(copy.id);
            }
            check(removed==1&&valid&&s.newest(2).size()==1,"interrupted restore "+i);
            reset();
        }
        p.p.edit().putLong("delay",30000).apply();
        for(int i=0;i<400;i++){
            reset();send(t+i+2000,ad);pass();SmsStore.Msg m=s.newest(1).get(0);
            Cleaner.startFromNow(c);
            if(i%2==0)p.setAllowNumbers(List.of(sender));
            v.postpone(m,0);int removed=pass();
            check(removed==i%2&&!v.delayed(m),"independent deadlines "+i);
            p.setAllowNumbers(List.of());
        }
        p.learning(true);v.forget();p.splitSim(true);
        for(int i=0;i<500;i++){
            String name="S"+i;
            v.learn(name,ad,1,1);v.learn(name,ad,-1,1);
            int after=v.adjustment(name,ad,1);v.undo();
            check(after==0&&v.adjustment(name,ad,1)==10&&v.adjustment(name,ad,2)==0,"training "+i);
        }
        for(int i=0;i<300;i++){
            String body="sale offer "+i+" https://shop.example/p"+i;
            check(Vault.shape(body).equals(Vault.shape("offer sale 99 https://shop.example/x"))
                &&!Vault.shape(body).equals(Vault.shape("offer sale 99 https://other.example/x")),"shape "+i);
        }
        p.p.edit().putBoolean("history_enabled",false).apply();v.clearHistory();
        for(int i=0;i<200;i++){
            v.observe(sender,ad,2,p.assess(p.rules(),v,sender,ad,false,2));
            try(android.database.Cursor row=v.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM history",null)){
                check(row.moveToFirst()&&row.getInt(0)==0&&!v.repeated(sender,ad),"history off "+i);
            }
        }
        reset();p.p.edit().putLong("delay",0).apply();p.learning(false);
        c.inbox.execSQL("WITH RECURSIVE seq(x) AS (SELECT 1 UNION ALL SELECT x+1 FROM seq WHERE x<250000) INSERT INTO sms(address,body,date,date_sent,sub_id,read,seen,type) SELECT '10001234','old sale',x,x,2,1,1,1 FROM seq");
        Cleaner.startFromNow(c);send(System.currentTimeMillis(),ad);
        check(pass()==1&&s.newest(1).get(0).date==250000,"250k baseline");
        reset();p.p.edit().putLong("delay",-1).apply();
        send(t+4500,ad);pass();SmsStore.Msg held=s.newest(1).get(0);
        Vault.group.set(888L);check(Cleaner.decide(c,held,false),"batch keep");Vault.group.remove();
        v.reopen(s,888);check(v.pending(held)&&!v.protectedSms(held),"reopen decision");
        p.learning(true);v.learn("Example","offer sale 9",-1,7);
        check(v.adjustment("Example","sale offer 12",7)==-10,"similarity only protects");
        System.out.println("Release23Test: "+checks+" passed");
    }
}
