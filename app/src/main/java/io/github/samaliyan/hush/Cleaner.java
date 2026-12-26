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
            vault.reconcile(new SmsStore(c));
            vault.syncQueue(new SmsStore(c));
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
        Prefs prefs = new Prefs(c);
        long now = Math.max(System.currentTimeMillis(),prefs.activeSince()+1);
        SmsStore snapshot=new SmsStore(c);
        prefs.setActive(now,snapshot.maxId(),Math.max(now,snapshot.latestDate()));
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

    static final class Scan {
        final List<Found> ads = new ArrayList<>();
        final List<Vault.Pending> review = new ArrayList<>();
        final List<SmsStore.Msg> kept = new ArrayList<>();
    }

    static Scan scan(Context c,int limit) {
        Scan result=new Scan();
        result.ads.addAll(classify(c,new SmsStore(c).inbox(0,limit),false,result));
        return result;
    }

    static boolean same(SmsStore.Msg m,String sender,String body,long date,int sub) {
        return m.date==date && m.sub==sub && java.util.Objects.equals(m.sender,sender)
                && java.util.Objects.equals(m.body,body);
    }

    /** Advertising among the given messages. @param remember skip texts that an earlier pass already kept */
    private static List<Found> classify(Context c, List<SmsStore.Msg> msgs, boolean remember) {
        return classify(c,msgs,remember,null);
    }

    private static List<Found> classify(Context c,List<SmsStore.Msg> msgs,boolean remember,Scan scan) {
        SmsStore store = new SmsStore(c);
        Prefs prefs = new Prefs(c);
        Rules rules = prefs.rules();
        prefs.migrateLegacy();
        Vault vault = Vault.get(c);
        Map<String, SmsStore.Contact> contacts = new java.util.HashMap<>();
        List<Found> out = new ArrayList<>();

        java.util.Set<Integer> protectedSims = prefs.protectedSims();
        for (SmsStore.Msg m : msgs) {
            if (remember && (prefs.pausedMessage(m) || protectedSims.contains(m.sub))) continue;
            if (remember && !prefs.enabled()) break;
            String seen = m.id + "|" + m.date + "|" + (m.body == null ? 0 : m.body.hashCode());
            if (remember) {
                synchronized (KEPT) {
                    if (KEPT.contains(seen)) continue;
                }
            }
            Rules.Assessment decision = prefs.at(rules,vault,m,false,prefs.plans());
            Rules.Verdict v = decision.verdict;
            boolean simulate = remember && prefs.trial();
            if (decision.action == Rules.Action.KEEP) {
                if (scan!=null) scan.kept.add(m);
                if (simulate && prefs.collecting()) vault.simulate(m,decision);
                if (remember) {
                    synchronized (KEPT) {
                        if (KEPT.size() > 2000) KEPT.clear();
                        KEPT.add(seen);
                    }
                }
                continue;
            }
            if (prefs.legacyRestored(m) || vault.protectedSms(m)) {
                if (scan!=null) scan.kept.add(m);
                if (simulate && prefs.collecting()) vault.simulate(m,new Rules.Assessment(Rules.Action.KEEP,Rules.Reason.NONE,0,0));
                continue;
            }
            // only then the (slower) contacts lookup: a contact keeps any text
            String key = m.sender == null ? "" : m.sender;
            SmsStore.Contact contact = contacts.get(key);
            if (contact == null) {
                contact = store.contact(m.sender);
                contacts.put(key, contact);
            }
            if (contactProtects(contact, v, m.sender)) {
                if (scan!=null) scan.kept.add(m);
                if (simulate && prefs.collecting()) vault.simulate(m,new Rules.Assessment(Rules.Action.KEEP,Rules.Reason.CONTACT,0,0));
                continue;
            }
            if (simulate) {
                if (prefs.collecting()) vault.simulate(m,decision);
                continue;
            }
            if (vault.pending(m)) {
                if (scan!=null) scan.review.add(new Vault.Pending(m,decision.score,decision.adjustment));
                continue;
            }
            if (decision.action == Rules.Action.REVIEW) {
                if (scan!=null) scan.review.add(new Vault.Pending(m,decision.score,decision.adjustment));
                if (remember) {
                    if (!prefs.enabled() || prefs.trial()) continue;
                    vault.enqueue(m, decision);
                    if (prefs.reviewAlert()) Notices.review(c);
                }
                continue;
            }
            if(remember && prefs.delay()!=0){
                if(prefs.delay()<0){
                    vault.enqueue(m,decision);
                    continue;
                }
                boolean tell=prefs.p.getBoolean("delay_alert",false)&&!vault.delayed(m);
                long wait=vault.defer(m,prefs.delay());
                if(tell)Notices.delayed(c);
                SweepJob.wake(c,Math.max(1000,wait));continue;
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
        prefs.p.edit().putLong("last_attempt",System.currentTimeMillis()).apply();
        if (!store.canRead()){prefs.failed();return r;}
        if (!lock(maxWaitMs)) return r;
        try {
            Vault vault = Vault.get(c);
            vault.reconcile(store);
            vault.syncQueue(store);

            if(!prefs.enabled() && prefs.pauseUntil()>System.currentTimeMillis()) {
                long id=store.maxId();
                if(id>prefs.baselineId()) prefs.setActive(System.currentTimeMillis(),id);
                return r;
            }
            if (!prefs.enabled() || (!store.canWrite() && !prefs.trial()) || (prefs.trial() && !prefs.collecting())) return r;
            if (prefs.activeSince() == 0 || prefs.baselineId()<0) {
                // The first time: what is already on the phone stays; the user looks through it in "Clean up".
                startFromNow(c);
                return r;
            }
            long since = prefs.activeSince();
            if(!prefs.trial()&&prefs.delay()>0){
                List<SmsStore.Msg> due=vault.due(store,System.currentTimeMillis());
                if(due==null){prefs.failed();return r;}
                for(SmsStore.Msg m:due){
                    SmsStore.Contact contact=store.contact(m.sender);
                    if(contact==SmsStore.Contact.FAILED){vault.postpone(m,60000);continue;}
                    Rules.Assessment decision=prefs.at(prefs.rules(),vault,m,contact==SmsStore.Contact.YES,prefs.plans());
                    if(!prefs.accepts(m)||vault.protectedSms(m)||vault.pending(m)||prefs.legacyRestored(m)
                            ||contactProtects(contact,decision.verdict,m.sender)||decision.action!=Rules.Action.REMOVE){
                        if(decision.action==Rules.Action.REVIEW&&prefs.accepts(m)&&!vault.protectedSms(m))vault.enqueue(m,decision);
                        vault.cancelDelay(m);continue;
                    }
                    Result one=removeLocked(c,java.util.Collections.singletonList(new Found(m,decision.verdict)),0,since);
                    if(one.removed==0)vault.postpone(m,60000);
                    r.removed+=one.removed;r.denied+=one.denied;r.bodies.addAll(one.bodies);r.deniedBodies.addAll(one.deniedBodies);
                }
                long wait=vault.nextDelay();if(wait>0)SweepJob.wake(c,wait);
            }
            long baseline = prefs.baselineId();
            long resume = prefs.scanBefore();
            long before = Long.MAX_VALUE;
            // A receiver only handles the head. Jobs also advance through the backlog, including
            // when the newest page contains nothing but retained texts.
            for (int page = 0; page < (maxWaitMs < 0 ? 4 : 1); page++) {
                if (!prefs.enabled() || prefs.activeSince() != since) break;
                List<SmsStore.Msg> msgs = store.after(baseline, prefs.baselineDate(), before, AUTO_ROWS);
                if (msgs == null){prefs.failed();return r;}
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
            if(r.denied>0)prefs.failed();
            else prefs.p.edit().putLong("last_check",System.currentTimeMillis()).putLong("failures",0).apply();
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
            if (!vault.pending(m) || (remove && new Prefs(c).trial())) return false;
            SmsStore store = new SmsStore(c);
            List<SmsStore.Msg> row = store.byId(m.id);
            if (row == null || row.isEmpty() || !vault.pending(row.get(0))) return false;
            if (remove) {
                if (!store.canWrite()) return false;
                Prefs prefs = new Prefs(c);
                SmsStore.Contact contact = store.contact(m.sender);
                Rules.Verdict latest = prefs.rules().check(m.sender,m.body,false);
                Rules.Assessment current=prefs.at(prefs.rules(),vault,row.get(0),false,prefs.plans());
                if (Prefs.shield(current) || prefs.protectedSims().contains(row.get(0).sub)
                        || contact == SmsStore.Contact.YES || contact == SmsStore.Contact.FAILED
                        || latest.reason == Rules.Reason.ALLOWED_SENDER || latest.reason == Rules.Reason.ALLOWED_WORD
                        || latest.reason == Rules.Reason.CODE_OR_BANK || latest.reason == Rules.Reason.SERVICE
                        || latest.reason == Rules.Reason.SUSPICIOUS) return false;
                Found found = new Found(row.get(0), new Rules.Verdict(true, Rules.Reason.REVIEW));
                if (removeLocked(c, java.util.Collections.singletonList(found), Vault.group.get()==null?0:Vault.group.get(), 0).removed != 1) return false;
            } else {
                Vault.Item keep = new Vault.Item();
                keep.sender = m.sender;
                keep.body = m.body;
                keep.date = m.date;
                keep.sub = m.sub;
                vault.keep(m,keep);
            }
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

        for (Found candidate : list) {
            if (prefs.trial()) break;
            List<SmsStore.Msg> current=store.byId(candidate.msg.id);
            if(current==null) { r.denied++; continue; }
            if(current.isEmpty() || !same(current.get(0),candidate.msg.sender,candidate.msg.body,candidate.msg.date,candidate.msg.sub)) continue;
            SmsStore.Msg fresh=current.get(0);
            Found f = new Found(fresh,candidate.verdict);
            if (candidate.verdict.reason != Rules.Reason.REVIEW) {
                Rules.Assessment a=prefs.at(prefs.rules(),vault,fresh,false,prefs.plans());
                if(!a.verdict.remove || contactProtects(store.contact(fresh.sender),a.verdict,fresh.sender)
                        || prefs.legacyRestored(fresh)) continue;
            } else if(!vault.pending(fresh)) continue;
            if (since != 0 && (!prefs.enabled() || prefs.activeSince() != since)) break;
            if (vault.protectedSms(f.msg) || (f.verdict.reason != Rules.Reason.REVIEW && vault.pending(f.msg))) continue;
            long copy;
            long previous;
            try {
                previous = vault.find(f.msg,true);
                // Even on retry, use a fresh id and retention period. An older clear dialog
                // must never cover the backup for a later deletion.
                copy = vault.add(f.msg, f.verdict.reason.name(), batch);
            } catch (RuntimeException e) {
                android.util.Log.w("Hush", "no copy, not removed: " + e);
                r.deniedBodies.add(f.msg.body);
                r.denied++;
                continue;           // never remove a text without a copy
            }
            if (prefs.trial() || (since != 0 && (!prefs.enabled() || prefs.activeSince() != since))) {
                vault.delete(copy);
                break;
            }
            long epoch = prefs.activeSince();
            switch (store.delete(f.msg, () -> !prefs.trial() && (since == 0 || (prefs.enabled() && prefs.activeSince() == since && prefs.accepts(f.msg))))) {
                case REMOVED:
                    vault.cancelDelay(f.msg);
                    prefs.releaseBaseline(f.msg.id, epoch);
                    if (previous >= 0) vault.delete(previous);
                    r.bodies.add(f.msg.body);
                    markRemoved(f.msg);
                    try {
                        vault.finishRemoval(copy,f.msg,f.verdict.reason.name());
                    } catch (RuntimeException pending) {
                        android.util.Log.w("Hush","Backup retained for reconciliation");
                    }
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
