package io.github.samaliyan.hush;

import android.content.Context;
import android.content.res.Configuration;

import java.util.Locale;

/** Language of the texts Hush shows: the phone's, or the one chosen in Settings; and the names of the rules' reasons. */
final class Lang {
    private Lang() {
    }

    static Context wrap(Context c) {
        String l = new Prefs(c).lang();
        if (l.isEmpty()) return c;
        Configuration cfg = new Configuration();        // only the language is set; the rest stays as it is
        cfg.setLocale(Locale.forLanguageTag(l));
        return c.createConfigurationContext(cfg);
    }

    static boolean persian(Context c) {
        return "fa".equals(c.getResources().getConfiguration().getLocales().get(0).getLanguage());
    }

    /** A sender inside a sentence. In Persian it is isolated, otherwise "+98912…" is shown as "98912…+". */
    static String sender(Context c, String s) {
        return persian(c) ? "\u2066" + s + "\u2069" : s;
    }

    static String sim(Context c, int sub) {
        return sub < 0 ? c.getString(R.string.sim_unknown) : c.getString(R.string.sim_id, sub);
    }

    static String level(Context c, int level) {
        return c.getString(level == Rules.GENTLE ? R.string.gentle : level == Rules.STRICT ? R.string.strict : R.string.balanced);
    }

    static int reason(Rules.Reason r) {
        switch (r) {
            case ALLOWED_SENDER: return R.string.why_allowed_sender;
            case CUSTOM: return R.string.advanced_reason;
            case REVIEW: return R.string.review_reason;
            case PROTECTED: return R.string.protected_decision;
            case LEARNED: return R.string.learned_reason;
            case CAUTIOUS: return R.string.cautious;
            case CONTACT: return R.string.why_contact;
            case ALLOWED_WORD: return R.string.why_allowed_word;
            case BLOCKED_SENDER: return R.string.why_blocked_sender;
            case BLOCKED_WORD: return R.string.why_blocked_word;
            case UNSUBSCRIBE_CODE: return R.string.why_unsubscribe;
            case CODE_OR_BANK: return R.string.why_code;
            case SERVICE: return R.string.why_service;
            case SUSPICIOUS: return R.string.why_suspicious;
            case AD_LINE: return R.string.why_ad_line;
            case AD_CONTENT: return R.string.why_ad_content;
            default: return R.string.why_none;
        }
    }

    /** The reason stored with a removed text (its name; up to 1.5 the English sentence itself). */
    static String reason(Context c, String stored) {
        for (Rules.Reason r : Rules.Reason.values()) if (r.name().equals(stored)) return c.getString(reason(r));
        return stored;
    }
}
