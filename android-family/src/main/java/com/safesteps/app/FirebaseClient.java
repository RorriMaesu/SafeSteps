package com.safesteps.app;

import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** Firebase's Android client identifier is public. All database access uses a short-lived device ID token. */
final class FirebaseClient {
    private static final String API_KEY="AIzaSyB75bU3ZNR2P05zteSA64PAzzy8gdYNjWE";
    private static final String DB="https://safesteps-35cf6-default-rtdb.firebaseio.com/walks/";
    private static final String AUTH="https://identitytoolkit.googleapis.com/v1/accounts:";
    final Family f;
    FirebaseClient(Family family){f=family;}

    static final class Denied extends IOException { Denied(){super("This invitation has expired, was already claimed, or was revoked.");} }
    private static Object request(String url,String method,String data,boolean form)throws Exception{
        return request(url,method,data,form,null,null);
    }
    static final class Changed extends IOException {}
    private static Object request(String url,String method,String data,boolean form,String match,String[] tag)throws Exception{
        HttpURLConnection con=(HttpURLConnection)new URL(url).openConnection();
        try{
            con.setConnectTimeout(8000);con.setReadTimeout(10000);con.setUseCaches(false);con.setInstanceFollowRedirects(false);
            con.setRequestMethod(method);
            if(match!=null)con.setRequestProperty("If-Match",match);
            if(tag!=null)con.setRequestProperty("X-Firebase-ETag","true");
            if(data!=null){
                con.setDoOutput(true);con.setRequestProperty("Content-Type",form?"application/x-www-form-urlencoded":"application/json; charset=utf-8");
                try(OutputStream out=con.getOutputStream()){out.write(data.getBytes(StandardCharsets.UTF_8));}
            }
            int status=con.getResponseCode();
            if(status==412)throw new Changed();
            if((status==401||status==403) && url.startsWith(DB))throw new Denied();
            if(status<200||status>299)throw new IOException("Firebase returned HTTP "+status+". Try again.");
            if(tag!=null){
                tag[0]=con.getHeaderField("ETag");
                if(tag[0]==null || tag[0].isEmpty())throw new IOException("Missing invitation version.");
            }
            if(status==204)return JSONObject.NULL;
            try(InputStream in=con.getInputStream();ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] buffer=new byte[4096];int n;
                while((n=in.read(buffer))!=-1){if(bytes.size()+n>131072)throw new IOException("Update too large.");bytes.write(buffer,0,n);}
                String body=bytes.toString("UTF-8");return body.isEmpty()?JSONObject.NULL:new JSONTokener(body).nextValue();
            }
        }finally{con.disconnect();}
    }
    private void signIn(boolean force)throws Exception{
        synchronized(FirebaseClient.class){
            if(!force && !f.str("fbId").isEmpty() && System.currentTimeMillis()<f.num("fbExpiry"))return;
            String refresh=f.str("fbRefresh");
            if(refresh.isEmpty() && !f.str("fbUid").isEmpty())throw new IOException("Device sign-in needs to be set up again.");
            JSONObject j=(JSONObject)(refresh.isEmpty()?request(AUTH+"signUp?key="+API_KEY,"POST","{\"returnSecureToken\":true}",false):
                request("https://securetoken.googleapis.com/v1/token?key="+API_KEY,"POST","grant_type=refresh_token&refresh_token="+URLEncoder.encode(refresh,"UTF-8"),true));
            String uid=j.getString(refresh.isEmpty()?"localId":"user_id");
            if(!f.str("fbUid").isEmpty() && !f.str("fbUid").equals(uid))throw new IOException("Device identity changed.");
            if(!f.prefs.edit().putString("fbUid",uid).putString("fbId",j.getString(refresh.isEmpty()?"idToken":"id_token"))
                    .putString("fbRefresh",j.getString(refresh.isEmpty()?"refreshToken":"refresh_token"))
                    .putLong("fbExpiry",System.currentTimeMillis()+Math.max(30,j.getLong(refresh.isEmpty()?"expiresIn":"expires_in")-120)*1000).commit())
                throw new IOException("Could not save device sign-in.");
        }
    }
    String uid()throws Exception{signIn(false);return f.str("fbUid");}
    Object data(String code,String path,String method,Object payload)throws Exception{
        return data(code,path,method,payload,null,null);
    }
    Object data(String code,String path,String method,Object payload,String match,String[] tag)throws Exception{
        signIn(false);String url=DB+FamilyCode.room(code)+(path.isEmpty()?"":"/"+path)+".json?auth=";
        String body=payload==null?null:JSONObject.wrap(payload).toString();
        if(payload instanceof String)body=JSONObject.quote((String)payload);
        try{return request(url+f.str("fbId"),method,body,false,match,tag);}
        catch(Denied denied){signIn(true);return request(url+f.str("fbId"),method,body,false,match,tag);}
    }
    void deleteIdentity()throws Exception{
        signIn(false);request(AUTH+"delete?key="+API_KEY,"POST",Family.json("idToken",f.str("fbId")).toString(),false);
    }
}
