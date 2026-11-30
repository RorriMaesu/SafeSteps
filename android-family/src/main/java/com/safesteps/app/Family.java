package com.safesteps.app;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.nio.charset.StandardCharsets;

/** Private, backup-excluded device storage. Parent updates and child acknowledgements are atomic. */
final class Family {
    static final long STALE_MS = 90_000;
    static final Object LOCK = new Object();
    final SharedPreferences prefs;
    Family(Context c) { prefs=c.getSharedPreferences("family.v1", Context.MODE_PRIVATE); }
    String str(String key) { return prefs.getString(key,""); }
    long num(String key) { return prefs.getLong(key,0); }
    boolean flag(String key) { return prefs.getBoolean(key,false); }
    static String token() {
        byte[] b = new byte[24]; new SecureRandom().nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
    static boolean same(String known,String supplied) {
        return !known.isEmpty() && MessageDigest.isEqual(known.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8));
    }
    static JSONArray array(String text) {
        try { return new JSONArray(text); } catch (JSONException e) { return new JSONArray(); }
    }
    static JSONObject object(String text) {
        try { return new JSONObject(text); } catch (JSONException e) { return new JSONObject(); }
    }
    static JSONObject json(Object... kv) {
        JSONObject out=new JSONObject();
        try { for (int i=0;i<kv.length;i+=2) out.put((String)kv[i],kv[i+1]); }
        catch (JSONException e) { throw new IllegalArgumentException(e); }
        return out;
    }
    List<Boundary.Point> fence() { return points(array(str("fence"))); }
    static List<Boundary.Point> points(JSONArray a) {
        List<Boundary.Point> result=new ArrayList<>();
        if (a.length()>80) return result;
        try {
            for (int i=0;i<a.length();i++) {
                JSONArray p=a.getJSONArray(i);
                result.add(new Boundary.Point(p.getDouble(0),p.getDouble(1)));
            }
        } catch (JSONException e) { result.clear(); }
        return result;
    }
    static JSONArray coordinates(List<Boundary.Point> points) {
        JSONArray a=new JSONArray();
        try { for (Boundary.Point p:points) a.put(new JSONArray().put(p.lat).put(p.lon)); }
        catch (JSONException e) { throw new IllegalArgumentException(e); }
        return a;
    }
    void saveFence(List<Boundary.Point> points) {
        saveFence(points,points(array(str("checks"))));
    }
    void saveFence(List<Boundary.Point> points,List<Boundary.Point> checks) {
        if (!Boundary.valid(points)) throw new IllegalArgumentException("Draw a simple boundary with at least three distinct corners.");
        synchronized (LOCK) { prefs.edit().putString("fence",coordinates(points).toString()).putString("checks",coordinates(checks).toString())
                .putLong("revision",num("revision")+1).putString("zone","WAITING").commit(); }
    }
    boolean muted() {
        if(!flag("muted") || num("muteUntil")<=System.currentTimeMillis())return false;
        String walk=str("muteWalk");
        return walk.isEmpty() || walk.equals(str("walkId"));
    }
    void mute(boolean forWalk) {
        synchronized(LOCK){prefs.edit().putBoolean("muted",true).putLong("muteUntil",System.currentTimeMillis()+(forWalk?12*3600000L:1800000L))
                .putString("muteWalk",forWalk?str("walkId"):"").commit();}
    }
    JSONObject settings() {
        synchronized(LOCK){return json("fence",array(str("fence")),"checks",array(str("checks")),"revision",num("revision"),
                "muted",muted(),"muteUntil",num("muteUntil"),"muteWalk",str("muteWalk"),"callback",str("callback"),
                "reviewVersion",1,"seenSOS",num("seenSOS"),"seenPractice",num("seenPractice"));}
    }
    boolean acknowledge(String kind,long seq) {
        synchronized(LOCK){
            JSONArray requests=array(str("requests"));
            for(int i=0;i<requests.length();i++){
                JSONObject e=requests.optJSONObject(i);
                if(!e.optString("kind").equals(kind))continue;
                if(seq!=e.optLong("seq") || seq<=0)return false;
                requests.remove(i);
                return prefs.edit().putString("requests",requests.toString()).putLong("SOS".equals(kind)?"seenSOS":"seenPractice",seq).commit();
            }
            return false;
        }
    }
    boolean addEvent(String kind) {
        synchronized (LOCK) {
            JSONArray pending=array(str("pending"));
            if (pending.length()>=120) {
                int remove=-1;
                for (int i=0;i<pending.length();i++){
                    String queued=pending.optJSONObject(i).optString("kind");
                    if(!queued.equals("SOS") && !queued.equals("PRACTICE")){remove=i;break;}
                }
                if (remove<0) return false;
                pending.remove(remove);
            }
            long seq=num("sequence")+1;
            String walk="START".equals(kind)?token():str("walkId");
            pending.put(json("seq",seq,"kind",kind,"time",System.currentTimeMillis(),"walk",walk));
            SharedPreferences.Editor edit=prefs.edit().putLong("sequence",seq).putString("pending",pending.toString())
                    .putString("walkId","STOP".equals(kind)?"":walk);
            if("SOS".equals(kind))edit.putLong("lastSOS",seq);
            if("PRACTICE".equals(kind))edit.putLong("lastPractice",seq);
            return edit.commit();
        }
    }
    JSONObject outgoing(boolean active) {
        synchronized (LOCK) {
            return json("op","sync","key",str("key"),"active",active,"fix",object(str("fix")),
                    "zone",str("zone"),"revision",num("revision"),"reviewVersion",1,"walk",str("walkId"),"events",array(str("pending")));
        }
    }
    void apply(JSONObject response) throws JSONException {
        apply(response,System.currentTimeMillis());
    }
    void apply(JSONObject response,long parentContact) throws JSONException {
        synchronized (LOCK) {
            JSONArray keep=new JSONArray(), pending=array(str("pending"));
            long ack=response.getLong("ack");
            long deliveredSOS=0, deliveredPractice=0;
            for(int i=0;i<pending.length();i++) {
                JSONObject event=pending.getJSONObject(i);
                if(event.getLong("seq")>ack) keep.put(event);
                else if(event.getString("kind").equals("SOS")) deliveredSOS=event.getLong("seq");
                else if(event.getString("kind").equals("PRACTICE")) deliveredPractice=event.getLong("seq");
            }
            boolean changed=num("revision")!=response.getLong("revision");
            SharedPreferences.Editor e=prefs.edit().putString("pending",keep.toString()).putLong("contact",parentContact)
                    .putBoolean("muted",response.getBoolean("muted")).putString("callback",response.optString("callback"))
                    .putLong("muteUntil",response.optLong("muteUntil",response.optBoolean("muted")?(flag("muted")?num("muteUntil"):System.currentTimeMillis()+1800000L):0))
                    .putString("muteWalk",response.optString("muteWalk")).putLong("peerVersion",response.optLong("reviewVersion"))
                    .putLong("seenSOS",response.optLong("seenSOS")).putLong("seenPractice",response.optLong("seenPractice"))
                    .putString("checks",response.optJSONArray("checks")==null?"[]":response.optJSONArray("checks").toString())
                    .putString("fence",response.getJSONArray("fence").toString())
                    .putLong("revision",response.getLong("revision")).putString("error","");
            if(changed) e.putString("zone","WAITING");
            if(deliveredSOS>0)e.putLong("sosDelivered",parentContact).putLong("deliveredSOS",deliveredSOS).putLong("lastSOS",Math.max(num("lastSOS"),deliveredSOS));
            if(deliveredPractice>0)e.putLong("deliveredPractice",deliveredPractice);
            e.commit();
        }
    }
    static final class Notice {
        final String kind;
        final long time;
        Notice(String kind,long time){this.kind=kind;this.time=time;}
    }
    JSONObject receive(JSONObject msg, List<Notice> notices) throws JSONException {
        return receive(msg,notices,System.currentTimeMillis());
    }
    JSONObject receive(JSONObject msg, List<Notice> notices,long contactTime) throws JSONException {
        synchronized (LOCK) {
            long now=System.currentTimeMillis();
            String supplied=msg.optString("key");
            if (msg.optString("op").equals("pair")) {
                boolean validInvite=same(str("invite"),msg.optString("invite")) && now<num("expires") && str("key").isEmpty();
                boolean retry=same(str("key"),supplied);
                if (!supplied.matches("[A-Za-z0-9_-]{32}") || (!validInvite && !retry)) return json("error","Invitation expired or already used.");
                if (validInvite) prefs.edit().putString("key",supplied).remove("invite").putLong("contact",now).commit();
            } else if (!msg.optString("op").equals("sync") || !same(str("key"),supplied)) {
                return json("error","Pairing no longer valid.");
            }
            long ack=num("ack");
            if (msg.optString("op").equals("sync")) {
                JSONArray events=msg.getJSONArray("events"), history=array(str("history"));
                if(events.length()>120) return json("error","Too many events.");
                JSONArray requests=array(str("requests"));
                SharedPreferences.Editor state=prefs.edit();
                for (int i=0;i<events.length();i++) {
                    JSONObject event=events.getJSONObject(i);
                    long seq=event.getLong("seq");
                    String kind=event.getString("kind");
                    if(seq<=ack || !kind.matches("START|STOP|NEAR|OUTSIDE|INSIDE|SOS|PRACTICE")) continue;
                    long eventTime=Math.min(now,event.getLong("time"));
                    JSONObject entry=json("kind",kind,"seq",seq,"time",eventTime,"received",now);
                    if(event.has("walk"))entry.put("walk",event.optString("walk"));
                    history.put(entry);
                    if(kind.equals("SOS") || kind.equals("PRACTICE"))requests.put(entry);
                    ack=seq;
                    notices.add(new Notice(kind,eventTime));
                }
                while(history.length()>100) history.remove(0);
                String zone=msg.optString("zone","WAITING");
                if(!zone.matches("INSIDE|OUTSIDE|NEAR") || msg.optLong("revision",-1)!=num("revision")) zone="WAITING";
                long applied=msg.optLong("revision",-1);
                if(applied>0 && applied==num("revision"))state.putLong("confirmedRevision",applied).putString("confirmedFence",str("fence"));
                state.putLong("peerVersion",msg.optLong("reviewVersion")).putString("walkId",msg.optString("walk"))
                        .putString("requests",requests.toString()).putLong("ack",ack).putString("history",history.toString())
                        .putString("fix",msg.getJSONObject("fix").toString()).putString("zone",zone)
                        .putBoolean("remoteActive",msg.getBoolean("active")).putLong("contact",Math.min(now,contactTime))
                        .putBoolean("offlineAlert",false).commit();
            }
            JSONObject reply=settings();reply.put("ack",ack);return reply;
        }
    }
    void forgetChild() {
        synchronized (LOCK) {
            prefs.edit().remove("key").remove("invite").remove("ack").remove("history").remove("fix")
                    .remove("requests").remove("confirmedRevision").remove("confirmedFence").remove("peerVersion").remove("walkId")
                    .remove("seenSOS").remove("seenPractice").remove("muted").remove("muteUntil").remove("muteWalk")
                    .remove("remoteActive").remove("zone").remove("contact").remove("offlineAlert").commit();
        }
    }
}
