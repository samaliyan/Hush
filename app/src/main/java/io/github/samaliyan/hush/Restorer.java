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
        }
        return new int[]{ok, failed};
    }

    private static int page(Context c, List<Vault.Item> items) {
        Prefs prefs = new Prefs(c);
        SmsStore store = new SmsStore(c);
        Vault vault = Vault.get(c);
        int ok = 0;
        for (Vault.Item i : items) {
            Cleaner.LOCK.lock();
            try {
                if (!vault.contains(i.id)) continue;
                int matches=store.matches(i);
                if(matches<0) continue;
                int before=vault.prepareRestore(i,matches);
                if(before<0) continue;
                vault.protect(i);
                if (!vault.confirmed(i,store)) {
                    if(matches!=before) continue; // ambiguous prior insert: retain the copy
                    long row=store.restore(i);
                    if(row<0) {
                        vault.getWritableDatabase().execSQL("UPDATE removed SET restore_base=-1 WHERE _id=? AND receipt<0",new Object[]{i.id});
                        continue;
                    }
                    vault.receipt(i,row);
                }
                if (vault.confirmed(i,store) && vault.finishRestore(i)) {
                    prefs.addRemoved(-1);
                    ok++;
                }
            } finally {
                Cleaner.LOCK.unlock();
            }
        }
        return ok;
    }
}
