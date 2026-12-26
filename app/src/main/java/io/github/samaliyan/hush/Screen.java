package io.github.samaliyan.hush;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Base of every screen: a scrolling column with a title (and a back arrow on inner screens). */
abstract class Screen extends Activity {
    Ui ui;
    LinearLayout content;
    private ScrollView scroll;

    /** Screen title, or null for the main screen (it draws its own header). */
    abstract String title();

    /** Fills {@link #content}. Called on open and on {@link #rebuild()}. */
    abstract void build();

    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(Lang.wrap(base));
    }

    private static int visible;
    private static boolean unlocked;
    static void relock(){unlocked=false;}
    private static long hiddenAt;
    private Runnable pendingClear;
    void verifyClear(Runnable run){
        if(!new Prefs(this).p.getBoolean("lock",false)){run.run();return;}
        android.content.Intent intent=getSystemService(android.app.KeyguardManager.class).createConfirmDeviceCredentialIntent("Hush",null);
        if(intent!=null){pendingClear=run;startActivityForResult(intent,823);}
    }
    private final android.content.BroadcastReceiver screenOff=new android.content.BroadcastReceiver(){
        @Override public void onReceive(android.content.Context c,android.content.Intent intent){
            if(android.content.Intent.ACTION_SCREEN_OFF.equals(intent.getAction())&&new Prefs(c).p.getBoolean("lock",false)){
                unlocked=false;hiddenAt=0;finishAffinity();
            }
        }
    };
    @Override protected void onDestroy(){
        unregisterReceiver(screenOff);super.onDestroy();
    }
    private boolean prompting;

    @Override protected void onStart(){
        super.onStart();
        if(visible++==0&&hiddenAt!=0&&android.os.SystemClock.elapsedRealtime()-hiddenAt>=new Prefs(this).p.getLong("lock_ms",0))unlocked=false;
        hiddenAt=0;
        Prefs prefs=new Prefs(this);
        if(prefs.p.getBoolean("hide",false)||prefs.p.getBoolean("lock",false))
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        if(prefs.p.getBoolean("lock",false)&&!unlocked){
            scroll.setVisibility(android.view.View.INVISIBLE);
            if(prompting)return;
            prompting=true;
            if(android.os.Build.VERSION.SDK_INT>=30){
                new android.hardware.biometrics.BiometricPrompt.Builder(this).setTitle("Hush")
                    .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
                            |android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                    .build().authenticate(new android.os.CancellationSignal(),getMainExecutor(),
                        new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback(){
                            @Override public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult result){
                                if(isDestroyed()||isFinishing())return;
                                prompting=false;unlocked=true;scroll.setVisibility(android.view.View.VISIBLE);
                            }
                            @Override public void onAuthenticationError(int code,CharSequence reason){
                                if(!isDestroyed()&&!isFinishing())finishAffinity();
                            }
                        });
                return;
            }
            android.app.KeyguardManager manager=getSystemService(android.app.KeyguardManager.class);
            android.content.Intent prompt=manager.createConfirmDeviceCredentialIntent("Hush",null);
            if(prompt==null){finishAffinity();return;}
            startActivityForResult(prompt,822);
        }
    }
    @Override protected void onStop(){
        if(--visible==0&&!isChangingConfigurations())hiddenAt=android.os.SystemClock.elapsedRealtime();
        super.onStop();
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if(request==823){
            Runnable action=pendingClear;pendingClear=null;
            if(result==RESULT_OK&&action!=null){unlocked=true;hiddenAt=0;action.run();}
            return;
        }
        if(request!=822)return;
        prompting=false;hiddenAt=0;
        if(result!=RESULT_OK){finishAffinity();return;}
        unlocked=true;
        scroll.setVisibility(android.view.View.VISIBLE);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        registerReceiver(screenOff,new android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF),android.content.Context.RECEIVER_NOT_EXPORTED);
        getWindow().getDecorView().setLayoutDirection(getResources().getConfiguration().getLayoutDirection());
        ui = new Ui(this);
        ui.applyWindow(this);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        int side = Math.max(ui.dp(16), (getResources().getDisplayMetrics().widthPixels - ui.dp(640)) / 2);
        content = ui.column();
        content.setPadding(side, ui.dp(8), side, ui.dp(32));
        scroll.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
        // keep content clear of the status and navigation bars (Android 15 draws edge to edge)
        scroll.setOnApplyWindowInsetsListener((v, in) -> {
            @SuppressWarnings("deprecation") int top = in.getSystemWindowInsetTop();
            @SuppressWarnings("deprecation") int bottom = in.getSystemWindowInsetBottom();
            v.setPadding(0, top, 0, bottom);
            return in;
        });
        rebuild();
    }

    /** Builds the screen again, keeping the scroll position. */
    void rebuild() {
        final int y = scroll.getScrollY();
        content.removeAllViews();
        String t = title();
        if (t != null) content.addView(header(t));
        build();
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    private LinearLayout header(String t) {
        LinearLayout h = new LinearLayout(this);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(0, ui.dp(6), 0, ui.dp(6));
        TextView back = ui.text("‹", 30, ui.text, Ui.REGULAR);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription(getString(R.string.back));
        Ui.role(back, android.widget.Button.class.getName());
        back.setBackground(ui.ripple(null, 0));
        back.setOnClickListener(v -> finish());
        h.addView(back, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        TextView title = ui.text(t, 22, ui.text, Ui.MEDIUM);
        title.setPaddingRelative(ui.dp(4), 0, 0, 0);
        Ui.heading(title);
        h.addView(title);
        return h;
    }

    /** Runs on the UI thread if the screen is still open. */
    void onUi(Runnable r) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) r.run();
        });
    }

    /** "just now", "5 min ago", "Today 14:20" … In Persian with the Persian calendar. */
    String when(long t) {
        long d = System.currentTimeMillis() - t;
        if (d < 60_000) return getString(R.string.just_now);
        if (d < 3600_000) return getString(R.string.min_ago, (int) (d / 60_000));
        String time = date("HH:mm", t);
        java.util.Calendar now = java.util.Calendar.getInstance(), c = java.util.Calendar.getInstance();
        c.setTimeInMillis(t);
        if (sameDay(now, c)) return getString(R.string.today_at, time);
        now.add(java.util.Calendar.DAY_OF_YEAR, -1);
        if (sameDay(now, c)) return getString(R.string.yesterday_at, time);
        return date("d MMMM yyyy", t) + " · " + time;
    }

    private static boolean sameDay(java.util.Calendar a, java.util.Calendar b) {
        return a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR)
                && a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR);
    }

    String mask(String sender){return new Prefs(this).p.getBoolean("mask_sender",false)?"••••":sender;}
    String categoryLabel(Rules.Category category){
        return Lang.persian(this)?new String[]{"احراز هویت","بانک","سفارش","تحویل","پزشکی","دولتی","پرداخت","شخصی","تبلیغ","ترکیبی","مشکوک","ناشناخته"}[category.ordinal()]:category.name();
    }
    TextView preview(String body,int size,int color,int lines){
        boolean hide=new Prefs(this).p.getBoolean("hide",false);
        TextView text=ui.messageText(hide?"••••":body,size,color,lines);
        if(hide)text.setOnClickListener(v->{
            text.setText("••••".contentEquals(text.getText())?body:"••••");
            text.postDelayed(()->text.setText("••••"),10000);
        });
        return text;
    }

    void explain(Rules.Assessment a) {
        String[] parts = getResources().getStringArray(R.array.components);
        StringBuilder text=new StringBuilder();
        for(int i=0;i<a.parts.length;i++) if(a.parts[i]!=0)
            text.append(getString(R.string.component,parts[i],a.parts[i])).append("\n");
        if(text.length()==0) text.append(getString(R.string.direct_rule)).append("\n");
        text.append(getString(R.string.totals,a.raw,a.score)).append("\n")
                .append(getString(Lang.reason(a.verdict.reason))).append("\n");
        Prefs p=new Prefs(this);
        text.append(Lang.persian(this)?new String[]{"اطمینان کم","اطمینان متوسط","اطمینان زیاد"}[a.confidence()]:
                new String[]{"Low confidence","Medium confidence","High confidence"}[a.confidence()]).append("\n");
        text.append(getString(R.string.bands,a.reviewThreshold<0?p.reviewAt():a.reviewThreshold,a.removeThreshold<0?p.removeAt():a.removeThreshold));
        text.append("\n").append(categoryLabel(a.category)).append(" · ").append(a.original).append(" → ").append(a.action);
        if(!a.rule.isEmpty())text.append(" #").append(a.rule);
        new android.app.AlertDialog.Builder(this,ui.dialogTheme()).setTitle(R.string.explain)
                .setMessage(text).setPositiveButton(android.R.string.ok,null).show();
    }

    void explain(SmsStore.Msg m) {
        Prefs p=new Prefs(this);
        SmsStore.Contact contact=new SmsStore(this).contact(m.sender);
        Rules.Assessment decision=p.at(p.rules(),Vault.get(this),m,
                contact==SmsStore.Contact.YES || contact==SmsStore.Contact.FAILED,p.plans());
        if (Vault.get(this).protectedSms(m) || p.legacyRestored(m))
            decision=new Rules.Assessment(Rules.Action.KEEP, Rules.Reason.PROTECTED,0,0);
        explain(decision);
    }

    String date(String pattern, long t) {
        android.icu.util.ULocale l = Lang.persian(this) ? new android.icu.util.ULocale("fa_IR@calendar=persian") : android.icu.util.ULocale.ENGLISH;
        return new android.icu.text.SimpleDateFormat(pattern, l).format(new java.util.Date(t));
    }
}
