package io.github.samaliyan.hush;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** How to give Hush the permission to remove texts (one command from a computer). Checks it live. */
public final class SetupActivity extends Screen {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean lastState;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            boolean now = new SmsStore(SetupActivity.this).canWrite();
            if (now != lastState) {
                lastState = now;
                if (now) {
                    new Prefs(SetupActivity.this).setLastDenied(0);
                    final android.content.Context app = getApplicationContext();
                    // texts that are already here stay, until the user looks through them in "Clean up"
                    if (new Prefs(app).activeSince() == 0) new Thread(() -> Cleaner.startFromNow(app), "hush-from-now").start();
                    SweepJob.schedule(SetupActivity.this);
                }
                rebuild();
            }
            handler.postDelayed(this, 1500);
        }
    };

    @Override String title() {
        return getString(R.string.step_write);
    }

    @Override protected void onResume() {
        super.onResume();
        lastState = new SmsStore(this).canWrite();
        rebuild();
        handler.postDelayed(poll, 1500);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(poll);
        super.onPause();
    }

    @Override void build() {
        SmsStore store = new SmsStore(this);
        boolean done = store.canWrite();
        String cmd = SmsStore.adbCommand(this);

        LinearLayout status = ui.card();
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(done ? ui.chip(getString(R.string.chip_done), ui.good, ui.goodSoft) : ui.chip(getString(R.string.not_given), ui.warn, ui.warnSoft));
        status.addView(top);
        TextView s = ui.text(done
                ? getString(R.string.write_done)
                : getString(R.string.write_why, store.defaultSmsAppName()), 15, ui.text, Ui.REGULAR);
        s.setPadding(0, ui.dp(10), 0, 0);
        status.addView(s);
        content.addView(status, ui.matchWrap(8));

        String maker = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(java.util.Locale.ROOT);
        boolean samsung = maker.contains("samsung");
        boolean xiaomi = maker.contains("xiaomi") || maker.contains("redmi") || maker.contains("poco");
        content.addView(ui.section(getString(R.string.on_phone)));
        LinearLayout phone = ui.card();
        phone.addView(numbered(1, getString(samsung ? R.string.dev_samsung : xiaomi ? R.string.dev_xiaomi : R.string.dev_other)));
        phone.addView(numbered(2, getString(xiaomi ? R.string.usb_xiaomi : R.string.usb_other)));
        content.addView(phone);

        content.addView(ui.section(getString(R.string.on_computer)));
        LinearLayout pc = ui.card();
        pc.addView(numbered(3, getString(R.string.pc_download)));
        pc.addView(numbered(4, getString(R.string.pc_connect)));
        pc.addView(numbered(5, getString(R.string.pc_run)));
        pc.addView(code(cmd), ui.matchWrap(10));
        TextView note = ui.text(getString(R.string.pc_windows), 13, ui.sub, Ui.REGULAR);
        note.setPadding(0, ui.dp(8), 0, 0);
        pc.addView(note);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setPadding(0, ui.dp(12), 0, 0);
        TextView share = ui.softButton(getString(R.string.send_to_pc), v -> {
            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, cmd);
            try {
                startActivity(Intent.createChooser(i, getString(R.string.send_to_pc)));
            } catch (Exception ignored) {
                // no app to share with
            }
        });
        buttons.addView(copyButton(cmd), new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp2.setMarginStart(ui.dp(10));
        buttons.addView(share, lp2);
        pc.addView(buttons);
        pc.addView(numbered(6, getString(R.string.pc_back)));
        content.addView(pc);

        if (Build.VERSION.SDK_INT >= 30) {
            // Wireless debugging lets the phone's own terminal give the command
            content.addView(ui.section(getString(R.string.no_computer)));
            LinearLayout np = ui.card();
            np.addView(ui.text(getString(R.string.np_intro), 14, ui.sub, Ui.REGULAR));
            np.addView(numbered(1, getString(R.string.np_termux)));
            np.addView(code("pkg install android-tools"), ui.matchWrap(4));
            np.addView(numbered(2, getString(R.string.np_wireless)));
            np.addView(code("adb pair localhost:PORT CODE"), ui.matchWrap(4));
            np.addView(numbered(3, getString(R.string.np_connect)));
            np.addView(code("adb connect localhost:PORT"), ui.matchWrap(4));
            np.addView(numbered(4, getString(R.string.np_run)));
            np.addView(code(cmd), ui.matchWrap(4));
            np.addView(copyButton(cmd), ui.matchWrap(10));
            content.addView(np);
        }

        if (xiaomi || maker.contains("huawei") || maker.contains("honor") || maker.contains("oppo") || maker.contains("realme")
                || maker.contains("vivo") || maker.contains("oneplus") || maker.contains("tecno") || maker.contains("infinix")) {
            content.addView(ui.section(getString(R.string.keep_running)));
            LinearLayout k = ui.card();
            k.addView(ui.text(getString(R.string.keep_running_text), 15, ui.text, Ui.REGULAR));
            content.addView(k);
        }
    }

    /** A command: always left to right, can be selected. */
    private TextView code(String s) {
        TextView t = ui.text(s, 14, ui.text, Ui.MONO);
        t.setTextIsSelectable(true);
        t.setTextDirection(android.view.View.TEXT_DIRECTION_LTR);
        t.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        t.setBackground(ui.round(ui.bg, 12));
        return t;
    }

    private TextView copyButton(String cmd) {
        return ui.softButton(getString(R.string.copy), v -> {
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("adb command", cmd));
            Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
        });
    }

    private LinearLayout numbered(int n, String s) {
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, ui.dp(8), 0, ui.dp(8));
        TextView num = ui.text(String.format(getResources().getConfiguration().getLocales().get(0), "%d", n), 14, ui.accent, Ui.MEDIUM);
        num.setGravity(Gravity.CENTER);
        num.setBackground(ui.round(ui.accentSoft, 14));
        r.addView(num, new LinearLayout.LayoutParams(ui.dp(28), ui.dp(28)));
        TextView t = ui.text(s, 15, ui.text, Ui.REGULAR);
        t.setPaddingRelative(ui.dp(12), ui.dp(3), 0, 0);
        r.addView(t, new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return r;
    }
}
