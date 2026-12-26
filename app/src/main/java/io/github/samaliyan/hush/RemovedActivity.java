package io.github.samaliyan.hush;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Copies of the removed texts. One, or a whole clean-up, can be put back. */
public final class RemovedActivity extends Screen {
    private static final int PAGE = 100;
    /** Copies (their ids) and clean-ups (their negative numbers) being restored now, by any screen. */
    private static final Set<Long> RESTORING = new HashSet<>();
    private int shown = PAGE;

    @Override String title() {
        return getString(R.string.removed_title);
    }

    @Override protected void onCreate(Bundle b) {
        if (b != null) shown = b.getInt("shown", PAGE);
        super.onCreate(b);
    }

    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putInt("shown", shown);
    }

    @Override protected void onResume() {
        super.onResume();
        rebuild();
    }

    private static boolean busy(long id) {
        synchronized (RESTORING) {
            return RESTORING.contains(id);
        }
    }

    @Override void build() {
        Vault vault = Vault.get(this);
        List<Vault.Item> items = vault.list(shown);
        int total = vault.countSince(0);
        TextView intro = ui.text(getString(R.string.removed_intro, new Prefs(this).retention(), new SmsStore(this).defaultSmsAppName()), 14, ui.sub, Ui.REGULAR);
        intro.setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(4));
        content.addView(intro);

        if (items.isEmpty()) {
            LinearLayout c = ui.card();
            c.addView(ui.text(getString(R.string.removed_none, new Prefs(this).retention()), 16, ui.text, Ui.REGULAR));
            content.addView(c, ui.matchWrap(10));
            return;
        }
        for (long[] b : vault.batches()) content.addView(batch(b[0], (int) b[1], b[2]), ui.matchWrap(8));
        for (Vault.Item i : items) content.addView(item(i), ui.matchWrap(8));
        if (items.size() < total) {
            int left = total - items.size();
            content.addView(ui.softButton(getString(R.string.show_more, Math.min(PAGE, left), left), v -> {
                shown += PAGE;
                rebuild();
            }), ui.matchWrap(14));
        }

        TextView clear = ui.softButton(getString(R.string.delete_copies), v -> {
            long through = Cleaner.clearBoundary(vault);
            if (through < 0) {
                Toast.makeText(this, R.string.copies_busy, Toast.LENGTH_SHORT).show();
                return;
            }
            new AlertDialog.Builder(this, ui.dialogTheme())
                    .setTitle(R.string.delete_copies_ask)
                    .setMessage(R.string.delete_copies_text)
                    .setPositiveButton(R.string.delete, (d, w) -> run(0, app -> {
                        Cleaner.clearCopies(Vault.get(app), through);
                        return Lang.wrap(app).getString(R.string.copies_deleted);
                    }))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        });
        Ui.setBusy(clear, busy(0));
        content.addView(clear, ui.matchWrap(18));
    }

    /** One clean-up: how many texts it removed, and a button to put all of them back. */
    private LinearLayout batch(final long id, final int n, long time) {
        LinearLayout c = ui.card();
        c.addView(ui.text(getResources().getQuantityString(R.plurals.batch_title, n, n), 15, ui.text, Ui.MEDIUM));
        c.addView(ui.text(when(time), 12, ui.sub, Ui.REGULAR));
        final boolean busy = busy(-id);
        TextView all = ui.softButton(getString(busy ? R.string.restoring : R.string.restore_all), v -> {
            if (!canWrite()) return;
            new AlertDialog.Builder(this, ui.dialogTheme())
                    .setTitle(getResources().getQuantityString(R.plurals.restore_all_ask, n, n))
                    .setPositiveButton(R.string.restore, (d, w) -> run(-id, app -> {
                        int[] r = Restorer.batch(app, id);
                        Context t = Lang.wrap(app);
                        return t.getResources().getQuantityString(R.plurals.restored_n, r[0], r[0])
                                + (r[1] > 0 ? " " + t.getString(R.string.restore_failed_count, r[1]) : "");
                    }))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        });
        Ui.setBusy(all, busy);
        c.addView(all, ui.matchWrap(10));
        return c;
    }

    private LinearLayout item(final Vault.Item i) {
        LinearLayout c = ui.card();
        c.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = ui.column();
        TextView from = ui.text(i.sender.isEmpty() ? getString(R.string.unknown_sender) : i.sender, 15, ui.text, Ui.MEDIUM);
        from.setTextDirection(android.view.View.TEXT_DIRECTION_LTR);
        from.setTextAlignment(android.view.View.TEXT_ALIGNMENT_VIEW_START);
        texts.addView(from);
        texts.addView(ui.text(getString(R.string.received, when(i.date)) + "  ·  " + Lang.sim(this, i.sub) + "  ·  " + Lang.reason(this, i.reason), 12, ui.sub, Ui.REGULAR));
        top.addView(texts, new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        boolean busy = busy(i.id);
        TextView restore = ui.softButton(getString(busy ? R.string.restoring : R.string.restore), v -> askRestore(i));
        Ui.setBusy(restore, busy);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(ui.dp(10));
        top.addView(restore, lp);
        c.addView(top);
        TextView body = ui.messageText(new Prefs(this).p.getBoolean("hide",false)?"••••":i.body, 14, ui.text, 6);
        body.setPadding(0, ui.dp(8), 0, 0);
        c.addView(body);
        return c;
    }

    private boolean canWrite() {
        if (new SmsStore(this).canWrite()) return true;
        new AlertDialog.Builder(this, ui.dialogTheme())
                .setTitle(R.string.restore_missing)
                .setMessage(R.string.restore_missing_text)
                .setPositiveButton(R.string.how_to_give, (d, w) -> startActivity(new Intent(this, SetupActivity.class)))
                .setNegativeButton(R.string.cancel, null)
                .show();
        return false;
    }

    private void askRestore(final Vault.Item i) {
        if (busy(i.id) || !canWrite()) return;
        final CheckBox always = new CheckBox(this);
        boolean known = !i.sender.trim().isEmpty();
        always.setText(getString(R.string.never_from, Lang.sender(this, i.sender)));
        always.setTextColor(ui.text);
        always.setMinimumHeight(ui.dp(48));
        always.setChecked(true);
        LinearLayout box = ui.column();
        box.setPadding(ui.dp(20), ui.dp(4), ui.dp(20), 0);
        if (known) box.addView(always);
        new AlertDialog.Builder(this, ui.dialogTheme())
                .setTitle(R.string.restore_ask)
                .setMessage(getString(R.string.restore_ask_text, new SmsStore(this).defaultSmsAppName()))
                .setView(known ? box : null)
                .setPositiveButton(R.string.restore, (d, w) -> {
                    boolean allow = known && always.isChecked();
                    run(i.id, app -> Lang.wrap(app).getString(Restorer.one(app, i, allow) ? R.string.restored : R.string.restore_refused));
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private interface Work {
        /** @return the message to show at the end */
        String run(Context app);
    }

    private void run(final long id, final Work work) {
        synchronized (RESTORING) {
            // never two at once: a copy could be in a clean-up that is being restored
            if (!RESTORING.isEmpty()) return;
            RESTORING.add(id);
        }
        rebuild();
        final Context app = getApplicationContext();
        new Thread(() -> {
            String msg;
            try {
                msg = work.run(app);
            } catch (RuntimeException e) {
                msg = Lang.wrap(app).getString(id == 0 ? R.string.copies_error : R.string.restore_refused);
            } finally {
                synchronized (RESTORING) {
                    RESTORING.remove(id);
                }
            }
            final String m = msg;
            onUi(() -> {
                Toast.makeText(this, m, Toast.LENGTH_LONG).show();
                rebuild();
            });
        }, "hush-restore").start();
    }
}
