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
    final SharedPreferences p;
    void failed(){p.edit().putLong("last_error",System.currentTimeMillis()).putLong("failures",p.getLong("failures",0)+1).apply();}
    long delay(){return p.getLong("delay",0);}
    List<String> allPlans(){return lines("plans");}
    List<String> plans(){
        List<String> out=allPlans();
        out.removeIf(plan->p.getBoolean("off_"+MessageIdentity.fingerprint("",plan).substring(0,8),false));
        return out;
    }
    void plans(List<String> value){setLines("plans",value);}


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
        if (days != 7 && days != 14 && days != 30 && days != 60 && days != 90) throw new IllegalArgumentException();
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
        if (start < end) return m.date>=start; // Identical later deliveries cannot release earlier rows.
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

    void setAllowNumbers(List<String> v) { setExclusive("allow_numbers","block_numbers",v); }
    private void setExclusive(String primary,String other,List<String> items){
        List<String> opposite=lines(other);
        for(String item:items)opposite.removeIf(x->canonical(x).equals(canonical(item)));
        setLines(other,opposite);setLines(primary,items);
    }
    void setBlockNumbers(List<String> v) { setExclusive("block_numbers","allow_numbers",v); }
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
    static String canonical(String sender){
        String number=Rules.normalizeNumber(sender);
        return number.isEmpty()?Rules.normalizeText(sender):number;
    }
    void resetSender(String sender){
        String key=canonical(sender);
        List<String> a=allowNumbers(),b=blockNumbers();
        a.removeIf(x->canonical(x).equals(key));b.removeIf(x->canonical(x).equals(key));
        setAllowNumbers(a);setBlockNumbers(b);
        List<String> rules=allPlans();
        rules.removeIf(x->{String[] f=x.split("[|]",-1);return f.length==12&&!f[1].isEmpty()&&canonical(f[1]).equals(key);});
        plans(rules);
    }
    void voteSender(String sender, boolean allow) {
        resetSender(sender);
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
        Rules.Assessment base=rules.assess(sender, body, contact, Rules.normWords(reviewWords()), reviewAt(), removeAt(),
                () -> learning() ? vault.adjustment(sender, body, sub) : 0);
        return policy(vault,base,sender,body,sub,System.currentTimeMillis(),plans());
    }

    static boolean shield(Rules.Assessment a){
        if(a.verdict.reason==Rules.Reason.CUSTOM)return a.action==Rules.Action.KEEP;
        switch(a.verdict.reason){
            case CONTACT: case CODE_OR_BANK: case SERVICE: case SUSPICIOUS: case PROTECTED:
            case ALLOWED_SENDER: case ALLOWED_WORD: return true;
            default:return false;
        }
    }

    Rules.Assessment at(Rules rules,Vault vault,SmsStore.Msg m,boolean contact,List<String> plans){
        Rules.Assessment base=rules.assess(m.sender,m.body,contact,Rules.normWords(reviewWords()),reviewAt(),removeAt(),
            ()->learning()?vault.adjustment(m.sender,m.body,m.sub):0);
        return policy(vault,base,m.sender,m.body,m.sub,m.date,plans);
    }

    private Rules.Assessment policy(Vault vault,Rules.Assessment base,String sender,String body,int sub,long date,List<String> plans){
        Rules.Assessment out=apply(base,sender,body,sub,date,plans);
        Rules.Category category=Rules.category(body,base);
        if(!shield(out)){
            String mode=p.getString("category_"+category,"");
            if(p.getBoolean("repeat_only",false)&&out.action==Rules.Action.REMOVE&&!vault.repeated(sender,body))mode="REVIEW";
            if(vault.held(body))mode="REVIEW";
            if(mode.equals("KEEP")||mode.equals("REVIEW")&&out.action!=Rules.Action.KEEP){
                Rules.Assessment changed=new Rules.Assessment(Rules.Action.valueOf(mode),Rules.Reason.CUSTOM,out.score,out.adjustment).evidence(out.parts,out.raw);
                changed.original=base.action;changed.rule=out.rule;out=changed;
            }
        }
        out.category=category;out.reviewThreshold=reviewAt();out.removeThreshold=removeAt();
        return out;
    }

    // action, sender, prefix, any term, excluded term, domain, SIM, score, start, end, link, type
    static Rules.Assessment apply(Rules.Assessment a,String sender,String body,int sim,long date,List<String> plans){
        if(shield(a)||plans.isEmpty())return a;
        String t=Rules.normalizeText(body), from=canonical(sender);
        for(String plan:plans){
            String[] f=plan.split("\\|",-1);
            if(f.length!=12)continue;
            try {
                if(!f[1].isEmpty()&&!from.equals(canonical(f[1])))continue;
                if(!f[2].isEmpty()&&(Rules.normalizeNumber(f[2]).isEmpty()||!Rules.normalizeNumber(sender).startsWith(Rules.normalizeNumber(f[2]))))continue;
                if(!f[3].isEmpty()&&!matches(t,f[3]) || !f[4].isEmpty()&&matches(t,f[4]))continue;
                if(!f[5].isEmpty()&&!java.util.Arrays.asList(Vault.domain(body).split(", ")).contains(f[5]))continue;
                if(!f[6].isEmpty()&&Integer.parseInt(f[6])!=sim)continue;
                if(!f[7].isEmpty()&&a.score<Integer.parseInt(f[7]))continue;
                if(!f[8].isEmpty()){
                    java.util.Calendar now=java.util.Calendar.getInstance(); now.setTimeInMillis(date);
                    int h=now.get(java.util.Calendar.HOUR_OF_DAY),lo=Integer.parseInt(f[8]),hi=Integer.parseInt(f[9]);
                    if(lo<=hi?h<lo||h>hi:h<lo&&h>hi)continue;
                }
                if(!f[10].isEmpty()&&Vault.domain(body).isEmpty())continue;
                if(!f[11].isEmpty()&&!a.action.name().equals(f[11]))continue;
                Rules.Action action=Rules.Action.valueOf(f[0]);
                if(action==Rules.Action.REMOVE&&a.action==Rules.Action.REVIEW)return a;
                Rules.Assessment result=new Rules.Assessment(action,Rules.Reason.CUSTOM,a.score,a.adjustment).evidence(a.parts,a.raw);
                result.original=a.action;result.rule=MessageIdentity.fingerprint("",plan).substring(0,8);
                return result;
            } catch(IllegalArgumentException invalid){continue;}
        }
        return a;
    }
    private static boolean matches(String t,String list){
        for(String term:list.split("[،,]"))if(!Rules.normalizeText(term.trim()).isEmpty()&&t.contains(Rules.normalizeText(term.trim())))return true;
        return false;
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

    long baselineDate() { return p.getLong("baseline_date",Long.MAX_VALUE); }
    void setActive(long since,long baselineId) { setActive(since,baselineId,Long.MAX_VALUE); }
    void setActive(long since, long baselineId,long date) {
        synchronized (LOCK) {
            p.edit().putLong("active_since", baselineId < 0 ? 0 : since)
                    .putLong("baseline_date",date).putLong("baseline_id", baselineId).remove("scan_before").apply();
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
