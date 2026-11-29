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
    private static final long WAIT_MS = 9000;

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

        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                handle(c, sender, body);
            } catch (Throwable ignored) {
                // never crash on a message
            } finally {
                SweepJob.schedule(c);
                pending.finish();
            }
        }, "hush-sms").start();
    }

    private static void handle(Context c, String sender, String body) throws InterruptedException {
        Prefs prefs = new Prefs(c);
        Vault vault = Vault.get(c);
        String from = sender == null ? "unknown sender" : sender;
        Rules.Verdict v = prefs.rules().check(sender, body, new SmsStore(c).isContact(sender));
        boolean ad = prefs.enabled() && v.remove;
        if (!ad) {
            vault.log("Kept a text from " + from, snippet(body) + "\nWhy: " + (v.remove ? "removing is paused" : v.reason.label), false);
            if (prefs.soundForReal()) Alert.play(c);
            return;
        }
        vault.log("Advertising from " + from, snippet(body) + "\nWhy: " + v.reason.label, false);
        // Its notification is taken away as soon as the messaging app shows it.
        Cleaner.markRemoved(body);
        NotifListener.cancelMatching();
        String want = Rules.normalizeText(body);
        long start = System.currentTimeMillis(), end = start + WAIT_MS;
        while (System.currentTimeMillis() < end) {
            // never wait past the end (Android gives a receiver only a few seconds; a long "Clean up" may be running)
            Cleaner.Result r = Cleaner.autoPass(c, "arrival of the text", Math.max(0, end - System.currentTimeMillis()));
            if (contains(r.bodies, want) || contains(r.deniedBodies, want)) return;
            if (Cleaner.removedSince(body, start - 1000)) return;       // another pass was quicker
            Thread.sleep(400);
        }
        // Not in the store yet (or stored differently): explain it, and look again later.
        vault.log("Not removed yet: " + from, explainMissing(c, sender, body) + "\nHush checks again in 30 s, 2 min and 10 min.", true);
        SweepJob.scheduleFollowUps(c);
    }

    /** Why the text was not found: is there a stored text from this sender, and what do the rules say about it? */
    private static String explainMissing(Context c, String sender, String body) {
        String num = Rules.normalizeNumber(sender);
        String name = Rules.normalizeText(sender);
        Rules rules = new Prefs(c).rules();
        for (SmsStore.Msg m : new SmsStore(c).newest(100)) {
            boolean same = !num.isEmpty() ? num.equals(Rules.normalizeNumber(m.sender)) : name.equals(Rules.normalizeText(m.sender));
            if (!same) continue;
            Rules.Verdict v = rules.check(m.sender, m.body, false);
            if (v.remove) return "The message store has it, but removing it did not work.";
            return "The message store has a text from this sender, but stored differently, so the rules keep it ("
                    + v.reason.label + "): " + snippet(m.body);
        }
        return "Hush cannot see this text in the message store (" + WAIT_MS / 1000 + " s after it arrived).";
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
