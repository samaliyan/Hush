package io.github.samaliyan.hush;

import android.widget.LinearLayout;
import java.util.List;

public final class ScanActivity extends Screen {
    private Cleaner.Scan scan;
    private boolean kept;
    private int limit=30;
    @Override String title() { return getString(R.string.scan_more); }
    @Override protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        new Thread(()->{
            Cleaner.Scan result=Cleaner.scan(this,50000);
            onUi(()->{scan=result;rebuild();});
        },"hush-inspect").start();
    }
    @Override void build() {
        if(scan==null) { content.addView(ui.text(getString(R.string.working),15,ui.text,Ui.REGULAR)); return; }
        content.addView(ui.text(getString(R.string.scan_counts,scan.review.size(),scan.kept.size()),15,ui.sub,Ui.REGULAR));
        content.addView(ui.softButton(getString(kept?R.string.review_label:R.string.verdict_kept),
                v->{kept=!kept;limit=30;rebuild();}));
        content.addView(ui.section(getString(kept?R.string.verdict_kept:R.string.review_label)));
        int size=kept?scan.kept.size():scan.review.size();
        for(int n=0;n<Math.min(limit,size);n++) {
            SmsStore.Msg m=kept?scan.kept.get(n):scan.review.get(n).msg;
            LinearLayout card=ui.card();
            card.addView(ui.messageText(m.sender+" · "+when(m.date),15,ui.text,2));
            card.addView(ui.messageText(m.body,14,ui.sub,4));
            card.addView(ui.softButton(getString(R.string.explain),v->explain(m)));
            if(!kept && !new Prefs(this).trial()) card.addView(ui.softButton(getString(R.string.queue_one),v->{
                v.setEnabled(false);
                new Thread(()->{
                    Prefs p=new Prefs(this);
                    Vault vault=Vault.get(this);
                    Cleaner.LOCK.lock();
                    try {
                        List<SmsStore.Msg> row=new SmsStore(this).byId(m.id);
                        if(row!=null && !row.isEmpty() && Cleaner.same(row.get(0),m.sender,m.body,m.date,m.sub))
                            vault.enqueue(m,p.assess(p.rules(),vault,m.sender,m.body,false,m.sub));
                    } finally { Cleaner.LOCK.unlock(); }
                    onUi(()->startActivity(new android.content.Intent(this,ReviewActivity.class)));
                },"hush-queue").start();
            }));
            content.addView(card,ui.matchWrap(8));
        }
        if(size>limit) content.addView(ui.softButton(getString(R.string.review_more),v->{limit+=30;rebuild();}));
    }
}
