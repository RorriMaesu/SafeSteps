package com.safesteps.app;

import android.Manifest;
import android.app.Service;
import android.content.*;
import android.content.pm.PackageManager;
import android.location.*;
import android.os.*;
import android.speech.tts.TextToSpeech;
import java.util.List;

public final class WalkService extends Service implements LocationListener {
    static volatile boolean running;
    private Family family;
    private LocationManager gps;
    private TextToSpeech voice;
    private boolean canSpeak;
    private long version=-1, lastFixTime;
    private Boundary.Tracker tracker=new Boundary.Tracker();
    private Boundary.Zone announced=Boundary.Zone.WAITING;
    private boolean previouslyMuted;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final Runnable tick=new Runnable(){
        public void run() {
            if(lastFixTime==0 || SystemClock.elapsedRealtime()-lastFixTime>45000 || version!=family.num("revision"))
                resetReading();
            ChildLink.sync(family); timer.postDelayed(this,10000);
        }
    };
    public void onCreate() {
        super.onCreate(); family=new Family(this);
        startForeground(11,Alerts.build(this,Alerts.LIVE,"SafeSteps • Walk in progress","Your location is shared with the paired parent. Tap to end the walk.",true));
        if(!family.str("role").equals("child") || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED) {
            stopSelf(); return;
        }
        gps=getSystemService(LocationManager.class);
        try {
            if(!gps.isProviderEnabled(LocationManager.GPS_PROVIDER)) { stopSelf(); return; }
            gps.requestLocationUpdates(LocationManager.GPS_PROVIDER,3000,0,this);
        } catch(RuntimeException e) { stopSelf(); return; }
        running=true; resetReading(); ChildLink.record(this,family,"START");
        voice=new TextToSpeech(this,status->canSpeak=status==TextToSpeech.SUCCESS);
        timer.post(tick);
    }
    private void resetReading() {
        tracker=new Boundary.Tracker(); family.prefs.edit().putString("zone","WAITING").apply();
    }
    public void onLocationChanged(Location loc) {
        if(!running) return;
        long elapsed=SystemClock.elapsedRealtime(), at=loc.getElapsedRealtimeNanos()/1000000L;
        if(at<=lastFixTime || at>elapsed || elapsed-at>45000) return;
        if(lastFixTime>0 && at-lastFixTime>45000) resetReading();
        lastFixTime=at;
        long revision=family.num("revision");
        if(revision!=version){resetReading(); announced=Boundary.Zone.WAITING; version=revision;}
        boolean muted=family.flag("muted");
        if(previouslyMuted && !muted) announced=Boundary.Zone.WAITING;
        previouslyMuted=muted;
        List<Boundary.Point> shape=family.fence();
        float accuracy=loc.hasAccuracy()?loc.getAccuracy():0;
        Boundary.Zone zone=tracker.accept(Boundary.classify(new Boundary.Point(loc.getLatitude(),loc.getLongitude()),accuracy,shape));
        long fixTime=System.currentTimeMillis()-(elapsed-at);
        family.prefs.edit().putString("fix",Family.json("lat",loc.getLatitude(),"lon",loc.getLongitude(),"accuracy",
                (double)accuracy,"time",fixTime).toString()).putString("zone",zone.name()).apply();
        if(zone!=Boundary.Zone.WAITING && zone!=announced) {
            if(!muted) {
                ChildLink.record(this,family,zone.name());
                if(zone!=Boundary.Zone.INSIDE) {
                    String guidance=zone==Boundary.Zone.NEAR?"You are close to your walking boundary. Check your map.":
                            "You are outside your walking boundary. Stop somewhere safe and contact your parent.";
                    Alerts.show(this,"SafeSteps • Walking boundary",guidance);
                    if(canSpeak && voice!=null) voice.speak(guidance,TextToSpeech.QUEUE_FLUSH,null,"boundary");
                }
            }
            announced=zone; ChildLink.sync(family);
        }
    }
    public void onProviderDisabled(String p){lastFixTime=0; resetReading(); ChildLink.sync(family);}
    public void onProviderEnabled(String p){}
    public void onStatusChanged(String p,int status,Bundle extras){}
    public int onStartCommand(Intent i,int flags,int startId){return START_NOT_STICKY;}
    public IBinder onBind(Intent i){return null;}
    public void onDestroy() {
        if(gps!=null) gps.removeUpdates(this);
        if(voice!=null) voice.shutdown();
        timer.removeCallbacks(tick);
        if(running) {running=false; resetReading(); ChildLink.record(this,family,"STOP");
            ChildLink.network.execute(()->ChildLink.sync(family));}
        super.onDestroy();
    }
}
