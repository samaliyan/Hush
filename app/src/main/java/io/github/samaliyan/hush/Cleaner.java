package io.github.samaliyan.hush;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Finds advertising messages in the message store and removes them (a copy goes to the {@link Vault}).
 * Used by every trigger: a new message arriving, a change of the store, a notification of the messaging
 * app, and "Clean up" in the app. Runs on a background thread; one pass at a time.
 */
final class Cleaner {
    static final class Found {
        final SmsStore.Msg msg;
        final Rules.Verdict verdict;

        Found(SmsStore.Msg msg, Rules.Verdict verdict) {
            this.msg = msg;
            this.verdict = verdict;
        }
    }

    static final class Result {
        int removed, denied;
        final List<String> bodies = new ArrayList<>();
        final List<String> deniedBodies = new ArrayList<>();
    }

    /** One pass at a time. A lock that can be waited for with a time limit (an incoming text cannot wait long). */
    static final java.util.concurrent.locks.ReentrantLock LOCK = new java.util.concurrent.locks.ReentrantLock(true);
    /** "Clean up" removes in batches of this size and lets an automatic pass in between. */
    private static final int BATCH = 25;
    /** Texts really removed in the last minutes (normalised text → time), by any pass. */
    private static final Map<String, Long> REMOVED_AT = new java.util.HashMap<>();

    /** This text was removed (by any pass) at or after {@code since}. */
    static boolean removedSince(String body, long since) {
        synchronized (REMOVED_AT) {
            Long t = REMOVED_AT.get(Rules.normalizeText(body));
            return t != null && t >= since;
        }
    }

    private Cleaner() {
    }

    static long clearBoundary(Vault vault) {
        if (!LOCK.tryLock()) return -1;
        try {
            return vault.latestCopy();
        } finally {
            LOCK.unlock();
        }
    }

    static void clearCopies(Vault vault, long through) {
        LOCK.lock();
        try {
            vault.clear(through);
        } finally {
            LOCK.unlock();
        }
    }

    static void tryPurge(Vault vault) {
        if (!LOCK.tryLock()) return;
        try {
            vault.purge();
        } finally {
            LOCK.unlock();
        }
    }

    static void maintenance(Context c) {
        LOCK.lock();
        try {
            Vault vault = Vault.get(c);
            vault.purge();
            vault.pruneProtection(new SmsStore(c));
        } finally {
            LOCK.unlock();
        }
    }

    /** Keep each query bounded. Background passes resume older pages after checking new arrivals. */
    private static final int AUTO_ROWS = 500;
    /**
     * A text that was stored after removing was switched on, but carries an older date than this, was not just
     * delivered: it comes from a backup or a move to a new phone, and is left alone.
     */
    private static final long LATE_DELIVERY_MS = 3 * 24L * 3600_000L;

    /** Advertising messages received after {@code since}, newest first (nothing is removed). Used by "Clean up". */
    static List<Found> find(Context c, long since, int limit) {
        return classify(c, new SmsStore(c).inbox(since, limit), false);
    }

    /** Texts the rules keep, so later passes need not check them again; empty after any change of the rules. */
    private static final java.util.Set<String> KEPT = new java.util.HashSet<>();

    /** From now on only texts that arrive later are removed automatically (first start, or a new rule). */
    static void startFromNow(Context c) {
        long now = System.currentTimeMillis();
        new Prefs(c).setActive(now, new SmsStore(c).maxId());
        synchronized (KEPT) {
            KEPT.clear();
        }
    }

    /** The saved contacts protect this sender's text from this verdict. */
    static boolean contactProtects(SmsStore.Contact contact, Rules.Verdict v, String sender) {
        switch (contact) {
            case YES:
            case FAILED:            // nobody can tell: keep it
                return true;
            case NO_ACCESS:         // could be a friend: only clear cases are removed, not a guess by wording
                return v.reason == Rules.Reason.AD_CONTENT && Rules.isMobile(Rules.normalizeNumber(sender));
            default:
                return false;
        }
    }

