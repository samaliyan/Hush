package io.github.samaliyan.hush;

import java.util.List;

public final class SafetyTest {
    private static int total, failures;
    private static final List<String> NONE = List.of();
    private static final Rules DEFAULT = new Rules(NONE,NONE,NONE,NONE,true);
    private static void test(Rules rules,String sender,String body,Rules.Action expected) {
        Rules.Assessment a = rules.assess(sender,body,false,NONE,35,60,()->0);
        total++;
        if (a.action != expected) {
            if (++failures <= 8) System.out.println("FAIL " + body + " got " + a.action);
        }
    }

    public static void main(String[] args) {
        String[] senders={"10001234","20000123","30007777","50001234","90001234"};
        for (String from : senders) {
            for (String tail : List.of(" جشنواره تخفیف لغو11"," هدیه و تخفیف لغو۱۱"," sale https://example.com"," تخفیف ✅ لغو11")) {
                for (String transaction : List.of("برداشت: ۲۵۰٬۰۰۰ ریال مانده: ۵٬۰۰۰٬۰۰۰ ریال","واریز: 500000 ریال",
                        "مانده حساب: 1200000","Balance: 150,000","مبلغ: ۱۲۰۰۰۰ ریال"))
                    test(DEFAULT,from,transaction+tail,Rules.Action.KEEP);
                for (String notice : List.of("بسته شما با تخفیف ارسال شد ✅","رسید خرید: ۱۸۰۰۰۰ تومان، تخفیف اعمال شد.",
                        "Your appointment is confirmed for Monday. 20% discount applied.","سفارش شما ثبت شد",
                        "نوبت شما فردا ساعت ۹","پرداخت شما انجام شد","وقت ویزیت: فردا ساعت ۱۰","نتیجه آزمایش شما آماده است"))
                    test(DEFAULT,from,notice+tail,Rules.Action.KEEP);
            }
            Rules blocked=new Rules(NONE,List.of(from),NONE,List.of("sale"),true);
            for(String code:List.of("Your verification code is 48213","کد ورود شما ۱۲۳۴۵۶","رمز پویا ۱۲۳۴","OTP 98231","کد تایید وام: 1234"))
                for(String tail:List.of(" sale", " sale لغو11")) test(blocked,from,code+tail,Rules.Action.KEEP);
            for(String word:List.of("کار","وام","کتاب","نان","باز")) {
                Rules r=new Rules(NONE,NONE,NONE,List.of(word),true);
                for(String suffix:List.of("ت","شناس","ان","ی")) test(r,from,word+suffix+" شما",Rules.Action.KEEP);
                test(r,from,"این "+word+" است",Rules.Action.REMOVE);
            }
            for(String promo:List.of("sale","offer","discount","تخفیف","حراج"))
                for(String extra:List.of(""," https://example.com"," لغو11"," 🎁🎁"," امروز"))
                    test(DEFAULT,from,promo+extra,Rules.Action.REMOVE);
        }
        for (String sample:List.of("یادآوری پرداخت با تخفیف لغو11","مراجعه به شعبه https://example.com لغو11"))
            test(DEFAULT,"30001234",sample,Rules.Action.KEEP);
        for(String sender:senders) {
            for(String rule:List.of("کار","*ارت*","^کارت","$شد","=کارت شما فعال شد")) {
                Rules r=new Rules(NONE,NONE,NONE,List.of(rule),true);
                test(r,sender,"کارت شما فعال شد",rule.equals("کار")?Rules.Action.KEEP:Rules.Action.REMOVE);
            }
            for(String sample:List.of("PIN 1234 sale","کد: ۱۲۳۴ تخفیف","رمز: ۵۶۷۸ حراج لغو11"))
                test(DEFAULT,sender,sample,Rules.Action.KEEP);
        }
        System.out.println("SafetyTest: "+total+" cases, "+failures+" failed");
        if(failures!=0) throw new AssertionError();
    }
}
