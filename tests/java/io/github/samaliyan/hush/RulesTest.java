package io.github.samaliyan.hush;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Plain-Java tests of Rules (run by tests/run_core.sh). Exits with 1 on the first failure summary. */
public final class RulesTest {
    private static int fails, passes;

    private static final List<String> NONE = Collections.emptyList();
    private static final Rules DEFAULT = new Rules(NONE, NONE, NONE, NONE, true);

    public static void main(String[] a) {
        numbers();
        ads();
        keeps();
        userLists();
        adLinesOff();
        hiddenMarks();
        smart();
        audit();
        audit2();
        reported2();
        System.out.println("RulesTest: " + passes + " passed, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }

    static void numbers() {
        eq(Rules.normalizeNumber("+989121234567"), "9121234567");
        eq(Rules.normalizeNumber("00989121234567"), "9121234567");
        eq(Rules.normalizeNumber("09121234567"), "9121234567");
        eq(Rules.normalizeNumber("989121234567"), "9121234567");
        eq(Rules.normalizeNumber("+98 912 123 4567"), "9121234567");
        eq(Rules.normalizeNumber("۰۹۱۲۱۲۳۴۵۶۷"), "9121234567");
        eq(Rules.normalizeNumber("+9830001234"), "30001234");
        eq(Rules.normalizeNumber("98300012345"), "300012345");
        eq(Rules.normalizeNumber("3000505"), "3000505");
        eq(Rules.normalizeNumber("50004001234"), "50004001234");
        eq(Rules.normalizeNumber("+9810004455"), "10004455");
        eq(Rules.normalizeNumber("Snapp"), "");
        eq(Rules.normalizeNumber("BankMellat"), "");
        eq(Rules.normalizeNumber(null), "");
        is(Rules.isAdLine("30001234"), "3000 line");
        is(Rules.isAdLine("100044"), "1000 line");
        is(Rules.isAdLine("50004001234"), "5000 line");
        is(!Rules.isAdLine("9121234567"), "mobile is not an ad line");
        is(!Rules.isAdLine("2188776655"), "Tehran landline is not an ad line");
    }

    static void ads() {
        remove("+989351112222", "حراج ویژه یلدا تا ۷۰٪ تخفیف\nلغو۱۱", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "تخفیف ویژه لغو 11", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "جشنواره ... لغو=11", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "جشنواره ... لغو:۱۱", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "جشنواره ... لغو ارسال 11", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "جشنواره (لغو11)", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "جشنواره\nانصراف ۱۱", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "جشنواره لغو عدد 11", Rules.Reason.UNSUBSCRIBE_CODE);
        // Arabic letters and a zero-width joiner in the word
        remove("+989351112222", "تخفيف‌ها لغو11", Rules.Reason.UNSUBSCRIBE_CODE);
        // advertising lines, with or without the country code
        remove("30001234", "Big sale today only", Rules.Reason.AD_LINE);
        remove("+9830001234", "فروش ویژه", Rules.Reason.AD_LINE);
        remove("10004455667", "بیمه بدنه با تخفیف", Rules.Reason.AD_LINE);
        remove("2000123", "پیشنهاد ویژه", Rules.Reason.AD_LINE);
        remove("50002060", "قرعه کشی", Rules.Reason.AD_LINE);
        // an unsubscribe code wins over words that look like a bank message
        remove("30001234", "فقط ۳ روز مانده! لغو۱۱", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("30001234", "کد تخفیف شما: OFF50", Rules.Reason.AD_LINE);
        // more ways of writing the unsubscribe code
        remove("+989351112222", "حراج تا پایان موجودی\nلغو ارسال: ۱۱", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "جهت لغو پیامک تبلیغاتی ۱۱ را ارسال کنید", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "لغو: ارسال 11", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "لغو عضویت، عدد ۱۱", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "لغو/11", Rules.Reason.UNSUBSCRIBE_CODE);
        // advertising that uses bank words without an amount is no longer protected
        remove("30001234", "تخفیف ویژه، فقط ۲ روز مانده", Rules.Reason.AD_LINE);
        remove("30001234", "فروش ویژه تا پایان موجودی", Rules.Reason.AD_LINE);
        remove("30001234", "برای دریافت کد تایید هدیه کلیک کنید", Rules.Reason.AD_LINE);   // code word but no code
    }

    static void keeps() {
        keep("10004455", "کد تایید شما: 48213", Rules.Reason.CODE_OR_BANK);
        keep("10004455", "کد تأیید ورود به سامانه 48213", Rules.Reason.CODE_OR_BANK);
        keep("30001234", "رمز پویا: 552211\nمبلغ 1,000,000", Rules.Reason.CODE_OR_BANK);
        keep("30001234", "رمز یکبار مصرف شما 1234", Rules.Reason.CODE_OR_BANK);
        keep("30001234", "Your verification code is 12345", Rules.Reason.CODE_OR_BANK);
        keep("30001234", "Your OTP: 1234", Rules.Reason.CODE_OR_BANK);
        keep("5000123", "بانک ملت\nبرداشت:1,000,000\nحساب:*1234\nمانده:5,000,000", Rules.Reason.CODE_OR_BANK);
        keep("9999", "واریز: 2,000,000 ریال", Rules.Reason.CODE_OR_BANK);
        keep("BankMellat", "Mande: 12000", Rules.Reason.CODE_OR_BANK);
        // people and normal senders
        keep("+989121234567", "سلام، ساعت ۵ می‌بینمت", Rules.Reason.NONE);
        keep("+989121234567", "قرار رو لغو کن", Rules.Reason.NONE);           // "لغو" without a code
        keep("Snapp", "سفر شما لغو شد", Rules.Reason.NONE);
        keep("+982188776655", "نوبت شما فردا ساعت ۱۰", Rules.Reason.NONE);
        keep("+989121234567", "لغو ۲۰۲۴۱۲ سفارش", Rules.Reason.NONE);          // 6 digits: an order number, not a code
        keep("Snapp", "سفر شما لغو شد. کد پیگیری 1234", Rules.Reason.CODE_OR_BANK);
        keep("+982188776655", "نوبت شما لغو شد، ساعت 10 تماس بگیرید", Rules.Reason.NONE);
        keep("30001234", "برداشت 250000 ریال از حساب", Rules.Reason.CODE_OR_BANK);
        // a contact is never removed, even with an ad text
        Rules.Verdict v = DEFAULT.check("30001234", "تخفیف لغو11", true);
        is(!v.remove && v.reason == Rules.Reason.CONTACT, "contact kept: " + v);
    }

    static void userLists() {
        Rules r = new Rules(list("30001234", "+989121112233"), list("0935", "+98901"), list("اسنپ"), list("وام", "قرعه کشی"), true);
        check(r, "30001234", "فروش ویژه لغو11", false, Rules.Reason.ALLOWED_SENDER);
        check(r, "09121112233", "تخفیف لغو11", false, Rules.Reason.ALLOWED_SENDER);
        check(r, "+989351234567", "hello", true, Rules.Reason.BLOCKED_SENDER);
        check(r, "09011234567", "hello", true, Rules.Reason.BLOCKED_SENDER);
        check(r, "+989121234567", "وام فوری بدون ضامن", true, Rules.Reason.BLOCKED_WORD);
        check(r, "+989121234567", "قرعه‌کشی بزرگ", true, Rules.Reason.BLOCKED_WORD);
        check(r, "30009999", "کد تخفیف اسنپ لغو11", false, Rules.Reason.ALLOWED_WORD);
        // the user's own block word wins over the built-in "code or bank" protection
        check(r, "+989121234567", "کد تایید وام: 1234", true, Rules.Reason.BLOCKED_WORD);
        Rules lr = new Rules(NONE, NONE, NONE, list("لغو"), true);
        check(lr, "+989121234567", "تا پایان موجودی! جهت لغو پیامک بزنید", true, Rules.Reason.BLOCKED_WORD);
        check(lr, "+989121234567", "۳ روز مانده. لغو", true, Rules.Reason.BLOCKED_WORD);
        Rules n = new Rules(list("Snapp"), list("BimehAd"), NONE, NONE, true);
        check(n, "snapp", "تخفیف لغو11", false, Rules.Reason.ALLOWED_SENDER);
        check(n, "BIMEHAD", "hello", true, Rules.Reason.BLOCKED_SENDER);
        check(n, "Digikala", "hello", false, Rules.Reason.NONE);
        // a blocked number does remove even a code-looking text (the user asked for it)
        check(r, "+989351234567", "کد تایید 1234", true, Rules.Reason.BLOCKED_SENDER);
    }

    static void adLinesOff() {
        Rules r = new Rules(NONE, NONE, NONE, NONE, false);
        check(r, "30001234", "Big sale today only", false, Rules.Reason.NONE);
        check(r, "30001234", "Big sale لغو11", true, Rules.Reason.UNSUBSCRIBE_CODE);
    }

    /** Bulk senders hide invisible characters in the unsubscribe code; the phone shows the same text. */
    static void hiddenMarks() {
        String ad = "نوین چرم\nروز زن مبارک\nتخفیف تا70%\n";
        remove("700712", ad + "لغو\u00A011", Rules.Reason.UNSUBSCRIBE_CODE);                 // no-break space
        remove("700712", ad + "\u202Bلغو\u202C11", Rules.Reason.UNSUBSCRIBE_CODE);           // direction embedding
        remove("700712", ad + "لغو\u206611\u2069", Rules.Reason.UNSUBSCRIBE_CODE);           // direction isolate
        remove("700712", ad + "\uFEDF\uFED0\uFEEE11", Rules.Reason.UNSUBSCRIBE_CODE);       // presentation forms
        remove("700712", ad + "لغو\uFF11\uFF11", Rules.Reason.UNSUBSCRIBE_CODE);             // full-width digits
        remove("700712", ad + "لغو\uFEFF11", Rules.Reason.UNSUBSCRIBE_CODE);                  // BOM
        remove("700712", ad + "لغو\u061C11", Rules.Reason.UNSUBSCRIBE_CODE);                  // Arabic letter mark
        remove("700712", ad + "لغو\u200B11", Rules.Reason.UNSUBSCRIBE_CODE);                  // zero-width space
        remove("700712", ad + "لغو ➡️ 11", Rules.Reason.UNSUBSCRIBE_CODE);                    // an emoji between
        remove("+989998762659", "مارال چرم🦌\nبرای مادر❤️\n%35تا70%OFF🔥\n📍شریعتی نبش یخچال\nلغو11", Rules.Reason.UNSUBSCRIBE_CODE);
        eq(Rules.normalizeText("a\u00A0\u2009 b\u202A"), "a b");
        eq(Rules.normalizeNumber("\u202A+98 912 123 4567\u202C"), "9121234567");
    }

    static void smart() {
        // the operator's offer from the screenshot: no unsubscribe code, sender is a name
        remove("HAMRAH AVAL", "هدیه روز مادر رو ۶ قسطه بخر! 🛒🤩\n۲۰ میلیون تومان اعتبار خرید ۶ قسطه اوانو بهت تعلق گرفته! 🎉\n\n"
                + "با اوانو کارت از همه فروشگاه‌های حضوری و آنلاین خرید کن؛ از پوشاک و کیف‌وکفش تا وسایل خونه!\n"
                + "❌ بدون نیاز به پرداخت پول هنگام خرید 😍\n🎁 اولین خرید = ۲ گیگ اینترنت رایگان\n"
                + "🏆 خرید و بازپرداخت = امتیاز برای جایزه ۱۰ میلیاردی\n\nفعال‌سازی سریع 🧡👇\nhttps://click.adtrace.io/akgyd6p\n\n"
                + "پشتیبانی اعتبار اوانو: 091299976", Rules.Reason.AD_CONTENT);
        remove("700712", "نوین چرم\nروز زن مبارک\nتخفیف تا70%\nحضوری و آنلاین\nشارژ محصولات زنانه\nnovinleather.com\nخرید 4قسطی با اسنپ پی", Rules.Reason.AD_CONTENT);
        remove("Irancell", "جشنواره یلدا! بسته اینترنت هدیه با ۵۰٪ تخفیف، همین حالا فعال‌سازی کنید", Rules.Reason.AD_CONTENT);
        remove("+989121234567", "🔥🔥🔥 حراج ویژه تا ۷۰٪ تخفیف فقط امروز 🔥", Rules.Reason.AD_CONTENT);
        // real messages stay
        keep("HAMRAH AVAL", "مشترک گرامی، مبلغ قبض شما 125,000 ریال است. مهلت پرداخت 1403/09/10", Rules.Reason.NONE);
        keep("HAMRAH AVAL", "بسته اینترنت شما به پایان رسید.", Rules.Reason.NONE);
        keep("+989121234567", "سلام، این فروشگاه الان ۵۰٪ تخفیف داره، ارسالش هم رایگانه", Rules.Reason.NONE);  // a friend
        keep("+989121234567", "تولدت مبارک! 🎉🎂❤️ عکسا رو گذاشتم www.photos.com", Rules.Reason.NONE);
        keep("Snapp", "سفر شما با ۲۰٪ تخفیف ثبت شد. کد پیگیری 1234", Rules.Reason.CODE_OR_BANK);
        keep("HAMRAH AVAL", "کد تایید شما 48213 است. هدیه ویژه رایگان!", Rules.Reason.CODE_OR_BANK);
        keep("BankMellat", "واریز: 2,000,000 ریال جایزه قرعه کشی ویژه", Rules.Reason.CODE_OR_BANK);
        // switched off
        Rules off = new Rules(NONE, NONE, NONE, NONE, true, false);
        check(off, "Irancell", "جشنواره یلدا! بسته اینترنت هدیه با ۵۰٪ تخفیف، همین حالا فعال‌سازی کنید", false, Rules.Reason.NONE);
    }

    /** Cases from the independent review of 1.3: real texts that were removed, and ads that got through. */
    static void audit() {
        // "لغو" / "انصراف" in ordinary texts, followed by a number that is not a code
        keepAny("Snapp", "سفر شما لغو شد. هزینه لغو: 15,000 تومان");
        keepAny("Tapsi", "هزینه لغو ۱۰٬۰۰۰ تومان از کیف پول کسر شد");
        keepAny("+982188776655", "در صورت انصراف ۱۰ درصد مبلغ کسر می‌شود");
        keepAny("Alibaba", "بلیط شما صادر شد. در صورت انصراف، 30% جریمه کسر می‌شود");
        keepAny("+989121234567", "جلسه لغو، به 15 آذر موکول شد");
        keepAny("+989121234567", "کلاس امروز لغو. 10 صبح فردا جبرانی");
        keepAny("+989121234567", "کنسرت لغو!! 3 تا بلیط دارم");
        keepAny("BankMellat", "برگشت تراکنش (لغو) 1,500,000 ریال");
        keepAny("Digikala", "سفارش 12345 لغو - 2 کالا");
        // receipts and notices that mention a discount, a loan, a gift or a link
        keepAny("Digikala", "سفارش شما با ۱۵٪ تخفیف ثبت شد. پیگیری: digikala.com/profile/orders");
        keepAny("Snapp", "سفر شما با ۲۰٪ تخفیف ثبت شد. رسید: snapp.ir/r/abc");
        keepAny("Tapsi", "رسید سفر: 85,000 تومان (۱۰٪ تخفیف اعمال شد) tapsi.ir/r/1");
        keepAny("HAMRAH AVAL", "قبض شما 125,000 ریال. پرداخت با ۵٪ تخفیف از طریق همراه من: mci.ir");
        keepAny("BankMelli", "قسط وام شما به مبلغ 3,500,000 ریال فردا سررسید می‌شود. پرداخت: bmi.ir");
        keepAny("BankSepah", "قسط وام شما معوق شده است. جهت پرداخت به banksepah.ir مراجعه کنید");
        keepAny("BankSaman", "وام قرض‌الحسنه شما واریز گردید. اولین قسط: 1403/10/01. sb24.ir");
        keepAny("Tamin", "وام ضروری شما تصویب شد. مهلت محدود ثبت: tamin.ir");
        keepAny("Irancell", "حساب شما به مبلغ 50,000 ریال شارژ شد و 1 گیگ اینترنت هدیه دریافت کردید. irancell.ir");
        keepAny("Irancell", "بسته اینترنت ۱۰ گیگ شما فعال شد. ۲۰٪ مصرف شده. my.irancell.ir");
        keepAny("HAMRAH AVAL", "شارژ شما با موفقیت انجام شد. امتیاز همراه من شما: 120. mci.ir");
        keepAny("BankMellat", "امتیاز باشگاه مشتریان شما 1200 است. جوایز را ببینید: mellatbank.com");
        keepAny("BankMellat", "به دلیل محدودیت سقف، تراکنش ناموفق بود. شارژ کیف پول: bpm.ir");
        keepAny("Snapp", "لطفا به راننده امتیاز دهید و کد تخفیف بعدی را بگیرید: snapp.ir/rate");
        keepAny("Divar", "آگهی شما منتشر شد. برای ارتقا با ۵۰٪ تخفیف: divar.ir/my");
        keepAny("+982188776655", "میز شما برای اقوام در سالن ویژه رزرو شد. parsian-talar.ir");
        keepAny("+982188776655", "یلدا خانم، نوبت دندانپزشکی شما فردا ساعت 10. clinic.ir");
        // friends (numbers that are not saved as contacts)
        keepAny("+989121234567", "این مانتو رو ببین ۳۰٪ تخفیف داره digikala.com/p/123");
        keepAny("+989121234567", "تولدت مبارک 🎉🎂❤️ هدیه‌ت رو گرفتم، با تخفیف ویژه خریدم");
        keepAny("+989121234567", "این لینک فرم ثبت‌نام کنکوره، رایگانه 🙏🙏🙏 فرصت محدوده sanjesh.org");
        // login codes, bank and official texts from bulk lines
        keep("30001234", "کد: 48213", Rules.Reason.CODE_OR_BANK);
        keep("30001234", "code: 48213", Rules.Reason.CODE_OR_BANK);
        keep("30001234", "Code 48213", Rules.Reason.CODE_OR_BANK);
        keep("30001234", "کد اعتبار‌سنجی: 48213", Rules.Reason.CODE_OR_BANK);
        keep("30001234", "کد پیگیری سفارش: 123456", Rules.Reason.CODE_OR_BANK);
        keep("30001234", "سامانه سجام: کد 48213", Rules.Reason.CODE_OR_BANK);
        keep("30001234", "سامانه ثنا: ابلاغیه جدید برای شما صادر شد", Rules.Reason.CODE_OR_BANK);
        keep("5000123", "مانده حساب: 5,000,000 ریال", Rules.Reason.CODE_OR_BANK);
        keep("5000123", "موجودی حساب:۵٬۰۰۰٬۰۰۰ریال", Rules.Reason.CODE_OR_BANK);
        keep("5000123", "مبلغ واریزی: 1,000,000\nمانده حساب: 5,000,000", Rules.Reason.CODE_OR_BANK);
        keep("5000123", "واریزی:+2,000,000", Rules.Reason.CODE_OR_BANK);
        keep("5000123", "خرید از کارت 6037****1234 مبلغ: 250,000 ریال", Rules.Reason.CODE_OR_BANK);
        keep("5000123", "مانده:0", Rules.Reason.CODE_OR_BANK);
        keep("30001234", "حساب 1234 مبلغ 1,000,000- ریال 1403/09/10", Rules.Reason.CODE_OR_BANK);
        // unsubscribe codes written differently
        remove("+989351112222", "تخفیف ویژه\nارسال 11 جهت لغو", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "تخفیف ویژه\n11 لغو", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "تخفیف ویژه عدد 11 را جهت لغو ارسال کنید", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "تخفیف ویژه لغو با ارسال 11", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "جهت لغو اشتراک 11 را بفرستید", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "حراج\nلغو11\nwww.shop.ir", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("+989351112222", "حراج لَغو11", Rules.Reason.UNSUBSCRIBE_CODE);            // vowel mark
        remove("+989351112222", "حراج ل\uFE0Fغو11", Rules.Reason.UNSUBSCRIBE_CODE);       // variation selector
        // a long run of marks after "لغو" must not overflow the stack
        StringBuilder dashes = new StringBuilder("لغو");
        for (int i = 0; i < 20000; i++) dashes.append('-');
        keepAny("+989121234567", dashes + "11 ok");
        // sender numbers with hidden direction marks
        eq(Rules.normalizeNumber("\u202A+9830001234\u202C"), "30001234");
        remove("\u202A+9830001234\u202C", "Big sale today only", Rules.Reason.AD_LINE);
        // user lists: words at the start of a word only; names without spaces
        Rules w = new Rules(NONE, list("Bank Mellat Ads"), NONE, list("وام", "11"), true);
        check(w, "+989121234567", "با اقوام میایم", false, Rules.Reason.NONE);
        check(w, "BankMellat", "دوام حساب", false, Rules.Reason.NONE);
        check(w, "30001234", "کد تایید شما: 481123", false, Rules.Reason.CODE_OR_BANK);
        check(w, "+989121234567", "وام فوری", true, Rules.Reason.BLOCKED_WORD);
        check(w, "+989121234567", "وامی بدون ضامن", true, Rules.Reason.BLOCKED_WORD);
        check(w, "BANKMELLAT-ADS", "hello", true, Rules.Reason.BLOCKED_SENDER);
    }

    /** Cases from the second review. */
    static void audit2() {
        keepAny("Digikala", "سفارش شما با کد 125 لغو شد.");
        keepAny("Snapp", "سفر شما با کد 512 لغو گردید");
        keepAny("Alibaba", "رزرو با کد 98 لغو شد");
        keepAny("Post", "مرسوله ارسال 2 لغو شد");
        keepAny("+989121234567", "لغو 2 مورد از سفارش");
        keepAny("+989121234567", "کلاس فردا لغو، 15/8 برگزار میشه");
        keepAny("+989121234567", "جلسه لغو شد، 11:30 تماس بگیر");
        keepAny("+989121234567", "پرواز لغو 11-12 جابجا شد");
        // third review: "11" after لغو in ordinary sentences
        for (String b : new String[]{"کلاس ساعت 10 لغو. 11 برگزار میشه", "جلسه 10 لغو، 11 همون جا باش", "قرار لغو، 11 و نیم بیا",
                "قرار امروز لغو، ۱۱ فردا میبینمت", "درخواست لغو اشتراک 11 ماهه شما ثبت شد", "هزینه انصراف 11 هزارتومان",
                "هزینه انصراف: 11 تومن", "مهلت انصراف 11 روزه است", "مهلت انصراف 11ام", "لغو با 11 دلار", "نوبت شما لغو. با 11 تماس بگیرید",
                "لغو 11 چک", "لغو، 11 ام آذر", "سانس لغو، 11 بامداد", "سانس لغو، 11 الی 13 جایگزین", "لغو 11 نفره",
                "لغو با 11 امتیاز کسر", "انصراف: 11 کیلومتر", "کد لغو 11 است", "عدد 11 برای لغو کافیه", "ساعت 9 لغو کن 11 بذار", "لغو شد 11"}) {
            keepAny("+982188776655", b);
        }
        remove("Shop", "تخفیف\nلغو11 www.digikala.com", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("Shop", "تخفیف ۵۰٪ لغو۱۱ فروشگاه ما", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("Shop", "تخفیف ویژه لغو11 Digikala", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("Shop", "تخفیف ویژه لغو 11 بزنید", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("Irancell", "فصل حراج فرا رسید! 50% تخفیف 🎁🎁 www.irancell.ir", Rules.Reason.AD_CONTENT);
        remove("HAMRAH AVAL", "جشنواره قرعه کشی جایزه 🎁🎁 hamrahaval.ir تا به آرزوهایتان برسید!!", Rules.Reason.AD_CONTENT);
        Rules w = new Rules(NONE, NONE, NONE, list("11"), true);
        check(w, "+989121234567", "حراج لغو11 شد", true, Rules.Reason.BLOCKED_WORD);
    }

    /** Texts the user reported on 29 Nov (screenshots). */
    static void reported2() {
        remove("10001573", "خرید طلا با کارمزد صفر🎉\nویژه سرویس سرمایه‌گذاری تارا\n⏰فقط تا ۱۰ آذر\nخرید👇\nhttps://tara.mobi/servicesTab?key=microFinance\nلغو11", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("90000259", "750 تومن تخفیف🤩\nکد: SDOG\nکف خرید: 5 میلیون\nتکنولایف: tchl.ir/nb\nلغو11", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("SNAPPFOOD", "تا ۷۰٪ تخفیف سفارش گل، شیرینی، شکلات و هدیه\nویژه روز مادر رو از دست نده😮\nمامانم تو قلبم می‌مونه🩷\nسفارش از اسنپ‌فود👇\nhttps://i.snpf.ir/iqjbf\n\nلغو11", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("SNAPPFOOD", "۳۰۰ هزار تومان تخفیف خرید شیرینی و آجیل ازاسنپ‌فود🍰\nVC11WK96DMCSW30HJ\n۱۵۰ هزار تومان ۲ بار مصرف\nتا ۷ روز\ni.snpf.ir/7cya0\nلغو 11l.eu/s", Rules.Reason.UNSUBSCRIBE_CODE);
        remove("HamraheMan", "🎁 با پرداخت قبض بدون کارمزد، برنده شمش طلا این هفته شو!\nاز «همراه من» بدون کارمزد، با وصولی آنی پرداخت کن و وارد قرعه کشی شمش طلا بشو:\n"
                + "زمان این هفته داره میگذره:\nhttps://zbl.io/MClswGri6fp", Rules.Reason.AD_CONTENT);
        // still kept
        keepAny("HAMRAH AVAL", "قبض شما 125,000 ریال. مهلت پرداخت 1403/09/10. mci.ir/bill");
        keepAny("Snapp", "سفر شما لغو شد. snapp.ir/help");
        keepAny("+989121234567", "اینو ببین tchl.ir/nb");
    }

    private static void keepAny(String from, String body) {
        Rules.Verdict v = DEFAULT.check(from, body, false);
        is(!v.remove, from + " | " + body.replace('\n', ' ') + " → " + v + " (expected KEEP)");
    }

    // ------------------------------------------------------------------

    private static List<String> list(String... s) {
        return Arrays.asList(s);
    }

    private static void remove(String from, String body, Rules.Reason why) {
        check(DEFAULT, from, body, true, why);
    }

    private static void keep(String from, String body, Rules.Reason why) {
        check(DEFAULT, from, body, false, why);
    }

    private static void check(Rules r, String from, String body, boolean remove, Rules.Reason why) {
        Rules.Verdict v = r.check(from, body, false);
        is(v.remove == remove && v.reason == why, from + " | " + body.replace('\n', ' ') + " → " + v + " (expected " + (remove ? "REMOVE " : "KEEP ") + why + ")");
    }

    private static void eq(String got, String want) {
        is(want.equals(got), "'" + got + "' expected '" + want + "'");
    }

    private static void is(boolean ok, String what) {
        if (ok) {
            passes++;
        } else {
            fails++;
            System.out.println("FAIL: " + what);
        }
    }
}
