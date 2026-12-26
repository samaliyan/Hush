package io.github.samaliyan.hush;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides whether a text message is advertising. Plain Java (no Android), so it is unit-tested on its own.
 *
 * <p>Allow lists, contacts, sensitive messages and transaction confirmations are checked first.
 * Blocks can override advertising thresholds but cannot override these protections. The remaining
 * candidates are scored by assess() for keeping, review or removal.
 */
final class Rules {

    enum Reason {
        CUSTOM("Advanced rule"),
        ALLOWED_SENDER("Sender is on your Allow list"),
        CONTACT("Sender is in your contacts"),
        ALLOWED_WORD("Contains an allowed word"),
        BLOCKED_SENDER("Sender is on your Block list"),
        UNSUBSCRIBE_CODE("Has an unsubscribe code"),
        CODE_OR_BANK("Looks like a login code or bank message"),
        SERVICE("Looks like a notice about an order, bill or appointment"),
        SUSPICIOUS("Says it is from the courts, but the link is not theirs: may be a fraud"),
        BLOCKED_WORD("Contains a blocked word"),
        AD_LINE("Advertising from a bulk line"),
        AD_CONTENT("Reads like advertising (offers, links)"),
        CAUTIOUS("Insufficient evidence at this sensitivity"),
        REVIEW("Held for review"),
        PROTECTED("Protected by a previous decision"),
        LEARNED("Local feedback"),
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

    enum Action { KEEP, REVIEW, REMOVE }

    private static final Pattern SHIELD = Pattern.compile(
            "(?:واریز|برداشت|انتقال|مانده|موجودی)\\s*(?:مبلغ|از|به|وجه|حساب|کارت|شبا).{0,70}[0-9]"
            +"|(?:کد|رمز)\\s*(?:تحویل|مرسوله|دریافت بسته|بازیابی|پیگیری|رهگیری|ورود|یکبار مصرف).{0,40}[0-9a-z]{3}"
            +"|(?:recovery|pickup|delivery|authentication|backup|reset|security)\\s+(?:code|pin)\\b"
            +"|(?:your order|parcel|shipment).{0,50}(?:shipped|delivered|dispatched|in transit)"
            +"|(?:نوبت|ویزیت|جواب آزمایش|نسخه الکترونیک|بیمه نامه|پرونده قضایی|ابلاغیه).{0,60}(?:ثبت شد|آماده|تایید|صادر|[0-9]{3})");

    enum Category { AUTH, BANK, ORDER, DELIVERY, MEDICAL, OFFICIAL, PAYMENT, PERSONAL, ADS, MIXED, RISK, UNKNOWN }
    private static final Pattern ACCESS = Pattern.compile(
        "(?:کد|رمز)\\s*(?:فعال\\s*سازی|احراز|بازیابی|ورود|تایید|تصدیق|امنیتی).{0,35}[a-z0-9]{3,}"
        +"|(?:your|login|verification|activation|access|recovery|one.time)\\s+(?:code|pin|link|token)\\b"
        +"|(?:تایید|ورود|احراز هویت).{0,24}https?://");
    private static final Pattern FINANCE=Pattern.compile("(?:واریز|برداشت|انتقال وجه|مانده حساب|موجودی حساب|از حساب شما کسر).{0,60}[0-9]|[0-9].{0,50}(?:واریز شد|کسر شد|برداشت شد)");
    private static final Pattern BILL=Pattern.compile("شناسه\\s*(?:پرداخت|قبض)|شماره\\s*(?:پیگیری|تراکنش)|payment reference|bill id");
    private static final Pattern PARCEL=Pattern.compile("(?:کد|رمز)\\s*(?:دریافت|تحویل|مرسوله|رهگیری).{0,45}[0-9a-z]{3}|(?:parcel|order|shipment).{0,40}(?:shipped|pickup|delivered)");
    private static final Pattern HEALTH=Pattern.compile("(?:نوبت شما|وقت ویزیت|نتیجه آزمایش|جواب آزمایش|نسخه الکترونیک|بیمه نامه).{0,50}(?:آماده|ثبت|صادر|[0-9])");
    private static final Pattern PURCHASE=Pattern.compile("سفارش شما.{0,50}(?:آماده|ارسال|ثبت|تحویل)|your order.{0,35}(?:confirmed|ready|placed)");
    private static final Pattern WARNING=Pattern.compile("(?:bit\\.ly/|tinyurl\\.com/|t\\.co/|\\.apk\\b|نصب برنامه|اطلاعات کارت|رمز کارت را|برنده شده|پرداخت فوری|پرداخت هزینه پست|ابلاغیه|یارانه|بسته پستی|verify your bank|urgent payment|install app)");
    static boolean risk(String body){
        String text=normalizeText(body);
        return (LINK.matcher(text).find()&&WARNING.matcher(text).find())||text.contains("رمز کارت را ارسال");
    }
    static Category protectedPart(String body){
        for(String t:normalizeLines(body).split("[\\n؛|!]+")){
            if(ACCESS.matcher(t).find())return Category.AUTH;
            if(BILL.matcher(t).find())return Category.PAYMENT;
            if(PARCEL.matcher(t).find())return Category.DELIVERY;
            if(HEALTH.matcher(t).find())return Category.MEDICAL;
            if(PURCHASE.matcher(t).find())return Category.ORDER;
            if(FINANCE.matcher(t).find())return Category.BANK;
            if(OFFICIAL.matcher(t).find())return Category.OFFICIAL;
        }
        return Category.UNKNOWN;
    }
    static Category category(String body,Assessment a){
        if(a.verdict.reason==Reason.SUSPICIOUS||risk(body))return Category.RISK;
        Category part=protectedPart(body);
        if(part!=Category.UNKNOWN)return promoWords(normalizeText(body))>0?Category.MIXED:part;
        switch(a.verdict.reason){
            case CODE_OR_BANK:return Category.AUTH;
            case CONTACT:return Category.PERSONAL;
            case SERVICE:return Category.ORDER;
            default:return a.action==Action.REMOVE?Category.ADS:Category.UNKNOWN;
        }
    }

