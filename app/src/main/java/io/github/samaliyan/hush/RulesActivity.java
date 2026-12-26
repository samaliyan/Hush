package io.github.samaliyan.hush;

import android.text.InputType;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** The user's own lists, and a box to try a text against all rules. */
public final class RulesActivity extends Screen {
    private String testSender = "", testBody = "";

    @Override String title() {
        return getString(getIntent().getBooleanExtra("lab", false) ? R.string.lab : R.string.rules_title);
    }

    private interface Getter {
        List<String> get(Prefs p);
    }

    private interface Setter {
        void set(Prefs p, List<String> v);
    }

    @Override void build() {
        Prefs prefs = new Prefs(this);
        if (!getIntent().getBooleanExtra("lab", false)) {
            TextView intro = ui.text(getString(R.string.rules_intro), 14, ui.sub, Ui.REGULAR);
            intro.setPadding(ui.dp(6), ui.dp(4), ui.dp(6), 0);
            content.addView(intro);

            list(prefs, getString(R.string.block_senders), getString(R.string.block_senders_hint), true,
                    Prefs::blockNumbers, Prefs::setBlockNumbers);
            list(prefs, getString(R.string.block_words), getString(R.string.block_words_hint), false,
                    Prefs::blockWords, Prefs::setBlockWords);
            list(prefs, getString(R.string.allow_senders), getString(R.string.allow_senders_hint), true,
                    Prefs::allowNumbers, Prefs::setAllowNumbers);
            list(prefs, getString(R.string.allow_words), getString(R.string.allow_words_hint), false,
                    Prefs::allowWords, Prefs::setAllowWords);
            list(prefs, getString(R.string.review_words), getString(R.string.review_words_hint), false,
                    Prefs::reviewWords, Prefs::setReviewWords);

        }

        // ---- try a text
        content.addView(ui.section(getString(R.string.try_text)));
        LinearLayout t = ui.card();
        EditText sender = field(getString(R.string.try_sender), testSender, LINE);
        EditText body = field(getString(R.string.try_body), testBody, MULTI);
        body.setMinLines(2);
        t.addView(sender);
        t.addView(body, ui.matchWrap(8));
        TextView answer = ui.text("", 15, ui.text, Ui.MEDIUM);
        answer.setPadding(ui.dp(4), ui.dp(12), 0, 0);
        TextView score = ui.text("", 15, ui.accent, Ui.MEDIUM);
        TextView signals = ui.text("", 14, ui.sub, Ui.REGULAR);
        TextView compare = ui.text("", 14, ui.text, Ui.REGULAR);
        final Rules.Assessment[] current = new Rules.Assessment[1];
        Runnable check = () -> {
            testSender = sender.getText().toString();
            testBody = body.getText().toString();
            if (testSender.trim().isEmpty() && testBody.trim().isEmpty()) {
                current[0]=null;
                answer.setText("");
                score.setText("");
                signals.setText("");
                compare.setText("");
                return;
            }
            SmsStore.Contact contact = new SmsStore(this).contact(testSender);
            StringBuilder levels = new StringBuilder();
            for (int level = Rules.GENTLE; level <= Rules.STRICT; level++) {
                Rules.Assessment assessment = prefs.assess(prefs.rules(level), Vault.get(this), testSender, testBody,
                        contact == SmsStore.Contact.YES || contact == SmsStore.Contact.FAILED);
                Rules.Verdict v = assessment.verdict;
                boolean protectedContact = v.remove && Cleaner.contactProtects(contact, v, testSender);
                boolean remove = v.remove && !protectedContact;
                String verdict = getString(assessment.action == Rules.Action.REVIEW ? R.string.review_label : remove ? R.string.verdict_removed : R.string.verdict_kept);
                if (level == prefs.sensitivity()) {
                    current[0]=assessment;
                    score.setText(getString(R.string.points, assessment.score, assessment.adjustment));
                    answer.setTextColor(remove ? ui.danger : ui.good);
                    String reason = getString(protectedContact ? R.string.why_no_contacts : Lang.reason(v.reason));
                    answer.setText(getString(R.string.preview_verdict, verdict, reason));
                }
                if (levels.length() > 0) levels.append('\n');
                levels.append(getString(R.string.preview_level, Lang.level(this, level), verdict));
            }
            compare.setText(levels);
            String text = Rules.normalizeText(testBody);
            java.util.List<String> clues = new java.util.ArrayList<>();
            clues.add(getString(R.string.promo_count, Rules.promoWords(text)));
            if (Rules.isAdLine(Rules.normalizeNumber(testSender))) clues.add(getString(R.string.signal_bulk));
            if (Rules.unsubscribeSignal(testSender, testBody)) clues.add(getString(R.string.signal_unsub));
            if (Rules.hasLink(testBody)) clues.add(getString(R.string.signal_link));
            if (Rules.emojis(text) > 0) clues.add(getString(R.string.signal_emoji));
            signals.setText(android.text.TextUtils.join("  ·  ", clues));
        };
        android.text.TextWatcher w = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override public void afterTextChanged(android.text.Editable e) {
                check.run();
            }
        };
        sender.addTextChangedListener(w);
        body.addTextChangedListener(w);
        check.run();
        t.addView(answer);
        t.addView(score, ui.matchWrap(8));
        t.addView(signals, ui.matchWrap(8));
        t.addView(compare, ui.matchWrap(12));
        t.addView(ui.text(getString(R.string.preview_note), 13, ui.sub, Ui.REGULAR), ui.matchWrap(10));
        t.addView(ui.softButton(getString(R.string.reset_sample), v -> {
            sender.setText("");
            body.setText("");
            sender.requestFocus();
        }), ui.matchWrap(8));
        t.addView(ui.softButton(getString(R.string.explain), v -> {
            if(current[0]!=null) explain(current[0]);
        }),ui.matchWrap(8));
        content.addView(t);
    }

    private void list(Prefs prefs, String title, String hint, boolean numbers, Getter get, Setter set) {
        content.addView(ui.section(title));
        LinearLayout c = ui.card();
        c.setPaddingRelative(ui.dp(16), ui.dp(10), ui.dp(10), ui.dp(12));
        TextView h = ui.text(numbers ? hint : hint+" "+getString(R.string.word_help), 13, ui.sub, Ui.REGULAR);
        h.setPadding(0, 0, 0, ui.dp(6));
        c.addView(h);
        List<String> items = get.get(prefs);
        for (int idx = 0; idx < items.size(); idx++) {
            final int at = idx;
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            TextView v = ui.messageText(items.get(idx), 15, ui.text, 2);
            r.addView(v, new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            TextView x = ui.text("✕", 16, ui.sub, Ui.REGULAR);
            x.setGravity(Gravity.CENTER);
            x.setContentDescription(getString(R.string.delete_x, items.get(idx)));
            Ui.role(x, android.widget.Button.class.getName());
            x.setBackground(ui.ripple(null, 0));
            x.setOnClickListener(b -> {
                List<String> now = get.get(prefs);
                if (at < now.size()) now.remove(at);
                fromNow();          // first, so texts already here stay when an Allow rule goes
                set.set(prefs, now);
                rebuild();
            });
            r.addView(x, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
            c.addView(r);
        }
        LinearLayout add = new LinearLayout(this);
        add.setGravity(Gravity.CENTER_VERTICAL);
        add.setPaddingRelative(0, ui.dp(6), ui.dp(6), 0);
        EditText f = field(getString(numbers ? R.string.add_sender : R.string.add_word), "", LINE);
        final int[] mode={0};
        String[] labels=getResources().getStringArray(R.array.match_modes);
        TextView b = ui.softButton(getString(R.string.add), null);
        Runnable doAdd = () -> {
            String s = f.getText().toString().trim();
            if (s.isEmpty()) return;
            List<String> now = get.get(prefs);
            if(!numbers) {
                if(mode[0]==1) s="*"+s+"*";
                if(mode[0]==2) s="^"+s;
                if(mode[0]==3) s="$"+s;
                if(mode[0]==4) s="="+s;
            }
            if (!now.contains(s)) now.add(s);
            fromNow();              // first: a new rule never removes texts that are already on the phone
            set.set(prefs, now);
            android.view.inputmethod.InputMethodManager im = getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (im != null) im.hideSoftInputFromWindow(f.getWindowToken(), 0);
            rebuild();
        };
        b.setOnClickListener(v -> doAdd.run());
        f.setImeOptions(EditorInfo.IME_ACTION_DONE);
        f.setOnEditorActionListener((v, id, e) -> {
            doAdd.run();
            return true;
        });
        add.addView(f, new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(ui.dp(10));
        add.addView(b, lp);
        c.addView(add);
        if(!numbers) {
            TextView select=ui.softButton(labels[0],null);
            select.setOnClickListener(v->new android.app.AlertDialog.Builder(this,ui.dialogTheme())
                    .setItems(labels,(d,i)->{mode[0]=i;select.setText(labels[i]);}).show());
            c.addView(select);
        }
        content.addView(c);
    }

    private void fromNow() {
        SettingsLog.save(this,"Rule");
        Cleaner.startFromNow(getApplicationContext());
    }

    @Override protected void onCreate(android.os.Bundle b) {
        if (b != null) {
            testSender = b.getString("sender", "");
            testBody = b.getString("body", "");
        }
        super.onCreate(b);
    }

    @Override protected void onSaveInstanceState(android.os.Bundle b) {
        super.onSaveInstanceState(b);
        b.putString("sender", testSender);
        b.putString("body", testBody);
    }

    private static final int LINE = 0, MULTI = 1;

    private EditText field(String hint, String value, int kind) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setContentDescription(hint);
        e.setText(value);
        e.setTextColor(ui.text);
        e.setHintTextColor(ui.sub);
        e.setTextSize(15);
        e.setTextDirection(android.view.View.TEXT_DIRECTION_FIRST_STRONG);
        e.setInputType(kind == MULTI ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE : InputType.TYPE_CLASS_TEXT);
        if (kind == LINE) e.setSingleLine(true);
        e.setBackground(ui.round(ui.bg, 12));
        e.setMinimumHeight(ui.dp(48));
        e.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
        return e;
    }
}
