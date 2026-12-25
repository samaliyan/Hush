package io.github.samaliyan.hush;

import android.app.AlertDialog;
import android.content.Intent;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Independent controls for scoring and the local sender/template feedback model. */
public final class PersonalActivity extends Screen {
    @Override String title() { return getString(R.string.personal); }

    @Override void build() {
        Prefs p = new Prefs(this);
        Vault vault = Vault.get(this);
        LinearLayout scores = ui.card();
        scores.addView(ui.text(getString(R.string.score_guide), 14, ui.sub, Ui.REGULAR));
        scores.addView(ui.row(getString(R.string.thresholds), getString(R.string.bands,
                p.reviewAt(), p.removeAt()), null, v -> edit(p)));
        scores.addView(ui.divider());
        scores.addView(ui.row(getString(R.string.rules_title), getString(R.string.custom_guide), null,
                v -> startActivity(new Intent(this, RulesActivity.class))));
        content.addView(scores, ui.matchWrap(12));
        LinearLayout learning = ui.card();
        learning.addView(ui.switchRow(getString(R.string.learn_local), getString(R.string.learn_guide),
                p.learning(), (button, on) -> {
                    Cleaner.startFromNow(getApplicationContext());
                    p.learning(on);
                }));
        learning.addView(ui.text(getString(R.string.pattern_count, vault.learned()), 14, ui.sub, Ui.REGULAR));
        learning.addView(ui.softButton(getString(R.string.reset_learning), v ->
                new AlertDialog.Builder(this, ui.dialogTheme()).setTitle(R.string.reset_learning)
                        .setMessage(R.string.forget_hint).setPositiveButton(R.string.clear, (d, w) -> {
                            Cleaner.startFromNow(getApplicationContext());
                            vault.forget();
                            rebuild();
                        }).setNegativeButton(R.string.cancel, null).show()), ui.matchWrap(12));
        learning.addView(ui.row(getString(R.string.manage_learning),null,null,
                v -> startActivity(new Intent(this,LearningActivity.class))));
        content.addView(learning, ui.matchWrap(14));
        content.addView(ui.switchRow(getString(R.string.review_alert),getString(R.string.alert_guide),p.reviewAlert(),(b,on)->{
            p.reviewAlert(on);
            if(on && android.os.Build.VERSION.SDK_INT>=33 && !Notices.allowed(this))
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},30);
        }));
        content.addView(ui.button(getString(R.string.lab),
                v -> startActivity(new Intent(this, RulesActivity.class).putExtra("lab", true))), ui.matchWrap(16));
    }

    private void edit(Prefs prefs) {
        LinearLayout box = ui.column();
        box.setPadding(ui.dp(24), ui.dp(14), ui.dp(24), ui.dp(10));
        TextView values = ui.text("", 15, ui.text, Ui.MEDIUM);
        SeekBar lower = new SeekBar(this), upper = new SeekBar(this);
        lower.setContentDescription(getString(R.string.review_label));
        upper.setContentDescription(getString(R.string.remove));
        lower.setMin(1);
        lower.setMax(99);
        upper.setMin(2);
        upper.setMax(100);
        lower.setProgress(prefs.reviewAt());
        upper.setProgress(prefs.removeAt());
        Runnable display = () -> values.setText(getString(R.string.bands, lower.getProgress(), upper.getProgress()));
        SeekBar.OnSeekBarChangeListener changed = new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int n, boolean user) {
                if (lower.getProgress() >= upper.getProgress()) {
                    if (bar == lower) upper.setProgress(n + 1);
                    else lower.setProgress(n - 1);
                }
                display.run();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        };
        lower.setOnSeekBarChangeListener(changed);
        upper.setOnSeekBarChangeListener(changed);
        display.run();
        box.addView(values);
        box.addView(ui.text(getString(R.string.review_label), 14, ui.sub, Ui.REGULAR), ui.matchWrap(12));
        box.addView(lower);
        box.addView(ui.text(getString(R.string.remove), 14, ui.sub, Ui.REGULAR), ui.matchWrap(8));
        box.addView(upper);
        box.addView(ui.softButton(getString(R.string.default_scores), v -> {
            lower.setProgress(35);
            upper.setProgress(60);
        }), ui.matchWrap(6));
        new AlertDialog.Builder(this, ui.dialogTheme()).setTitle(R.string.thresholds).setView(box)
                .setPositiveButton(R.string.apply_choice, (d, w) -> {
                    if (lower.getProgress() != prefs.reviewAt() || upper.getProgress() != prefs.removeAt()) {
                        Cleaner.startFromNow(getApplicationContext());
                        prefs.thresholds(lower.getProgress(), upper.getProgress());
                        rebuild();
                    }
                }).setNegativeButton(R.string.cancel, null).show();
    }
}
