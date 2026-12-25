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
        Rules gentle = new Rules(none, none, none, none, true, true, Rules.GENTLE);
        Rules strict = new Rules(none, none, none, none, true, true, Rules.STRICT);
        String offer = "sale https://example.com";
        check(!gentle.check("30001234", "sale", false).remove, "gentle single word");
        check(gentle.check("30001234", offer, false).remove, "gentle with link");
        check(!rules.check("Shop", offer, false).remove, "balanced unchanged");
        check(strict.check("Shop", offer, false).remove, "strict offer");
        check(!strict.check("+989121234567", offer, false).remove, "personal mobile");
        check(!strict.check("Shop", offer, true).remove, "contact");
        check(!new Rules(none, none, none, none, true, false, Rules.STRICT).check("Shop", offer, false).remove, "smart off");
        check(new Rules(none, List.of("Shop"), none, none, true, true, Rules.GENTLE)
                .check("Shop", "hello", false).remove, "explicit block");
        check(Rules.hasLink(offer) && Rules.unsubscribeSignal("3000", "حراج لغو۱۱"), "preview signals");
        for (Rules level : List.of(gentle, rules, strict)) {
            check(!level.check("30001234", "کد ورود شما ۱۲۳۴۵۶ است لغو11", false).remove, "protected OTP");
            check(!level.check("Shop", "سفارش شما با تخفیف ثبت شد https://example.com", false).remove, "protected order");
        }
        Rules.Assessment bulk = rules.assess("30001234", "sale", false, none, 35, 60, () -> 0);
        check(bulk.score == 60 && bulk.action == Rules.Action.REMOVE, "inclusive removal boundary");
        check(rules.assess("30001234", "sale", false, none, 35, 61, () -> 0).action == Rules.Action.REVIEW, "raised threshold");
        check(rules.assess("30001234", "sale", false, none, 61, 90, () -> 0).action == Rules.Action.KEEP, "raised review boundary");
        check(rules.assess("Shop", offer, false, none, 45, 60, () -> 0).action == Rules.Action.REVIEW, "inclusive review boundary");
        check(rules.assess("Shop", offer, false, none, 35, 60, () -> 20).action == Rules.Action.REVIEW, "two votes are insufficient");
        check(rules.assess("Shop", offer, false, none, 35, 60, () -> 30).action == Rules.Action.REMOVE, "learned template");
        check(rules.assess("09121234567", offer, false, none, 35, 60, () -> 30).action != Rules.Action.REMOVE, "no learned mobile delete");
        check(rules.assess("Shop", offer, true, none, 35, 60, () -> 30).action == Rules.Action.KEEP, "contact priority");
        check(rules.assess("30001234", "sale", false, none, 35, 60, () -> -10).action == Rules.Action.REVIEW, "negative feedback");
        check(rules.assess("30001234", "sale", false, List.of("sale"), 35, 60, () -> 30).action == Rules.Action.REVIEW, "forced review");
        check(rules.assess("30001234", "Your login code is 48213", false, List.of("login"), 35, 60, () -> 30).action == Rules.Action.KEEP, "OTP priority");
        check(rules.assess("30001234", "یک پیام معمولی لغو11", false, none, 35, 60, () -> 0).action == Rules.Action.REVIEW, "bare footer");
        check(rules.assess("30001234", "حراج تخفیف جشنواره https://example.com لغو11", false, none, 35, 60, () -> 30).score == 100, "bounded score");
        check(gentle.assess("30001234", "sale", false, none, 35, 60, () -> 0).action == Rules.Action.KEEP, "gentle stays conservative");
        System.out.println("RegressionTest: " + cases + " passed");
    }
}
