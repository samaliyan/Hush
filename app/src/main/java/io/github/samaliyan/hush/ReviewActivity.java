package io.github.samaliyan.hush;

import android.app.AlertDialog;
import android.content.Context;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.util.List;

/** A reference queue. Originals stay in the inbox until individually confirmed. */
public final class ReviewActivity extends Screen {
    private List<Vault.Pending> rows;
    private int limit = 30;
    private boolean loading, failed, oldest, byScore;
    private String query="", pattern="";
    private int minimum;
    private Integer sim;
    private final java.util.Set<Long> selected=new java.util.HashSet<>();

    private int skip;
    private void reload(){skip=0;refresh(null,false);}
    private boolean matches(Vault.Pending r){
        SmsStore.Msg m=r.msg;
        return (sim==null||m.sub==sim)&&r.score>=minimum
            &&(pattern.isEmpty()||pattern.equals(Vault.pattern(m.sender,m.body)))
            &&Rules.normalizeText(m.sender+" "+m.body).contains(query);
    }
    private List<Vault.Pending> filtered(){
        return rows==null?new java.util.ArrayList<>():new java.util.ArrayList<>(rows.subList(0,Math.min(limit,rows.size())));
    }

    private void tools() {
        String[] options=getResources().getStringArray(R.array.review_tools);
        new AlertDialog.Builder(this,ui.dialogTheme()).setTitle(R.string.tools).setItems(options,(d,i)->{
            if(i==0) {
                android.widget.EditText field=new android.widget.EditText(this);
                field.setHint(options[0]);
                field.setText(query);
                new AlertDialog.Builder(this,ui.dialogTheme()).setTitle(options[0]).setView(field)
                        .setPositiveButton(R.string.apply_choice,(x,y)->{query=Rules.normalizeText(field.getText().toString());reload();}).show();
            } else if(i==1) {
                new AlertDialog.Builder(this,ui.dialogTheme()).setTitle(options[1])
                        .setItems(new String[]{"0+","35+","50+","60+","75+","90+"},(x,y)->{
                            minimum=new int[]{0,35,50,60,75,90}[y]; reload();
                        }).show();
            } else if(i==2) {
                java.util.Set<Integer> ids=new java.util.TreeSet<>();
                ids.addAll(new SmsStore(this).subscriptions());
                Integer[] values=ids.toArray(new Integer[0]);
                String[] labels=new String[values.length];
                for(int n=0;n<values.length;n++) labels[n]=Lang.sim(this,values[n]);
                new AlertDialog.Builder(this,ui.dialogTheme()).setItems(labels,(x,y)->{sim=values[y];reload();}).show();
            } else {
                if(i==3 || i==4) { oldest=i==3;byScore=i==4; }
                if(i==5) for(Vault.Pending row:filtered()) selected.add(row.msg.id);
                if(i==6) { query="";pattern="";minimum=0;sim=null;oldest=false;byScore=false;selected.clear(); }
                if(i==5)rebuild();else reload();
            }
        }).show();
    }

    private void batch(boolean remove) {
        List<Vault.Pending> list=filtered();
        list.removeIf(r->!selected.contains(r.msg.id));
        if(list.isEmpty()) return;
        new AlertDialog.Builder(this,ui.dialogTheme())
                .setTitle(getString(remove?R.string.batch_remove:R.string.batch_keep,list.size()))
                .setMessage(remove?getString(R.string.review_copy,new Prefs(this).retention()):getString(R.string.batch_note))
                .setPositiveButton(R.string.apply_choice,(d,w)->{
                    if(loading) return;
                    loading=true;rebuild();
                    Context app=getApplicationContext();
                    new Thread(()->{
                        Vault.group.set(System.currentTimeMillis());
                        int done=0;
                        java.util.Set<String> seen=new java.util.HashSet<>();
                        for(Vault.Pending row:list) {
                            Vault.suppress.set(!seen.add(Vault.pattern(row.msg.sender,row.msg.body)+"|"+row.msg.sub));
                            try { if(Cleaner.decide(app,row.msg,remove)) done++; }
                            catch(RuntimeException ignored) { /* include in failure count */ }
                        }
                        Vault.suppress.remove();Vault.group.remove();
                        int n=done;
                        onUi(()->{
                            loading=false;selected.clear();
                            Toast.makeText(this,getString(R.string.batch_result,n,list.size()-n),Toast.LENGTH_LONG).show();
                            refresh(null,false);
                        });
                    },"hush-decisions").start();
                }).setNegativeButton(R.string.cancel,null).show();
    }

    private void sender(SmsStore.Msg m) {
        if(m.sender==null || m.sender.trim().isEmpty()) return;
        String[] choices={getString(R.string.allow_senders),getString(R.string.block_senders),getString(R.string.similar)};
        new AlertDialog.Builder(this,ui.dialogTheme()).setTitle(m.sender).setItems(choices,(d,i)->{
            if(i==2) { pattern=Vault.pattern(m.sender,m.body); reload(); return; }
            new AlertDialog.Builder(this,ui.dialogTheme()).setTitle(choices[i])
                    .setMessage(getString(R.string.sender_future,m.sender))
                    .setPositiveButton(R.string.apply_choice,(a,b)->{
                        Cleaner.startFromNow(this);
                        SettingsLog.save(this,"Sender");new Prefs(this).voteSender(m.sender,i==0);
                    }).setNegativeButton(R.string.cancel,null).show();
        }).show();
    }

