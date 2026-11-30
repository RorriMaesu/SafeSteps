package com.safesteps.app;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/** Delivers stored walk events. This job never starts GPS or the walk service. */
public final class DeliveryJob extends JobService {
    static final int ID=3101;
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile JobParameters current;

    private static boolean needed(Family f) {
        return CloudWalk.enabled(f) && "child".equals(f.str("role")) && !f.flag("pairingLost")
                && Family.array(f.str("pending")).length()>0;
    }
    static void ensure(Context context,Family family) {
        if(!needed(family))return;
        JobScheduler scheduler=context.getSystemService(JobScheduler.class);
        if(scheduler.getPendingJob(ID)!=null)return;
        scheduler.schedule(new JobInfo.Builder(ID,new ComponentName(context,DeliveryJob.class))
                .setPersisted(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(30_000).setBackoffCriteria(30_000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
    }
    @Override public boolean onStartJob(JobParameters params) {
        Family family=new Family(this);
        if(!needed(family))return false;
        current=params;
        ChildLink.network.execute(()->{
            if(current!=params)return;
            if(needed(family))ChildLink.syncOnce(family);
            main.post(()->{
                if(current!=params)return;
                current=null;
                jobFinished(params,needed(family));
            });
        });
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) {
        current=null;
        return needed(new Family(this));
    }
}
