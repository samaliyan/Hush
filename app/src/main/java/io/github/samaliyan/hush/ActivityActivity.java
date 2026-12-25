package io.github.samaliyan.hush;

import android.app.AlertDialog;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** What Hush did with each incoming text and each cleaning pass (newest first). */
public final class ActivityActivity extends Screen {
    private int filter;

    @Override protected void onCreate(android.os.Bundle state) {
        if (state != null) filter = state.getInt("filter");
        super.onCreate(state);
    }

    @Override protected void onSaveInstanceState(android.os.Bundle state) {
        state.putInt("filter", filter);
        super.onSaveInstanceState(state);
    }

    @Override String title() {
        return getString(R.string.activity_title);
    }

    @Override protected void onResume() {
        super.onResume();
        rebuild();
    }

    @Override void build() {
        List<Vault.Event> events = Vault.get(this).events();
        TextView intro = ui.text(getString(R.string.activity_intro, Vault.ACTIVITY_MAX),
                14, ui.sub, Ui.REGULAR);
        intro.setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(4));
        content.addView(intro);

        if (events.isEmpty()) {
            LinearLayout c = ui.card();
            c.addView(ui.text(getString(R.string.activity_none), 16, ui.text, Ui.REGULAR));
            content.addView(c, ui.matchWrap(10));
            return;
        }
        long cutoff = System.currentTimeMillis() - 86_400_000L;
        int all = events.size(), problems = 0;
        for (Vault.Event event : events) if (event.problem) problems++;
        String[] filters = {getString(R.string.events_all), getString(R.string.events_day),
                getString(R.string.events_problems), getString(R.string.events_week)};
        events.removeIf(event -> (filter == 1 && event.time < cutoff) || (filter == 2 && !event.problem)
                || (filter == 3 && event.time < cutoff - 6 * 86_400_000L));
        content.addView(ui.row(getString(R.string.events_filter), filters[filter], null,
                v -> new AlertDialog.Builder(this, ui.dialogTheme()).setTitle(R.string.events_filter)
                        .setSingleChoiceItems(filters, filter, (d, i) -> {
                            filter = i;
                            d.dismiss();
                            rebuild();
                        }).setNegativeButton(R.string.cancel, null).show()));
        content.addView(ui.text(getString(R.string.events_summary, events.size(), all, problems),
                14, ui.sub, Ui.REGULAR));
        if (events.isEmpty()) {
            content.addView(ui.text(getString(R.string.events_empty), 15, ui.text, Ui.REGULAR), ui.matchWrap(16));
            return;
        }
        for (Vault.Event e : events) {
            LinearLayout c = ui.card();
            c.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
            if (e.problem) c.setBackground(ui.round(ui.warnSoft, 18));
            TextView t = ui.messageText(e.title, 15, ui.text, 0);
            t.setTypeface(Ui.MEDIUM);
            c.addView(t);
            c.addView(ui.text(date("d MMM yyyy · HH:mm:ss", e.time), 12, ui.sub, Ui.REGULAR));
            if (!e.detail.isEmpty()) {
                TextView d = ui.messageText(e.detail, 14, ui.text, 6);
                d.setPadding(0, ui.dp(6), 0, 0);
                c.addView(d);
            }
            content.addView(c, ui.matchWrap(8));
        }
        TextView clear = ui.softButton(getString(R.string.clear_list), v -> new AlertDialog.Builder(this, ui.dialogTheme())
                .setTitle(R.string.clear_list_ask)
                .setPositiveButton(R.string.clear, (d, w) -> {
                    Vault.get(this).clearEvents();
                    rebuild();
                })
                .setNegativeButton(R.string.cancel, null)
                .show());
        content.addView(clear, ui.matchWrap(18));
    }
}
