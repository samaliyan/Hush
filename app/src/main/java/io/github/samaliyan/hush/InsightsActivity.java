package io.github.samaliyan.hush;

import android.app.AlertDialog;
import android.widget.LinearLayout;
import android.widget.ProgressBar;

import java.util.Map;

/** Counts of actions by local calendar day. No SMS contents in the report. */
public final class InsightsActivity extends Screen {
    private int days = 7;

    @Override String title() { return getString(R.string.insights); }

    @Override protected void onCreate(android.os.Bundle state) {
        if (state != null) days = state.getInt("days", 7);
        super.onCreate(state);
    }

    @Override protected void onSaveInstanceState(android.os.Bundle state) {
        state.putInt("days", days);
        super.onSaveInstanceState(state);
    }

    private static int sum(int[] values) {
        int count = 0;
        if (values != null) for (int n : values) count += n;
        return count;
    }

    @Override void build() {
        Vault vault = Vault.get(this);
        Map<String,int[]> data = vault.report(days);
        int[] periods = {7, 30, 90};
        String[] options = new String[periods.length];
        for (int i = 0; i < options.length; i++) options[i] = getString(R.string.days_value, periods[i]);
        content.addView(ui.row(getString(R.string.period), getString(R.string.days_value, days), null,
                v -> new AlertDialog.Builder(this, ui.dialogTheme()).setTitle(R.string.period)
                        .setItems(options, (d, index) -> {
                            days = periods[index];
                            rebuild();
                        }).show()));
        LinearLayout card = ui.card();
        String[] kinds = {"received", "queued", "saved", "confirmed", "removed", "restored"};
        int[] labels = {R.string.received_count, R.string.queued_count, R.string.kept_count,
                R.string.confirmed_count, R.string.removed_count, R.string.restored_count};
        for (int i = 0; i < kinds.length; i++) {
            card.addView(ui.text(getString(labels[i], sum(data.get(kinds[i]))), 16, ui.text, Ui.MEDIUM), ui.matchWrap(6));
        }
        card.addView(ui.text(getString(R.string.count_note), 13, ui.sub, Ui.REGULAR), ui.matchWrap(12));
        content.addView(card);
        content.addView(ui.section(getString(R.string.daily_title)));
        int[] removed = data.get("removed");
        if (removed == null) {
            content.addView(ui.text(getString(R.string.no_removals), 14, ui.sub, Ui.REGULAR));
        } else {
            int max = 1;
            for (int n : removed) max = Math.max(max, n);
            LinearLayout chart = ui.card();
            java.time.LocalDate now = java.time.LocalDate.now();
            for (int i = days - 1; i >= 0; i--) {
                if (removed[i] == 0) continue;
                long day = now.minusDays(days - 1 - i).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
                chart.addView(ui.text(getString(R.string.day_count, date("d MMM", day), removed[i]),
                        14, ui.text, Ui.REGULAR), ui.matchWrap(8));
                ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
                bar.setMax(max);
                bar.setProgress(removed[i]);
                bar.setProgressTintList(android.content.res.ColorStateList.valueOf(ui.accent));
                chart.addView(bar);
            }
            content.addView(chart);
            content.addView(ui.section(getString(R.string.reason_stats)));
            for (Map.Entry<String,int[]> entry : data.entrySet()) {
                if (!entry.getKey().startsWith("reason.")) continue;
                content.addView(ui.text(getString(R.string.day_count, Lang.reason(this, entry.getKey().substring(7)),
                        sum(entry.getValue())), 15, ui.text, Ui.REGULAR), ui.matchWrap(8));
            }
        }
        content.addView(ui.softButton(getString(R.string.clear_stats), v ->
                new AlertDialog.Builder(this, ui.dialogTheme()).setTitle(R.string.clear_stats)
                        .setMessage(R.string.clear_stats_hint).setPositiveButton(R.string.clear, (d, w) -> {
                            vault.clearReport();
                            rebuild();
                        }).setNegativeButton(R.string.cancel, null).show()), ui.matchWrap(18));
    }
}
