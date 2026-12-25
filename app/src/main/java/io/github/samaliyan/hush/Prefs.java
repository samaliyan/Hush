package io.github.samaliyan.hush;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** Settings and small counters, in one SharedPreferences file. */
final class Prefs {
    private static final String FILE = "hush";
    /** Read-change-write of a value is done under this one lock (every caller makes its own Prefs). */
    private static final Object LOCK = new Object();
    private final SharedPreferences p;

    Prefs(Context c) {
        p = c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ switches

    /** Removing is on (the main switch). */
    boolean enabled() { return enabledAt(System.currentTimeMillis()); }
    boolean enabledAt(long now) { return p.getBoolean("enabled", true) && now >= pauseUntil(); }
    void setEnabled(boolean v) { p.edit().putBoolean("enabled", v).remove("pause_until").apply(); }

    long pauseUntil() { return p.getLong("pause_until", 0); }
    void pauseUntil(long until) {
        p.edit().putLong("pause_start", System.currentTimeMillis()).putLong("pause_until", until).putBoolean("enabled", true).remove("scan_before").apply();
    }

    int retention() { return (int) p.getLong("retention_days", 7); }
    void setRetention(int days) {
        if (days != 7 && days != 14 && days != 30) throw new IllegalArgumentException();
        p.edit().putLong("retention_days", days).apply();
    }

    int sensitivity() { return (int) p.getLong("sensitivity", Rules.BALANCED); }
    void sensitivity(int level) {
        if (level < Rules.GENTLE || level > Rules.STRICT) throw new IllegalArgumentException();
        p.edit().putLong("sensitivity", level).apply();
    }

    java.util.Set<Integer> protectedSims() {
        java.util.Set<Integer> ids = new java.util.TreeSet<>();
        for (String id : lines("protected_sims")) ids.add(Integer.parseInt(id));
        return ids;
    }

    void protectSims(java.util.Set<Integer> ids) {
        List<String> values = new ArrayList<>();
        for (int id : ids) values.add(Integer.toString(id));
        setLines("protected_sims", values);
    }

    void arrival(String sender, String body) {
        long end = pauseUntil();
        if (end > 0 && enabled() && System.currentTimeMillis() - end < 3*86400000L) {
            p.edit().putString("last_delivery", MessageIdentity.fingerprint(sender,body))
                    .putLong("last_delivery_time", System.currentTimeMillis()).apply();
        }
    }

    boolean pausedMessage(SmsStore.Msg m) {
        long end = pauseUntil();
        if (end <= 0 || m.date >= end) return false;
        long start = p.getLong("pause_start",0);
        if (start < end && m.date < start) return false;
        long received = p.getLong("last_delivery_time",0);
        return received < end || System.currentTimeMillis() - received > 60000
                || !p.getString("last_delivery","").equals(MessageIdentity.fingerprint(m.sender,m.body));
    }

    boolean accepts(SmsStore.Msg m) {
        return !pausedMessage(m) && !protectedSims().contains(m.sub);
    }

    /** The "advertising lines" rule (1000…, 2000…, 3000…, 5000…). */
    boolean adLines() { return p.getBoolean("ad_lines", true); }
    void setAdLines(boolean v) { p.edit().putBoolean("ad_lines", v).apply(); }

    /** "Smart detection": advertising without an unsubscribe code is recognised by its wording. */
    boolean smart() { return p.getBoolean("smart", true); }
    void setSmart(boolean v) { p.edit().putBoolean("smart", v).apply(); }

    /** Hush plays the sound for real messages (the messaging app is set to silent by the user). */
    boolean soundForReal() { return p.getBoolean("sound_real", false); }
    void setSoundForReal(boolean v) { p.edit().putBoolean("sound_real", v).apply(); }

    // ------------------------------------------------------------------ lists (one entry per line)

    List<String> allowNumbers() { return lines("allow_numbers"); }
    List<String> blockNumbers() { return lines("block_numbers"); }
    List<String> allowWords() { return lines("allow_words"); }
    List<String> blockWords() { return lines("block_words"); }

    void setAllowNumbers(List<String> v) { setLines("allow_numbers", v); }
    void setBlockNumbers(List<String> v) { setLines("block_numbers", v); }
    void setAllowWords(List<String> v) { setLines("allow_words", v); }
    void setBlockWords(List<String> v) { setLines("block_words", v); }

    void addAllowNumber(String n) {
        synchronized (LOCK) {
            List<String> l = allowNumbers();
            String norm = Rules.normalizeNumber(n), name = Rules.nameKey(n);
            for (String s : l) {
                // a sender name ("SNAPPFOOD") has no number to compare
                if (norm.isEmpty() ? Rules.nameKey(s).equals(name) : Rules.normalizeNumber(s).equals(norm)) return;
            }
            l.add(n.trim());
            setAllowNumbers(l);
        }
    }

    List<String> reviewWords() { return lines("review_words"); }
    void setReviewWords(List<String> values) { setLines("review_words", values); }
    long trialEnd() { return p.getLong("trial_end",0); }
    boolean trial() { return trialEnd() != 0; }
    boolean collecting() { return trialEnd() > System.currentTimeMillis(); }
    void trialUntil(long end) { p.edit().putLong("trial_end",end).apply(); }
    boolean reviewAlert() { return p.getBoolean("review_alert",false); }
    void reviewAlert(boolean enabled) { p.edit().putBoolean("review_alert",enabled).apply(); }
    boolean splitSim() { return p.getBoolean("split_learning",false); }
    void splitSim(boolean enabled) { p.edit().putBoolean("split_learning",enabled).apply(); }
    boolean muted(String sender) { return p.getBoolean("muted_"+MessageIdentity.fingerprint(sender,""),false); }
    void mute(String sender, boolean value) { p.edit().putBoolean("muted_"+MessageIdentity.fingerprint(sender,""),value).apply(); }
    void voteSender(String sender, boolean allow) {
        List<String> list = allow ? allowNumbers() : blockNumbers();
        if (!list.contains(sender)) list.add(sender);
        if (allow) setAllowNumbers(list); else setBlockNumbers(list);
    }

    boolean learning() { return p.getBoolean("learning", true); }
    void learning(boolean on) { p.edit().putBoolean("learning", on).apply(); }
    int reviewAt() { return (int) p.getLong("review_at", 35); }
    int removeAt() { return (int) p.getLong("remove_at", 60); }
    void thresholds(int review, int remove) {
        if (review < 1 || review >= remove || remove > 100) throw new IllegalArgumentException();
        p.edit().putLong("review_at", review).putLong("remove_at", remove).apply();
    }

    Rules.Assessment assess(Rules rules, Vault vault, String sender, String body, boolean contact) {
        return assess(rules, vault, sender, body, contact, -1);
    }

    Rules.Assessment assess(Rules rules, Vault vault, String sender, String body, boolean contact, int sub) {
        return rules.assess(sender, body, contact, Rules.normWords(reviewWords()), reviewAt(), removeAt(),
                () -> learning() ? vault.adjustment(sender, body, sub) : 0);
    }

    Rules rules() {
        return rules(sensitivity());
    }

    Rules rules(int level) {
        return new Rules(allowNumbers(), blockNumbers(), allowWords(), blockWords(), adLines(), smart(), level);
    }

    private List<String> lines(String key) {
        List<String> out = new ArrayList<>();
        for (String s : p.getString(key, "").split("\n")) {
            String t = s.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private void setLines(String key, List<String> v) {
        StringBuilder b = new StringBuilder();
        for (String s : v) {
            String t = s.trim();
            if (t.isEmpty()) continue;
            if (b.length() > 0) b.append('\n');
            b.append(t);
        }
        p.edit().putString(key, b.toString()).apply();
    }

    // ------------------------------------------------------------------ restored messages
    // Legacy key, used only to read exemptions written before 1.7.

    static String key(String sender, String body) {
        return Rules.normalizeNumber(sender) + "|" + (sender == null ? "" : sender.trim()) + "|"
                + Integer.toHexString(Rules.normalizeText(body).hashCode());
    }

    // Older versions remembered only sender/body. Restrict those exemptions to pre-upgrade texts.
    boolean legacyRestored(SmsStore.Msg m) {
        return m.date <= p.getLong("legacy_until", 0)
                && p.getStringSet("restored", java.util.Collections.emptySet()).contains(key(m.sender, m.body));
    }

    void migrateLegacy() {
        synchronized (LOCK) {
            if (p.contains("restored") && !p.contains("legacy_until")) {
                p.edit().putLong("legacy_until", System.currentTimeMillis()).apply();
            }
        }
    }

    long scanBefore() { return p.getLong("scan_before", Long.MAX_VALUE); }
    void advance(long since, long before) {
        synchronized (LOCK) {
            if (activeSince() == since && scanBefore() != before) p.edit().putLong("scan_before", before).apply();
        }
    }

    // ------------------------------------------------------------------ state

    /**
     * Automatic removal looks only at texts that came after this moment (0 = removing has never been possible yet).
     * Older texts are removed only through "Clean up", where the user sees them first. Moved forward when a rule
     * is added or switched on, so a new rule never removes texts that were already there.
     */
    long activeSince() { return p.getLong("active_since", 0); }
    /** Highest number a stored text had at {@link #activeSince}. */
    long baselineId() { return p.getLong("baseline_id", 0); }
    // A provider can reuse the highest row ID after manual cleanup. Only release
    // the one confirmed deleted slot, never expose an older (possibly future-dated) row.
    void releaseBaseline(long id, long epoch) {
        synchronized (LOCK) {
            if (id > 0 && id == baselineId() && activeSince() == epoch)
                p.edit().putLong("baseline_id", id - 1).apply();
        }
    }

    void setActive(long since, long baselineId) {
        synchronized (LOCK) {
            p.edit().putLong("active_since", baselineId < 0 ? 0 : since)
                    .putLong("baseline_id", baselineId).remove("scan_before").apply();
        }
    }

    /** The user was already told that Hush cannot work any more. */
    boolean stopNoticeShown() { return p.getBoolean("stop_notice", false); }
    void setStopNoticeShown(boolean v) { p.edit().putBoolean("stop_notice", v).apply(); }

    /** Language of the screens: "" = as the phone, "fa", "en". */
    String lang() { return p.getString("lang", ""); }
    @android.annotation.SuppressLint("ApplySharedPref")
    void setLang(String v) { p.edit().putString("lang", v).commit(); }

    /** Total number of messages removed since the app was installed. */
    long removedTotal() { return p.getLong("removed_total", 0); }
    void addRemoved(int n) {
        synchronized (LOCK) {
            p.edit().putLong("removed_total", Math.max(0, removedTotal() + n)).apply();
        }
    }

    /** Time of the last message that should have been removed but Android did not allow it (0 = never). */
    long lastDenied() { return p.getLong("last_denied", 0); }
    void setLastDenied(long t) { p.edit().putLong("last_denied", t).apply(); }

    long lastUpdateCheck() { return p.getLong("last_update_check", 0); }
    void setLastUpdateCheck(long t) { p.edit().putLong("last_update_check", t).apply(); }
}