    static final class Assessment {
        final Action action;
        final Verdict verdict;
        final int score, adjustment;
        int[] parts = new int[8];
        int raw;
        int reviewThreshold=-1,removeThreshold=-1;
        String rule="";
        Action original;
        Category category=Category.UNKNOWN;
        int confidence() {
            if(verdict.reason==Reason.CUSTOM || verdict.reason==Reason.BLOCKED_WORD || verdict.reason==Reason.BLOCKED_SENDER)return 0;
            if(action==Action.REVIEW) return 0;
            if(score==0 || score>=85 && adjustment==0) return 2;
            return 1;
        }
        Assessment evidence(int[] values, int sum) { parts = values; raw = sum; return this; }
        Assessment(Action action, Reason reason, int score, int adjustment) {
            this.original=action;
            this.action = action;
            this.verdict = new Verdict(action == Action.REMOVE, reason);
            this.raw = score;
            this.score = Math.max(0, Math.min(100, score));
            this.adjustment = adjustment;
        }
    }

    /** Evidence points, not a probability. Explicit exceptions and protected notices stay separate. */
    Assessment assess(String sender, String body, boolean contact, List<String> reviewWords,
                      int reviewAt, int removeAt, java.util.function.IntSupplier feedback) {
        Verdict base = check(sender, body, contact);
        if(risk(body))return new Assessment(Action.KEEP,Reason.SUSPICIOUS,0,0);
        if(base.reason!=Reason.CODE_OR_BANK && base.reason!=Reason.CONTACT && base.reason!=Reason.ALLOWED_SENDER
                &&base.reason!=Reason.ALLOWED_WORD && protectedPart(body)!=Category.UNKNOWN)
            return new Assessment(Action.KEEP,Reason.SERVICE,0,0);
        if(base.remove && containsAny(normalizeText(body),reviewWords))
            return new Assessment(Action.REVIEW,Reason.REVIEW,0,0);
        if (base.reason == Reason.BLOCKED_WORD || base.reason == Reason.BLOCKED_SENDER)
            return new Assessment(Action.REMOVE, base.reason, 100, 0);
        if (!base.remove && base.reason != Reason.NONE && base.reason != Reason.CAUTIOUS)
            return new Assessment(Action.KEEP, base.reason, 0, 0);
        String text = normalizeText(body);
        int words = promoWords(text);
        boolean forced = containsAny(text, reviewWords);
        String number = normalizeNumber(sender);
        boolean bulk = adLines && isAdLine(number);
        boolean unsub = hasUnsubscribe(number, text, normalizeLines(body), words);
        if (!base.remove && (isService(text, words) || CONFIRMATION.matcher(text).find()
                || TRANSACTION.matcher(text).find() || ABOUT_YOU.matcher(text).find()))
            return new Assessment(Action.KEEP, Reason.SERVICE, 0, 0);
        if (!forced && !base.remove && (!smart || words == 0) && !unsub)
            return new Assessment(Action.KEEP, base.reason, 0, 0);

        int[] parts = {unsub ? 45 : 0, bulk ? 30 : 0, words == 0 ? 0 : 30 + 10 * Math.min(2, words - 1),
                LINK.matcher(text).find() ? 15 : 0, emojis(text) >= 2 ? 5 : 0, pushes(text) ? 30 : 0, 0, 0};
        int points = 0;
        for (int n : parts) points += n;
        if (base.reason == Reason.AD_CONTENT && points < 60) {
            parts[6] = 60 - points;
            points = 60;
        }
        int change = Math.max(-30, Math.min(30, feedback.getAsInt()));
        parts[7] = change;
        int score = Math.max(0, Math.min(100, points + change));
        if (forced) return new Assessment(Action.REVIEW, Reason.REVIEW, score, change).evidence(parts, points + change);
        if (base.reason == Reason.CAUTIOUS && !unsub)
            return new Assessment(Action.KEEP, base.reason, score, change).evidence(parts, points + change);
        // Learning never turns an otherwise kept mobile, service or gentle-mode text into an auto-delete.
        boolean learned = !base.remove && base.reason == Reason.NONE && smart && change >= 30
                && (!number.isEmpty() || !nameKey(sender).isEmpty()) && !CODE.matcher(text).find()
                && sensitivity != GENTLE && !isMobile(number) && words > 0 && LINK.matcher(text).find()
                && !NOTICE.matcher(text).find() && !WEAK_CODE.matcher(text).find() && !WEAK_BANK.matcher(text).find();
        boolean bareFooter = unsub && words == 0 && !pushes(text) && !LINK.matcher(text).find();
        if (score >= removeAt && !bareFooter && (base.remove || learned))
            return new Assessment(Action.REMOVE, learned ? Reason.LEARNED : base.reason, score, change).evidence(parts, points + change);
        if (score >= reviewAt)
            return new Assessment(Action.REVIEW, Reason.REVIEW, score, change).evidence(parts, points + change);
        return new Assessment(Action.KEEP, change < 0 ? Reason.LEARNED : base.remove ? Reason.CAUTIOUS : base.reason, score, change).evidence(parts, points + change);
    }

