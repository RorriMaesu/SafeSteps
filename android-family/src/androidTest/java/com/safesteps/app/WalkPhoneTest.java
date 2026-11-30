package com.safesteps.app;

import android.app.Instrumentation;
import android.content.*;
import android.location.*;
import android.os.SystemClock;
import java.net.Socket;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import javax.net.ssl.SSLServerSocket;
import org.json.JSONObject;

/** Runs both production foreground services, then walks a simulated GPS track with the screen off. */
final class WalkPhoneTest {
    private static void until(BooleanSupplier ready,long limit,String reason) throws Exception {
        long deadline=SystemClock.elapsedRealtime()+limit;
        while(!ready.getAsBoolean() && SystemClock.elapsedRealtime()<deadline) Thread.sleep(120);
        PhoneSmoke.check(ready.getAsBoolean(),reason);
    }
    private static void sample(LocationManager gps,double lat,double lon) throws Exception {
        Location fix=new Location(LocationManager.GPS_PROVIDER);
        fix.setLatitude(lat);fix.setLongitude(lon);fix.setAccuracy(3);
        fix.setTime(System.currentTimeMillis());fix.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        gps.setTestProviderLocation(LocationManager.GPS_PROVIDER,fix);Thread.sleep(3400);
    }
    static void run(Instrumentation test,Family peer) throws Exception {
        Context c=test.getTargetContext();Family phone=new Family(c);
        PhoneSmoke.check(phone.str("role").isEmpty(),"Use a fresh emulator profile for this test.");
        List<Boundary.Point> zone=Arrays.asList(new Boundary.Point(42,-122),new Boundary.Point(42.002,-122),
                new Boundary.Point(42.002,-122.002),new Boundary.Point(42,-122.002));
        Intent receiver=new Intent(c,FamilyService.class),walk=new Intent(c,WalkService.class);
        LocationManager gps=c.getSystemService(LocationManager.class);
        ExecutorService peers=Executors.newSingleThreadExecutor();boolean mock=false;
        try{
            phone.prefs.edit().putString("role","parent").commit();phone.saveFence(zone);
            test.runOnMainSync(()->c.startForegroundService(receiver));
            until(()->FamilyService.running,10000,"parent foreground service");
            String[] invitation=Link.parse(Link.invite(phone,"127.0.0.1"));
            String key=Family.token();peer.prefs.edit().clear().putString("key",key).commit();
            peer.apply(Link.call(invitation[1],invitation[2],Family.json("op","pair","key",key,"invite",invitation[3])));
            peer.addEvent("SOS");peer.addEvent("OUTSIDE");peer.addEvent("STOP");
            JSONObject delayed=peer.outgoing(false);
            long originalTime=System.currentTimeMillis()-3_600_000;
            for(int i=0;i<3;i++)delayed.getJSONArray("events").getJSONObject(i).put("time",originalTime+i);
            peer.apply(Link.call(invitation[1],invitation[2],delayed));
            PhoneSmoke.check(phone.num("ack")==3 && peer.num("sosDelivered")>0,"parent service delivered SOS");
            android.app.NotificationManager notifications=c.getSystemService(android.app.NotificationManager.class);
            until(()->{
                boolean help=false,stop=false;
                for(android.service.notification.StatusBarNotification row:notifications.getActiveNotifications()){
                    android.app.Notification n=row.getNotification();
                    String body=n.extras.getString(android.app.Notification.EXTRA_TEXT,"");
                    if("sos".equals(row.getTag()))help=n.when==originalTime && body.contains("Delayed report") && body.contains("help");
                    if("walk".equals(row.getTag()))stop=body.contains("Walk ended") && n.when==originalTime+2;
                }
                return help && stop;
            },6000,"delayed SOS and final walk update both visible with original event times");
            test.runOnMainSync(()->c.stopService(receiver));until(()->!FamilyService.running,5000,"receiver stopped");test.waitForIdleSync();

            // Swap roles; a loopback peer now receives the child service's real network check-ins.
            phone.prefs.edit().clear().commit();peer.prefs.edit().clear().commit();peer.saveFence(zone);
            try(SSLServerSocket server=Link.listen()){
                peers.submit(()->{
                    while(!server.isClosed())try(Socket socket=server.accept()){
                        socket.setSoTimeout(6000);JSONObject response=peer.receive(Link.read(socket),new ArrayList<>());Link.write(socket,response);
                    }catch(Exception error){if(!server.isClosed())android.util.Log.e("SafeStepsTest","Walk peer",error);}
                });
                String invite=Link.invite(peer,"127.0.0.1");
                CompletableFuture<Void> paired=new CompletableFuture<>();
                ChildLink.pair(phone,invite,()->paired.complete(null),error->paired.completeExceptionally(new Exception(error)));
                paired.get(10,TimeUnit.SECONDS);
                String provider=LocationManager.GPS_PROVIDER;
                gps.addTestProvider(provider,false,true,false,false,true,true,true,1,1);mock=true;
                gps.setTestProviderEnabled(provider,true);
                test.runOnMainSync(()->c.startForegroundService(walk));
                until(()->WalkService.running,6000,"child foreground service");
                test.getUiAutomation().executeShellCommand("input keyevent KEYCODE_SLEEP").close();
                for(int i=0;i<3;i++)sample(gps,42.001,-122.001);
                until(()->"INSIDE".equals(peer.str("zone")),15000,"inside fix on parent with child screen off");
                for(int i=0;i<4;i++)sample(gps,42.003,-122.001);
                until(()->"OUTSIDE".equals(peer.str("zone")),15000,"outside transition on parent");
                test.runOnMainSync(()->c.stopService(walk));
                until(()->!WalkService.running && !peer.flag("remoteActive"),15000,"stop delivered");
            }
        }finally{
            test.getUiAutomation().executeShellCommand("input keyevent KEYCODE_WAKEUP").close();
            c.stopService(walk);c.stopService(receiver);peers.shutdownNow();
            if(mock)gps.removeTestProvider(LocationManager.GPS_PROVIDER);
            phone.prefs.edit().clear().commit();
        }
    }
}
