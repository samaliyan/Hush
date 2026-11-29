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

    /** "لغو" followed (after at most a few spaces or marks) by a number: the unsubscribe code. */
    private static final Pattern UNSUBSCRIBE = Pattern.compile(
            "(لغو|انصراف)([^\\p{L}\\p{N}]|عضویت|ارسال|پیامک|پیام|تبلیغاتی|تبلیغات|عدد|کلمه|کد|را|به)*[0-9]{1,3}(?![0-9])");

    /** Login / verification code words, in Persian and English (kept only together with {@link #CODE_DIGITS}). */
    private static final Pattern CODE = Pattern.compile(
            "(کد|رمز)\\s*(ی|های)?\\s*(تایید|تأیید|تاييد|ورود|یکبار|یک بار|یک‌بار|پویا|فعال\\s*سازی|فعال‌سازی|عبور|امنیتی|موقت|دوم|اعتبارسنجی|احراز)"
                    + "|رمز\\s*پویا|کد\\s*شما|رمز\\s*شما"
                    + "|(?i:\\b(otp|verification|verify|one[- ]?time|passcode|password|login code|security code|your code|auth(entication)? code)\\b)");

    /** Bank transaction texts. */
    private static final Pattern CODE_DIGITS = Pattern.compile("(?<![0-9])[0-9]{4,8}(?![0-9])");

    /**
     * A bank transaction: a bank word directly followed by an amount ("مانده: 5,000,000", "برداشت 250000").
     * Advertising also uses these words ("۳ روز مانده", "تا پایان موجودی") but not with an amount after them.
     */
    private static final Pattern BANK = Pattern.compile(
            "(مانده|موجودی|برداشت|واریز|انتقال|(?i:mande|balance|bardasht|variz))\\s*[:：=]?\\s*[+-]?"
                    + "([0-9]{1,3}([,٬،.][0-9]{3})+|[0-9]{4,})");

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

        String name = num.isEmpty() ? normalizeText(sender) : "";
        if (!num.isEmpty() ? matchesExact(allowNumbers, num) : matchesExact(allowNames, name)) return keep(Reason.ALLOWED_SENDER);
        if (inContacts) return keep(Reason.CONTACT);
        if (containsAny(text, allowWords)) return keep(Reason.ALLOWED_WORD);
        if (!num.isEmpty() ? startsWithAny(num, blockNumbers) : matchesExact(blockNames, name)) return remove(Reason.BLOCKED_SENDER);
        if (containsAny(text, blockWords)) return remove(Reason.BLOCKED_WORD);
        if (UNSUBSCRIBE.matcher(text).find()) return remove(Reason.UNSUBSCRIBE_CODE);
        if ((CODE.matcher(text).find() && CODE_DIGITS.matcher(text).find()) || BANK.matcher(text).find()) return keep(Reason.CODE_OR_BANK);
        if (adLines && isAdLine(num)) return remove(Reason.AD_LINE);
        if (smart && looksLikeAd(num, text)) return remove(Reason.AD_CONTENT);
        return keep(Reason.NONE);
    }

    // ------------------------------------------------------------------ smart detection
    // Not every advertising text has an unsubscribe code: operators (HAMRAH AVAL, Irancell) and many shops leave
    // it out. Such texts are recognised by how they are written: offer words, a link, emojis, "!".

    /** Offer words; each different one found counts once. */
    private static final Pattern[] PROMO = {
            p("تخفیف|(?i:\\b(off|sale|discount)\\b)"),
            p("[0-9]+ ?[%٪]|[%٪] ?[0-9]+"),
            p("حراج"),
            p("جشنواره"),
            p("ویژه"),
            p("قرعه ?کشی"),
            p("جایزه|جوایز"),
            p("هدیه|کادو"),
            p("رایگان|(?i:\\bfree\\b)"),
            p("قسط|اقساط"),
            p("اعتبار خرید|بن خرید|کش ?بک|(?i:cashback)"),
            p("وام"),
            p("امتیاز"),
            p("فرصت|فقط تا|همین (الان|حالا|امروز)|محدود"),
            p("بخر|بخرید|خرید کن|سفارش (بده|دهید)"),
            p("کلیک کن|کلیک کنید|ثبت ?نام کن|عضو (شو|شوید)|دانلود کن|نصب کن|فعال ?سازی"),
            p("بلک ?فرایدی|(?i:black ?friday)|یلدا|نوروز|روز (مادر|زن|پدر|مرد)"),
            p("شارژ|بسته (اینترنت|هدیه)|گیگ"),
    };

    private static final Pattern LINK = p("(?i:https?://|www\\.|\\b[a-z0-9-]+\\.(com|ir|io|net|org|me|link|ly|co|app|shop|store|site|online|xyz|info)\\b)");
    /** Link shorteners and click trackers: real messages from people almost never use them. */
    private static final Pattern TRACKER = p("(?i:adtrace|bit\\.ly|cutt\\.ly|tinyurl|yun\\.ir|b2n\\.ir|zaya\\.io|l\\.vrgl|utm_|click\\.)");

    private static Pattern p(String re) {
        return Pattern.compile(re);
    }

    /**
     * How much a (normalised) text reads like advertising: 2 points per different offer word (at most 4 of them),
     * 2 for a link, 1 more for a click tracker, 1–2 for emojis, 1 for several "!".
     */
    static int adScore(String text) {
        int words = promoWords(text);
        int score = 2 * Math.min(words, 4);
        if (LINK.matcher(text).find()) score += 2;
        if (TRACKER.matcher(text).find()) score += 1;
        int e = emojis(text);
        if (e >= 6) score += 2;
        else if (e >= 3) score += 1;
        int bang = 0;
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '!') bang++;
        if (bang >= 2) score += 1;
        return score;
    }

    static int promoWords(String text) {
        int n = 0;
        for (Pattern w : PROMO) if (w.matcher(text).find()) n++;
        return n;
    }

    /**
     * At least two different offer words and a score of 6. A text from a personal mobile number (09…) also needs
     * a link or several emojis, so a friend writing "there is a 50% discount" is not removed.
     */
    static boolean looksLikeAd(String num, String text) {
        if (promoWords(text) < 2 || adScore(text) < 6) return false;
        boolean mobile = num.length() == 10 && num.startsWith("9");
        if (!mobile) return true;
        return LINK.matcher(text).find() || emojis(text) >= 3;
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
        String s = digitsToAscii(raw).trim();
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
     * invisible mark (direction marks and isolates, zero-width spaces, BOM, tatweel) removed, every kind of space
     * (no-break, thin …) → one space, lower case.
     *
     * <p>Bulk senders put such invisible characters into "لغو۱۱" on purpose or by their software; the phone shows
     * the same text, but without this step the unsubscribe code would not be found.
     */
    static String normalizeText(String s) {
        if (s == null) return "";
        String t = Normalizer.normalize(s.replace('\u200C', ' '), Normalizer.Form.NFKC);
        t = digitsToAscii(t).replace('\u064A', '\u06CC').replace('\u0649', '\u06CC').replace('\u0643', '\u06A9');
        StringBuilder b = new StringBuilder(t.length());
        boolean space = false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '\u0640' || Character.getType(c) == Character.FORMAT) continue;
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                space = true;
                continue;
            }
            if (space && b.length() > 0) b.append(' ');
            space = false;
            b.append(c);
        }
        return b.toString().toLowerCase(Locale.ROOT);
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
                String n = normalizeText(s);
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

    private static boolean containsAny(String text, List<String> words) {
        for (String w : words) if (text.contains(w)) return true;
        return false;
    }

    private static Verdict keep(Reason r) {
        return new Verdict(false, r);
    }

    private static Verdict remove(Reason r) {
        return new Verdict(true, r);
    }
}