    /** Number starts of the bulk lines in Iran (used for advertising and for service texts). */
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

    /** "To stop these texts send 11", "off11", "stop11". */
    private static final Pattern UNSUBSCRIBE_OTHER = Pattern.compile(
            "(عدم|قطع) (دریافت|ارسال)[^\\n]{0,30}?(?<![0-9])[0-9]{1,3}(?![0-9])[ \\t]*(را |رو )?(ارسال|بفرست|پیامک)");
    private static final Pattern STOP11 = Pattern.compile("(?<![a-z0-9])(off|stop|cancel)11(?![0-9])");

    /** Only "لغو 11" / "11 لغو" and nothing that says "send": a person can write this too ("جلسه امروز لغو 11"). */
    private static final Pattern PLAIN_11 = Pattern.compile("(لغو|انصراف)[ \\t]+11[^\\p{L}\\p{N}]*|\\s*11[ \\t]*(لغو|انصراف)\\s*");
    private static final Pattern HAS_11 = Pattern.compile("(?<![0-9])11(?![0-9])");

    /** Login / verification code words, in Persian and English (kept only together with {@link #CODE_DIGITS}). */
    private static final Pattern CODE = Pattern.compile(
            "(کد|رمز)\\s*(ی|های)?\\s*(تایید|تأیید|تاييد|ورود|یکبار|یک بار|پویا|فعال\\s*سازی|عبور|امنیتی|موقت|دوم|اعتبار\\s*سنجی|احراز|پیگیری)"
                    + "|رمز\\s*پویا|کد\\s*شما|رمز\\s*شما|شناسه\\s*ورود|کد\\s*یکتا"
                    + "|(?i:\\b(otp|verification|verify|one[- ]?time|passcode|password|login code|security code|your code|auth(entication)? code)\\b)");

