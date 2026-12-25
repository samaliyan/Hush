package io.github.samaliyan.hush;

import java.util.List;

public final class RegressionTest {
    private static int cases;
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        cases++;
    }

    public static void main(String[] args) {
        List<String> none = List.of();
        Rules rules = new Rules(none, none, none, none, true, true);
        for (String body : List.of("سفارش شما با تخفیف ثبت شد", "سفارش شما با تخفیف ثبت شد ✅",
                "سفارش شما با تخفیف و ارسال رایگان ثبت شد", "وقت ویزیت: فردا ساعت ۱۰\nلغو11",
                "کد ورود شما ۱۲۳۴۵۶ است\nلغو11", "پرداخت شما با تخفیف انجام شد ✅\nلغو11",
                "مرسوله شما آماده تحویل است 🎁\nلغو11", "رزرو شما تایید گردید ✅\nلغو11")) {
            check(!rules.check("10001234", body, false).remove, body);
        }
        check(rules.check("10001234", "برای ثبت سفارش با تخفیف کلیک کنید ✅\nلغو11", false).remove, "promotion");
        check(rules.check("10001234", "وقت ویزیت با تخفیف ویژه\nلغو11", false).remove, "appointment ad");
        String body = "Flash offer number two";
        check(MessageIdentity.matches("30007777", body, 50, "۳۰۰۰۷۷۷۷", body, 50), "same notification");
        check(!MessageIdentity.matches("30007777", body, 50, "30007778", body, 50), "wrong sender");
        check(!MessageIdentity.matches("30007777", body, 50, "30007777", body, 51), "different arrival");
        check(!MessageIdentity.matches("30007777", body, 50, null, body, 50), "unknown sender");
        check(!MessageIdentity.matches("30007777", body, 50, "30007777", "other message", 50), "different text");
        check(MessageIdentity.matches("30007777", body, 50, "30007777", "Flash offer number…", 50), "truncated");
        check(!MessageIdentity.matches("30007777", body, 50, "30007777", "Flash…", 50), "short prefix");
        check(MessageIdentity.sameSender("+989121234567", "0912 123 4567"), "country code");
        check(!MessageIdentity.sameSender("", ""), "empty titles");
        check(!MessageIdentity.fingerprint("abc", "Aa").equals(MessageIdentity.fingerprint("abc", "BB")), "String hash collision");
        check(!MessageIdentity.fingerprint("ab", "c").equals(MessageIdentity.fingerprint("a", "bc")), "field boundary");
        String hidden = "Sensitive notification content hidden";
        check(MessageIdentity.hiddenCandidate("30007777", 50, "Messages", hidden, 50), "redacted text");
        check(!MessageIdentity.hiddenCandidate("30007777", 50, "30007778", hidden, 50), "other redacted sender");
        check(!MessageIdentity.hiddenCandidate("30007777", 50, "Messages", body, 50), "visible mismatch");
        check(!MessageIdentity.hiddenCandidate("30007777", 50, "Messages", hidden, 51), "other redacted time");
        check(MessageIdentity.hiddenCandidate("30007777", 50, "پیام‌ها", "محتوای اعلان حساس پنهان شده است", 50), "Persian redaction");
        System.out.println("RegressionTest: " + cases + " passed");
    }
}
