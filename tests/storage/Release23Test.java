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
        System.out.println("Release23Test: "+checks+" passed");
    }
}
