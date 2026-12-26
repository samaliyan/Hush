package io.github.samaliyan.hush;

import android.app.AlertDialog;
import android.widget.LinearLayout;
import java.util.List;

public final class LearningActivity extends Screen {
    private int limit=30;
    @Override String title() { return getString(R.string.manage_learning); }
    @Override void build() {
        Prefs prefs=new Prefs(this);
        Vault vault=Vault.get(this);
        content.addView(ui.text(getString(R.string.decay_hint),14,ui.sub,Ui.REGULAR));
        content.addView(ui.switchRow(getString(R.string.split_sim),getString(R.string.split_hint),prefs.splitSim(),
                (v,on)->{ Cleaner.startFromNow(this); prefs.splitSim(on); rebuild(); }));
        content.addView(ui.softButton(Lang.persian(this)?"بازگردانی آخرین رأی":"Undo last vote",v->{vault.undo();Cleaner.startFromNow(this);rebuild();}));
        content.addView(ui.switchRow(Lang.persian(this)?"تشابه متن":"Similar wording",
                Lang.persian(this)?"فقط کاهش امتیاز برای متن مشابه":"Only lowers the score of similar texts",
                prefs.p.getBoolean("variants",true),(v,on)->prefs.p.edit().putBoolean("variants",on).apply()));
        List<Vault.PatternInfo> data=vault.patterns();
        for(Vault.PatternInfo item:data.subList(0,Math.min(limit,data.size()))) {
            LinearLayout card=ui.card();
            String heading=item.sender.isEmpty()?getString(R.string.legacy_pattern):mask(item.sender);
            card.addView(ui.messageText(heading+" · "+item.key.substring(0,8),16,ui.text,2));
            if(!item.domain.isEmpty()) card.addView(ui.messageText(item.domain,14,ui.sub,3));
            if(item.sub>=0) card.addView(ui.text(Lang.sim(this,item.sub),13,ui.sub,Ui.REGULAR));
            boolean muted=prefs.muted(item.sender);
            int effect=item.disabled || muted || !prefs.learning()?0:item.effect;
            card.addView(ui.text(getString(R.string.learning_info,item.votes,effect,when(item.touched)),14,ui.sub,Ui.REGULAR));
            card.addView(ui.text("＋ "+item.positives+"   − "+item.negatives,14,ui.sub,Ui.REGULAR));
            card.addView(ui.softButton(Lang.persian(this)?"تاریخچه رأی‌ها":"Votes",v->{
                StringBuilder b=new StringBuilder();
                try(android.database.Cursor c=vault.getReadableDatabase().rawQuery("SELECT vote,at FROM votes WHERE pattern=? ORDER BY id DESC LIMIT 30",new String[]{item.key})){
                    while(c.moveToNext())b.append(c.getInt(0)>0?"＋ ":"− ").append(date("d MMM HH:mm",c.getLong(1))).append("\n");
                }
                new AlertDialog.Builder(this,ui.dialogTheme()).setTitle(heading).setMessage(b).show();
            }));
            card.addView(ui.softButton(getString(R.string.adjust),v->{
                String[] options={getString(R.string.vote_keep),getString(R.string.vote_remove),
                        getString(muted?R.string.unmute_sender:R.string.mute_sender),getString(R.string.forget_one)};
                new AlertDialog.Builder(this,ui.dialogTheme()).setTitle(heading)
                        .setItems(item.disabled?new String[]{options[3]}:options,(d,i)->{
                            Cleaner.startFromNow(this);
                            if(item.disabled || i==3) vault.forget(item.key);
                            else if(i==2) prefs.mute(item.sender,!muted);
                            else vault.correct(item.key,i==0?-1:1);
                            rebuild();
                        }).show();
            }),ui.matchWrap(8));
            content.addView(card,ui.matchWrap(10));
        }
        if(data.isEmpty()) content.addView(ui.text(getString(R.string.pattern_count,0),15,ui.text,Ui.MEDIUM));
        if(data.size()>limit) content.addView(ui.softButton(getString(R.string.review_more),v->{limit+=30;rebuild();}));
    }
}
