package com.safesteps.app;

import org.json.*;
import java.io.IOException;
import java.util.*;

/** Each room keeps one encrypted report, one encrypted configuration and the parent's last receipt. */
final class CloudWalk {
    static boolean enabled(Family f){return f.flag("cloudMode");}
    private static JSONObject stamp(){return Family.json(".sv","timestamp");}
    private static String settings(Family f){
        synchronized(Family.LOCK){
            return f.settings().toString();
        }
    }
    static String invite(Family f)throws Exception{
        FirebaseClient api=new FirebaseClient(f);
        if(!f.str("cloudCode").isEmpty())retireUnusedInvite(f,api);
        String code=f.str("draftCode");
        if(code.isEmpty()){code=FamilyCode.create();f.prefs.edit().putString("draftCode",code).commit();}
        String config=settings(f);
        // Drafts have never been displayed. PATCH supports a lost create reply without requiring
        // read access to a room before it exists. Previously shared codes take the retirement path.
        api.data(code,"","PATCH",Family.json("owner",api.uid(),"opened",stamp(),"settings",FamilyCode.seal(code,"settings",config)));
        boolean switching=!enabled(f);
        android.content.SharedPreferences.Editor e=f.prefs.edit().putBoolean("cloudMode",true).putString("cloudCode",code)
                .putString("publishedSettings",config).remove("draftCode");
        if(switching)e.remove("key").remove("ack").remove("contact").remove("fix").remove("zone").remove("remoteActive").remove("invite");
        e.commit();return FamilyCode.display(code);
    }
    private static void retireUnusedInvite(Family f,FirebaseClient api)throws Exception{
        String code=f.str("cloudCode"),match=f.str("retiringTag");
        if(match.isEmpty()){
            String[] tag=new String[1];
            JSONObject room=(JSONObject)api.data(code,"","GET",null,null,tag);
            if(room.has("child"))throw new IOException("A child phone is already paired.");
            match=tag[0];f.prefs.edit().putString("retiringTag",match).commit();
        }
        try{api.data(code,"","DELETE",null,match,null);}
        catch(FirebaseClient.Changed | FirebaseClient.Denied oldVersion){
            // An owner can read an existing room. A missing room is unreadable after a lost delete reply.
            try{
                api.data(code,"","GET",null);
                f.prefs.edit().remove("retiringTag").commit();
                throw new IOException("The invitation changed. Check the parent screen and try again.");
            }catch(FirebaseClient.Denied gone){ /* No accessible room to retire. */ }
        }
        f.prefs.edit().remove("cloudCode").remove("retiringTag").remove("publishedSettings").commit();
    }
    static void join(Family f,String input)throws Exception{
        String code=FamilyCode.parse(input);
        FirebaseClient api=new FirebaseClient(f);String child=api.uid();
        api.data(code,"child","PUT",child); // The same installation can retry a claim after a lost reply.
        JSONObject room=(JSONObject)api.data(code,"","GET",null);
        if(!child.equals(room.getString("child")))throw new IOException("This phone could not claim the invitation.");
        JSONObject config=new JSONObject(FamilyCode.open(code,"settings",room.getString("settings")));
        synchronized(Family.LOCK){
            if(!code.equals(f.str("cloudCode")))f.prefs.edit().remove("fix").remove("zone").remove("pending")
                    .remove("sequence").remove("sosDelivered").remove("contact").remove("lastSOS").remove("deliveredSOS")
                    .remove("lastPractice").remove("deliveredPractice").remove("walkId").remove("seenSOS").remove("seenPractice").commit();
            f.prefs.edit().putString("role","child").putBoolean("cloudMode",true).putString("cloudCode",code)
                    .putString("key",child).remove("pairingLost").remove("invitation").remove("host").remove("pin").commit();
            apply(f,config,room.optJSONObject("receipt"));
        }
    }
    private static void apply(Family f,JSONObject config,JSONObject receipt)throws JSONException{
        config.put("ack",receipt==null?0:receipt.getLong("seq"));
        f.apply(config,receipt==null?0:receipt.getLong("at"));
    }
    static void childSync(Family f,boolean active)throws Exception{
        String code=f.str("cloudCode");if(code.isEmpty())return;
        FirebaseClient api=new FirebaseClient(f);
        JSONObject msg=f.outgoing(active);msg.remove("key");msg.remove("op");
        api.data(code,"report","PUT",Family.json("id",Family.token(),"at",stamp(),"body",FamilyCode.seal(code,"report",msg.toString())));
        String encrypted=(String)api.data(code,"settings","GET",null);
        JSONObject cfg=new JSONObject(FamilyCode.open(code,"settings",encrypted));
        Object receipt=api.data(code,"receipt","GET",null);
        synchronized(Family.LOCK){if(code.equals(f.str("cloudCode")))apply(f,cfg,receipt instanceof JSONObject?(JSONObject)receipt:null);}
    }
    static void parentSync(Family f,List<Family.Notice> notices)throws Exception{
        String code=f.str("cloudCode");if(code.isEmpty())return;
        FirebaseClient api=new FirebaseClient(f);String current=settings(f);
        if(!current.equals(f.str("publishedSettings"))){
            api.data(code,"settings","PUT",FamilyCode.seal(code,"settings",current));
            f.prefs.edit().putString("publishedSettings",current).commit();
        }
        String uid=f.str("key");
        if(uid.isEmpty()){
            Object child=api.data(code,"child","GET",null);if(!(child instanceof String))return;
            uid=(String)child;f.prefs.edit().putString("key",uid).commit();
        }
        Object latest=api.data(code,"report/id","GET",null);
        if(!(latest instanceof String) || latest.equals(f.str("lastReceiptSent")))return;
        Object snapshot=api.data(code,"report","GET",null);if(!(snapshot instanceof JSONObject))return;
        JSONObject report=(JSONObject)snapshot;
        String id=report.getString("id");long at=report.getLong("at");
        synchronized(Family.LOCK){
            if(!code.equals(f.str("cloudCode")))return;
            if(!id.equals(f.str("lastReport"))){
                JSONObject packet=new JSONObject(FamilyCode.open(code,"report",report.getString("body")));
                packet.put("op","sync");packet.put("key",uid);
                JSONObject response=f.receive(packet,notices,at);
                if(response.has("error"))throw new IOException("Could not accept the walk update.");
                f.prefs.edit().putString("lastReport",id).commit();
            }
        }
        api.data(code,"receipt","PUT",Family.json("id",id,"seq",f.num("ack"),"at",stamp()));
        f.prefs.edit().putString("lastReceiptSent",id).commit();
    }
    static void revoke(Family f)throws Exception{
        String code=f.str("cloudCode");if(code.isEmpty())code=f.str("draftCode");
        if(!code.isEmpty())new FirebaseClient(f).data(code,"","DELETE",null);
        f.forgetChild();
        f.prefs.edit().remove("cloudCode").remove("draftCode").remove("retiringTag").remove("publishedSettings").remove("lastReport").remove("lastReceiptSent").commit();
    }
}