    /** "کد: 48213", "Code 48213": also how shops write a discount code, so it counts only without offer words. */
    private static final Pattern WEAK_CODE = Pattern.compile(
            "(کد|رمز|(?i:\\bcode\\b|\\bpin\\b))\\s*(?i:is)?\\s*[:：]?\\s*([0-9]{4,8}|[0-9]{2,4}([- ][0-9]{2,4}){1,2})(?![0-9])");

    /** 4–8 digits, also written in groups ("123-456", "12 34 56"). */
    private static final Pattern CODE_DIGITS = Pattern.compile("(?<![0-9])([0-9]{4,8}|[0-9]{2,4}([- ][0-9]{2,4}){1,2})(?![0-9])");

    private static final String AMOUNT = "([0-9]{1,3}([,٬،.][0-9]{3})+|[0-9]{4,})";

    /**
     * A bank transaction: a bank word followed by an amount, with at most two small words between
     * ("مانده: 5,000,000", "مانده حساب: 5,000,000", "واریزی:+2,000,000", "مبلغ: 250,000 ریال").
     * Advertising also uses these words ("۳ روز مانده", "تا پایان موجودی") but not with an amount after them.
     */
    private static final Pattern BANK = Pattern.compile(
            "(مانده|موجودی|برداشت|واریزی?|انتقال|(?i:mande|balance|bardasht|variz))"
                    + "(\\s+(حساب|شما|از|به|کارت|وجه|مبلغ|ریالی)){0,2}\\s*[:：=]?\\s*[+-]?" + AMOUNT
                    + "|مانده\\s*[:：]\\s*[+-]?[0-9]+");
    /** An amount of money: also in offers, so it counts only without offer words. */
    private static final Pattern WEAK_BANK = Pattern.compile("مبلغ\\s*[:：]?\\s*[+-]?" + AMOUNT + "\\s*[+-]?\\s*ریال");

    /** Messages of the courts and similar official services: always kept. */
    private static final Pattern OFFICIAL = Pattern.compile("ابلاغیه|سامانه ثنا|قوه قضاییه");
    /** Any web address in a text; group 1 is the host. */
    private static final Pattern HOST = Pattern.compile("(?:https?://)?((?:[a-z0-9-]+\\.)+[a-z]{2,10})(?![a-z0-9.-])");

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
        this(allowNumbers, blockNumbers, allowWords, blockWords, adLines, smart, BALANCED);
    }

    static final int GENTLE = 0, BALANCED = 1, STRICT = 2;
    private final int sensitivity;

    Rules(List<String> allowNumbers, List<String> blockNumbers, List<String> allowWords, List<String> blockWords,
          boolean adLines, boolean smart, int sensitivity) {
        this.sensitivity = sensitivity;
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
        int promo = promoWords(text);
        boolean unsubscribe = hasUnsubscribe(num, text, lines, promo);
        if (OFFICIAL.matcher(text).find()) return keep(foreignLink(text) ? Reason.SUSPICIOUS : Reason.CODE_OR_BANK);
        if (isCodeOrBank(text, promo)) return keep(Reason.CODE_OR_BANK);
        if (SHIELD.matcher(text).find()) return keep(Reason.SERVICE);
        if ((unsubscribe || (adLines && isAdLine(num)) || promo > 0 || !blockWords.isEmpty() || !blockNumbers.isEmpty())
                && (CONFIRMATION.matcher(text).find() || RECEIPT.matcher(text).find())) return keep(Reason.SERVICE);
        if (!num.isEmpty() ? startsWithAny(num, blockNumbers) : matchesExact(blockNames, name)) return remove(Reason.BLOCKED_SENDER);
        if (containsAny(text, blockWords)) return remove(Reason.BLOCKED_WORD);

        boolean bulk = adLines && isAdLine(num);
        if (unsubscribe || bulk) {
            if (CONFIRMATION.matcher(text).find() || isService(text, promo)) return keep(Reason.SERVICE);
            if (sensitivity == GENTLE && !pushes(text) && promo < 2
                    && !(promo > 0 && (unsubscribe || LINK.matcher(text).find()))) {
                return unsubscribe || hasAdSign(text, promo) ? keep(Reason.CAUTIOUS) : keep(Reason.NONE);
            }
            if (unsubscribe) return remove(Reason.UNSUBSCRIBE_CODE);
            if (hasAdSign(text, promo)) return remove(Reason.AD_LINE);
        }
        if (smart && looksLikeAd(num, text)) {
            if (CONFIRMATION.matcher(text).find()) return keep(Reason.SERVICE);
            if (sensitivity == GENTLE && adScore(text) < 8) return keep(Reason.CAUTIOUS);
            return remove(Reason.AD_CONTENT);
        }
        // Strict expands only smart detection for commercial senders, never personal mobile numbers.
        if (smart && sensitivity == STRICT && !isMobile(num) && (!num.isEmpty() || !name.isEmpty())
                && promo >= 1 && LINK.matcher(text).find()
                && !CODE.matcher(text).find() && !WEAK_CODE.matcher(text).find() && !WEAK_BANK.matcher(text).find()
                && !TRANSACTION.matcher(text).find() && !ABOUT_YOU.matcher(text).find()
                && !NOTICE.matcher(text).find() && !CONFIRMATION.matcher(text).find()) {
            return remove(Reason.AD_CONTENT);
        }
        return keep(Reason.NONE);
    }

