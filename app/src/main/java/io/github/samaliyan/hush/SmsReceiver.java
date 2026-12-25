package io.github.samaliyan.hush;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

/**
 * Every incoming text: Android sends it to all apps with the SMS permission, at the same time as to the
 * messaging app. Hush checks it at once; if it is advertising, it waits until the messaging app has stored
 * it (a fraction of a second up to a few seconds) and removes it. Store changes are also watched by
 * {@link SweepJob}, so a message stored later is still removed.
 */
public final class SmsReceiver extends BroadcastReceiver {
    private static final long WAIT_MS = 8000;

    @Override public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;
        final Context c = context.getApplicationContext();
        SmsMessage[] parts;
        try {
            parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        } catch (Exception e) {
            return;
        }
        if (parts == null || parts.length == 0 || parts[0] == null) return;
        final String sender = parts[0].getDisplayOriginatingAddress();
        StringBuilder b = new StringBuilder();
        for (SmsMessage p : parts) if (p != null && p.getDisplayMessageBody() != null) b.append(p.getDisplayMessageBody());
        final String body = b.toString();

        final int sub = intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX",
                intent.getIntExtra("subscription", -1));
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                handle(c, sender, body, sub);
            } catch (Throwable ignored) {
                // never crash on a message
            } finally {
                SweepJob.schedule(c);
                pending.finish();
            }
        }, "hush-sms").start();
    }

    private static void handle(Context c, String sender, String body, int sub) throws InterruptedException {
        Prefs prefs = new Prefs(c);
        Vault vault = Vault.get(c);
        SmsStore store = new SmsStore(c);
        Context t = Lang.wrap(c);
        String from = sender == null ? t.getString(R.string.unknown_sender) : Lang.sender(t, sender);
        String sim = Lang.sim(t, sub) + "\n";
        boolean excluded = prefs.protectedSims().contains(sub);
        SmsStore.Contact contact = store.contact(sender);
        vault.record("received");
        Rules.Assessment decision = prefs.assess(prefs.rules(), vault, sender, body,
                contact == SmsStore.Contact.YES || contact == SmsStore.Contact.FAILED);
        Rules.Verdict v = decision.verdict;
        boolean unsure = v.remove && Cleaner.contactProtects(contact, v, sender);
        if (prefs.enabled() && !excluded && decision.action == Rules.Action.REVIEW && store.canWrite()) {
            vault.log(t.getString(R.string.review_event, from), sim + t.getString(R.string.points, decision.score, decision.adjustment), false);
            if (prefs.soundForReal()) Alert.play(c);
            // The messaging app can write the row after the broadcast. The store job retries later.
            Cleaner.autoPass(c, R.string.by_arrival, 500);
            SweepJob.scheduleFollowUps(c);
            return;
        }
        if (!prefs.enabled() || excluded || !v.remove || unsure) {
            String why = !v.remove ? t.getString(Lang.reason(v.reason))
                    : excluded ? t.getString(R.string.sim_kept) : unsure ? t.getString(R.string.why_no_contacts) : t.getString(R.string.why_paused);
            boolean fraud = v.reason == Rules.Reason.SUSPICIOUS;
            vault.log(t.getString(R.string.log_kept, from), sim + keptText(t, v.reason, body) + "\n" + t.getString(R.string.log_why, why), fraud);
            if (fraud) Notices.suspicious(c, from);
            if (prefs.soundForReal()) Alert.play(c);
            return;
        }
        if (!store.canWrite()) {
            // The text stays, so its notification and sound must stay too.
            prefs.setLastDenied(System.currentTimeMillis());
            vault.log(t.getString(R.string.log_could_not), t.getString(R.string.log_no_permission, from), true);
            Notices.checkHealth(c);
            if (prefs.soundForReal()) Alert.play(c);
            return;
        }
        vault.log(t.getString(R.string.log_ad, from), sim + t.getString(R.string.points, decision.score, decision.adjustment) + "\n" + snippet(body) + "\n" + t.getString(R.string.log_why, t.getString(Lang.reason(v.reason))), false);
        // Its notification is taken away by the pass that really removes it, never before.
        String want = Rules.normalizeText(body);
        long start = System.currentTimeMillis(), end = start + WAIT_MS;
        while (System.currentTimeMillis() < end) {
            // never wait past the end (Android gives a receiver only a few seconds; a long "Clean up" may be running)
            Cleaner.Result r = Cleaner.autoPass(c, R.string.by_arrival, Math.max(0, end - System.currentTimeMillis()));
            if (contains(r.bodies, want)) return;
            if (contains(r.deniedBodies, want)) {
                if (prefs.soundForReal()) Alert.play(c);
                return;
            }
            if (Cleaner.removedSince(body, start - 1000)) return;       // another pass was quicker
            Thread.sleep(400);
        }
        // Not in the store yet (or stored differently): explain it, and look again later.
        vault.log(t.getString(R.string.log_not_yet, from), explainMissing(c, t, sender) + "\n" + t.getString(R.string.log_again_later), true);
        SweepJob.scheduleFollowUps(c);
    }

    /** What the Activity screen shows of a kept text: nothing of codes, bank texts and people's texts. */
    private static String keptText(Context t, Rules.Reason why, String body) {
        switch (why) {
            case CODE_OR_BANK:
            case CONTACT:
            case ALLOWED_SENDER:
                return t.getString(R.string.log_text_private);
            default:
                return maskDigits(snippet(body));
        }
    }

    /** Numbers of three and more digits may be a code or an amount the rules did not recognise. */
    static String maskDigits(String s) {
        return s.replaceAll("\\p{Nd}(?:[,٬.]?\\p{Nd}){2,}", "•••");
    }

    /** Why the text was not found: is there a stored text from this sender, and what do the rules say about it? */
    private static String explainMissing(Context c, Context t, String sender) {
        String num = Rules.normalizeNumber(sender);
        String name = Rules.normalizeText(sender);
        Rules rules = new Prefs(c).rules();
        for (SmsStore.Msg m : new SmsStore(c).newest(100)) {
            boolean same = !num.isEmpty() ? num.equals(Rules.normalizeNumber(m.sender)) : name.equals(Rules.normalizeText(m.sender));
            if (!same) continue;
            Rules.Verdict v = new Prefs(c).assess(rules, Vault.get(c), m.sender, m.body, false).verdict;
            if (v.remove) return t.getString(R.string.miss_not_worked);
            return t.getString(R.string.miss_different, t.getString(Lang.reason(v.reason)));
        }
        return t.getString(R.string.miss_not_there);
    }

    static String snippet(String body) {
        if (body == null) return "";
        String t = body.replaceAll("\\s+", " ").trim();
        return t.length() > 90 ? t.substring(0, 90) + "…" : t;
    }

    private static boolean contains(java.util.List<String> bodies, String want) {
        for (String s : bodies) if (Rules.normalizeText(s).equals(want)) return true;
        return false;
    }
}
