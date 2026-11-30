package com.safesteps.app;

import android.app.*;
import android.content.*;
import java.text.DateFormat;
import java.util.Date;

final class Alerts {
    static final String LIVE="walk_status", EVENTS="family_alerts";
    static final String OPEN_ALERT="com.safesteps.app.OPEN_ALERT";
    static Notification build(Context c,String channel,String title,String body,boolean ongoing) {
        NotificationManager manager=c.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(LIVE,"Walk connection",NotificationManager.IMPORTANCE_LOW));
        manager.createNotificationChannel(new NotificationChannel(EVENTS,"Boundary and help alerts",NotificationManager.IMPORTANCE_HIGH));
        Intent open=new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if(EVENTS.equals(channel))open.setAction(OPEN_ALERT);
        return new Notification.Builder(c,channel).setSmallIcon(R.drawable.ic_steps).setContentTitle(title)
                .setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body)).setOngoing(ongoing)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(!ongoing)
                .setContentIntent(PendingIntent.getActivity(c,1,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT)).build();
    }
    static void show(Context c,String title,String message) {
        c.getSystemService(NotificationManager.class).notify(title,1,build(c,EVENTS,title,message,false));
    }
    static void received(Context c,String tag,String title,Family.Notice notice) {
        String occurred=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.MEDIUM).format(new Date(notice.time));
        boolean delayed=System.currentTimeMillis()-notice.time>Family.STALE_MS;
        String body=(delayed?"Delayed report. ":"")+event(notice.kind)+" Recorded "+occurred+".";
        Notification alert=build(c,EVENTS,title,body,false);
        alert.when=notice.time;
        c.getSystemService(NotificationManager.class).notify(tag,1,alert);
    }
    static String event(String kind) {
        switch(kind) {
            case "PRACTICE": return "Practice alert from the child phone.";
            case "SOS": return "Your child asked for help.";
            case "NEAR": return "Near the walking boundary.";
            case "OUTSIDE": return "Outside the walking boundary.";
            case "INSIDE": return "Inside the walking boundary.";
            case "START": return "Walk started.";
            case "STOP": return "Walk ended.";
            default: return "Waiting for a reliable GPS reading.";
        }
    }
}