    static boolean hasLink(String text) { return LINK.matcher(normalizeText(text)).find(); }

    static boolean unsubscribeSignal(String sender, String body) {
        String text = normalizeText(body);
        return hasUnsubscribe(normalizeNumber(sender), text, normalizeLines(body), promoWords(text));
    }

    // ------------------------------------------------------------------ codes, bank texts, service texts

    /** Transaction evidence wins over promotional footers. A quoted discount alone is not a debit. */
    private static final Pattern DISCOUNT_CODE = p("(?:کد تخفیف|discount code|promo code|coupon code)\\s*[:：]?\\s*[0-9]");
    private static final Pattern DISCOUNT_AMOUNT = p("ریال\\s+(?:تخفیف|هدیه|جایزه)\\s+(?:خرید|ویژه|برای)");
    private static boolean isCodeOrBank(String text, int promo) {
        if (CODE.matcher(text).find() && CODE_DIGITS.matcher(text).find()) return true;
        if (WEAK_CODE.matcher(text).find() && !DISCOUNT_CODE.matcher(text).find()) return true;
        if (BANK.matcher(text).find() || (WEAK_BANK.matcher(text).find() && !DISCOUNT_AMOUNT.matcher(text).find())) return true;
        return promo == 0 && (WEAK_CODE.matcher(text).find() || WEAK_BANK.matcher(text).find());
    }

    /** Has a web address that is not of the courts (adliran.ir) or the government (gov.ir). */
    private static boolean foreignLink(String text) {
        Matcher m = HOST.matcher(text);
        while (m.find()) {
            String h = m.group(1);
            if (!(h.equals("adliran.ir") || h.endsWith(".adliran.ir") || h.endsWith(".gov.ir"))) return true;
        }
        return false;
    }

    private static boolean hasUnsubscribe(String num, String text, String lines, int promo) {
        if (promo > 0 && STOP11.matcher(text).find()) return true;
        if (UNSUBSCRIBE_OTHER.matcher(lines).find()) return true;
        String l = SPACED_WORD.matcher(lines).replaceAll("لغو");
        l = WORD_11.matcher(l).replaceAll("$1$2 11");
        Matcher m = UNSUBSCRIBE.matcher(l);
        while (m.find()) {
            if (promo > 0) return true;
            // Without a single offer word: only the usual code 11 counts ("تایید: 1 لغو: 2" and "کلاس لغو (10)" are
            // not codes), and not from a person who just writes "جلسه امروز لغو 11".
            if (!HAS_11.matcher(m.group()).find()) continue;
            if (isMobile(num) && PLAIN_11.matcher(m.group()).matches() && !LINK.matcher(text).find()) continue;
            return true;
        }
        return false;
    }

    private static final Pattern SPACED_WORD = Pattern.compile("(?<!\\p{L})ل غ و(?!\\p{L})");
    private static final Pattern WORD_11 = Pattern.compile("(لغو|انصراف)([^\\n]{0,15}?)[ \\t]*یازده(?!\\p{L})");

