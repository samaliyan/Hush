package io.github.samaliyan.hush;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Decides whether a text message is advertising. Plain Java (no Android), so it is unit-tested on its own.
 *
 * <p>Order of the checks (the first one that matches decides):
 * <ol>
 *   <li>sender on the user's Allow list, or a saved contact: keep;</li>
 *   <li>a word from the user's Allow words: keep;</li>
 *   <li>sender on the user's Block list (a number or the start of a number): remove;</li>
 *   <li>a word from the user's Block words: remove (the user's own rule wins over everything built in);</li>
 *   <li>an unsubscribe code ("لغو۱۱", "لغو 11", "لغو ارسال: ۱۱" …). Iranian law requires it in every
 *       advertising text, and real messages (banks, codes, people) never have it: remove;</li>
 *   <li>a login/verification code (a code word and the code's digits) or a bank transaction
 *       ("مانده: 5,000,000" — a bank word followed by an amount): keep;</li>
 *   <li>sent from a bulk advertising line (1000…, 2000…, 3000…, 5000…), if that rule is on: remove;</li>
 *   <li>the text reads like advertising (offers, discounts, instalments, gifts, links, many emojis), if smart
 *       detection is on: remove. See {@link #adScore};</li>
 *   <li>anything else: keep.</li>
 * </ol>
 */
final class Rules {

    enum Reason {
        ALLOWED_SENDER("Sender is on your Allow list"),
        CONTACT("Sender is in your contacts"),
        ALLOWED_WORD("Contains an allowed word"),
        BLOCKED_SENDER("Sender is on your Block list"),
        UNSUBSCRIBE_CODE("Has an unsubscribe code"),
        CODE_OR_BANK("Looks like a login code or bank message"),
        BLOCKED_WORD("Contains a blocked word"),
        AD_LINE("Sent from an advertising line"),
        AD_CONTENT("Reads like advertising (offers, links)"),
        NONE("No rule matched");

        final String label;

        Reason(String label) {
            this.label = label;
        }
    }

    static final class Verdict {
        final boolean remove;
        final Reason reason;

        Verdict(boolean remove, Reason reason) {
            this.remove = remove;
            this.reason = reason;
        }

        @Override public String toString() {
            return (remove ? "REMOVE " : "KEEP ") + reason;
        }
    }

    /** Number starts of the bulk advertising lines in Iran. */
    static final List<String> AD_LINE_PREFIXES = Collections.unmodifiableList(java.util.Arrays.asList("1000", "2000", "3000", "5000"));

    /** Words that may stand between "لغو" and the code ("لغو ارسال پیامک: ۱۱", "لغو با ارسال 11"). */
    private static final String FILL = "عضویت|اشتراک|ارسال|پیامک|پیام|تبلیغاتی|تبلیغات|عدد|کلمه|کد|را|به|با|جهت";
    private static final String SEP = "[ \\t:=\\-_./()\\[\\]«»\"'*،,؛;#]|\\p{So}";

    /**
     * The unsubscribe code: "لغو" (or "انصراف"), at most a few marks or filler words, and a number of 1–3 digits.
     * <ul>
     *   <li>Any code: then the end of the line, a mark, or "را ارسال …" / "بزنید". So "هزینه لغو: 15,000 تومان",
     *       "جلسه لغو، به 15 آذر", "کلاس لغو، 15/8" and "در صورت انصراف 10 درصد" are not codes.</li>
     *   <li>The usual code 11 with more text after it on the line, only with positive signs: written together
     *       with the word ("لغو11 فروشگاه ما"), or followed by a link or a Latin name ("لغو 11 www.shop.ir",
     *       "لغو 11 Digikala"). Not "لغو، 11 فردا میبینمت" or "انصراف 11 هزارتومان".</li>
     *   <li>The reverse forms "ارسال 11 جهت لغو", "عدد 11 را برای لغو ارسال کنید" (not "با کد 125 لغو شد"), and a
     *       line "11 لغو".</li>
     * </ul>
     * (The repeat is limited, so a long run of marks cannot overflow the stack.)
     */
    private static final Pattern UNSUBSCRIBE = Pattern.compile(
            "(لغو|انصراف)(" + SEP + "|" + FILL + "){0,12}+"
                    + "[0-9]{1,3}(?![0-9]|[,٬./:\\-][0-9])[ \\t]*($|\\n|[^\\p{L}\\p{N}\\s%٪]|(را |رو )?(ارسال|بفرست|پیامک|بزن|به ))"
                    + "|(لغو|انصراف)11(?![0-9]|[,٬./:\\-][0-9])"
                    + "|(لغو|انصراف)[ \\t]*[:=]?[ \\t]*11[ \\t]+(https?://|www\\.|[a-z])"
                    + "|(ارسال|عدد|کد|بفرستید)[ \\t:]*[0-9]{1,3}(?![0-9])[ \\t]*(را |رو )?(جهت|برای)[ \\t]*(لغو|انصراف)"
                    + "[ \\t]*($|\\n|[^\\p{L}\\p{N}\\s]|ارسال|بفرست|پیامک|کنید)"
                    + "|(^|\\n)[ \\t]*[0-9]{1,3}[ \\t]*(لغو|انصراف)[ \\t]*($|\\n)"
                    // an unsubscribe link: "لغو 11l.eu/s", "لغو: https://…"
                    + "|(لغو|انصراف)[ \\t:]*(https?://|www\\.|[a-z0-9-]+\\.[a-z]{2,6}/)");

    /** Login / verification code words, in Persian and English (kept only together with {@link #CODE_DIGITS}). */
    private static final Pattern CODE = Pattern.compile(
            "(کد|رمز)\\s*(ی|های)?\\s*(تایید|تأیید|تاييد|ورود|یکبار|یک بار|پویا|فعال\\s*سازی|عبور|امنیتی|موقت|دوم|اعتبار\\s*سنجی|احراز|پیگیری)"
                    + "|رمز\\s*پویا|کد\\s*شما|رمز\\s*شما"
                    + "|(کد|رمز|(?i:\\bcode\\b|\\bpin\\b))\\s*(?i:is)?\\s*[:：]?\\s*[0-9]{4,8}(?![0-9])"
                    + "|(?i:\\b(otp|verification|verify|one[- ]?time|passcode|password|login code|security code|your code|auth(entication)? code)\\b)");

    private static final Pattern CODE_DIGITS = Pattern.compile("(?<![0-9])[0-9]{4,8}(?![0-9])");

    private static final String AMOUNT = "([0-9]{1,3}([,٬،.][0-9]{3})+|[0-9]{4,})";

    /**
     * A bank transaction: a bank word followed by an amount, with at most two small words between
     * ("مانده: 5,000,000", "مانده حساب: 5,000,000", "واریزی:+2,000,000", "مبلغ: 250,000 ریال").
     * Advertising also uses these words ("۳ روز مانده", "تا پایان موجودی") but not with an amount after them.
     */
    private static final Pattern BANK = Pattern.compile(
            "(مانده|موجودی|برداشت|واریزی?|انتقال|(?i:mande|balance|bardasht|variz))"
                    + "(\\s+(حساب|شما|از|به|کارت|وجه|مبلغ|ریالی)){0,2}\\s*[:：=]?\\s*[+-]?" + AMOUNT
                    + "|مانده\\s*[:：]\\s*[+-]?[0-9]+"
                    + "|مبلغ\\s*[:：]?\\s*[+-]?" + AMOUNT + "\\s*[+-]?\\s*ریال");

    /** Messages of the courts and similar official services: always kept. */
    private static final Pattern OFFICIAL = Pattern.compile("ابلاغیه|سامانه ثنا|قوه قضاییه");

    private final List<String> allowNumbers, allowNames;
    private final List<String> blockNumbers, blockNames;
    private final List<String> allowWords;
    private final List<String> blockWords;
    private final boolean adLines;
    private final boolean smart;

    /**
     * @param allowNumbers senders that are never removed: numbers (any format; compared after normalising)
     *                     or sender names ("Snapp", compared without case)
     * @param blockNumbers senders that are always removed: numbers, starts of numbers, or sender names
     * @param allowWords   words/phrases that keep a message
     * @param blockWords   words/phrases that remove a message
     * @param adLines      the "advertising lines" rule (1000…, 2000…, 3000…, 5000…) is on
     */
    Rules(List<String> allowNumbers, List<String> blockNumbers, List<String> allowWords, List<String> blockWords, boolean adLines) {
        this(allowNumbers, blockNumbers, allowWords, blockWords, adLines, true);
    }

    /** @param smart the "smart detection" rule (advertising recognised by its wording, see {@link #adScore}) is on */
    Rules(List<String> allowNumbers, List<String> blockNumbers, List<String> allowWords, List<String> blockWords, boolean adLines,
          boolean smart) {
        this.smart = smart;
        this.allowNumbers = normNumbers(allowNumbers);
        this.blockNumbers = normNumbers(blockNumbers);
        this.allowNames = names(allowNumbers);
        this.blockNames = names(blockNumbers);
        this.allowWords = normWords(allowWords);
        this.blockWords = normWords(blockWords);
        this.adLines = adLines;
    }

    /**
     * @param sender    the sender as Android reports it ("+98300012", "3000505", "Snapp" …)
     * @param body      the full text
     * @param inContacts the sender is a saved contact
     */
    Verdict check(String sender, String body, boolean inContacts) {
        String num = normalizeNumber(sender);
        String text = normalizeText(body);
        String lines = normalizeLines(body);

        String name = num.isEmpty() ? nameKey(sender) : "";
        if (!num.isEmpty() ? matchesExact(allowNumbers, num) : matchesExact(allowNames, name)) return keep(Reason.ALLOWED_SENDER);
        if (inContacts) return keep(Reason.CONTACT);
        if (containsAny(text, allowWords)) return keep(Reason.ALLOWED_WORD);
        if (!num.isEmpty() ? startsWithAny(num, blockNumbers) : matchesExact(blockNames, name)) return remove(Reason.BLOCKED_SENDER);
        if (containsAny(text, blockWords)) return remove(Reason.BLOCKED_WORD);
        if (UNSUBSCRIBE.matcher(lines).find()) return remove(Reason.UNSUBSCRIBE_CODE);
        if ((CODE.matcher(text).find() && CODE_DIGITS.matcher(text).find()) || BANK.matcher(text).find()
                || OFFICIAL.matcher(text).find()) return keep(Reason.CODE_OR_BANK);
        if (adLines && isAdLine(num)) return remove(Reason.AD_LINE);
        if (smart && looksLikeAd(num, text)) return remove(Reason.AD_CONTENT);
        return keep(Reason.NONE);
    }

    // ------------------------------------------------------------------ smart detection
    // Not every advertising text has an unsubscribe code: operators (HAMRAH AVAL, Irancell) and many shops leave
    // it out. Such texts are recognised by how they are written: offer words, a link, emojis, "!".

    /** Not inside a word: "وام" is not found in "اقوام", "محدود" not in "محدودیت". */
    private static final String B = "(?<!\\p{L})";

    /** Offer words; each different one found counts once. */
    private static final Pattern[] PROMO = {
            p("تخفیف|(?i:\\b(off|sale|discount)\\b)|[0-9]+ ?[%٪]|[%٪] ?[0-9]+"),
            p("حراج"),
            p("جشنواره"),
            p("(فروش|پیشنهاد|طرح) ویژه"),
            p("قرعه ?کشی"),
            p("جایزه|جوایز"),
            p(B + "(هدیه|کادو)"),
            p("رایگان|(?i:\\bfree\\b)"),
            p(B + "(قسط|اقساط)"),
            p("اعتبار خرید|بن خرید|کش ?بک|(?i:cashback)"),
            p(B + "وام(?!\\p{L})"),
            p("فرصت|فقط تا|فقط امروز|همین (الان|حالا|امروز)|" + B + "محدود(?!یت)"),
            p(B + "(بخر|بخرید|خرید کن(ید)?|سفارش (بده|دهید))(?!\\p{L})"),
            p("(کلیک کن|ثبت ?نام کن|عضو شو|دانلود کن|نصب کن|فعال ?سازی کن)(ید)?(?!\\p{L})|فعال ?سازی سریع"),
            p("بلک ?فرایدی|(?i:black ?friday)|جمعه (سیاه|طلایی)|روز (مادر|زن|پدر|مرد)|" + B + "نوروز(?!\\p{L})"),
            p(B + "برنده|شمش طلا|سکه طلا"),
            p("(بدون|با|صفر) ?کارمزد|کارمزد صفر|کف خرید|از دست نده"),
    };

    /**
     * A receipt or notice about something the user did or has (an order, a ride, a bill, a loan, a top-up):
     * such texts mention discounts and links too, but are never treated as advertising by their wording.
     */
    private static final Pattern TRANSACTION = p(
            "(ثبت|انجام|فعال|صادر|واریز|تصویب|پرداخت|تحویل|ارسال|لغو|شارژ|تمدید|رزرو) (شد|گردید)"
                    + "|پیگیری|قبض|سررسید|معوق|مصرف شده|سفارش شما|سفر شما|حساب شما|کارت شما|تراکنش"
                    // "رسید" as a receipt ("رسید: …", "رسید سفر"), not as "arrived" ("فصل حراج فرا رسید!", "برسید")
                    + "|(?<!\\p{L})رسید(?=\\s*[:：]|\\s+(سفر|پرداخت|خرید|تراکنش|شما))"
                    + "|(?<!\\p{L})نوبت (شما )?(در|برای|فردا|امروز|ساعت|ثبت|رزرو)");

    private static final Pattern LINK = p("(?i:https?://|www\\.|\\b[a-z0-9-]+\\.(com|ir|io|net|org|me|link|ly|co|app|shop|store|site|online|xyz|info)\\b)");
    /** Link shorteners and click trackers: real messages from people almost never use them. */
    private static final Pattern TRACKER = p("(?i:adtrace|bit\\.ly|cutt\\.ly|tinyurl|yun\\.ir|b2n\\.ir|zaya\\.io|zbl\\.io|11l\\.eu|i\\.snpf\\.ir|l\\.vrgl|utm_|click\\."
            // a very short domain with one short token: a link shortener ("zbl.io/MClswGri6fp", "tchl.ir/nb")
            + "|\\b[a-z0-9]{2,5}\\.(io|eu|ly|to|gl|gd|ir|me)/[a-z0-9]{2,12}(?![a-z0-9/._-]))");

    private static Pattern p(String re) {
        return Pattern.compile(re);
    }

    /**
     * How much a (normalised) text reads like advertising: 2 points per different offer word (at most 4 of them),
     * 2 for a link, 1 more for a click tracker, 1–2 for emojis, 1 for several "!".
     */
    static int adScore(String text) {
        int score = 2 * Math.min(promoWords(text), 4);
        if (LINK.matcher(text).find()) score += 2;
        if (TRACKER.matcher(text).find()) score += 1;
        int e = emojis(text);
        if (e >= 6) score += 2;
        else if (e >= 3) score += 1;
        if (bangs(text) >= 2) score += 1;
        return score;
    }

    static int promoWords(String text) {
        int n = 0;
        for (Pattern w : PROMO) if (w.matcher(text).find()) n++;
        return n;
    }

    /**
     * At least two different offer words, a score of 6, and no sign of a receipt or notice. Then:
     * <ul>
     *   <li>a personal mobile number (09…) also needs a click tracker, or three offer words and three emojis — a
     *       friend sending a shop link with "30% off" is not removed;</li>
     *   <li>any other sender (a name, a short code, a landline) needs three offer words, or a click tracker, or
     *       emojis or "!" as well.</li>
     * </ul>
     */
    static boolean looksLikeAd(String num, String text) {
        int words = promoWords(text);
        if (words < 2 || adScore(text) < 6) return false;
        boolean tracker = TRACKER.matcher(text).find();
        // a receipt word ("قبض", "پیگیری" …) does not protect a text that pushes offers through a link shortener
        if (TRANSACTION.matcher(text).find() && !(tracker && words >= 3)) return false;
        int e = emojis(text);
        boolean mobile = num.length() == 10 && num.startsWith("9");
        if (mobile) return tracker || (words >= 3 && e >= 3);
        return tracker || words >= 3 || e >= 2 || bangs(text) >= 2;
    }

    private static int bangs(String text) {
        int n = 0;
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '!') n++;
        return n;
    }

    static int emojis(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if ((cp >= 0x1F300 && cp <= 0x1FAFF) || (cp >= 0x2600 && cp <= 0x27BF) || cp == 0x2B50 || cp == 0x2B55) n++;
            i += Character.charCount(cp);
        }
        return n;
    }

    // ------------------------------------------------------------------ helpers (package-visible for tests)

    static boolean isAdLine(String normalizedNumber) {
        return startsWithAny(normalizedNumber, AD_LINE_PREFIXES);
    }

    /**
     * The national form of a number, digits only: "+98 912 123 4567", "00989121234567", "09121234567" and
     * "9121234567" all become "9121234567"; "+9830001234" becomes "30001234". Persian/Arabic digits are read.
     * A sender name without digits ("Snapp") gives "".
     */
    static String normalizeNumber(String raw) {
        if (raw == null) return "";
        StringBuilder clean = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) if (Character.getType(raw.charAt(i)) != Character.FORMAT) clean.append(raw.charAt(i));
        String s = digitsToAscii(clean.toString()).trim();
        // a sender name ("Bank Mellat", "Snapp") is not a number
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetter(c)) return "";
        }
        boolean plus = s.startsWith("+");
        StringBuilder d = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') d.append(c);
        }
        String n = d.toString();
        if (n.startsWith("0098")) n = n.substring(4);
        else if (n.startsWith("98") && (plus || n.length() >= 11)) n = n.substring(2);
        else if (n.startsWith("0") && !n.startsWith("00")) n = n.substring(1);    // 0912… (mobile), 021… (landline), "0935" (a start)
        return n;
    }

    /** Every kind of digit (Persian ۰–۹, Arabic ٠–٩, full-width ０–９ …) → 0–9. */
    static String digitsToAscii(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c > '9' && Character.isDigit(c)) c = (char) ('0' + Character.digit(c, 10));
            b.append(c);
        }
        return b.toString();
    }

    /**
     * Text for matching: Unicode compatibility forms folded (Arabic presentation forms "ﻟﻐﻮ" → "لغو", full-width
     * letters and digits), ASCII digits, Arabic ي/ك → Persian ی/ک, a zero-width non-joiner → space, every other
     * invisible mark (direction marks and isolates, zero-width spaces, BOM, tatweel) and vowel marks removed,
     * every kind of space and line break → one space, lower case.
     *
     * <p>Bulk senders put such invisible characters into "لغو۱۱", on purpose or by their software; the phone shows
     * the same text, but without this step the unsubscribe code would not be found.
     */
    static String normalizeText(String s) {
        return normalize(s, false);
    }

    /** As {@link #normalizeText}, but line breaks stay (as one "\n"): the unsubscribe code is often on its own line. */
    static String normalizeLines(String s) {
        return normalize(s, true);
    }

    private static String normalize(String s, boolean keepLines) {
        if (s == null) return "";
        String t = Normalizer.normalize(s.replace('\u200C', ' '), Normalizer.Form.NFKC);
        t = digitsToAscii(t).replace('\u064A', '\u06CC').replace('\u0649', '\u06CC').replace('\u0643', '\u06A9');
        StringBuilder b = new StringBuilder(t.length());
        int space = 0;          // 0 none, 1 space, 2 line break
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            int type = Character.getType(c);
            if (c == '\u0640' || type == Character.FORMAT || type == Character.NON_SPACING_MARK) continue;
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                boolean line = c == '\n' || c == '\r' || c == '\u2028' || c == '\u2029' || c == '\u0085';
                space = Math.max(space, keepLines && line ? 2 : 1);
                continue;
            }
            if (space > 0 && b.length() > 0) b.append(space == 2 ? '\n' : ' ');
            space = 0;
            b.append(c);
        }
        return b.toString().toLowerCase(Locale.ROOT);
    }

    /** A sender name for comparing: case, spaces, dashes and dots do not matter ("Bank Mellat" = "BANKMELLAT"). */
    static String nameKey(String s) {
        return normalizeText(s).replaceAll("[\\s\\-_.]", "");
    }

    private static List<String> normNumbers(List<String> in) {
        List<String> out = new ArrayList<>();
        if (in == null) return out;
        for (String s : in) {
            String n = normalizeNumber(s);
            if (!n.isEmpty()) out.add(n);
        }
        return out;
    }

    /** The entries that are sender names (have no digits to compare), normalised. */
    private static List<String> names(List<String> in) {
        List<String> out = new ArrayList<>();
        if (in == null) return out;
        for (String s : in) {
            if (normalizeNumber(s).isEmpty()) {
                String n = nameKey(s);
                if (!n.isEmpty()) out.add(n);
            }
        }
        return out;
    }

    private static List<String> normWords(List<String> in) {
        List<String> out = new ArrayList<>();
        if (in == null) return out;
        for (String s : in) {
            String w = normalizeText(s);
            if (!w.isEmpty()) out.add(w);
        }
        return out;
    }

    private static boolean matchesExact(List<String> list, String n) {
        for (String s : list) if (s.equals(n)) return true;
        return false;
    }

    private static boolean startsWithAny(String n, List<String> prefixes) {
        if (n.isEmpty()) return false;
        for (String p : prefixes) if (!p.isEmpty() && n.startsWith(p)) return true;
        return false;
    }

    /**
     * One of the words is in the text at the start of a word ("وام" is found in "وام" and "وامی", but not in
     * "اقوام"); a number not inside a longer number ("11" is found in "لغو11", not in "481123").
     */
    static boolean containsAny(String text, List<String> words) {
        for (String w : words) {
            for (int i = text.indexOf(w); i >= 0; i = text.indexOf(w, i + 1)) {
                if (i == 0) return true;
                char before = text.charAt(i - 1), first = w.charAt(0);
                // a word does not start inside another word; a number not inside another number ("11" in "لغو11" is fine)
                if (Character.isLetter(first) ? !Character.isLetter(before) : !Character.isDigit(first) || !Character.isDigit(before)) return true;
            }
        }
        return false;
    }

    private static Verdict keep(Reason r) {
        return new Verdict(false, r);
    }

    private static Verdict remove(Reason r) {
        return new Verdict(true, r);
    }
}
