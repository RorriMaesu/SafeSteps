package com.safesteps.app;

import android.app.Instrumentation;
import android.content.*;
import android.net.*;
import android.os.SystemClock;
import org.json.JSONObject;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Opt-in integration test with disposable device identities and synthetic coordinates only. */
final class CloudPhoneTest {
    static void until(BooleanSupplier predicate,int seconds,String description)throws Exception{
        long end=SystemClock.elapsedRealtime()+seconds*1000L;
        while(!predicate.getAsBoolean() && SystemClock.elapsedRealtime()<end)Thread.sleep(200);
        PhoneSmoke.check(predicate.getAsBoolean(),description);
    }
    private static boolean usesCellular(ConnectivityManager manager){
        NetworkCapabilities caps=manager.getNetworkCapabilities(manager.getActiveNetwork());
        return caps!=null && caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }
    static void run(Instrumentation test,android.app.Activity screen,Family child,Family other)throws Exception{
        Context ctx=test.getTargetContext(); Family parent=new Family(ctx);
        PhoneSmoke.check(parent.str("role").isEmpty(),"Use a clean emulator profile.");
        ConnectivityManager network=ctx.getSystemService(ConnectivityManager.class);
        // The live Firebase writes and reads below verify reachability on the cellular transport.
        until(()->usesCellular(network),90,"active cellular route with Wi-Fi off");
        Intent receiver=new Intent(ctx,FamilyService.class);
        try{
            parent.prefs.edit().putBoolean("cloudMode",true).putString("role","parent").commit();
            parent.saveFence(Arrays.asList(new Boundary.Point(.01,.01),new Boundary.Point(.012,.01),
                    new Boundary.Point(.012,.012),new Boundary.Point(.01,.012)));
            String invitation=CloudWalk.invite(parent);
            String replacement=CloudWalk.invite(parent);
            PhoneSmoke.check(!invitation.equals(replacement),"requesting again gives a fresh invitation");
            invitation=replacement;
            CloudWalk.join(child,invitation);CloudWalk.join(child,invitation);
            PhoneSmoke.check(child.fence().size()==4,"downloaded encrypted boundary");
            try{CloudWalk.join(other,invitation);throw new AssertionError("an invite accepted two children");}catch(FirebaseClient.Denied expected){}
            child.prefs.edit().putString("fix",Family.json("lat",.011,"lon",.011,"accuracy",4,"time",System.currentTimeMillis()).toString())
                    .putString("zone","INSIDE").commit();child.addEvent("SOS");
            CloudWalk.childSync(child,true);
            PhoneSmoke.check(child.num("sosDelivered")==0 && Family.array(child.str("pending")).length()==1,"upload alone never acknowledges SOS");
            test.runOnMainSync(()->ctx.startForegroundService(receiver));
            until(()->parent.num("ack")==1,45,"receiver reads queued SOS");
            PhoneSmoke.check(Math.abs(Family.object(parent.str("fix")).getDouble("lat")-.011)<.000001,"latest position");
            until(()->!parent.str("lastReceiptSent").isEmpty(),25,"parent receipt stored");
            CloudWalk.childSync(child,true);CloudWalk.childSync(child,true);
            PhoneSmoke.check(child.num("sosDelivered")>0 && Family.array(parent.str("history")).length()==1,"one SOS and acknowledged delivery");
            PhoneSmoke.check(child.num("seenSOS")==0 && parent.acknowledge("SOS",child.num("lastSOS")),"receipt is independent of human review");
            syncUntil(child,()->child.num("seenSOS")==child.num("lastSOS"),"human acknowledgment over Firebase");
            long old=parent.num("confirmedRevision");parent.saveFence(parent.fence());
            PhoneSmoke.check(parent.num("confirmedRevision")==old && old<parent.num("revision"),"edit waits for the child");
            syncUntil(child,()->parent.num("confirmedRevision")==parent.num("revision"),"matching boundary revision over Firebase");
            test.runOnMainSync(()->ctx.stopService(receiver));until(()->!FamilyService.running,5,"stop receiver");
            ChildLink.network.submit(()->{}).get(30,java.util.concurrent.TimeUnit.SECONDS);
            CloudWalk.revoke(parent);
            child.addEvent("SOS");
            ChildLink.sync(child);ChildLink.network.submit(()->{}).get(40,java.util.concurrent.TimeUnit.SECONDS);
            PhoneSmoke.check(child.flag("pairingLost") && Family.array(child.str("pending")).length()==1,
                    "revoked pairing identified while undelivered SOS stays visible");
            String fresh=CloudWalk.invite(parent);
            CloudWalk.join(child,fresh);
            PhoneSmoke.check(!child.flag("pairingLost") && child.fence().size()==4 && Family.array(child.str("pending")).length()==0,
                    "new invitation restores family access and excludes old reports");
            CloudWalk.revoke(parent);
            // The default app preferences must belong to the child for Android to run its real delivery job.
            test.runOnMainSync(screen::finish);test.waitForIdleSync();
            backgroundDelivery(test,parent,other,network);
        }finally{
            ctx.stopService(receiver);
            try{for(Family owner:Arrays.asList(parent,other))
                if(!"child".equals(owner.str("role")) && (!owner.str("cloudCode").isEmpty() || !owner.str("draftCode").isEmpty()))CloudWalk.revoke(owner);}
            finally{for(Family f:Arrays.asList(child,other,parent)){
                if(!f.str("fbUid").isEmpty())new FirebaseClient(f).deleteIdentity();
                f.prefs.edit().clear().commit();
            }}
        }
    }
    private static void syncUntil(Family child,BooleanSupplier done,String description)throws Exception{
        long end=SystemClock.elapsedRealtime()+50000;
        while(!done.getAsBoolean() && SystemClock.elapsedRealtime()<end){CloudWalk.childSync(child,true);Thread.sleep(1200);}
        PhoneSmoke.check(done.getAsBoolean(),description);
    }
    private static void shell(Instrumentation test,String command)throws Exception{
        try(java.io.InputStream in=new android.os.ParcelFileDescriptor.AutoCloseInputStream(test.getUiAutomation().executeShellCommand(command))){
            byte[] buffer=new byte[1024];while(in.read(buffer)!=-1){}
        }
    }
    private static void backgroundDelivery(Instrumentation test,Family device,Family parent,ConnectivityManager network)throws Exception{
        Context ctx=test.getTargetContext();
        parent.prefs.edit().putString("role","parent").commit();
        CloudWalk.join(device,CloudWalk.invite(parent));
        android.app.job.JobScheduler jobs=ctx.getSystemService(android.app.job.JobScheduler.class);
        try{
            shell(test,"svc data disable");
            until(()->network.getActiveNetwork()==null,30,"cellular disconnected with Wi-Fi off");
            ChildLink.record(ctx,device,"SOS");ChildLink.record(ctx,device,"STOP");
            PhoneSmoke.check(!WalkService.running && device.num("sosDelivered")==0 && jobs.getPendingJob(DeliveryJob.ID)!=null,
                    "offline SOS persisted and scheduled with no walk running");
            shell(test,"svc data enable");
            until(()->usesCellular(network),90,"cellular route restored");
            // Advance Android's job timing while the child activity stays closed.
            long end=SystemClock.elapsedRealtime()+100_000;
            while(device.num("sosDelivered")==0 && SystemClock.elapsedRealtime()<end){
                shell(test,"cmd jobscheduler run -f com.safesteps.app "+DeliveryJob.ID);
                Thread.sleep(2500);
                CloudWalk.parentSync(parent,new ArrayList<>());
            }
            PhoneSmoke.check(device.num("sosDelivered")>0 && Family.array(device.str("pending")).length()==0 &&
                    Family.array(parent.str("history")).length()==2 && !parent.flag("remoteActive"),"background SOS and end-walk receipt over restored cellular");
        }finally{shell(test,"svc data enable");jobs.cancel(DeliveryJob.ID);}
    }
}