    @Override String title() { return getString(R.string.quarantine); }

    @Override protected void onResume() {
        super.onResume();
        if (!loading) refresh(null, false);
    }

    private void refresh(SmsStore.Msg target, boolean remove) {
        if (loading) return;
        loading = true;
        failed = false;
        rebuild();
        Context app = getApplicationContext();
        selected.clear();
        new Thread(() -> {
            boolean ok = target == null;
            List<Vault.Pending> data = null;
            try {
                if (target != null) ok = Cleaner.decide(app, target, remove);
                data=Vault.get(app).page(new SmsStore(app),limit+1,skip,oldest,byScore,this::matches);
            } catch (RuntimeException unavailable) {
                // Leave the item in the queue when its identity or a successful backup is uncertain.
            }
            List<Vault.Pending> result = data;
            boolean success = ok;
            onUi(() -> {
                rows = result;
                failed = result == null;
                loading = false;
                rebuild();
                if (!success) Toast.makeText(this, R.string.review_failed, Toast.LENGTH_LONG).show();
            });
        }, "hush-review").start();
    }

    @Override void build() {
        content.addView(ui.text(getString(R.string.review_intro), 14, ui.sub, Ui.REGULAR));
        if (loading || rows == null || rows.isEmpty()) {
            int label = failed ? R.string.review_failed : loading ? R.string.working : R.string.no_review;
            content.addView(ui.text(getString(label), 16, ui.text, Ui.MEDIUM), ui.matchWrap(18));
        }
        if (!loading && rows != null) {
            List<Vault.Pending> visible=filtered();
            boolean trial=new Prefs(this).trial();
            if(trial) content.addView(ui.text(getString(R.string.trial_safe),14,ui.warn,Ui.REGULAR));
            content.addView(ui.softButton(getString(R.string.tools),v->tools()));
            int chosen=0;
            for(Vault.Pending item:visible) if(selected.contains(item.msg.id)) chosen++;
            if(chosen>0) {
                content.addView(ui.softButton(getString(R.string.batch_keep,chosen),v->batch(false)));
                if(!trial) content.addView(ui.softButton(getString(R.string.batch_remove,chosen),v->batch(true)));
            }
            if(visible.isEmpty() && !rows.isEmpty()) content.addView(ui.text(getString(R.string.events_empty),14,ui.sub,Ui.REGULAR));
            for (Vault.Pending item : visible.subList(0, Math.min(visible.size(), limit))) {
                SmsStore.Msg m = item.msg;
                LinearLayout card = ui.card();
                android.widget.CheckBox box=new android.widget.CheckBox(this);
                box.setText(m.sender==null?getString(R.string.unknown_sender):mask(m.sender));
                box.setTextColor(ui.text);
                box.setChecked(selected.contains(m.id));
                box.setOnCheckedChangeListener((b,on)->{
                    if(on) selected.add(m.id);else selected.remove(m.id);
                    rebuild();
                });
                card.addView(box);
                card.addView(ui.text(getString(R.string.points, item.score, item.adjustment), 14, ui.warn, Ui.MEDIUM));
                card.addView(ui.text(when(m.date) + " · " + Lang.sim(this, m.sub), 13, ui.sub, Ui.REGULAR));
                card.addView(preview(m.body == null ? "" : m.body, 15, ui.text, 0), ui.matchWrap(10));
                card.addView(ui.button(getString(R.string.keep_one), v -> refresh(m, false)), ui.matchWrap(12));
                if(!trial) card.addView(ui.softButton(getString(R.string.remove_review), v ->
                        new AlertDialog.Builder(this, ui.dialogTheme()).setTitle(R.string.confirm_review)
                                .setMessage(getString(R.string.review_copy, new Prefs(this).retention()))
                                .setPositiveButton(R.string.remove, (d, w) -> refresh(m, true))
                                .setNegativeButton(R.string.cancel, null).show()), ui.matchWrap(6));
                card.addView(ui.row(getString(R.string.sender_tools),null,null,v->sender(m)));
                card.addView(ui.row(getString(R.string.explain),null,null,v->{if(item.decision!=null)explain(item.decision);else explain(m);}));
                content.addView(card, ui.matchWrap(12));
            }
            if(skip>0)content.addView(ui.softButton(Lang.persian(this)?"قبلی":"Previous",v->{skip-=limit;refresh(null,false);}));
            if (rows.size() > limit) content.addView(ui.softButton(getString(R.string.review_more), v -> {
                skip+=limit;refresh(null,false);
            }), ui.matchWrap(12));
        }
        if (!loading) content.addView(ui.softButton(getString(R.string.refresh_review),
                v -> refresh(null, false)), ui.matchWrap(14));
    }
}