    /** Advertising among the given messages. @param remember skip texts that an earlier pass already kept */
    private static List<Found> classify(Context c, List<SmsStore.Msg> msgs, boolean remember) {
        SmsStore store = new SmsStore(c);
        Prefs prefs = new Prefs(c);
        Rules rules = prefs.rules();
        prefs.migrateLegacy();
        Vault vault = Vault.get(c);
        Map<String, SmsStore.Contact> contacts = new java.util.HashMap<>();
        List<Found> out = new ArrayList<>();
        long resumeAt = prefs.pauseUntil();
        java.util.Set<Integer> protectedSims = prefs.protectedSims();
        for (SmsStore.Msg m : msgs) {
            if (remember && (m.date < resumeAt || protectedSims.contains(m.sub))) continue;
            if (remember && !prefs.enabled()) break;
            String seen = m.id + "|" + m.date + "|" + (m.body == null ? 0 : m.body.hashCode());
            if (remember) {
                synchronized (KEPT) {
                    if (KEPT.contains(seen)) continue;
                }
            }
            Rules.Assessment decision = prefs.assess(rules, vault, m.sender, m.body, false);
            Rules.Verdict v = decision.verdict;
            if (decision.action == Rules.Action.KEEP) {
                if (remember) {
                    synchronized (KEPT) {
                        if (KEPT.size() > 2000) KEPT.clear();
                        KEPT.add(seen);
                    }
                }
                continue;
            }
            if (prefs.legacyRestored(m) || vault.protectedSms(m)) continue;
            // only then the (slower) contacts lookup: a contact keeps any text
            String key = m.sender == null ? "" : m.sender;
            SmsStore.Contact contact = contacts.get(key);
            if (contact == null) {
                contact = store.contact(m.sender);
                contacts.put(key, contact);
            }
            if (contactProtects(contact, v, m.sender) || vault.pending(m)) continue;
            if (decision.action == Rules.Action.REVIEW) {
                if (remember) vault.enqueue(m, decision);
                continue;
            }
            out.add(new Found(m, v));
        }
        return out;
    }

    /**
     * Automatic pass over the texts that arrived since removing was switched on, if it is on. {@code trigger}
     * (a string resource) names the cause for the Activity screen.
     */
    static Result autoPass(Context c, int trigger) {
        return autoPass(c, trigger, -1);
    }

    /**
     * @param maxWaitMs how long to wait for another pass to finish (-1: as long as it takes). When the wait runs
     *                  out, nothing is done and an empty result is returned.
     */
    static Result autoPass(Context c, int trigger, long maxWaitMs) {
        Result r = new Result();
        Prefs prefs = new Prefs(c);
        SmsStore store = new SmsStore(c);
        if (!prefs.enabled() || !store.canRead() || !store.canWrite()) return r;
        if (!lock(maxWaitMs)) return r;
        try {
            if (!prefs.enabled()) return r;
            if (prefs.activeSince() == 0) {
                // The first time: what is already on the phone stays; the user looks through it in "Clean up".
                startFromNow(c);
                return r;
            }
            long since = prefs.activeSince();
            long baseline = prefs.baselineId();
            long resume = prefs.scanBefore();
            long before = Long.MAX_VALUE;
            // A receiver only handles the head. Jobs also advance through the backlog, including
            // when the newest page contains nothing but retained texts.
            for (int page = 0; page < (maxWaitMs < 0 ? 4 : 1); page++) {
                if (!prefs.enabled() || prefs.activeSince() != since) break;
                List<SmsStore.Msg> msgs = store.after(baseline, since, before, AUTO_ROWS);
                if (msgs == null) break;
                long next = msgs.size() < AUTO_ROWS ? Long.MAX_VALUE : msgs.get(msgs.size() - 1).id;
                msgs.removeIf(m -> m.date < since - LATE_DELIVERY_MS);
                Result part = removeLocked(c, classify(c, msgs, true), 0, since);
                r.removed += part.removed;
                r.denied += part.denied;
                r.bodies.addAll(part.bodies);
                r.deniedBodies.addAll(part.deniedBodies);
                if (page == 0 && resume != Long.MAX_VALUE && next != Long.MAX_VALUE) next = Math.min(next, resume);
                prefs.advance(since, next);
                if (next == Long.MAX_VALUE) break;
                before = next;
            }
        } finally {
            LOCK.unlock();
        }
        if (r.removed > 0 || r.denied > 0) {
            Context t = Lang.wrap(c);
            String detail = t.getString(R.string.log_found_by, t.getString(trigger));
            if (r.denied > 0) detail += "\n" + t.getResources().getQuantityString(R.plurals.log_refused, r.denied, r.denied);
            Vault.get(c).log(r.removed > 0 ? t.getResources().getQuantityString(R.plurals.log_removed, r.removed, r.removed)
                    : t.getString(R.string.log_could_not), detail, r.denied > 0);
        }
        return r;
    }

