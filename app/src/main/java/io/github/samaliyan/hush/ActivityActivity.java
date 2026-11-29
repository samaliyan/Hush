package io.github.samaliyan.hush;

import android.app.AlertDialog;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** What Hush did with each incoming text and each cleaning pass (newest first). */
public final class ActivityActivity extends Screen {
    @Override String title() {
        return "Activity";
    }

    @Override protected void onResume() {
        super.onResume();
        rebuild();
    }

    @Override void build() {
        List<Vault.Event> events = Vault.get(this).events();
        TextView intro = ui.text("Every text Hush checked, and what it did. Kept on this phone only (last "
                + Vault.ACTIVITY_MAX + " entries). If an advertising text was missed, a screenshot of this page shows why.",
                14, ui.sub, Ui.REGULAR);
        intro.setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(4));
        content.addView(intro);

        if (events.isEmpty()) {
            LinearLayout c = ui.card();
            c.addView(ui.text("Nothing yet. New texts show up here as they arrive.", 16, ui.text, Ui.REGULAR));
            content.addView(c, ui.matchWrap(10));
            return;
        }
        for (Vault.Event e : events) {
            LinearLayout c = ui.card();
            c.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
            if (e.problem) c.setBackground(ui.round(ui.warnSoft, 18));
            TextView t = ui.text(e.title, 15, ui.text, Ui.MEDIUM);
            t.setTextDirection(android.view.View.TEXT_DIRECTION_LTR);
            c.addView(t);
            c.addView(ui.text(when(e.time), 12, ui.sub, Ui.REGULAR));
            if (!e.detail.isEmpty()) {
                TextView d = ui.messageText(e.detail, 14, ui.text, 6);
                d.setPadding(0, ui.dp(6), 0, 0);
                c.addView(d);
            }
            content.addView(c, ui.matchWrap(8));
        }
        TextView clear = ui.softButton("Clear the list", v -> new AlertDialog.Builder(this, ui.dialogTheme())
                .setTitle("Clear the activity list?")
                .setPositiveButton("Clear", (d, w) -> {
                    Vault.get(this).clearEvents();
                    rebuild();
                })
                .setNegativeButton("Cancel", null)
                .show());
        content.addView(clear, ui.matchWrap(18));
    }
}
