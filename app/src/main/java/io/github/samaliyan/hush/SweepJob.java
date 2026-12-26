package io.github.samaliyan.hush;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.provider.Telephony;

/**
 * Runs a cleaning pass whenever the message store changes (Android starts it; nothing keeps running in
 * the background). A content-change job runs once, so it schedules itself again after each run. It cannot
 * survive a restart by itself; {@link BootReceiver} and the app schedule it again.
 */
public final class SweepJob extends JobService {
    private static final int ID = 7001;
    /** Later checks after an advertising text was not found at once (30 s, 2 min, 10 min). */
    private static final int[] FOLLOW_UP_IDS = {7002, 7003, 7004};
    private static final long[] FOLLOW_UP_DELAYS = {30_000L, 120_000L, 600_000L};
    /** A pass every 15 minutes, in case a change of the store was not reported. Survives restarts. */
    private static final int PERIODIC_ID = 7010;

    static void schedule(Context c) {
        schedule(c, false);
    }

    /**
     * @param again the watcher job itself has just run and must be set up again. Otherwise it is only set up when
     *              it is not waiting already: setting it up again would drop a store change it has seen but not run yet.
     */
    static void schedule(Context c, boolean again) {
        try {
            JobScheduler js = c.getSystemService(JobScheduler.class);
            if (js == null) return;
            if (again || js.getPendingJob(ID) == null) {
                JobInfo job = new JobInfo.Builder(ID, new ComponentName(c, SweepJob.class))
                        .addTriggerContentUri(new JobInfo.TriggerContentUri(Telephony.Sms.CONTENT_URI,
                                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                        .addTriggerContentUri(new JobInfo.TriggerContentUri(Telephony.MmsSms.CONTENT_URI,
                                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                        .setTriggerContentUpdateDelay(300)
                        .setTriggerContentMaxDelay(2000)
                        .build();
                js.schedule(job);
            }
            if (js.getPendingJob(PERIODIC_ID) == null) {
                js.schedule(new JobInfo.Builder(PERIODIC_ID, new ComponentName(c, SweepJob.class))
                        .setPeriodic(15 * 60_000L)
                        .setPersisted(true)
                        .build());
            }
        } catch (Exception ignored) {
            // the next incoming message schedules it again
        }
    }

    static void wake(Context c,long ms){
        try {
            JobScheduler js=c.getSystemService(JobScheduler.class);
            if(js==null)return;
            JobInfo previous=js.getPendingJob(7022);
            long due=System.currentTimeMillis()+ms;
            if(previous!=null && previous.getExtras().getLong("due")>System.currentTimeMillis()
                    && previous.getExtras().getLong("due")<=due)return;
            android.os.PersistableBundle options=new android.os.PersistableBundle();
            options.putLong("due",due);
            js.schedule(new JobInfo.Builder(7022,new ComponentName(c,SweepJob.class))
                    .setMinimumLatency(ms).setOverrideDeadline(ms+15000).setExtras(options).setPersisted(true).build());
        } catch(RuntimeException ignored){ /* periodic sweep remains active */ }
    }

    static void scheduleFollowUps(Context c) {
        try {
            JobScheduler js = c.getSystemService(JobScheduler.class);
            if (js == null) return;
            for (int i = 0; i < FOLLOW_UP_IDS.length; i++) {
                js.schedule(new JobInfo.Builder(FOLLOW_UP_IDS[i], new ComponentName(c, SweepJob.class))
                        .setMinimumLatency(FOLLOW_UP_DELAYS[i])
                        .setOverrideDeadline(FOLLOW_UP_DELAYS[i] + 60_000L)
                        .build());
            }
        } catch (Exception ignored) {
            // the periodic pass still runs
        }
    }

    private static int trigger(int id) {
        if (id == PERIODIC_ID) return R.string.by_periodic;
        for (int f : FOLLOW_UP_IDS) if (id == f) return R.string.by_later_check;
        return R.string.by_store_change;
    }

    @Override public boolean onStartJob(final JobParameters params) {
        new Thread(() -> {
            try {
                if (params.getJobId() == PERIODIC_ID) {
                    Cleaner.maintenance(this);        // copies are kept for 7 days, also when nobody opens the app
                    Notices.checkHealth(this);
                }
                Cleaner.autoPass(this, trigger(params.getJobId()));
            } catch (Throwable ignored) {
                // permission taken away meanwhile
            } finally {
                jobFinished(params, false);
                if (params.getJobId() == ID) schedule(getApplicationContext(), true);
            }
        }, "hush-sweep").start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        if (params.getJobId() == ID) {
            schedule(getApplicationContext(), true);
            return false;
        }
        return true;        // a later check or the periodic pass: run it again
    }
}
