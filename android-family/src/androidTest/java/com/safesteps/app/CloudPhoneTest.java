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
    static void run(Instrumentation test,Family child,Family other)throws Exception{
        Context ctx=test.getTargetContext(); Family parent=new Family(ctx);
        PhoneSmoke.check(parent.str("role").isEmpty(),"Use a clean emulator profile.");
        ConnectivityManager network=ctx.getSystemService(ConnectivityManager.class);
        until(()->{NetworkCapabilities caps=network.getNetworkCapabilities(network.getActiveNetwork());return caps!=null &&
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);},60,"validated cellular data");
        Intent receiver=new Intent(ctx,FamilyService.class);
        try{
            parent.prefs.edit().putBoolean("cloudMode",true).putString("role","parent").commit();
            parent.saveFence(Arrays.asList(new Boundary.Point(.01,.01),new Boundary.Point(.012,.01),
                    new Boundary.Point(.012,.012),new Boundary.Point(.01,.012)));
            String invitation=CloudWalk.invite(parent);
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
            test.runOnMainSync(()->ctx.stopService(receiver));until(()->!FamilyService.running,5,"stop receiver");
            ChildLink.network.submit(()->{}).get(30,java.util.concurrent.TimeUnit.SECONDS);
            CloudWalk.revoke(parent);
            try{CloudWalk.childSync(child,true);throw new AssertionError("revoked child can upload");}catch(FirebaseClient.Denied expected){}
        }finally{
            ctx.stopService(receiver);
            try{if(!parent.str("cloudCode").isEmpty() || !parent.str("draftCode").isEmpty())CloudWalk.revoke(parent);}
            finally{for(Family f:Arrays.asList(child,other,parent)){
                if(!f.str("fbUid").isEmpty())new FirebaseClient(f).deleteIdentity();
                f.prefs.edit().clear().commit();
            }}
        }
    }
}
