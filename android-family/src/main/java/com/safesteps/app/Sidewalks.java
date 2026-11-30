package com.safesteps.app;

import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Parent-initiated lookup of explicitly mapped sidewalks around a small edited boundary. */
final class Sidewalks {
    static final class Match {
        final List<Boundary.Point> points;
        final int matched;
        Match(List<Boundary.Point> result,int count){points=result;matched=count;}
    }

    static Match find(List<Boundary.Point> draft) throws Exception {
        double south=90,north=-90,west=180,east=-180;
        for(Boundary.Point p:draft){south=Math.min(south,p.lat);north=Math.max(north,p.lat);west=Math.min(west,p.lon);east=Math.max(east,p.lon);}
        double cos=Math.cos(Math.toRadians((north+south)*.5));
        if((north-south)*Boundary.METERS_PER_DEGREE>1800 || (east-west)*cos*Boundary.METERS_PER_DEGREE>1800)
            throw new IOException("Sidewalk lookup covers neighborhoods up to 1.8 km across. The manual boundary is still available.");
        String bounds=String.format(Locale.US,"%.5f,%.5f,%.5f,%.5f",south-.00025,west-.00025/cos,north+.00025,east+.00025/cos);
        String query="[out:json][timeout:10];way[\"highway\"=\"footway\"][\"footway\"=\"sidewalk\"]("+bounds+");out geom;";
        HttpURLConnection http=(HttpURLConnection)new URL("https://overpass-api.de/api/interpreter").openConnection();
        http.setRequestMethod("POST");http.setDoOutput(true);http.setConnectTimeout(6000);http.setReadTimeout(15000);
        http.setRequestProperty("User-Agent","SafeStepsFamily/0.2 (+https://github.com/RorriMaesu/SafeSteps)");
        http.setRequestProperty("Content-Type","application/x-www-form-urlencoded; charset=utf-8");
        try{
            try(OutputStream out=http.getOutputStream()){
                out.write(("data="+URLEncoder.encode(query,"UTF-8")).getBytes(StandardCharsets.UTF_8));
            }
            if(http.getResponseCode()!=200)throw new IOException("Sidewalk service unavailable. Your drawn boundary is unchanged.");
            try(InputStream in=http.getInputStream();ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] buf=new byte[8192];int n;
                while((n=in.read(buf))!=-1){if(bytes.size()+n>1000000)throw new IOException("Too much sidewalk data in this area.");bytes.write(buf,0,n);}
                JSONArray ways=new JSONObject(bytes.toString("UTF-8")).getJSONArray("elements");
                List<List<Boundary.Point>> lines=new ArrayList<>();
                for(int i=0;i<ways.length();i++){
                    JSONArray geom=ways.getJSONObject(i).optJSONArray("geometry");if(geom==null)continue;
                    List<Boundary.Point> line=new ArrayList<>();
                    for(int j=0;j<geom.length();j++){JSONObject p=geom.getJSONObject(j);line.add(new Boundary.Point(p.getDouble("lat"),p.getDouble("lon")));}
                    lines.add(line);
                }
                return match(draft,lines);
            }
        }finally{http.disconnect();}
    }
    static Match match(List<Boundary.Point> draft,List<List<Boundary.Point>> ways){
        int count=0;List<Boundary.Point> result=new ArrayList<>();
        for(Boundary.Point p:draft){
            Boundary.Point best=p;double bestMeters=12;
            double lonScale=Boundary.METERS_PER_DEGREE*Math.cos(Math.toRadians(p.lat));
            for(List<Boundary.Point> line:ways)for(int j=1;j<line.size();j++){
                Boundary.Point a=line.get(j-1),b=line.get(j);
                double ax=Boundary.delta(a.lon,p.lon)*lonScale,ay=(a.lat-p.lat)*Boundary.METERS_PER_DEGREE;
                double dx=Boundary.delta(b.lon,a.lon)*lonScale,dy=(b.lat-a.lat)*Boundary.METERS_PER_DEGREE;
                double len=dx*dx+dy*dy;if(len==0)continue;
                double t=Math.max(0,Math.min(1,-(ax*dx+ay*dy)/len)),x=ax+t*dx,y=ay+t*dy,d=Math.hypot(x,y);
                if(d<=bestMeters){bestMeters=d;best=new Boundary.Point(p.lat+y/Boundary.METERS_PER_DEGREE,Boundary.delta(p.lon+x/lonScale,0));}
            }
            result.add(best);if(best!=p)count++;
        }
        return new Match(result,count);
    }
}
