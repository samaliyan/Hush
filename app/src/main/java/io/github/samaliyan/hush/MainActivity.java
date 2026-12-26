package io.github.samaliyan.hush;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Main screen: status, setup steps, the message tools and settings. */
public final class MainActivity extends Screen {
    private static final int REQ_SMS = 1, REQ_CONTACTS = 2, REQ_NOTICES = 3;
    private static final long UPDATE_CHECK_EVERY = 3600_000L;
    private Updater updater;
    private final android.os.Handler timer = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable refreshPause = this::rebuild;

    @Override protected void onPause() {
        timer.removeCallbacks(refreshPause);
        super.onPause();
    }

    @Override String title() {
        return null;
    }

    @Override protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        SweepJob.schedule(this);
    }

    @Override protected void onResume() {
        super.onResume();
        rebuild();
        // anything left over is removed whenever the app is opened
        new Thread(() -> {
            int oldCount = Vault.get(this).waiting();
            Cleaner.Result r = Cleaner.autoPass(getApplicationContext(), R.string.by_opening);
            Notices.checkHealth(getApplicationContext());
            if (r.removed > 0 || Vault.get(this).waiting() != oldCount) onUi(this::rebuild);
        }, "hush-open").start();
        Prefs p = new Prefs(this);
        if (updater != null && System.currentTimeMillis() - p.lastUpdateCheck() > UPDATE_CHECK_EVERY) updater.check(true);
    }

    @Override protected void onDestroy() {
        timer.removeCallbacks(refreshPause);
        if (updater != null) updater.destroy();
        super.onDestroy();
    }

    @Override void build() {
        if (updater == null) updater = new Updater(this, ui);
        Prefs prefs = new Prefs(this);
        SmsStore store = new SmsStore(this);
        boolean read = store.canRead(), write = store.canWrite(), notif = NotifListener.connected() || listenerEnabled();
        timer.removeCallbacks(refreshPause);
        long left = prefs.pauseUntil() - System.currentTimeMillis();
        if (left > 0) timer.postDelayed(refreshPause, left + 100);
        boolean contacts = store.canReadContacts();
        String appName = store.defaultSmsAppName();

        // ---- header
        TextView name = ui.text("Hush", 30, ui.text, Ui.MEDIUM);
        name.setPaddingRelative(ui.dp(6), ui.dp(18), 0, 0);
        Ui.heading(name);
        content.addView(name);
        TextView tag = ui.text(getString(R.string.tagline, appName), 15, ui.sub, Ui.REGULAR);
        tag.setPaddingRelative(ui.dp(6), ui.dp(4), 0, ui.dp(4));
        content.addView(tag);

        // ---- status
        LinearLayout status = ui.card();
        String state, detail;
        int fg, bg;
        if (prefs.trial()) {
            state = getString(R.string.trial);
            detail = getString(prefs.collecting()?R.string.trial_live:R.string.trial_done);
            fg = ui.warn;
            bg = ui.warnSoft;
        } else if (!read || !write) {
            state = getString(R.string.state_setup);
            detail = getString(R.string.state_setup_detail);
            fg = ui.warn;
            bg = ui.warnSoft;
        } else if (!prefs.enabled()) {
            state = getString(R.string.state_paused);
            detail = left > 0 ? getString(R.string.resume_at, date("d MMM HH:mm", prefs.pauseUntil()))
                    : getString(R.string.state_paused_detail);
            fg = ui.sub;
            bg = ui.line;
        } else {
            state = getString(R.string.state_active);
            detail = getString(R.string.state_active_detail);
            fg = ui.good;
            bg = ui.goodSoft;
        }
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        android.view.View statusChip = ui.chip(state, fg, bg);
        if (prefs.trial()) statusChip.setOnClickListener(v -> startActivity(new Intent(this, TrialActivity.class)));
        top.addView(statusChip);
        status.addView(top);
        TextView d = ui.text(detail, 15, ui.text, Ui.REGULAR);
        d.setPadding(0, ui.dp(10), 0, 0);
        status.addView(d);

        Vault vault = Vault.get(this);
        LinearLayout stats = new LinearLayout(this);
        stats.setPadding(0, ui.dp(16), 0, 0);
        stats.addView(stat(getString(R.string.stat_today), vault.sum("removed",1)), weight());
        stats.addView(stat(getString(R.string.stat_week), vault.sum("removed",7)), weight());
        stats.addView(stat(getString(R.string.stat_total), vault.countSince(0)), weight());
        status.addView(stats);
        String summary=(Lang.persian(this)?"۳۰ روز  ":"30 days  ")+vault.sum("removed",30)+"   ·   "+
                (Lang.persian(this)?"در صف  ":"Pending  ")+vault.delayCount()+"   ·   "+(Lang.persian(this)?"بررسی  ":"Review  ")+vault.waiting();
        status.addView(ui.text(summary,13,ui.sub,Ui.REGULAR),ui.matchWrap(8));
        long checked=prefs.p.getLong("last_check",0);
        if(checked>0)status.addView(ui.text((Lang.persian(this)?"بررسی موفق  ":"Last successful check  ")+when(checked),12,ui.sub,Ui.REGULAR));
        content.addView(status, ui.matchWrap(14));

        // ---- warning when removing was refused
        if (prefs.lastDenied() > 0 && read) {
            LinearLayout w = ui.card();
            w.setBackground(ui.round(ui.warnSoft, 18));
            String msg = getString(write ? R.string.refused_text : R.string.missing_text);
            w.addView(ui.text(msg, 14, ui.text, Ui.REGULAR));
            content.addView(w, ui.matchWrap(12));
        }

        // ---- setup
        content.addView(ui.section(getString(R.string.sec_setup)));
        LinearLayout setup = ui.card();
        setup.setPadding(ui.dp(14), ui.dp(4), ui.dp(14), ui.dp(4));
        setup.addView(step(getString(R.string.step_sms), getString(R.string.step_sms_detail), read, NEEDED, false, v -> askSms()));
        setup.addView(ui.divider());
        setup.addView(step(getString(R.string.step_contacts), getString(R.string.step_contacts_detail), contacts, NEEDED, false,
                v -> askContacts()));
        setup.addView(ui.divider());
        setup.addView(step(getString(R.string.step_write), getString(R.string.step_write_detail), write, NEEDED, true,
                v -> startActivity(new Intent(this, SetupActivity.class))));
        setup.addView(ui.divider());
        if (Build.VERSION.SDK_INT >= 30) {
            // Android takes the permissions of an app that is not opened for months: Hush would stop without a word
            setup.addView(step(getString(R.string.step_pause), getString(R.string.step_pause_detail),
                    getPackageManager().isAutoRevokeWhitelisted(), RECOMMENDED, true, v -> explainPause()));
            setup.addView(ui.divider());
        }
        if (Build.VERSION.SDK_INT >= 33) {
            setup.addView(step(getString(R.string.step_notices), getString(R.string.step_notices_detail), Notices.allowed(this), RECOMMENDED, false,
                    v -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTICES)));
            setup.addView(ui.divider());
        }
        setup.addView(step(getString(R.string.step_hide), getString(R.string.step_hide_detail), notif, OPTIONAL, true,
                v -> askListener(notif)));
        content.addView(setup);

        // ---- messages
        content.addView(ui.section(getString(R.string.sec_messages)));
        LinearLayout msgs = ui.card();
        msgs.setPadding(ui.dp(14), ui.dp(4), ui.dp(14), ui.dp(4));
        msgs.addView(ui.row(getString(R.string.clean_title), getString(R.string.clean_row), null,
                v -> startActivity(new Intent(this, CleanActivity.class))));
        msgs.addView(ui.divider());
        msgs.addView(ui.row(getString(R.string.removed_title), getString(R.string.removed_row, prefs.retention()), null,
                v -> startActivity(new Intent(this, RemovedActivity.class))));
        msgs.addView(ui.divider());
        msgs.addView(ui.row(getString(R.string.rules_title), getString(R.string.rules_row), null,
                v -> startActivity(new Intent(this, RulesActivity.class))));
        msgs.addView(ui.divider());
        msgs.addView(ui.row(getString(R.string.activity_title), getString(R.string.activity_row), null,
                v -> startActivity(new Intent(this, ActivityActivity.class))));
        msgs.addView(ui.divider());
        msgs.addView(ui.row(getString(R.string.lab), getString(R.string.lab_hint), null,
                v -> startActivity(new Intent(this, RulesActivity.class).putExtra("lab", true))));
        msgs.addView(ui.divider());
        msgs.addView(ui.row(getString(R.string.quarantine), getString(R.string.waiting_count, vault.waiting()), null,
                v -> startActivity(new Intent(this, ReviewActivity.class))));
        msgs.addView(ui.divider());
        msgs.addView(ui.row(getString(R.string.personal), getString(R.string.personal_hint), null,
                v -> startActivity(new Intent(this, PersonalActivity.class))));
        msgs.addView(ui.divider());
        msgs.addView(ui.row(getString(R.string.insights), getString(R.string.insights_hint), null,
                v -> startActivity(new Intent(this, InsightsActivity.class))));
        msgs.addView(ui.divider());
        msgs.addView(ui.row(getString(R.string.trial),getString(prefs.trial()?R.string.trial_results:R.string.trial_hint),null,
                v -> startActivity(new Intent(this,TrialActivity.class))));
        msgs.addView(ui.row(Lang.persian(this)?"کنترل پیشرفته":"Advanced controls",
                Lang.persian(this)?"قوانین، تأخیر، فرستنده‌ها و سلامت برنامه":"Rules, delay, senders and health",null,
                v->startActivity(new Intent(this,ControlActivity.class))));
        content.addView(msgs);

        // ---- settings
        content.addView(ui.section(getString(R.string.sec_settings)));
        LinearLayout set = ui.card();
        set.setPadding(ui.dp(14), ui.dp(4), ui.dp(14), ui.dp(4));
        set.addView(ui.switchRow(getString(R.string.set_remove), null, prefs.enabled(), (s, on) -> {
            // what arrived while it was off stays; "Clean up" finds it
            if (on) fromNow();
            prefs.setEnabled(on);
            rebuild();
        }));
        set.addView(ui.divider());
        set.addView(ui.switchRow(getString(R.string.set_lines),
                getString(R.string.set_lines_detail),
                prefs.adLines(), (s, on) -> {
                    if (on) fromNow();
                    prefs.setAdLines(on);
                }));
        set.addView(ui.divider());
        set.addView(ui.switchRow(getString(R.string.set_smart),
                getString(R.string.set_smart_detail),
                prefs.smart(), (s, on) -> {
                    if (on) fromNow();
                    prefs.setSmart(on);
                }));
        set.addView(ui.divider());
        set.addView(ui.switchRow(getString(R.string.set_sound),
                getString(R.string.set_sound_detail, appName),
                prefs.soundForReal(), (s, on) -> {
                    prefs.setSoundForReal(on);
                    if (on) explainSound(appName);
                }));
        set.addView(ui.divider());
        set.addView(ui.row(getString(R.string.pause_timer), left > 0
                ? getString(R.string.resume_at, date("d MMM HH:mm", prefs.pauseUntil())) : getString(R.string.pause_hint),
                null, v -> choosePause(prefs)));
        set.addView(ui.divider());
        set.addView(ui.row(getString(R.string.sensitivity), Lang.level(this, prefs.sensitivity()), null,
                v -> chooseSensitivity(prefs)));
        set.addView(ui.divider());
        set.addView(ui.row(getString(R.string.keep_period), getString(R.string.days_value, prefs.retention()),
                null, v -> chooseRetention(prefs)));
        set.addView(ui.divider());
        set.addView(ui.row(getString(R.string.sim_settings), prefs.protectedSims().isEmpty()
                ? getString(R.string.sim_all) : getString(R.string.sim_count, prefs.protectedSims().size()),
                null, v -> chooseSims(prefs)));
        set.addView(ui.divider());
        set.addView(ui.row(getString(R.string.set_language), null, getString(prefs.lang().equals("fa") ? R.string.lang_fa
                : prefs.lang().equals("en") ? R.string.lang_en : R.string.lang_phone), v -> chooseLanguage()));
        content.addView(set);

        // ---- about
        content.addView(ui.section(getString(R.string.sec_about)));
        LinearLayout about = ui.card();
        about.setPadding(ui.dp(14), ui.dp(4), ui.dp(14), ui.dp(4));
        about.addView(ui.row(getString(R.string.check_updates), null, getString(R.string.version, updater.versionName()), v -> updater.check(false)));
        about.addView(ui.divider());
        about.addView(ui.row(getString(R.string.project_page), "github.com/" + Updater.REPO, null,
                v -> open(Uri.parse(Updater.REPO_URL))));
        content.addView(about);
    }

    // ------------------------------------------------------------------ pieces

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
    }

    private LinearLayout stat(String label, long n) {
        LinearLayout l = ui.column();
        l.addView(ui.text(String.format(getResources().getConfiguration().getLocales().get(0), "%d", n), 22, ui.text, Ui.MEDIUM));
        TextView t = ui.text(label, 13, ui.sub, Ui.REGULAR);
        t.setPadding(0, ui.dp(2), 0, 0);
        l.addView(t);
        return l;
    }

    private static final int NEEDED = 0, RECOMMENDED = 1, OPTIONAL = 2;

    /** A setup step; a finished one is no longer tappable, except where it can be changed back. */
    private LinearLayout step(String title, String detail, boolean done, int kind, boolean tapWhenDone,
                              android.view.View.OnClickListener click) {
        boolean tappable = !done || tapWhenDone;
        LinearLayout r = ui.row(title, detail, null, tappable ? click : null);
        TextView chip = done ? ui.chip(getString(R.string.chip_done), ui.good, ui.goodSoft)
                : kind == NEEDED ? ui.chip(getString(R.string.chip_needed), ui.warn, ui.warnSoft)
                : ui.chip(getString(kind == RECOMMENDED ? R.string.chip_recommended : R.string.chip_optional), ui.sub, ui.line);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(ui.dp(10));
        r.addView(chip, tappable ? r.getChildCount() - 1 : r.getChildCount(), lp);      // before the "›"
        return r;
    }

    /** Called before a rule is switched on: it applies to texts that arrive from now on. */
    private void fromNow() {
        SettingsLog.save(this,"Settings");
        Cleaner.startFromNow(getApplicationContext());
    }

    private void choosePause(Prefs prefs) {
        String[] times = {getString(R.string.hour_one), getString(R.string.hours_four), getString(R.string.hours_day)};
        new AlertDialog.Builder(this, ui.dialogTheme()).setTitle(R.string.pause_timer)
                .setItems(times, (dialog, index) -> {
                    int hours = new int[]{1, 4, 24}[index];
                    fromNow();
                    prefs.pauseUntil(System.currentTimeMillis() + hours * 3600_000L);
                    rebuild();
                })
                .setPositiveButton(R.string.resume_now, (d, w) -> {
                    fromNow();
                    prefs.setEnabled(true);
                    rebuild();
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private void chooseSensitivity(Prefs prefs) {
        String[] options = {getString(R.string.gentle_detail), getString(R.string.balanced_detail),
                getString(R.string.strict_detail)};
        new AlertDialog.Builder(this, ui.dialogTheme()).setTitle(R.string.sensitivity)
                .setSingleChoiceItems(options, prefs.sensitivity(), (dialog, index) -> {
                    if (index != prefs.sensitivity()) {
                        fromNow();
                        prefs.sensitivity(index);
                        rebuild();
                    }
                    dialog.dismiss();
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private void chooseRetention(Prefs prefs) {
        int[] days = {7, 14, 30, 60, 90};
        String[] options = new String[days.length];
        int current = 0;
        for (int i = 0; i < days.length; i++) {
            options[i] = getString(R.string.days_value, days[i]);
            if (days[i] == prefs.retention()) current = i;
        }
        new AlertDialog.Builder(this, ui.dialogTheme()).setTitle(R.string.keep_period)
                .setSingleChoiceItems(options, current, (dialog, index) -> {
                    dialog.dismiss();
                    int value = days[index];
                    if (value == prefs.retention()) return;
                    if (value > prefs.retention()) {
                        prefs.setRetention(value);
                        rebuild();
                        return;
                    }
                    new AlertDialog.Builder(this, ui.dialogTheme()).setTitle(R.string.keep_period)
                            .setMessage(getString(R.string.shorten_warning, value))
                            .setPositiveButton(R.string.apply_choice, (d, w) -> {
                                prefs.setRetention(value);
                                android.content.Context app = getApplicationContext();
                                new Thread(() -> {
                                    Cleaner.maintenance(app);
                                    onUi(this::rebuild);
                                }, "hush-expire").start();
                            }).setNegativeButton(R.string.cancel, null).show();
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private void chooseSims(Prefs prefs) {
        android.content.Context app = getApplicationContext();
        new Thread(() -> {
            java.util.Set<Integer> ids = new SmsStore(app).subscriptions();
            ids.addAll(prefs.protectedSims());
            ids.add(-1);
            onUi(() -> simDialog(prefs, new java.util.ArrayList<>(ids)));
        }, "hush-sims").start();
    }

    private void simDialog(Prefs prefs, java.util.List<Integer> ids) {
        java.util.Set<Integer> excluded = prefs.protectedSims();
        boolean[] checked = new boolean[ids.size()];
        String[] labels = new String[ids.size()];
        for (int i = 0; i < ids.size(); i++) {
            labels[i] = Lang.sim(this, ids.get(i));
            checked[i] = excluded.contains(ids.get(i));
        }
        new AlertDialog.Builder(this, ui.dialogTheme()).setTitle(R.string.sim_select)
                .setMultiChoiceItems(labels, checked, (dialog, i, selected) -> {
                    if (selected) excluded.add(ids.get(i));
                    else excluded.remove(ids.get(i));
                }).setPositiveButton(R.string.apply_choice, (dialog, which) -> {
                    if (!excluded.equals(prefs.protectedSims())) {
                        fromNow();
                        prefs.protectSims(excluded);
                        rebuild();
                    }
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private void chooseLanguage() {
        final String[] codes = {"", "fa", "en"};
        String now = new Prefs(this).lang();
        int at = now.equals("fa") ? 1 : now.equals("en") ? 2 : 0;
        new AlertDialog.Builder(this, ui.dialogTheme())
                .setTitle(R.string.set_language)
                .setSingleChoiceItems(new String[]{getString(R.string.lang_phone), getString(R.string.lang_fa), getString(R.string.lang_en)}, at, (d, i) -> {
                    new Prefs(this).setLang(codes[i]);
                    d.dismiss();
                    recreate();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void explainPause() {
        new AlertDialog.Builder(this, ui.dialogTheme())
                .setTitle(R.string.step_pause)
                .setMessage(R.string.pause_text)
                .setPositiveButton(R.string.open_settings, (d, w) -> open(appInfo()))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private Intent appInfo() {
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null));
    }

    /** Android 13+ blocks this access for apps that do not come from a store, until the user allows it once. */
    private void askListener(boolean given) {
        if (given || Build.VERSION.SDK_INT < 33) {
            openListenerSettings();
            return;
        }
        new AlertDialog.Builder(this, ui.dialogTheme())
                .setTitle(R.string.step_hide)
                .setMessage(getString(R.string.listener_text) + "\n\n" + getString(R.string.restricted_text))
                .setPositiveButton(R.string.open_access, (d, w) -> openListenerSettings())
                .setNeutralButton(R.string.app_info, (d, w) -> open(appInfo()))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void explainSound(String appName) {
        new AlertDialog.Builder(this, ui.dialogTheme())
                .setTitle(getString(R.string.sound_title, appName))
                .setMessage(getString(R.string.sound_text, appName))
                .setPositiveButton(getString(R.string.open_its_settings), (dlg, w) -> openAppNotificationSettings(new SmsStore(this).defaultSmsApp()))
                .setNegativeButton(getString(R.string.later), null)
                .show();
    }

    // ------------------------------------------------------------------ actions

    private void askSms() {
        requestPermissions(new String[]{Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS}, REQ_SMS);
    }

    private void askContacts() {
        requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, REQ_CONTACTS);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        boolean all = res.length > 0;
        for (int r : res) all &= r == PackageManager.PERMISSION_GRANTED;
        if (!all && perms.length > 0 && !shouldShowRequestPermissionRationale(perms[0])) {
            // Android does not ask again after "Don't allow" twice: send the user to the app's settings
            new AlertDialog.Builder(this, ui.dialogTheme())
                    .setTitle(code == REQ_SMS ? R.string.sms_off : code == REQ_CONTACTS ? R.string.contacts_off : R.string.notices_off)
                    .setMessage(getString(R.string.no_more_asking) + (Build.VERSION.SDK_INT >= 33 && code == REQ_SMS
                            ? "\n\n" + getString(R.string.restricted_text) : ""))
                    .setPositiveButton(R.string.open_settings, (d, w) -> open(appInfo()))
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show();
        }
        if (all && code == REQ_SMS) {
            SweepJob.schedule(this);
            // friends' texts are only safe when Hush can see who is a contact, so that is asked right away
            if (!new SmsStore(this).canReadContacts()) askContacts();
        }
        rebuild();
    }

    private boolean listenerEnabled() {
        ComponentName me = new ComponentName(this, NotifListener.class);
        if (Build.VERSION.SDK_INT >= 27) {
            android.app.NotificationManager nm = getSystemService(android.app.NotificationManager.class);
            return nm != null && nm.isNotificationListenerAccessGranted(me);
        }
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(me.flattenToString());
    }

    private void openListenerSettings() {
        Intent i;
        if (Build.VERSION.SDK_INT >= 30) {
            i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                            new ComponentName(this, NotifListener.class).flattenToString());
            if (i.resolveActivity(getPackageManager()) != null) {
                open(i);
                return;
            }
        }
        open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
    }

    private void openAppNotificationSettings(String pkg) {
        if (pkg == null) {
            open(new Intent(Settings.ACTION_SETTINGS));
            return;
        }
        open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg));
    }

    private void open(Uri u) {
        open(new Intent(Intent.ACTION_VIEW, u));
    }

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (Exception e) {
            android.widget.Toast.makeText(this, getString(R.string.cannot_open), android.widget.Toast.LENGTH_LONG).show();
        }
    }
}
