package io.github.samaliyan.hush;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/** Puts removed texts back into the message store, one or a whole clean-up. Runs on a background thread. */
final class Restorer {
    private static final int PAGE = 100;

    private Restorer() {
    }

    static boolean one(Context c, Vault.Item i, boolean allowSender) {
        List<Vault.Item> l = new ArrayList<>();
        l.add(i);
        boolean ok = page(c, l) == 1;
        if (ok && allowSender) new Prefs(c).addAllowNumber(i.sender);
        return ok;
    }

    /** @return {restored, not restored} */
    static int[] batch(Context c, long batch) {
        int ok = 0, failed = 0;
        long after = 0;
        while (true) {
            List<Vault.Item> l = Vault.get(c).ofBatch(batch, after, PAGE);
            if (l.isEmpty()) break;
            after = l.get(l.size() - 1).id;
            int n = page(c, l);
            ok += n;
            failed += l.size() - n;
            if (n == 0) break;          // Android refuses: the rest would fail too
        }
        return new int[]{ok, failed};
    }

    private static int page(Context c, List<Vault.Item> items) {
        Prefs prefs = new Prefs(c);
        SmsStore store = new SmsStore(c);
        Vault vault = Vault.get(c);
        java.util.Set<String> had = prefs.restored();
        List<String> keys = new ArrayList<>(), undo = new ArrayList<>();
        for (Vault.Item i : items) keys.add(Prefs.key(i.sender, i.body));
        prefs.addRestored(keys);        // remembered first, so no pass removes them again
        int ok = 0;
        for (int n = 0; n < items.size(); n++) {
            Vault.Item i = items.get(n);
            // put back first, then take the copy out: the text is never in neither place
            if (store.restore(i.sender, i.body, i.date)) {
                vault.delete(i.id);
                had.add(keys.get(n));
                ok++;
            } else {
                undo.add(keys.get(n));
            }
        }
        undo.removeAll(had);
        if (!undo.isEmpty()) prefs.removeRestored(undo);
        if (ok > 0) prefs.addRemoved(-ok);      // the counters count texts that stayed removed
        return ok;
    }
}
