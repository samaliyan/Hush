package io.github.samaliyan.hush;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** "Clean up old texts": lists the advertising texts already on the phone; the user removes them in one go. */
public final class CleanActivity extends Screen {
    private static final int LIMIT = 50_000, PAGE = 100;
    private static final String KEY_UNTICKED = "unticked", KEY_NONE = "none";

    /** Everything the screen knows. It moves on to the next screen when the phone is turned, also while work runs. */
    private static final class State {
        Cleaner.Scan scan;
        List<Cleaner.Found> found;          // null while searching
        final Set<Long> unticked = new HashSet<>();
        boolean untickAll;                  // the choice was lost: start with nothing ticked
        boolean working, searchedWithAccess;
        String result;
        int shown = PAGE;
        CleanActivity screen;

        void changed() {
            if (screen != null && !screen.isFinishing() && !screen.isDestroyed()) screen.rebuild();
        }
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private State st;
    private TextView goButton;

    @Override String title() {
        return getString(R.string.clean_title);
    }

    @SuppressWarnings("deprecation")
    @Override protected void onCreate(Bundle b) {
        st = (State) getLastNonConfigurationInstance();
        if (st == null) {
            st = new State();
            if (b != null) {        // Android closed the app meanwhile
                long[] ids = b.getLongArray(KEY_UNTICKED);
                if (ids != null) for (long id : ids) st.unticked.add(id);
                st.untickAll = b.getBoolean(KEY_NONE);
            }
        }
        st.screen = this;
        super.onCreate(b);
    }

    @SuppressWarnings("deprecation")
    @Override public Object onRetainNonConfigurationInstance() {
        return st;
    }

    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        if (st.unticked.size() > 5000) {
            b.putBoolean(KEY_NONE, true);       // too many to keep: nothing ticked is the safe choice
            return;
        }
        long[] ids = new long[st.unticked.size()];
        int n = 0;
        for (long id : st.unticked) ids[n++] = id;
        b.putLongArray(KEY_UNTICKED, ids);
    }

    @Override protected void onDestroy() {
        if (st.screen == this) st.screen = null;
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        boolean read = new SmsStore(this).canRead();
        // search again when SMS access was given meanwhile (the last search could not read anything)
        if (!st.working && (st.found == null || (read && !st.searchedWithAccess))) search();
        else if (!st.working) rebuild();
    }

    private void search() {
        final State s = st;
        final Context app = getApplicationContext();
        s.searchedWithAccess = new SmsStore(this).canRead();
        s.working = true;
        rebuild();
        new Thread(() -> {
            Cleaner.Scan scan=Cleaner.scan(app,LIMIT);
            List<Cleaner.Found> f=scan.ads;
            MAIN.post(() -> {
                s.scan=scan;
                s.found = f;
                if (s.untickAll) for (Cleaner.Found x : f) s.unticked.add(x.msg.id);
                s.untickAll = false;
                s.working = false;
                s.changed();
            });
        }, "hush-find").start();
    }