    // Require a concrete transaction or scheduled time. An emoji does not cancel a confirmation.
    private static final Pattern RECEIPT = p("رسید (?:خرید|پرداخت|تراکنش)\\s*[:：]?\\s*[0-9]"
            + "|(?:نتیجه|جواب) آزمایش شما آماده|یادآوری پرداخت|مراجعه به شعبه"
            + "|\\b(?:appointment|order|booking) (?:is |was |has been )?(?:confirmed|scheduled|delivered|shipped)\\b"
            + "|(?:پرواز|سفر|رزرو) شما.{0,45}(?:لغو شد|تغییر کرد|تاخیر دارد)");
    private static final Pattern CONFIRMATION = p(
            "(?:سفارش|بسته|رزرو|نوبت|پرداخت|مرسوله) شما.{0,70}?(?:(?:ثبت|تایید|تأیید|انجام|ارسال|تحویل) (?:شد|گردید)|آماده تحویل است)(?!\\p{L})"
            + "|(?:وقت ویزیت|نوبت (?:شما|پزشک|ویزیت)).{0,45}?ساعت\\s*[:：]?\\s*[0-9]{1,2}(?![0-9])");

    /** What a service text is about, together with "شما" ("سفارش شما", "بیمه نامه شخص ثالث شما"). */
    private static final Pattern ABOUT_YOU = Pattern.compile("(?<!\\p{L})(سفارش|مرسوله|بسته|سفر|رزرو|بلیط|بلیت|نوبت|پرداخت|وام|قسط|تسهیلات"
            + "|بیمه ?نامه|حساب|کارت|قبض|چک|پرواز|تیکت|درخواست|پرونده|آزمایش|خودروی?|فرزند)(?!\\p{L})( [^ ]+){0,3} شما(?!\\p{L})"
            + "|فرزند شما|خودروی شما");

    /** Everyday notices (classes, deliveries, travel, outages, deadlines). Count only without any offer word, emoji or "!". */
    private static final Pattern NOTICE = Pattern.compile("(?<!\\p{L})(جلسه|کلاس|امتحان|آزمون|کنکور|مدرسه|دانشگاه|آموزشگاه|مصاحبه|کاروان|زائر|پرواز|قطار|ترمینال|تاخیر"
            + "|پیک|مرسوله|کد تحویل|داروی?|داروخانه|آزمایشگاه|درمانگاه|بیمارستان|دکتر|پزشک|واکسن|جریمه|خلافی|مالیات|یارانه|شارژ ساختمان"
            + "|حقوق|قطعی|تعطیل|مهلت|یادآوری|هشدار)(?!\\p{L})"
            + "|(قطع|لغو|برگزار|تشکیل|آماده|منقضی|تمام|اعلام) (است|شد|خواهد|می ?شود|نمی ?شود|تحویل)|به پایان رسید|شارژ [^ ]+ ماه"
            + "|\\b(appointment|flight|delivery|delivered|package|parcel|order|delayed|confirmed|reminder|invoice)\\b");

    /**
     * A notice about something the user did or has. One offer word may be in it ("وام شما تصویب شد", an order
     * "با ۱۵٪ تخفیف"), but then nothing else that advertises.
     */
    private static boolean isService(String text, int promo) {
        boolean about = ABOUT_YOU.matcher(text).find();
        if (promo == 0) {
            return about || TRANSACTION.matcher(text).find()
                    || (NOTICE.matcher(text).find() && emojis(text) == 0 && bangs(text) == 0 && !pushes(text));
        }
        return promo == 1 && about && emojis(text) == 0 && bangs(text) == 0 && !TRACKER.matcher(text).find();
    }

    /** A sign of advertising in a text from a bulk line. */
    private static boolean hasAdSign(String text, int promo) {
        if (promo > 0 || pushes(text)) return true;
        return LINK.matcher(text).find() && (emojis(text) > 0 || bangs(text) > 0 || TRACKER.matcher(text).find());
    }

    /** A personal mobile number, normalised ("9121234567"). */
    static boolean isMobile(String num) {
        return num.length() == 10 && num.startsWith("9");
    }

    // ------------------------------------------------------------------ smart detection
    // Not every advertising text has an unsubscribe code: operators (HAMRAH AVAL, Irancell) and many shops leave
    // it out. Such texts are recognised by how they are written: offer words, a link, emojis, "!".

    /** Not inside a word: "وام" is not found in "اقوام", "محدود" not in "محدودیت". */
    private static final String B = "(?<!\\p{L})";

