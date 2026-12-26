package io.github.samaliyan.hush;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.os.*;
import android.widget.*;
import java.util.*;

public final class ControlActivity extends Screen {
    private Prefs prefs;
    private Vault vault;
    private String q="";
    private int generation;
    private int page, offset;
    private final Set<Long> chosen=new HashSet<>();
    private String l(String en,String fa){return Lang.persian(this)?fa:en;}
    String[] sections(){
        return new String[]{l("Advanced controls","کنترل پیشرفته"),l("Rule builder","قانون‌ساز"),
            l("Removal delay","تأخیر حذف"),l("Sender history","سابقه فرستنده‌ها"),
            l("Backup manager","مدیریت پشتیبان‌ها"),l("Trends","روند آماری"),l("Health check","سلامت برنامه"),
            l("Privacy and transfer","حریم خصوصی و انتقال"),l("Protection","محافظت"),
            l("Profiles and categories","پروفایل و دسته‌بندی"),l("Recovery center","مرکز بازیابی"),
            l("Campaigns","کمپین‌ها"),l("Change history","تاریخچه تغییرات")};
    }
    @Override String title(){return sections()[getIntent().getIntExtra("page",0)];}
    void note(String text){content.addView(ui.text(text,15,ui.sub,Ui.REGULAR),ui.matchWrap(12));}
    void button(String text,Runnable run){content.addView(ui.softButton(text,v->run.run()),ui.matchWrap(10));}
    AlertDialog.Builder dialog(String title){return new AlertDialog.Builder(this,ui.dialogTheme()).setTitle(title);}
    void toast(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    void confirm(String text,Runnable run){dialog(text).setPositiveButton(R.string.apply_choice,(d,w)->run.run()).setNegativeButton(R.string.cancel,null).show();}
    void choose(String title,String[] labels,java.util.function.IntConsumer action){
        dialog(title).setItems(labels,(d,n)->action.accept(n)).show();
    }
    void go(int n){startActivity(new Intent(this,ControlActivity.class).putExtra("page",n));}
    @Override void build(){
        generation++;
        prefs=new Prefs(this);vault=Vault.get(this);page=getIntent().getIntExtra("page",0);
        switch(page){
            case 1: rules();break;
            case 2: delay();break;
            case 3: senders();break;
            case 4: backups();break;
            case 5: trends();break;
            case 6: health();break;
            case 7: privacy();break;
            case 9: profiles();break;
            case 10: recovery();break;
            case 11: campaigns();break;
            case 12: changes();break;
            case 8:
                note(l("Protected before blocks and custom rules","محافظت پیش از اعمال مسدودسازی و قوانین شخصی"));
                for(String label:l("Login and recovery codes|Bank activity|Parcel and order confirmations|Medical, insurance and court notices|Allowed senders and saved contacts",
                    "رمز ورود و بازیابی|تراکنش بانکی|تحویل مرسوله و تأیید سفارش|پیام‌های پزشکی، بیمه و قضایی|فرستنده‌های مجاز و مخاطبان").split("\\|"))note("✓  "+label);
                note(l("Recognition uses message wording. Contacts require permission. Uncertain texts can be reviewed in quarantine.",
                    "تشخیص بر اساس متن است. مخاطبان به مجوز نیاز دارند. موارد مشکوک را در قرنطینه بررسی کنید."));
                button(sections()[1],()->go(1));break;
            default:
                for(int n=1;n<sections().length;n++){int i=n;button(sections()[i],()->go(i));}
        }
    }
    String[] actions(){return new String[]{l("Keep","نگهداری"),l("Review","قرنطینه"),l("Remove","حذف")};}
    String action(int n){return Rules.Action.values()[n].name();}
    void checkpoint(String label){SettingsLog.save(this,label);}
    void save(List<String> list){
        checkpoint("Rules");Cleaner.startFromNow(this);prefs.plans(list);rebuild();
    }
    String[] labels(){return new String[]{"",l("Sender","فرستنده"),l("Number prefix","پیش‌شماره"),
        l("Any phrase, comma separated","عبارت‌ها با ویرگول"),l("Exclude phrases","عبارات مستثنا"),l("Domain","دامنه"),
        l("SIM ID","شناسه سیم‌کارت"),l("Minimum score","حداقل امتیاز"),l("From hour (0–23)","از ساعت ۰ تا ۲۳"),l("Through hour","تا ساعت"),
        l("Has link","دارای لینک"),l("Original decision","تصمیم اولیه")};}
    String describe(String plan){
        String[] f=plan.split("\\|",-1);
        StringBuilder text=new StringBuilder(actions()[Rules.Action.valueOf(f[0]).ordinal()]);
        for(int i=1;i<f.length;i++)if(!f[i].isEmpty())text.append("\n").append(labels()[i]).append("  ").append(f[i]);
        return text.toString();
    }
    void rules(){
        note(l("First matching rule wins. Protected texts always stay. New rules apply to future arrivals.",
            "اولین قانون منطبق اجرا می‌شود. پیام‌های محافظت‌شده محفوظ‌اند. قوانین جدید برای پیام‌های بعدی هستند."));
        button(l("Create rule","ساخت قانون"),()->editor(""));
        for(String a:prefs.allowNumbers())for(String b:prefs.blockNumbers())
            if(!Prefs.canonical(b).isEmpty()&&Prefs.canonical(a).startsWith(Prefs.canonical(b)))
                note(l("Allow / block conflict  ","تداخل مجاز و مسدود  ")+mask(a));
        for(String word:prefs.allowWords())if(prefs.blockWords().contains(word))note(l("Conflicting word  ","تداخل واژه  ")+word);
        List<String> list=prefs.allPlans();
        for(int j=0;j<list.size();j++){
            int i=j;String plan=list.get(i);
            String code=MessageIdentity.fingerprint("",plan).substring(0,8);
            boolean off=prefs.p.getBoolean("off_"+code,false);
            TextView grip=ui.text((i+1)+"  "+describe(plan)+"  #"+code+(off?" ⏸":""),15,ui.text,Ui.REGULAR);
            grip.setOnLongClickListener(v->v.startDragAndDrop(ClipData.newPlainText("Hush","rule"),new android.view.View.DragShadowBuilder(v),Integer.valueOf(i),0));
            grip.setOnDragListener((v,event)->{
                if(!(event.getLocalState() instanceof Integer))return false;
                if(event.getAction()==android.view.DragEvent.ACTION_DROP){
                    int source=(Integer)event.getLocalState();list.add(i,list.remove(source));save(list);
                }
                return true;
            });
            content.addView(grip,ui.matchWrap(14));
            try(Cursor c=query("SELECT n,at FROM rules_used WHERE code=?",code)){
                if(c.moveToFirst())note(c.getInt(0)+" · "+when(c.getLong(1)));
            }
            for(int h=0;h<i;h++)if(list.get(h).substring(list.get(h).indexOf('|')).equals(plan.substring(plan.indexOf('|'))))
                note(l("Duplicate conditions with rule ","شرایط یکسان با قانون ")+(h+1));
            button(l("Manage rule","مدیریت قانون"),()->choose(title(),new String[]{l("Move to top","اولویت اول"),l("Delete","حذف"),l("Test","آزمایش"),l("Edit","ویرایش"),l("Copy","کپی"),
                    l("Toggle","تغییر وضعیت"),l("Move down","پایین بردن")},k->{
                if(k==3){editor("",plan);return;}
                if(k==4){editor("",plan,true);return;}
                if(k==5){checkpoint("Rule");prefs.p.edit().putBoolean("off_"+code,!off).apply();Cleaner.startFromNow(this);rebuild();return;}
                if(k==6){if(i+1<list.size()){Collections.swap(list,i,i+1);save(list);}return;}
                if(k==2){preview(plan,false);return;}
                confirm(describe(plan),()->{list.remove(i);if(k==0)list.add(0,plan);save(list);});
            }));
        }
    }
    void editor(String sender){editor(sender,null);}
    void editor(String sender,String old){editor(sender,old,false);}
    void editor(String sender,String old,boolean copy){
        LinearLayout form=ui.column();
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        EditText[] fields=new EditText[10];String[] labels=labels();
        for(int i=1;i<10;i++){
            EditText field=fields[i]=new EditText(this);field.setSingleLine();field.setHint(labels[i]);form.addView(field);
        }
        fields[1].setText(sender);
        CheckBox link=new CheckBox(this);link.setText(labels[10]);form.addView(link);
        Spinner type=new Spinner(this);type.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,
            new String[]{l("All decisions","همه تصمیم‌ها"),actions()[0],actions()[1],actions()[2]}));form.addView(type);
        if(old!=null){
            String[] f=old.split("[|]",-1);for(int i=1;i<=9;i++)fields[i].setText(f[i]);
            link.setChecked(!f[10].isEmpty());type.setSelection(f[11].isEmpty()?0:1+Rules.Action.valueOf(f[11]).ordinal());
        }
        dialog(title()).setView(scroll).setPositiveButton(l("Choose action","انتخاب عمل"),(d,w)->{
            String[] f=new String[12];f[0]="";
            for(int i=1;i<=9;i++)f[i]=fields[i].getText().toString().trim().replace("|","").replace("\n","").toLowerCase(Locale.ROOT);
            f[10]=link.isChecked()?"1":"";f[11]=type.getSelectedItemPosition()==0?"":action(type.getSelectedItemPosition()-1);
            try{
                if(String.join("",f).isEmpty()||(!f[1].isEmpty()&&Rules.normalizeText(f[1]).isEmpty())||f[8].isEmpty()!=f[9].isEmpty()||!f[2].matches("[0-9]*"))throw new IllegalArgumentException();
                for(int i=6;i<=9;i++)if(!f[i].isEmpty()){
                    int x=Integer.parseInt(f[i]);if(x<0||x>(i==6?Integer.MAX_VALUE:i==7?100:23))throw new IllegalArgumentException();
                }
            }catch(IllegalArgumentException ex){toast(l("Check rule conditions","شرایط قانون را بررسی کنید"));return;}
            choose(title(),actions(),n->{
                f[0]=action(n);
                if(n==2&&f[1].isEmpty()&&f[2].isEmpty()&&f[3].isEmpty()&&f[5].isEmpty()&&f[7].isEmpty()&&!"REMOVE".equals(f[11])){
                    toast(l("Add a sender, prefix, phrase, domain or score before removing","برای حذف، فرستنده، پیش‌شماره، عبارت، دامنه یا امتیاز مشخص کنید"));return;
                }
                preview(String.join("|",f),true,copy?null:old);
            });
        }).setNegativeButton(R.string.cancel,null).show();
    }
    void preview(String plan,boolean add){preview(plan,add,null);}
    void preview(String plan,boolean add,String old){
        toast(l("Testing locally…","در حال آزمایش محلی…"));
        new Thread(()->{
            SmsStore store=new SmsStore(this);Rules rules=prefs.rules();List<String> plans=prefs.plans();
            int[] counts=new int[3];int checked=0,safe=0,conflicts=0;int[] beforeCount=new int[3],afterCount=new int[3];
            Map<String,Boolean> contacts=new HashMap<>();
            for(SmsStore.Msg m:store.newest(1250)){
                boolean contact=contacts.computeIfAbsent(m.sender,k->{SmsStore.Contact c=store.contact(k);return c==SmsStore.Contact.YES||c==SmsStore.Contact.FAILED;});
                Rules.Assessment base=prefs.at(rules,vault,m,contact,Collections.emptyList());checked++;
                if(Prefs.shield(base)||vault.protectedSms(m)||prefs.protectedSims().contains(m.sub)){safe++;continue;}
                Rules.Assessment a=Prefs.apply(base,m.sender,m.body,m.sub,m.date,Collections.singletonList(plan));
                Rules.Assessment prior=Prefs.apply(base,m.sender,m.body,m.sub,m.date,plans);
                beforeCount[prior.action.ordinal()]++;afterCount[(a==base?prior:a).action.ordinal()]++;
                if(a==base)continue;
                counts[a.action.ordinal()]++;
                Rules.Assessment previous=Prefs.apply(base,m.sender,m.body,m.sub,m.date,plans);
                if(previous!=base&&previous.action!=a.action)conflicts++;
            }
            String text=describe(plan)+"\n\n"+l("Checked","بررسی‌شده")+" "+checked+" · "+l("Protected","محافظت‌شده")+" "+safe;
            for(int i=0;i<3;i++)text+="\n"+actions()[i]+"  "+counts[i];
            text+="\n"+l("Current → proposed","فعلی ← پیشنهادی");
            for(int j=0;j<3;j++)text+="\n"+actions()[j]+" "+beforeCount[j]+" → "+afterCount[j];
            String result=text+"\n"+l("Conflicts in sample","تداخل در نمونه")+" "+conflicts+"\n"+l("No changes to messages","پیام‌ها تغییر نکردند");
            onUi(()->{
                AlertDialog.Builder b=dialog(l("Preview","پیش‌نمایش")).setMessage(result).setNegativeButton(R.string.cancel,null);
                if(add&&store.canRead())b.setPositiveButton(l("Save first","ذخیره با اولویت اول"),(d,w)->{
                    List<String> all=prefs.allPlans();if(old!=null)all.remove(old);all.remove(plan);all.add(0,plan);save(all);
                });b.show();
            });
        },"preview").start();
    }
    void delay(){
        long[] times={0,30000,300000,1800000,3600000,-1};
        String[] text=l("Immediate|30 seconds|5 minutes|30 minutes|1 hour|Manual confirmation","فوری|۳۰ ثانیه|۵ دقیقه|۳۰ دقیقه|۱ ساعت|تأیید دستی").split("\\|");
        for(int j=0;j<times.length;j++){
            int i=j;button((prefs.delay()==times[j]?"✓  ":"")+text[j],()->{
                if(prefs.delay()==times[i])return;
                confirm(l("Keep pending texts and apply to new arrivals?","پیام‌های فعلی حفظ و تغییر برای پیام‌های بعدی اعمال شود؟"),()->{
                    Cleaner.startFromNow(this);prefs.p.edit().putLong("delay",times[i]).apply();
                    vault.getWritableDatabase().delete("delay",null,null);rebuild();
                });
            });
        }
        content.addView(ui.switchRow(l("Private delay notification","اعلان خصوصی صف تأخیر"),null,prefs.p.getBoolean("delay_alert",false),(b,on)->prefs.p.edit().putBoolean("delay_alert",on).apply()));
        button(l("Custom delay","زمان دلخواه"),()->minutes(ms->{
            checkpoint("Delay");Cleaner.startFromNow(this);prefs.p.edit().putLong("delay",ms).apply();rebuild();
        }));
        button(l("Cancel all pending removals","لغو همه حذف‌های در صف"),()->confirm(title(),()->new Thread(()->{
            Cleaner.LOCK.lock();
            try{
                vault.getWritableDatabase().execSQL("INSERT OR REPLACE INTO kept_rows SELECT sms,stamp,sub,digest FROM delay");
                vault.getWritableDatabase().delete("delay",null,null);vault.record("cancelled");
            }finally{Cleaner.LOCK.unlock();}
            onUi(this::rebuild);
        }).start()));
        note(l("Android may run later. Tap a pending sender to keep the text. Manual decisions appear in Quarantine.",
            "اجرای اندروید ممکن است دیرتر باشد. برای لغو حذف روی فرستنده بزنید. تصمیم‌های دستی در قرنطینه‌اند."));
        button(l("Refresh queue","تازه‌سازی صف"),this::rebuild);
        if(vault.delayCount()>50||offset>0)pages();
        int token=generation;
        new Thread(()->{
            List<String[]> refs=new ArrayList<>();
            try(Cursor c=query("SELECT sms,stamp,sub,digest,due FROM delay ORDER BY due LIMIT 50 OFFSET "+offset)){
                while(c.moveToNext())refs.add(new String[]{c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4)});
            }
            if(refs.isEmpty())return;
            Map<Long,SmsStore.Msg> found=new SmsStore(this).batchRows(refs);
            if(found==null)return;
            onUi(()->{
                if(token!=generation)return;
                for(String[] ref:refs){
                    SmsStore.Msg m=found.get(Long.parseLong(ref[0]));
                    if(m==null||m.date!=Long.parseLong(ref[1])||m.sub!=Integer.parseInt(ref[2])
                            ||!ref[3].equals(MessageIdentity.fingerprint(m.sender,m.body)))continue;
                    long due=Long.parseLong(ref[4]);
                    TextView timer=ui.text("",15,ui.sub,Ui.REGULAR);
                    content.addView(timer);
                    timer.post(new Runnable(){
                        public void run(){
                            if(token!=generation||isFinishing()||isDestroyed()||!timer.isAttachedToWindow())return;
                            long remaining=Math.max(0,(due-System.currentTimeMillis()+999)/1000);
                            timer.setText(mask(m.sender)+" · "+remaining+" s");
                            if(remaining>0)timer.postDelayed(this,1000);
                        }
                    });
                    button(l("Manage pending text","مدیریت پیام در صف"),()->choose(m.sender,new String[]{
                        l("Keep","نگهداری"),l("Change time","تغییر زمان"),l("Remove now","حذف فوری")},n->{
                        if(n==0)cancel(m);
                        if(n==1)minutes(ms->{vault.postpone(m,ms);SweepJob.wake(this,ms);rebuild();});
                        if(n==2)confirm(l("Recheck and remove now?","بررسی دوباره و حذف فوری؟"),()->{
                            vault.postpone(m,0);new Thread(()->{Cleaner.autoPass(this,R.string.by_opening);onUi(this::rebuild);}).start();
                        });
                    }));
                }
            });
        },"delayed").start();
    }
    void cancel(SmsStore.Msg m){
        new Thread(()->{
            Cleaner.LOCK.lock();
            try{
                List<SmsStore.Msg> rows=new SmsStore(this).byId(m.id);
                if(rows==null||rows.isEmpty()||!Cleaner.same(rows.get(0),m.sender,m.body,m.date,m.sub)){
                    onUi(()->toast(l("Check backups","پشتیبان‌ها را بررسی کنید")));return;
                }
                Vault.Item item=new Vault.Item();item.sender=m.sender;item.body=m.body;item.date=m.date;item.sub=m.sub;
                vault.protectRow(m);vault.cancelDelay(m);vault.event(m,"CANCELLED");vault.record("cancelled");
            }finally{Cleaner.LOCK.unlock();onUi(this::rebuild);}
        },"cancel-delay").start();
    }
    Cursor query(String sql,String...args){return vault.getReadableDatabase().rawQuery(sql,args);}
    void senders(){
        try(Cursor c=query("SELECT sender,COUNT(*),SUM(kind='REMOVE'),SUM(kind='KEEP'),SUM(kind='REVIEW') FROM history WHERE sender IS NOT NULL GROUP BY sender ORDER BY 2 DESC LIMIT 50 OFFSET "+offset)){
            while(c.moveToNext()){
                String sender=c.getString(0);
                if(sender.trim().isEmpty()||sender.contains("|")||sender.contains("\n"))continue;
                note(mask(sender)+" · "+c.getInt(1)+"\n"+actions()[2]+" "+c.getInt(2)+"   "+actions()[0]+" "+c.getInt(3)+"   "+actions()[1]+" "+c.getInt(4));
                button(l("Sender options","گزینه‌های فرستنده"),()->choose(mask(sender),new String[]{l("History","تاریخچه"),l("Allow","مجاز"),l("Review all","قرنطینه"),l("Only ads","فقط تبلیغات"),l("Forget learning","حذف یادگیری"),sections()[1]},k->{
                    if(k==0){senderLog(sender,0);return;}
                    if(k==5){editor(sender);return;}
                    if(k==2||k==3){
                        confirm(l("Replace previous sender rules?","قوانین قبلی این فرستنده جایگزین شوند؟"),()->{
                            checkpoint("Sender");Cleaner.startFromNow(this);prefs.resetSender(sender);
                            List<String> list=prefs.allPlans();
                            String[] rule=new String[12];Arrays.fill(rule,"");rule[1]=sender;rule[0]="KEEP";
                            list.add(0,String.join("|",rule));rule[0]=k==2?"REVIEW":"REMOVE";
                            if(k==3)rule[11]="REMOVE";list.add(0,String.join("|",rule));prefs.plans(list);
                        });return;
                    }
                    confirm(sender,()->{
                        Cleaner.startFromNow(this);
                        if(k==1){checkpoint("Allow");prefs.voteSender(sender,true);}
                        if(k==4)for(Vault.PatternInfo p:vault.patterns())if(sender.equals(p.sender))vault.forget(p.key);
                    });
                }));
            }
        }
        pages();
    }
    void pages(){
        if(offset>0)button(l("Previous","قبلی"),()->{offset-=50;chosen.clear();rebuild();});
        button(l("Next","بعدی"),()->{offset+=50;chosen.clear();rebuild();});
    }

    private String sim="",day="";
    void backups(){
        button(l("Search and filter","جست‌وجو و فیلتر"),()->{
            LinearLayout box=ui.column();
            EditText[] fields=new EditText[3];
            String[] hints={l("Sender or text","فرستنده یا متن"),"SIM ID","yyyy-MM-dd"};
            for(int i=0;i<3;i++){EditText e=fields[i]=new EditText(this);e.setHint(hints[i]);e.setSingleLine();box.addView(e);}
            fields[0].setText(q);fields[1].setText(sim);fields[2].setText(day);
            dialog(title()).setView(box).setPositiveButton(R.string.apply_choice,(d,w)->{
                q=fields[0].getText().toString();sim=fields[1].getText().toString();day=fields[2].getText().toString();
                offset=0;chosen.clear();rebuild();
            }).show();
        });
        String where="(instr(body,?)>0 OR instr(sender,?)>0) AND (?='' OR sub=?) AND (?='' OR date(date/1000,'unixepoch','localtime')=?)";
        List<Vault.Item> items=vault.items(where,new String[]{q,q,sim,sim,day,day},"removed_at DESC,_id DESC LIMIT 50 OFFSET "+offset,0);
        button(l("Restore selected","بازیابی انتخاب‌ها"),()->{
            List<Vault.Item> batch=new ArrayList<>();
            for(Vault.Item i:items)if(chosen.contains(i.id))batch.add(i);
            if(batch.isEmpty())return;
            confirm(title()+" · "+batch.size(),()->new Thread(()->{
                int done=0;
                for(Vault.Item i:batch)try{if(Restorer.one(this,i,false))done++;}catch(RuntimeException ignored){}
                int n=done;
                onUi(()->{toast(getString(R.string.batch_result,n,batch.size()-n));chosen.clear();rebuild();});
            }).start());
        });
        for(Vault.Item i:items){
            CheckBox box=new CheckBox(this);box.setTextColor(ui.text);
            box.setText(mask(i.sender)+" · SIM "+i.sub+" · "+date("yyyy-MM-dd",i.date));
            box.setChecked(chosen.contains(i.id));
            box.setOnCheckedChangeListener((b,on)->{if(on)chosen.add(i.id);else chosen.remove(i.id);});
            content.addView(box);
            if(!prefs.p.getBoolean("hide",false))content.addView(ui.messageText(i.body,14,ui.sub,3));
            note(i.pending!=0||i.restoreBase>=0?l("Unconfirmed • copy retained","نامشخص • نسخه محفوظ است"):
                i.pinned!=0?l("Pinned","محافظت دائمی"):l("Expires ","انقضا ")+date("yyyy-MM-dd HH:mm",i.removedAt+prefs.retention()*86400000L));
            button(i.pinned==0?l("Pin","محافظت"):l("Unpin","لغو محافظت"),()->{
                vault.getWritableDatabase().execSQL("UPDATE removed SET pinned=? WHERE _id=?",new Object[]{1-i.pinned,i.id});rebuild();
            });
        }
        if(items.isEmpty())note(l("No copies on this page","این صفحه خالی است"));
        pages();
    }
    private int span=7;
    void trends(){
        button(span+" "+l("days","روز"),()->choose(title(),new String[]{"7","30","45"},i->{span=new int[]{7,30,45}[i];rebuild();}));
        note(l("Current / previous period","بازه فعلی / قبلی"));
        Map<String,int[]> data=vault.report(2*span);
        String[] keys={"received","removed","restored","confirmed","queued","learned_change","saved"};
        String[] names=l("Received|Removed|Restored|Confirmed|Queued|Learning changed decision|Kept by user","دریافتی|حذف|بازیابی|تأیید|قرنطینه|تغییر تصمیم با یادگیری|نگهداری توسط کاربر").split("\\|");
        for(int j=0;j<keys.length;j++){
            int[] series=data.get(keys[j]);int now=0,old=0;
            if(series!=null)for(int i=0;i<series.length;i++){if(i<span)old+=series[i];else now+=series[i];}
            note(names[j]+"  "+now+" / "+old);
        }
        int removed=vault.sum("removed",span);
        if(removed>0)note(l("Restores / removals (not accuracy) ","نسبت بازیابی به حذف، مستقل از دقت ")+Math.round(100.0*vault.sum("restored",span)/removed)+"%");
        String since=Long.toString(System.currentTimeMillis()-span*86400000L);
        note(l("Advertising decisions by SIM, hour and sender","تشخیص تبلیغ به تفکیک سیم‌کارت، ساعت و فرستنده"));
        for(String col:new String[]{"'SIM '||sub","strftime('%H:00',at/1000,'unixepoch','localtime')","sender"}){
            StringBuilder b=new StringBuilder();
            try(Cursor c=query("SELECT "+col+",count(*) FROM history WHERE kind='REMOVE' AND at>=? GROUP BY 1 ORDER BY 2 DESC LIMIT 8",since)){
                while(c.moveToNext())b.append(c.getString(0)).append("   ").append(c.getInt(1)).append("\n");
            }note(b.toString());
        }
        for(int group:new int[]{1,7,30}){
            int[] values=vault.report(group==1?7:group==7?28:90).get("removed");
            if(values==null)continue;
            note(group==1?l("Daily removals","حذف روزانه"):group==7?l("Weekly removals","حذف هفتگی"):l("30-day removals","حذف ۳۰ روزه"));
            int max=1;int[] bars=new int[values.length/group];
            for(int i=0;i<values.length;i++)max=Math.max(max,bars[i/group]+=values[i]);
            for(int n:bars){ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(max);bar.setProgress(n);content.addView(bar);note(String.valueOf(n));}
        }
    }
    void health(){
        SmsStore store=new SmsStore(this);
        String[] labels=l("Read SMS|Receive SMS|Remove SMS|Contacts|Notifications|Battery exemption|Notification listener","خواندن پیامک|دریافت پیامک|حذف پیامک|مخاطبان|اعلان|معافیت باتری|دسترسی اعلان‌ها").split("\\|");
        boolean[] checks={store.canRead(),checkSelfPermission(android.Manifest.permission.RECEIVE_SMS)==android.content.pm.PackageManager.PERMISSION_GRANTED,store.canWrite(),store.canReadContacts(),
            getSystemService(NotificationManager.class).areNotificationsEnabled(),getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()),
            NotifListener.connected()};
        for(int i=0;i<labels.length;i++)note((checks[i]?"✓  ":"—  ")+labels[i]);
        for(String k:new String[]{"last_attempt","last_error","last_removed","last_restored","last_cleanup"}){
            long at=prefs.p.getLong(k,0);
            String label=Lang.persian(this)?new String[]{"آخرین تلاش","آخرین خطا","آخرین حذف","آخرین بازیابی","آخرین پاک‌سازی"}[Arrays.asList("last_attempt","last_error","last_removed","last_restored","last_cleanup").indexOf(k)]:k.replace('_',' ');
            note(label+"  "+(at==0?"—":when(at)));
        }
        note(l("Consecutive errors ","خطاهای پی‌درپی ")+prefs.p.getLong("failures",0));
        long last=prefs.p.getLong("last_check",0);
        note(l("Last successful check ","آخرین بررسی موفق ")+(last==0?"—":when(last)));
        try(Cursor c=query("SELECT COUNT(*) FROM removed WHERE pending=1 OR restore_base>=0")){
            c.moveToFirst();note(l("Unfinished operations ","عملیات ناتمام ")+c.getInt(0));
        }
        button(l("Check database","بررسی دیتابیس"),()->new Thread(()->{
            try(Cursor c=query("PRAGMA quick_check")){c.moveToFirst();String t=c.getString(0);onUi(()->toast(t));}
            catch(RuntimeException e){onUi(()->toast("Error"));}
        }).start());
        note(Build.MANUFACTURER+" · "+Build.MODEL+"\n"+l("Samsung: Never sleeping apps\nXiaomi: Autostart and No restrictions\nHuawei: App launch → Manage manually\nOther: check background battery permissions.",
        "سامسونگ: برنامه‌های بدون خواب\nشیائومی: شروع خودکار و بدون محدودیت\nهواوی: اجرای برنامه، مدیریت دستی\nسایر گوشی‌ها: مجوز باتری پس‌زمینه را بررسی کنید."));
        button(l("App settings","تنظیمات برنامه"),()->startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName()))));
        button(l("Refresh","تازه‌سازی"),this::rebuild);
    }
    void privacy(){
        content.addView(ui.switchRow(l("App lock","قفل برنامه"),l("Use device authentication","احراز هویت دستگاه"),prefs.p.getBoolean("lock",false),(b,on)->{
            if(on&&!getSystemService(KeyguardManager.class).isDeviceSecure()){toast(l("Set a device lock first","ابتدا قفل دستگاه را فعال کنید"));rebuild();return;}
            prefs.p.edit().putBoolean("lock",on).apply();if(on){relock();finishAffinity();}
        }));
        content.addView(ui.switchRow(l("Hide previews and screenshots","مخفی کردن پیش‌نمایش و تصویر صفحه"),null,prefs.p.getBoolean("hide",false),(b,on)->{
            prefs.p.edit().putBoolean("hide",on).apply();finishAffinity();
        }));
        content.addView(ui.switchRow(l("Sender history","ثبت سابقه فرستنده‌ها"),null,prefs.p.getBoolean("history_enabled",true),(v,on)->prefs.p.edit().putBoolean("history_enabled",on).apply()));
        content.addView(ui.switchRow(l("Mask senders","پنهان کردن فرستنده‌ها"),null,prefs.p.getBoolean("mask_sender",false),(v,on)->prefs.p.edit().putBoolean("mask_sender",on).apply()));
        button(l("History retention","مدت نگهداری سابقه"),()->choose(title(),new String[]{"1","7","30","90"},i->{
            prefs.p.edit().putLong("history_days",new int[]{1,7,30,90}[i]).apply();vault.purge();
        }));
        button(l("Auto-lock","قفل خودکار"),()->choose(title(),new String[]{"0 s","30 s","60 s","300 s"},i->prefs.p.edit().putLong("lock_ms",new long[]{0,30000,60000,300000}[i]).apply()));
        button(l("Clear activity","پاک کردن فعالیت"),()->confirm(title(),()->vault.getWritableDatabase().delete("activity",null,null)));
        button(l("Clear reports and sender history","پاک کردن گزارش‌ها و سابقه فرستنده"),()->confirm(title(),vault::clearReport));
        button(l("Clear learning","پاک کردن یادگیری"),()->confirm(title(),vault::forget));
        note(l("Sender decisions stay on this phone for up to 90 days. Tap a masked preview to reveal it.","سابقهٔ تصمیم‌های فرستنده تا ۹۰ روز روی گوشی می‌ماند. برای نمایش متن مخفی روی آن بزنید."));
        note(l("Exports active rules, lists, thresholds, delay, retention and detection options. Excludes SIM exclusions, message bodies, history, lock and learning votes. Use a unique passphrase.","خروجی شامل قوانین فعال، فهرست‌ها، آستانه‌ها، تأخیر، نگهداری و تنظیمات تشخیص است. استثناهای سیم‌کارت، پیام‌ها، تاریخچه، قفل و رأی‌ها منتقل نمی‌شوند."));
        button(l("Encrypted export","خروجی رمزگذاری‌شده"),()->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,"Hush.settings"),42));
        button(l("Import settings","ورود تنظیمات"),()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"),43));
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if((request!=42&&request!=43)||result!=RESULT_OK||data==null||data.getData()==null)return;
        EditText password=new EditText(this);password.setInputType(129);
        dialog(l("Passphrase • 12+ characters","گذرواژه • حداقل ۱۲ نویسه")).setView(password).setPositiveButton(R.string.apply_choice,(d,w)->{
            String key=password.getText().toString();
            if(key.length()<12){toast(l("Too short","خیلی کوتاه"));return;}
            new Thread(()->{
                try{
                    if(request==43){
                        String summary=Transfer.execute(this,data.getData(),key,false,true);
                        onUi(()->confirm(summary,()->new Thread(()->{
                            try{
                                checkpoint("Import");Transfer.run(this,data.getData(),key,false);
                                onUi(()->toast(l("Imported","تنظیمات وارد شد")));
                            }catch(Exception e){onUi(()->toast(l("Import failed","ورود ناموفق")));}
                        }).start()));
                        return;
                    }
                    Transfer.run(this,data.getData(),key,true);
                    onUi(()->toast(l("Done","انجام شد")));
                }catch(Exception e){onUi(()->toast(l("Check file and passphrase","فایل و گذرواژه را بررسی کنید")));}
            }).start();
        }).show();
    }

    void minutes(java.util.function.LongConsumer use){
        EditText field=new EditText(this);field.setInputType(2);field.setHint("1–1440");
        dialog(l("Minutes","دقیقه")).setView(field).setPositiveButton(R.string.apply_choice,(d,w)->{
            try{int n=Integer.parseInt(field.getText().toString());if(n<1||n>1440)throw new NumberFormatException();use.accept(n*60000L);}
            catch(NumberFormatException e){toast("1–1440");}
        }).show();
    }
    void senderLog(String sender,int pos){
        StringBuilder text=new StringBuilder();int count=0;
        try(Cursor c=query("SELECT at,kind,actual,category,sub FROM history WHERE sender=? ORDER BY id DESC LIMIT 100 OFFSET "+pos,sender)){
            while(c.moveToNext()){
                text.append(date("d MMM HH:mm",c.getLong(0))).append(" · ").append(c.getString(1))
                    .append(" → ").append(c.isNull(2)?"—":c.getString(2)).append(" · ").append(c.getString(3))
                    .append(" · SIM ").append(c.getInt(4)).append("\n");count++;
            }
        }
        if(pos==0)try(Cursor c=query("SELECT action,at FROM decisions WHERE code=? ORDER BY id DESC LIMIT 20",MessageIdentity.fingerprint(sender,""))){
            text.append("\n").append(l("Recorded actions","اقدام‌های ثبت‌شده")).append("\n");
            while(c.moveToNext())text.append(date("d MMM HH:mm",c.getLong(1))).append(" · ").append(c.getString(0)).append("\n");
        }
        AlertDialog.Builder b=dialog(mask(sender)).setMessage(text);
        if(count==100)b.setPositiveButton(l("Next","بعدی"),(d,w)->senderLog(sender,pos+100));
        if(pos>0)b.setNegativeButton(l("Previous","قبلی"),(d,w)->senderLog(sender,pos-100));
        b.show();
    }
    void profiles(){
        String[] names=l("Conservative|Balanced|Strict|Quarantine only|Repeat ads only","محافظه‌کار|متعادل|سخت‌گیر|فقط قرنطینه|فقط تبلیغات تکراری").split("\\|");
        for(int j=0;j<names.length;j++){
            int i=j;button(names[i],()->confirm(names[i],()->{
                checkpoint("Profile");Cleaner.startFromNow(this);
                prefs.sensitivity(Math.min(2,i<3?i:1));prefs.thresholds(i==0?45:35,i==0?85:i==2?50:60);
                prefs.p.edit().putLong("delay",i==3?-1:0).putBoolean("repeat_only",i==4).apply();
                vault.getWritableDatabase().delete("delay",null,null);toast(names[i]);
            }));
        }
        button(l("Save current profile","ذخیره پروفایل فعلی"),()->{
            EditText name=new EditText(this);
            dialog(title()).setView(name).setPositiveButton(R.string.apply_choice,(d,w)->{
                String n=name.getText().toString().trim();if(n.isEmpty())return;
                prefs.p.edit().putString("profile_"+n,SettingsLog.snapshot(this)).apply();rebuild();
            }).show();
        });
        for(String k:prefs.p.getAll().keySet())if(k.startsWith("profile_"))button(k.substring(8),()->choose(k.substring(8),
            new String[]{l("Apply","اعمال"),l("Delete","حذف")},i->confirm(k.substring(8),()->{
                if(i==0)SettingsLog.apply(this,prefs.p.getString(k,"{}"));else prefs.p.edit().remove(k).apply();rebuild();
            })));
        note(l("Protected categories always stay. Other categories can be made safer.","دسته‌های محافظت‌شده حفظ می‌شوند. برای بقیه می‌توانید محدودیت اضافه کنید."));
        for(Rules.Category category:Rules.Category.values()){
            String key="category_"+category;
            if(category==Rules.Category.ADS||category==Rules.Category.UNKNOWN)button(categoryLabel(category)+" · "+prefs.p.getString(key,"Auto"),()->choose(title(),
                new String[]{l("Automatic","خودکار"),actions()[0],actions()[1]},i->{
                    checkpoint("Category");Cleaner.startFromNow(this);prefs.p.edit().putString(key,new String[]{"","KEEP","REVIEW"}[i]).apply();rebuild();
                }));
            else note("✓ "+categoryLabel(category));
        }
    }
    void changes(){
        note(l("Cancelled removals (30 days) ","لغو حذف در ۳۰ روز ")+vault.sum("cancelled",30));
        button(l("Clear settings history","پاک کردن تاریخچه تنظیمات"),()->confirm(title(),()->{
            vault.getWritableDatabase().delete("journal",null,null);rebuild();
        }));
        try(Cursor c=query("SELECT name,at,settings FROM journal ORDER BY id DESC LIMIT 40")){
            while(c.moveToNext()){
                String data=c.getString(2);
                button(c.getString(0)+" · "+when(c.getLong(1)),()->confirm(l("Restore these settings?","بازگردانی تنظیمات؟"),()->{
                    SettingsLog.apply(this,data);rebuild();
                }));
            }
        }
        try(Cursor c=query("SELECT at,COUNT(*) FROM keep_undo GROUP BY at ORDER BY at DESC LIMIT 30")){
            while(c.moveToNext()){
                long id=c.getLong(0);
                button(l("Reopen in quarantine ","بازگشت به قرنطینه ")+c.getInt(1)+" · "+when(id),()->confirm(title(),()->new Thread(()->{
                    Cleaner.LOCK.lock();try{vault.reopen(new SmsStore(this),id);}finally{Cleaner.LOCK.unlock();}
                    onUi(this::rebuild);
                }).start()));
            }
        }
        try(Cursor c=query("SELECT batch,COUNT(*) FROM removed WHERE batch>0 AND pending=0 GROUP BY batch ORDER BY batch DESC LIMIT 30")){
            while(c.moveToNext()){
                long id=c.getLong(0);
                button(l("Restore group ","بازیابی گروه ")+c.getInt(1)+" · "+when(id),()->confirm(title(),()->new Thread(()->{
                    int[] counts=Restorer.batch(this,id);onUi(()->{toast(getString(R.string.batch_result,counts[0],counts[1]));rebuild();});
                }).start()));
            }
        }
        button(l("Undo message removals","بازگردانی پیام‌های حذف‌شده"),()->go(4));
        button(l("Correct learning","اصلاح یادگیری"),()->startActivity(new Intent(this,LearningActivity.class)));
    }
    void recovery(){
        note(l("Pending removals ","حذف‌های در صف ")+vault.delayCount());
        note(l("Database size ","اندازه دیتابیس ")+getDatabasePath("vault.db").length()/1024+" KiB");
        try(Cursor c=query("SELECT COUNT(*) FROM removed WHERE pinned=1")){c.moveToFirst();note(l("Pinned backups ","پشتیبان‌های محافظت‌شده ")+c.getInt(0));}
        button(l("Check operations","بررسی عملیات"),()->new Thread(()->{Cleaner.maintenance(this);onUi(this::rebuild);}).start());
        button(sections()[4],()->go(4));button(sections()[6],()->go(6));
        for(Vault.Item item:vault.items("pending=1 OR restore_base>=0",null,"_id DESC LIMIT 50 OFFSET "+offset,0)){
            note(mask(item.sender)+" · "+when(item.date));content.addView(preview(item.body,14,ui.sub,4));
            if(item.pending==1)continue;
            button(l("Compare with inbox","مقایسه با صندوق"),()->new Thread(()->{
                int count=new SmsStore(this).matches(item);
                onUi(()->{
                    if(count<0){toast(l("Inbox unavailable","صندوق در دسترس نیست"));return;}
                    String message=l("Identical inbox messages ","پیام‌های یکسان در صندوق ")+count+" · "+l("Before restore ","قبل از بازیابی ")+item.restoreBase;
                    dialog(message).setMessage(l("Close this operation and retain a pinned backup. Retry only after checking your inbox.","عملیات بسته و نسخه پشتیبان سنجاق می‌شود. قبل از تلاش دوباره صندوق را بررسی کنید."))
                       .setPositiveButton(R.string.apply_choice,(d,w)->{
                           vault.closeAmbiguous(item.id);
                           rebuild();
                       }).setNegativeButton(R.string.cancel,null).show();
                });
            }).start());
        }
        pages();
    }
    void campaigns(){
        note(l("Similar advertising candidates over seven days. No message bodies are stored here.","پیام‌های تبلیغاتی مشابه در هفت روز اخیر. متن در این قسمت ذخیره نمی‌شود."));
        try(Cursor c=query("SELECT shape,COUNT(*),COUNT(DISTINCT sender),MAX(at) FROM campaigns WHERE at>? GROUP BY shape HAVING COUNT(*)>=2 ORDER BY 2 DESC LIMIT 50 OFFSET "+offset,Long.toString(System.currentTimeMillis()-604800000L))){
            while(c.moveToNext()){
                String shape=c.getString(0);boolean held=prefs.p.getBoolean("hold_"+shape,false);
                note("#"+shape.substring(0,8)+" · "+c.getInt(1)+l(" texts from "," پیام از ")+c.getInt(2)+l(" senders"," فرستنده")+" · "+when(c.getLong(3)));
                if(c.getInt(1)>=3&&!held)note(l("Suggested rule: review repeated offers","پیشنهاد قانون برای بررسی تبلیغ تکراری"));
                button(held?l("Resume normal rules","بازگشت به قوانین"):l("Review future matches","قرنطینه موارد مشابه"),()->{
                    checkpoint("Campaign");Cleaner.startFromNow(this);prefs.p.edit().putBoolean("hold_"+shape,!held).apply();rebuild();
                });
                button(l("Find examples","مشاهده نمونه‌ها"),()->new Thread(()->{
                    List<SmsStore.Msg> found=new ArrayList<>();
                    for(SmsStore.Msg m:new SmsStore(this).newest(1250))if(Vault.shape(m.body).equals(shape)&&found.size()<10)found.add(m);
                    for(Vault.Item item:vault.list(300))if(Vault.shape(item.body).equals(shape)&&found.size()<10){
                        SmsStore.Msg m=new SmsStore.Msg();m.sender=item.sender;m.body=item.body;found.add(m);
                    }
                    onUi(()->{
                        LinearLayout box=ui.column();ScrollView sv=new ScrollView(this);sv.addView(box);
                        for(SmsStore.Msg m:found)box.addView(preview(mask(m.sender)+" · "+m.body,14,ui.text,4));
                        dialog(title()).setView(sv).setPositiveButton(l("Create rule","ساخت قانون"),(d,w)->editor("")).show();
                    });
                }).start());
            }
        }
        pages();
    }
}
