package io.github.samaliyan.hush;

import android.app.AlertDialog;
import android.widget.LinearLayout;
import java.util.List;

/** A finished trial stays read-only until the user explicitly exits. */
public final class TrialActivity extends Screen {
    private int page, limit=30, request;
    private static final String[] ACTIONS={"REMOVE","REVIEW","KEEP"};
    @Override String title() { return getString(R.string.trial); }
    @Override void build() {
        int token=++request;
        Prefs prefs=new Prefs(this);
        Vault vault=Vault.get(this);
        content.addView(ui.text(getString(R.string.trial_safe),15,ui.text,Ui.REGULAR));
        if(!prefs.trial()) {
            content.addView(ui.button(getString(R.string.trial_start),v-> {
                int[] days={1,3,7};
                String[] choices={getString(R.string.hours_day),getString(R.string.days_value,3),getString(R.string.days_value,7)};
                new AlertDialog.Builder(this,ui.dialogTheme()).setTitle(R.string.trial)
                        .setItems(choices,(d,i)-> {
                            prefs.trialUntil(System.currentTimeMillis()+days[i]*86400000L);
                            vault.clearSimulation();
                            Cleaner.startFromNow(this);
                            rebuild();
                        }).show();
            }),ui.matchWrap(18));
            return;
        }
        content.addView(ui.text(getString(prefs.collecting()?R.string.trial_live:R.string.trial_done)
                +" · "+date("d MMM HH:mm",prefs.trialEnd()),14,ui.sub,Ui.REGULAR),ui.matchWrap(10));
        if(!prefs.enabled()) content.addView(ui.text(getString(R.string.state_paused),14,ui.warn,Ui.MEDIUM));
        content.addView(ui.softButton(getString(R.string.trial_exit),v->
                new AlertDialog.Builder(this,ui.dialogTheme()).setTitle(R.string.trial_exit)
                .setMessage(R.string.trial_exit_hint).setPositiveButton(R.string.apply_choice,(d,w)->{
                    Cleaner.startFromNow(this);
                    prefs.trialUntil(0);
                    vault.clearSimulation();
                    rebuild();
                }).setNegativeButton(R.string.cancel,null).show()),ui.matchWrap(12));
        int[] labels={R.string.verdict_removed,R.string.review_label,R.string.verdict_kept};
        for(int i=0;i<3;i++) {
            int index=i;
            content.addView(ui.row(getString(R.string.day_count,getString(labels[i]),vault.simulated(ACTIONS[i])),
                    i==page?getString(R.string.trial_results):null,null,v->{page=index;limit=30;rebuild();}));
        }
        content.addView(ui.softButton(getString(R.string.reload),v->rebuild()));
        String action=ACTIONS[page];
        int max=limit;
        new Thread(()->{
            List<Vault.Pending> rows;
            try{rows=vault.simulatedRows(new SmsStore(this),action,max+1);}
            catch(RuntimeException e){onUi(()->content.addView(ui.text(getString(R.string.review_failed),14,ui.warn,Ui.REGULAR)));return;}
            onUi(()->{
                if(token!=request) return;
                if(rows.size()<=max)content.addView(ui.text((Lang.persian(this)?"در صندوق / کل  ":"In inbox / historical  ")+rows.size()+" / "+vault.simulated(action),14,ui.sub,Ui.REGULAR));
                for(Vault.Pending r:rows.subList(0,Math.min(rows.size(),max))) {
                    LinearLayout card=ui.card();
                    card.addView(ui.messageText(r.msg.sender+" · "+r.score+"/100",15,ui.text,2));
                    card.addView(ui.messageText(r.msg.body,14,ui.sub,4));
                    card.addView(ui.softButton(getString(R.string.explain),v->{if(r.decision!=null)explain(r.decision);else explain(r.msg);}));
                    content.addView(card,ui.matchWrap(8));
                }
                if(rows.size()>max) content.addView(ui.softButton(getString(R.string.review_more),v->{limit+=30;rebuild();}));
            });
        },"hush-trial").start();
    }
}
