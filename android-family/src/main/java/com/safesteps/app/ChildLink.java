package com.safesteps.app;

import android.content.Context;
import org.json.JSONObject;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class ChildLink {
    static final ExecutorService network=Executors.newSingleThreadExecutor();
    private static final AtomicBoolean scheduled=new AtomicBoolean();
    static boolean record(Context context,Family family,String kind) {
        if(!family.addEvent(kind))return false;
        DeliveryJob.ensure(context,family);
        return true;
    }
    static void sync(Family family) {
        if (family.str("role").equals("child") && scheduled.compareAndSet(false,true)) network.execute(()->{
            try { syncOnce(family); } finally { scheduled.set(false); }
        });
    }
    // Called only on the serial network executor, including by the background delivery job.
    static void syncOnce(Family family) {
        if(!"child".equals(family.str("role")) || family.flag("pairingLost"))return;
        try {
            if(CloudWalk.enabled(family)){CloudWalk.childSync(family,WalkService.running);return;}
            String key=family.str("key");
            if(key.isEmpty() || !family.str("invitation").isEmpty())return;
            JSONObject reply=Link.call(family.str("host"),family.str("pin"),family.outgoing(WalkService.running));
            synchronized(Family.LOCK){if(Family.same(key,family.str("key")))family.apply(reply);}
        } catch(FirebaseClient.Denied denied) {
            family.prefs.edit().putBoolean("pairingLost",true).putString("error",
                    "This phone has lost access to its family. Ask your parent for a new code in Connection settings.").commit();
        } catch(Exception e) {
            family.prefs.edit().putString("error",CloudWalk.enabled(family)?"Waiting for mobile data or Firebase.":"Parent unreachable. Check both networks and the parent receiver.").apply();
        }
    }
    static void pair(Family family,String invitation,Runnable done,java.util.function.Consumer<String> failed) {
        network.execute(()->{
            try {
                if(!invitation.startsWith("SS1 ")){CloudWalk.join(family,invitation);done.run();return;}
                if(CloudWalk.enabled(family))throw new IllegalArgumentException("Enter the six groups from the parent's mobile-data invitation.");
                String[] parts=Link.parse(invitation);
                String key=family.str("key");
                if(!invitation.equals(family.str("invitation")) || key.isEmpty()) key=Family.token();
                family.prefs.edit().putString("invitation",invitation).putString("key",key).commit();
                JSONObject reply=Link.call(parts[1],parts[2],Family.json("op","pair","invite",parts[3],"key",key));
                synchronized(Family.LOCK) {
                    family.apply(reply);
                    family.prefs.edit().putString("host",parts[1]).putString("pin",parts[2])
                            .putString("role","child").remove("invitation").commit();
                }
                done.run();
            } catch(Exception e) {
                failed.accept(e instanceof java.net.SocketTimeoutException || e instanceof java.net.ConnectException ?
                        "Parent unreachable. Check the invitation address, network and parent receiver." :
                        (e.getMessage()==null ? "Pairing failed. Try again." : e.getMessage()));
            }
        });
    }
}
