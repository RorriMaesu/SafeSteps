package com.safesteps.app;

import android.app.Service;
import android.content.Intent;
import android.os.*;
import java.net.Socket;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.SSLServerSocket;
import org.json.JSONObject;

public final class FamilyService extends Service {
    static volatile boolean running;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor clients=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(6));
    private volatile SSLServerSocket server;
    private volatile boolean closing;
    private final java.util.concurrent.atomic.AtomicBoolean polling=new java.util.concurrent.atomic.AtomicBoolean();
    private Family family;
    private final Runnable check=new Runnable() {
        public void run() {
            if(CloudWalk.enabled(family) && !family.str("cloudCode").isEmpty() && polling.compareAndSet(false,true)){
                ChildLink.network.execute(()->{
                    List<Family.Notice> notices=new ArrayList<>();
                    try{
                        if(!closing){CloudWalk.parentSync(family,notices);family.prefs.edit().remove("hostError").apply();}
                    }catch(Exception e){family.prefs.edit().putString("hostError","Receiver waiting for an internet connection or Firebase.").apply();}
                    finally{if(!closing)notifyEvents(notices);polling.set(false);}
                });
            }
            synchronized(Family.LOCK) {
                if (family.flag("remoteActive") && !family.flag("offlineAlert") && System.currentTimeMillis()-family.num("contact")>Family.STALE_MS) {
                    family.prefs.edit().putBoolean("offlineAlert",true).apply();
                    Alerts.show(FamilyService.this,"Walk connection lost","No recent check-in from the child phone. Open SafeSteps for the last report.");
                }
            }
            timer.postDelayed(this,CloudWalk.enabled(family)?5000:10000);
        }
    };
    public void onCreate() {
        super.onCreate(); family=new Family(this);
        startForeground(10,Alerts.build(this,Alerts.LIVE,"SafeSteps • Parent receiver","Listening for your paired phone.",true));
        timer.post(check);
        if(CloudWalk.enabled(family)){running=true;family.prefs.edit().remove("hostError").apply();}
        else new Thread(this::listen,"family-receiver").start();
    }
    private void listen() {
        try(SSLServerSocket listener=Link.listen()) {
            server=listener; if(closing) return;
            running=true; family.prefs.edit().remove("hostError").apply();
            while(!closing) {
                Socket socket=listener.accept();
                try { clients.execute(()->handle(socket)); }
                catch(RejectedExecutionException e){ socket.close(); }
            }
        } catch(Exception e) {
            if(!closing) { family.prefs.edit().putString("hostError","Could not start the receiver. Check your network and try again.").apply(); stopSelf(); }
        } finally { running=false; }
    }
    private void handle(Socket connection) {
        try(Socket socket=connection) {
            socket.setSoTimeout(6000);
            JSONObject request=Link.read(socket); List<Family.Notice> notices=new ArrayList<>();
            if(CloudWalk.enabled(family)){Link.write(socket,Family.json("error","Use your parent's mobile-data invitation."));return;}
            JSONObject response=family.receive(request,notices);
            notifyEvents(notices);
            Link.write(socket,response);
        } catch(Exception ignored) { /* Interrupted calls can retry with the same sequence numbers. */ }
    }
    private void notifyEvents(List<Family.Notice> notices){
        Family.Notice help=null,walk=null;
        int updates=0;
        for(Family.Notice notice:notices){
            if("SOS".equals(notice.kind))help=notice;
            else if("PRACTICE".equals(notice.kind))Alerts.received(this,"practice","SafeSteps · Practice alert",notice);
            else{walk=notice;updates++;}
        }
        if(help!=null)Alerts.received(this,"sos","SafeSteps • Help requested",help);
        if(walk!=null && (updates>1 || walk.kind.matches("NEAR|OUTSIDE|STOP")))
            Alerts.received(this,"walk","SafeSteps • Walk update",walk);
    }
    public int onStartCommand(Intent i,int flags,int id){ return START_NOT_STICKY; }
    public IBinder onBind(Intent i){return null;}
    public void onDestroy() {
        closing=true; running=false; timer.removeCallbacks(check); clients.shutdownNow();
        try { if(server!=null) server.close(); } catch(Exception ignored) { }
        super.onDestroy();
    }
}