    /** Offer words; each different one found counts once. */
    private static final Pattern[] PROMO = {
            p("تخفیف|(?i:\\b(off|sale|discount|offer)\\b)|[0-9]+ ?[%٪]|[%٪] ?[0-9]+"),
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
    private static final Pattern TRACKER = p("(?i:(?<![a-z0-9.])(?!wa\\.me)(?:adtrace|bit\\.ly|cutt\\.ly|tinyurl|yun\\.ir|b2n\\.ir|zaya\\.io|zbl\\.io|11l\\.eu|i\\.snpf\\.ir|l\\.vrgl|utm_|click\\."
            // a very short domain with one short token: a link shortener ("zbl.io/MClswGri6fp", "tchl.ir/nb")
            + "|\\b[a-z0-9]{2,5}\\.(io|eu|ly|to|gl|gd|ir|me)/[a-z0-9]{2,12}(?![a-z0-9/._-])))");

    /** Things that are nearly always unwanted: quick loans, betting. Count only with a way to respond. */
    private static final Pattern PUSH = p("(?<!\\p{L})وام فوری|بدون ضامن|شرط ?بندی|بونوس|کازینو|پیش ?بینی فوتبال");
    private static final Pattern PHONE = p("(?<![0-9])0[0-9]{9,10}(?![0-9])");
    private static final Pattern CALL = p("تماس|مشاوره");

    /** A quick loan or betting offer with a phone number or a link. */
    private static boolean pushes(String text) {
        return PUSH.matcher(text).find() && (LINK.matcher(text).find() || PHONE.matcher(text).find());
    }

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
     *   <li>a personal mobile number (09…) needs three offer words, and a click tracker or three emojis — a
     *       friend sending a shop link with "30% off" is not removed;</li>
     *   <li>any other sender (a name, a short code, a landline) needs three offer words, or a click tracker, or
     *       emojis, "!" or "call us" with a number as well.</li>
     * </ul>
     * A quick loan or betting offer with a phone number or link is advertising from any sender.
     */
    static boolean looksLikeAd(String num, String text) {
        int words = promoWords(text);
        // a person asking about a loan ("کسی سراغ داره؟") is not advertising one
        boolean question = isMobile(num) && (text.indexOf('؟') >= 0 || text.indexOf('?') >= 0);
        if (pushes(text) && !question && !TRANSACTION.matcher(text).find()) return true;
        boolean call = CALL.matcher(text).find() && PHONE.matcher(text).find();
        if (words < 2 || adScore(text) + (call ? 2 : 0) < 6) return false;
        boolean tracker = TRACKER.matcher(text).find();
        // a receipt word ("قبض", "پیگیری" …) does not protect a text that pushes offers through a link shortener
        if (TRANSACTION.matcher(text).find() && !(tracker && words >= 3)) return false;
        int e = emojis(text);
        if (isMobile(num)) return words >= 3 && (tracker || e >= 3);
        return tracker || call || words >= 3 || e >= 2 || bangs(text) >= 2;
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
        // 0900… is also the start of ordinary mobile numbers (10 digits)
        return startsWithAny(normalizedNumber, AD_LINE_PREFIXES) || (normalizedNumber.startsWith("9000") && !isMobile(normalizedNumber));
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

    static List<String> normWords(List<String> in) {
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
    // Whole words by default. ^ prefix, $ suffix, = exact and *fragment* substring.
    static boolean containsAny(String text, List<String> words) {
        for (String pattern : words) {
            if (pattern.startsWith("^") || pattern.startsWith("$")) {
                if (pattern.length()>1 && (pattern.charAt(0)=='^'?text.startsWith(pattern.substring(1)):text.endsWith(pattern.substring(1)))) return true;
                continue;
            }
            if (pattern.startsWith("=")) {
                if (pattern.length() > 1 && text.equals(pattern.substring(1))) return true;
                continue;
            }
            boolean left = pattern.startsWith("*"), right = pattern.endsWith("*");
            if (pattern.length() <= (left ? 1 : 0) + (right ? 1 : 0)) continue;
            String w = pattern.substring(left ? 1 : 0, pattern.length() - (right ? 1 : 0));
            for (int i = text.indexOf(w); i >= 0; i = text.indexOf(w, i + 1)) {
                int end = i + w.length();
                if (!left && i > 0 && joined(text.charAt(i-1), w.charAt(0))) continue;
                if (!right && end < text.length() && joined(w.charAt(w.length()-1), text.charAt(end))) continue;
                return true;
            }
        }
        return false;
    }

    private static boolean joined(char a, char b) {
        return Character.isLetter(a) && Character.isLetter(b) || Character.isDigit(a) && Character.isDigit(b);
    }

    private static Verdict keep(Reason r) {
        return new Verdict(false, r);
    }

    private static Verdict remove(Reason r) {
        return new Verdict(true, r);
    }
}