    @Override void build() {
        SmsStore store = new SmsStore(this);
        if (!store.canRead()) {
            LinearLayout c = ui.card();
            c.addView(ui.text(getString(R.string.clean_no_access), 15, ui.text, Ui.REGULAR));
            content.addView(c, ui.matchWrap(8));
            return;
        }
        if (st.found == null) {
            LinearLayout c = ui.card();
            c.setGravity(Gravity.CENTER_HORIZONTAL);
            c.addView(new ProgressBar(this));
            TextView t = ui.text(getString(R.string.clean_searching), 15, ui.sub, Ui.REGULAR);
            t.setPadding(0, ui.dp(10), 0, 0);
            c.addView(t);
            content.addView(c, ui.matchWrap(8));
            return;
        }

        if (st.result != null) {
            LinearLayout r = ui.card();
            r.setBackground(ui.round(ui.goodSoft, 18));
            r.addView(ui.text(st.result, 15, ui.text, Ui.REGULAR));
            content.addView(r, ui.matchWrap(8));
        }

        if (!store.canWrite()) {
            LinearLayout w = ui.card();
            w.setBackground(ui.round(ui.warnSoft, 18));
            w.addView(ui.text(getString(R.string.clean_no_permission), 15, ui.text, Ui.REGULAR));
            w.addView(ui.softButton(getString(R.string.how_to_give), v -> startActivity(new Intent(this, SetupActivity.class))), ui.matchWrap(12));
            content.addView(w, ui.matchWrap(8));
        }

        if(st.scan!=null && (!st.scan.review.isEmpty() || !st.scan.kept.isEmpty())) {
            content.addView(ui.row(getString(R.string.scan_more),
                    getString(R.string.scan_counts,st.scan.review.size(),st.scan.kept.size()),null,
                    v -> startActivity(new Intent(this,ScanActivity.class))));
        }
        if(new Prefs(this).trial()) {
            content.addView(ui.text(getString(R.string.trial_safe),15,ui.warn,Ui.MEDIUM));
            return;
        }
        if (st.found.isEmpty()) {
            LinearLayout c = ui.card();
            c.addView(ui.text(getString(R.string.clean_none), 16, ui.text, Ui.MEDIUM));
            TextView t = ui.text(getString(R.string.clean_none_detail), 14, ui.sub, Ui.REGULAR);
            t.setPadding(0, ui.dp(6), 0, 0);
            c.addView(t);
            content.addView(c, ui.matchWrap(8));
            return;
        }

        int all = st.found.size();
        LinearLayout head = ui.card();
        head.addView(ui.text(getResources().getQuantityString(R.plurals.clean_found, all, all), 17, ui.text, Ui.MEDIUM));
        TextView hint = ui.text(getString(R.string.clean_hint, new Prefs(this).retention()), 14, ui.sub, Ui.REGULAR);
        hint.setPadding(0, ui.dp(6), 0, 0);
        head.addView(hint);
        goButton = ui.button("", v -> confirm());
        updateButton();
        head.addView(goButton, ui.matchWrap(14));
        LinearLayout sel = new LinearLayout(this);
        sel.setPadding(0, ui.dp(8), 0, 0);
        TextView every = ui.softButton(getString(R.string.select_all), v -> {
            st.unticked.clear();
            rebuild();
        });
        TextView none = ui.softButton(getString(R.string.select_none), v -> {
            for (Cleaner.Found f : st.found) st.unticked.add(f.msg.id);
            rebuild();
        });
        Ui.setBusy(every, st.working);
        Ui.setBusy(none, st.working);
        sel.addView(every, new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.setMarginStart(ui.dp(10));
        sel.addView(none, lp);
        head.addView(sel);
        content.addView(head, ui.matchWrap(8));

        int n = Math.min(st.shown, all);
        for (Cleaner.Found f : st.found.subList(0, n)) content.addView(item(f), ui.matchWrap(8));
        if (n < all) {
            int more = Math.min(PAGE, all - n);
            content.addView(ui.softButton(getString(R.string.show_more, more, all - n), v -> {
                st.shown += PAGE;
                rebuild();
            }), ui.matchWrap(14));
        }
    }

    private LinearLayout item(final Cleaner.Found f) {
        LinearLayout c = ui.card();
        c.setPaddingRelative(ui.dp(14), ui.dp(12), ui.dp(16), ui.dp(12));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        CheckBox box = new CheckBox(this);
        box.setMinimumHeight(ui.dp(48));
        box.setMinimumWidth(ui.dp(48));
        box.setChecked(!st.unticked.contains(f.msg.id));
        box.setEnabled(!st.working);
        String sender = f.msg.sender == null ? getString(R.string.unknown_sender) : f.msg.sender;
        box.setContentDescription(getString(R.string.remove_text_from, sender));
        box.setOnCheckedChangeListener((b, on) -> {
            if (on) st.unticked.remove(f.msg.id);
            else st.unticked.add(f.msg.id);
            updateButton();
        });
        top.addView(box);
        LinearLayout texts = ui.column();
        TextView from = ui.text(sender, 15, ui.text, Ui.MEDIUM);
        from.setTextDirection(android.view.View.TEXT_DIRECTION_LTR);
        from.setTextAlignment(android.view.View.TEXT_ALIGNMENT_VIEW_START);
        texts.addView(from);
        texts.addView(ui.text(when(f.msg.date) + "  ·  " + Lang.sim(this, f.msg.sub) + "  ·  " + getString(Lang.reason(f.verdict.reason)), 12, ui.sub, Ui.REGULAR));
        top.addView(texts, new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        c.addView(top);
        TextView body = ui.messageText(f.msg.body, 14, ui.text, 4);
        body.setPadding(ui.dp(4), ui.dp(8), ui.dp(4), 0);
        c.addView(body);
        c.setOnClickListener(v -> {
            if (!st.working) box.toggle();
        });
        return c;
    }

    /** The ticked texts among the first {@code limit}. */
    private List<Cleaner.Found> ticked(int limit) {
        List<Cleaner.Found> l = new ArrayList<>();
        for (Cleaner.Found f : st.found.subList(0, Math.min(limit, st.found.size()))) if (!st.unticked.contains(f.msg.id)) l.add(f);
        return l;
    }

    private void updateButton() {
        if (goButton == null || st.found == null) return;
        int n = ticked(st.found.size()).size();
        goButton.setText(st.working ? getString(R.string.removing) : getResources().getQuantityString(R.plurals.remove_n, n, n));
        Ui.setBusy(goButton, st.working || n == 0 || !new SmsStore(this).canWrite());
    }

    /** Asks before removing, and says so when some of the texts were never on the screen. */
    private void confirm() {
        if (st.working || st.found == null) return;
        final List<Cleaner.Found> all = ticked(st.found.size()), seen = ticked(st.shown);
        if (all.isEmpty()) return;
        int hidden = all.size() - seen.size();
        AlertDialog.Builder b = new AlertDialog.Builder(this, ui.dialogTheme())
                .setTitle(getResources().getQuantityString(R.plurals.remove_n_ask, all.size(), all.size()))
                .setMessage(getString(R.string.remove_ask_text, new Prefs(this).retention())
                        + (hidden > 0 ? "\n\n" + getResources().getQuantityString(R.plurals.remove_unseen, hidden, hidden) : ""))
                .setPositiveButton(R.string.remove, (d, w) -> remove(all))
                .setNegativeButton(R.string.cancel, null);
        if (hidden > 0 && !seen.isEmpty()) b.setNeutralButton(R.string.remove_seen, (d, w) -> remove(seen));
        b.show();
    }

    private void remove(final List<Cleaner.Found> list) {
        if (st.working) return;
        final State s = st;
        final Context app = getApplicationContext(), t = Lang.wrap(app);
        s.working = true;
        rebuild();
        new Thread(() -> {
            String msg;
            List<Cleaner.Found> again;
            try {
                Cleaner.Result r = Cleaner.remove(app, list);
                msg = t.getResources().getQuantityString(R.plurals.log_cleaned, r.removed, r.removed)
                        + (r.removed > 0 ? "\n" + t.getString(R.string.clean_undo) : "")
                        + (r.denied > 0 ? "\n" + t.getResources().getQuantityString(R.plurals.log_refused, r.denied, r.denied) : "");
                s.scan=Cleaner.scan(app,LIMIT);
                again=s.scan.ads;
            } catch (RuntimeException e) {
                msg = t.getString(R.string.went_wrong);
                again = s.found;
            }
            final String m = msg;
            final List<Cleaner.Found> f = again;
            MAIN.post(() -> {
                s.working = false;      // what the user unticked stays unticked
                s.found = f;
                s.result = m;
                s.shown = PAGE;
                s.changed();
            });
        }, "hush-clean").start();
    }
}