    private static boolean lock(long maxWaitMs) {
        try {
            if (maxWaitMs < 0) {
                LOCK.lockInterruptibly();
                return true;
            }
            return LOCK.tryLock(maxWaitMs, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Removes the given messages (from "Clean up", after the user confirmed the list), in small batches so an
     * incoming text does not wait for a long clean-up. Logged on the Activity screen.
     */
    static Result remove(Context c, List<Found> list) {
        Result total = new Result();
        long batch = System.currentTimeMillis();
        for (int i = 0; i < list.size(); i += BATCH) {
            List<Found> part = list.subList(i, Math.min(list.size(), i + BATCH));
            if (!lock(-1)) break;
            Result r;
            try {
                r = removeLocked(c, part, batch, 0);
            } finally {
                LOCK.unlock();
            }
            total.removed += r.removed;
            total.denied += r.denied;
            total.bodies.addAll(r.bodies);
            total.deniedBodies.addAll(r.deniedBodies);
        }
        if (total.removed > 0 || total.denied > 0) {
            Context t = Lang.wrap(c);
            Vault.get(c).log(t.getResources().getQuantityString(R.plurals.log_cleaned, total.removed, total.removed),
                    total.denied > 0 ? t.getResources().getQuantityString(R.plurals.log_refused, total.denied, total.denied) : "", total.denied > 0);
        }
        return total;
    }

    /** Review actions are serialized with cleanup, and tied to the exact inbox row shown. */
    static boolean decide(Context c, SmsStore.Msg m, boolean remove) {
        LOCK.lock();
        try {
            Vault vault = Vault.get(c);
            if (!vault.pending(m)) return false;
            SmsStore store = new SmsStore(c);
            List<SmsStore.Msg> row = store.byId(m.id);
            if (row == null || row.isEmpty() || !vault.pending(row.get(0))) return false;
            if (remove) {
                if (!store.canWrite()) return false;
                Found found = new Found(row.get(0), new Rules.Verdict(true, Rules.Reason.REVIEW));
                if (removeLocked(c, java.util.Collections.singletonList(found), 0, 0).removed != 1) return false;
            } else {
                Vault.Item keep = new Vault.Item();
                keep.sender = m.sender;
                keep.body = m.body;
                keep.date = m.date;
                keep.sub = m.sub;
                vault.protect(keep);
            }
            vault.resolve(m);
            vault.record(remove ? "confirmed" : "saved");
            vault.learn(m.sender, m.body, remove ? 1 : -1);
            return true;
        } finally {
            LOCK.unlock();
        }
    }

    /**
     * Caller holds {@link #LOCK}. Each message is first copied into the {@link Vault}, then removed — but only if
     * the store still has exactly this message under its number (a number can be given to a new text after the
     * old one was removed). The copy is taken back out only when the text is certainly still in the store, or was
     * gone before Hush did anything.
     */
    private static Result removeLocked(Context c, List<Found> list, long batch, long since) {
        Result r = new Result();
        if (list.isEmpty()) return r;
        SmsStore store = new SmsStore(c);
        Vault vault = Vault.get(c);
        Prefs prefs = new Prefs(c);

        for (Found f : list) {
            if (since != 0 && (!prefs.enabled() || prefs.activeSince() != since)) break;
            if (vault.protectedSms(f.msg) || (f.verdict.reason != Rules.Reason.REVIEW && vault.pending(f.msg))) continue;
            long copy;
            long previous;
            try {
                previous = vault.find(f.msg);
                // Even on retry, use a fresh id and retention period. An older clear dialog
                // must never cover the backup for a later deletion.
                copy = vault.add(f.msg, f.verdict.reason.name(), batch);
            } catch (RuntimeException e) {
                android.util.Log.w("Hush", "no copy, not removed: " + e);
                r.deniedBodies.add(f.msg.body);
                r.denied++;
                continue;           // never remove a text without a copy
            }
            if (since != 0 && (!prefs.enabled() || prefs.activeSince() != since)) {
                vault.delete(copy);
                break;
            }
            switch (store.delete(f.msg, () -> since == 0 || (prefs.enabled() && prefs.activeSince() == since && prefs.accepts(f.msg)))) {
                case REMOVED:
                    if (previous >= 0) vault.delete(previous);
                    r.bodies.add(f.msg.body);
                    markRemoved(f.msg);
                    vault.record("removed");
                    vault.record("reason." + f.verdict.reason.name());
                    r.removed++;
                    break;
                case WAS_GONE:      // removed by the user or another app meanwhile
                    vault.delete(copy);
                    break;
                case STILL_THERE:
                    vault.delete(copy);
                    r.deniedBodies.add(f.msg.body);
                    r.denied++;
                    break;
                default:            // keep the fresh copy even if the provider stopped answering
                    if (previous >= 0) vault.delete(previous);
                    r.deniedBodies.add(f.msg.body);
                    r.denied++;
            }
        }
        if (r.removed > 0) {
            synchronized (REMOVED_AT) {
                long now = System.currentTimeMillis();
                REMOVED_AT.values().removeIf(t -> now - t > RECENT_MS);
                for (String b : r.bodies) REMOVED_AT.put(Rules.normalizeText(b), now);
            }
            prefs.addRemoved(r.removed);
            prefs.setLastDenied(0);
            NotifListener.cancelMatching();
        }
        if (r.denied > 0 && r.removed == 0) prefs.setLastDenied(System.currentTimeMillis());
        return r;
    }

    // ------------------------------------------------------------------ recently removed texts
    // The messaging app's notification for a removed message is taken away by NotifListener; it matches the
    // notification text against the texts removed (or about to be removed) in the last minutes.

    private static final long RECENT_MS = 10 * 60_000L;
    private static final java.util.ArrayDeque<Recent> RECENT = new java.util.ArrayDeque<>();

    private static final class Recent {
        final SmsStore.Msg msg;
        final long at = android.os.SystemClock.elapsedRealtime();
        Recent(SmsStore.Msg msg) { this.msg = msg; }
    }

    private static void markRemoved(SmsStore.Msg msg) {
        synchronized (RECENT) {
            while (RECENT.size() >= 300) RECENT.removeFirst();
            RECENT.addLast(new Recent(msg));
        }
    }

    static boolean hiddenRemoved(Context c, CharSequence title, CharSequence text, long when) {
        if (when <= 0 || text == null) return false;
        int matches = 0;
        synchronized (RECENT) {
            long now = android.os.SystemClock.elapsedRealtime();
            for (Recent recent : RECENT) {
                if (now - recent.at <= RECENT_MS && MessageIdentity.hiddenCandidate(recent.msg.sender,
                        recent.msg.date, title == null ? null : title.toString(), text.toString(), when)) matches++;
            }
        }
        // Only on the listener worker. A retained text sharing this timestamp vetoes cancellation.
        return matches == 1 && new SmsStore(c).confirmedAbsent(when);
    }

    static boolean wasRemoved(CharSequence sender, CharSequence text, long when) {
        if (sender == null) return false;
        synchronized (RECENT) {
            long now = android.os.SystemClock.elapsedRealtime();
            while (!RECENT.isEmpty() && now - RECENT.getFirst().at > RECENT_MS) RECENT.removeFirst();
            for (Recent recent : RECENT) {
                SmsStore.Msg m = recent.msg;
                if (m.date == when && MessageIdentity.matches(m.sender, m.body, m.date, sender.toString(),
                        text == null ? null : text.toString(), when)) return true;
            }
        }
        return false;
    }
}
