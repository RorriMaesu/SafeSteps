package com.safesteps.app;

import android.app.*;
import android.app.job.JobScheduler;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.*;
import android.widget.TextView;
import org.json.JSONArray;
import java.io.*;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Exercises handset layouts with a fictional walk in a public park. No family credentials are used. */
final class LayoutPhoneTest {
    private final Instrumentation test;
    private final Context ctx;
    private Activity screen;
    private final String prefix;
    LayoutPhoneTest(Instrumentation test,Activity screen,boolean compact){
        this.test=test;ctx=test.getTargetContext();this.screen=screen;prefix=compact?"compact-":"";
    }
    private View find(View v,String label){
        if(label.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v;
        if(v instanceof TextView && label.contentEquals(((TextView)v).getText()))return v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View hit=find(g.getChildAt(i),label);if(hit!=null)return hit;}}
        return null;
    }
    private View require(String label){
        View v=find(screen.getWindow().getDecorView(),label);PhoneSmoke.check(v!=null,"missing "+label);return v;
    }
    private void tap(String label){
        test.runOnMainSync(()->{View v=require(label);while(!v.isClickable() && v.getParent() instanceof View)v=(View)v.getParent();PhoneSmoke.check(v.performClick(),"could not tap "+label);});
        test.waitForIdleSync();
    }
    private void visible(String label){
        test.runOnMainSync(()->{View v=require(label);Rect rect=new Rect();
            PhoneSmoke.check(v.getGlobalVisibleRect(rect) && rect.width()>=v.getWidth()-1 && rect.height()>=v.getHeight()-1,"clipped "+label);});
    }
    private void shot(String name)throws Exception{
        test.waitForIdleSync();Thread.sleep(180);
        Bitmap picture=test.getUiAutomation().takeScreenshot();PhoneSmoke.check(picture!=null,"screen capture");
        try(FileOutputStream out=new FileOutputStream(new File(ctx.getCacheDir(),prefix+name+".png"))){
            picture.compress(Bitmap.CompressFormat.PNG,100,out);
            int width=360;
            Bitmap preview=Bitmap.createScaledBitmap(picture,width,picture.getHeight()*width/picture.getWidth(),true);
            try(FileOutputStream jpeg=new FileOutputStream(new File(ctx.getCacheDir(),prefix+name+".jpg"))){preview.compress(Bitmap.CompressFormat.JPEG,83,jpeg);}
            if(preview!=picture)preview.recycle();
        }finally{picture.recycle();}
    }
    private void relaunch(){
        test.runOnMainSync(screen::finish);test.waitForIdleSync();
        screen=test.startActivitySync(new Intent(ctx,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        test.waitForIdleSync();
    }
    private void recreate()throws Exception{
        CountDownLatch resumed=new CountDownLatch(1);Activity old=screen;Application app=old.getApplication();
        Application.ActivityLifecycleCallbacks callback=new Application.ActivityLifecycleCallbacks(){
            public void onActivityResumed(Activity a){if(a!=old && a instanceof MainActivity){screen=a;resumed.countDown();}}
            public void onActivityCreated(Activity a,Bundle b){} public void onActivityStarted(Activity a){}
            public void onActivityPaused(Activity a){} public void onActivityStopped(Activity a){}
            public void onActivitySaveInstanceState(Activity a,Bundle b){} public void onActivityDestroyed(Activity a){}
        };
        app.registerActivityLifecycleCallbacks(callback);
        try{test.runOnMainSync(old::recreate);PhoneSmoke.check(resumed.await(10,TimeUnit.SECONDS),"editor recreation");test.waitForIdleSync();}
        finally{app.unregisterActivityLifecycleCallbacks(callback);}
    }
    void run()throws Exception{
        Family f=new Family(ctx);PhoneSmoke.check(f.str("role").isEmpty(),"layout test needs a clean app");
        Intent receiver=new Intent(ctx,FamilyService.class);long now=System.currentTimeMillis();
        try{
            shot("welcome");tap("Child phone");shot("pair");
            f.prefs.edit().putString("role","parent").putBoolean("cloudMode",true).putString("key","layout-only").commit();
            f.saveFence(Arrays.asList(new Boundary.Point(45.5181,-122.7008),new Boundary.Point(45.5203,-122.7016),
                    new Boundary.Point(45.5212,-122.6986),new Boundary.Point(45.5191,-122.6979)));
            JSONArray events=new JSONArray().put(Family.json("kind","START","time",now-660000)).put(Family.json("kind","NEAR","time",now-180000))
                    .put(Family.json("kind","INSIDE","time",now-9000));
            f.prefs.edit().putBoolean("remoteActive",true).putLong("confirmedRevision",f.num("revision")).putString("confirmedFence",f.str("fence"))
                .putLong("contact",now).putString("zone","INSIDE").putString("history",events.toString())
                .putString("fix",Family.json("lat",45.5195,"lon",-122.6995,"accuracy",6,"time",now).toString()).commit();
            test.runOnMainSync(()->ctx.startForegroundService(receiver));relaunch();Thread.sleep(3500);visible("History");shot("parent");
            test.runOnMainSync(()->{
                WalkMap map=(WalkMap)require("Walking boundary and last reported location");
                double[] initial=map.viewport();map.fit();double[] fitted=map.viewport();
                PhoneSmoke.check(initial!=null && Math.abs(initial[2]-fitted[2])<.001,"initial map crops the boundary");
            });
            f.prefs.edit().putString("requests",new JSONArray().put(Family.json("kind","SOS","seq",8,"time",now-18000)).toString()).commit();
            Thread.sleep(1800);visible("Your child asked for help");tap("I saw this");
            PhoneSmoke.check(f.num("seenSOS")==8 && Family.array(f.str("requests")).length()==0,"parent sees and acknowledges the pinned SOS");
            tap("History");shot("history");tap("Settings");shot("settings");tap("Boundary");visible("Save boundary");
            test.runOnMainSync(()->PhoneSmoke.check(((WalkMap)require("Walking boundary map. Tap to add corners.")).positioned(),"saved editor opens on its boundary"));
            shot("boundary");
            tap("Undo corner");require("3 corners");recreate();require("3 corners");
            PhoneSmoke.check(f.fence().size()==4,"draft changed the saved boundary");
            test.runOnMainSync(()->ctx.stopService(receiver));
            f.prefs.edit().putString("role","child").remove("remoteActive").remove("contact").remove("fix").remove("zone").commit();
            relaunch();visible("Start walk");visible("SOS");shot("child");
            f.addEvent("SOS");Thread.sleep(1900);visible("SOS waiting to send");visible("Waiting to send · Keep mobile data on");shot("receipt");
        }finally{
            test.runOnMainSync(screen::finish);ctx.stopService(receiver);ctx.getSystemService(JobScheduler.class).cancel(DeliveryJob.ID);f.prefs.edit().clear().commit();
        }
    }
}
