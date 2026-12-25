package io.github.samaliyan.hush;

import android.app.AlertDialog;
import android.content.Context;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.util.List;

/** A reference queue. Originals stay in the inbox until individually confirmed. */
public final class ReviewActivity extends Screen {
    private List<Vault.Pending> rows;
    private int limit = 30;
    private boolean loading, failed;

    @Override String title() { return getString(R.string.quarantine); }

    @Override protected void onResume() {
        super.onResume();
        if (!loading) refresh(null, false);
    }

    private void refresh(SmsStore.Msg target, boolean remove) {
        if (loading) return;
        loading = true;
        failed = false;
        rebuild();
        Context app = getApplicationContext();
        int max = limit;
        new Thread(() -> {
            boolean ok = target == null;
            List<Vault.Pending> data = null;
            try {
                if (target != null) ok = Cleaner.decide(app, target, remove);
                data = Vault.get(app).waiting(new SmsStore(app), max + 1);
            } catch (RuntimeException unavailable) {
                // Leave the item in the queue when its identity or a successful backup is uncertain.
            }
            List<Vault.Pending> result = data;
            boolean success = ok;
            onUi(() -> {
                rows = result;
                failed = result == null;
                loading = false;
                rebuild();
                if (!success) Toast.makeText(this, R.string.review_failed, Toast.LENGTH_LONG).show();
            });
        }, "hush-review").start();
    }

    @Override void build() {
        content.addView(ui.text(getString(R.string.review_intro), 14, ui.sub, Ui.REGULAR));
        if (loading || rows == null || rows.isEmpty()) {
            int label = failed ? R.string.review_failed : loading ? R.string.working : R.string.no_review;
            content.addView(ui.text(getString(label), 16, ui.text, Ui.MEDIUM), ui.matchWrap(18));
        }
        if (!loading && rows != null) {
            for (Vault.Pending item : rows.subList(0, Math.min(rows.size(), limit))) {
                SmsStore.Msg m = item.msg;
                LinearLayout card = ui.card();
                card.addView(ui.messageText(m.sender == null ? getString(R.string.unknown_sender) : m.sender, 16, ui.text, 2));
                card.addView(ui.text(getString(R.string.points, item.score, item.adjustment), 14, ui.warn, Ui.MEDIUM));
                card.addView(ui.text(when(m.date) + " · " + Lang.sim(this, m.sub), 13, ui.sub, Ui.REGULAR));
                card.addView(ui.messageText(m.body == null ? "" : m.body, 15, ui.text, 0), ui.matchWrap(10));
                card.addView(ui.button(getString(R.string.keep_one), v -> refresh(m, false)), ui.matchWrap(12));
                card.addView(ui.softButton(getString(R.string.remove_review), v ->
                        new AlertDialog.Builder(this, ui.dialogTheme()).setTitle(R.string.confirm_review)
                                .setMessage(getString(R.string.review_copy, new Prefs(this).retention()))
                                .setPositiveButton(R.string.remove, (d, w) -> refresh(m, true))
                                .setNegativeButton(R.string.cancel, null).show()), ui.matchWrap(6));
                content.addView(card, ui.matchWrap(12));
            }
            if (rows.size() > limit) content.addView(ui.softButton(getString(R.string.review_more), v -> {
                limit += 30;
                refresh(null, false);
            }), ui.matchWrap(12));
        }
        if (!loading) content.addView(ui.softButton(getString(R.string.refresh_review),
                v -> refresh(null, false)), ui.matchWrap(14));
    }
}
