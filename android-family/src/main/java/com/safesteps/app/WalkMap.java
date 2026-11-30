package com.safesteps.app;

import android.content.Context;
import android.graphics.*;
import android.net.http.HttpResponseCache;
import android.util.LruCache;
import android.view.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** A slippy map. Street tiles are only requested for the visible viewport. */
final class WalkMap extends View {
    private static final ExecutorService images=Executors.newFixedThreadPool(3);
    private static final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(8*1024*1024){
        protected int sizeOf(String key,Bitmap value){return value.getByteCount();}
    };
    private final Set<String> loading=new HashSet<>();
    private final LinkedHashMap<String,Long> failures=new LinkedHashMap<>();
    private final Paint pen=new Paint(3);
    private final GestureDetector gesture;
    private final ScaleGestureDetector pinch;
    private double lat,lon, zoom=16;
    private boolean positioned,scaled;
    private int dragged=-1;
    private final float density;
    private final boolean edit;
    private List<Boundary.Point> shape;
    private Boundary.Point marker;
    private boolean stale;
    private boolean pending,addingCheck;
    private double accuracy;
    private List<Boundary.Point> confirmed=Collections.emptyList(),checks=new ArrayList<>();
    Runnable onChange=()->{};
    WalkMap(Context context,List<Boundary.Point> points,boolean editable) {
        super(context); density=getResources().getDisplayMetrics().density; shape=new ArrayList<>(points); edit=editable;
        setContentDescription(edit?"Walking boundary map. Tap to add corners.":"Walking boundary and last reported location");
        try { if(HttpResponseCache.getInstalled()==null) HttpResponseCache.install(new File(context.getCacheDir(),"street-tiles"),32L*1024*1024); }
        catch(IOException ignored) { }
        gesture=new GestureDetector(context,new GestureDetector.SimpleOnGestureListener(){
            public boolean onDown(MotionEvent e){return true;}
            public boolean onScroll(MotionEvent down,MotionEvent event,float dx,float dy){
                if(!scaled && positioned){
                    if(dragged>=0){shape.set(dragged,at(event.getX(),event.getY()));invalidate();}
                    else move(dx,dy);
                }
                return true;
            }
            public boolean onSingleTapUp(MotionEvent e){
                performClick();
                if(edit && dragged<0 && !scaled && positioned){
                    List<Boundary.Point> target=addingCheck?checks:shape;
                    if(target.size()<80)target.add(at(e.getX(),e.getY()));
                    addingCheck=false;invalidate();onChange.run();
                }
                return true;
            }
        });
        pinch=new ScaleGestureDetector(context,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            public boolean onScale(ScaleGestureDetector d){
                scaled=true; changeZoom(Math.log(d.getScaleFactor())/Math.log(2),d.getFocusX(),d.getFocusY()); return true;
            }
        });
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        super.onSizeChanged(w,h,oldW,oldH);
        if(w>0 && h>0 && !positioned && !shape.isEmpty())fit(true);
    }
    public boolean performClick(){super.performClick();return true;}
    public boolean onTouchEvent(MotionEvent e){
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
            scaled=false;dragged=-1;getParent().requestDisallowInterceptTouchEvent(true);
            if(edit && !addingCheck)for(int i=0;i<shape.size();i++)if(Math.hypot(sx(shape.get(i))-e.getX(),sy(shape.get(i))-e.getY())<=14*density){dragged=i;break;}
        }
        pinch.onTouchEvent(e); gesture.onTouchEvent(e);
        if(e.getActionMasked()==MotionEvent.ACTION_UP && dragged>=0)onChange.run();
        if(e.getActionMasked()==MotionEvent.ACTION_UP || e.getActionMasked()==MotionEvent.ACTION_CANCEL)
            getParent().requestDisallowInterceptTouchEvent(false);
        return true;
    }
    List<Boundary.Point> vertices(){return new ArrayList<>(shape);}
    List<Boundary.Point> checks(){return new ArrayList<>(checks);}
    void setChecks(List<Boundary.Point> values){checks=new ArrayList<>(values);invalidate();}
    void addCheckOnTap(){addingCheck=true;}
    void showConfirmation(boolean waiting,List<Boundary.Point> previous){pending=waiting;confirmed=previous;invalidate();}
    void accuracy(double meters){accuracy=meters;}
    void undo(){if(!shape.isEmpty()){shape.remove(shape.size()-1); invalidate();onChange.run();}}
    void setShape(List<Boundary.Point> points){shape=new ArrayList<>(points);if(!positioned && !shape.isEmpty() && getWidth()>0 && getHeight()>0)fit(true);invalidate();}
    void mark(Boundary.Point p,boolean old){marker=p;stale=old;if(!positioned && shape.isEmpty() && p!=null)center(p);invalidate();}
    void center(Boundary.Point p){lat=Math.max(-85,Math.min(85,p.lat));lon=p.lon;positioned=true;invalidate();}
    boolean positioned(){return positioned;}
    double[] viewport(){return positioned?new double[]{lat,lon,zoom}:null;}
    void restoreViewport(double[] saved){
        if(saved!=null && saved.length==3){zoom=saved[2];center(new Boundary.Point(saved[0],saved[1]));}
    }
    private double world(){return 256*density*Math.pow(2,zoom);}
    private static double x(double lon){return (lon+180)/360;}
    private static double y(double lat){double s=Math.sin(Math.toRadians(lat));return .5-Math.log((1+s)/(1-s))/(4*Math.PI);}
    private static double latitude(double y){return Math.toDegrees(Math.atan(Math.sinh(Math.PI*(1-2*y))));}
    private Boundary.Point at(double sx,double sy){
        double nx=x(lon)+(sx-getWidth()/2.0)/world(),ny=y(lat)+(sy-getHeight()/2.0)/world();
        return new Boundary.Point(latitude(Math.max(.001,Math.min(.999,ny))),((nx*360)%360+360)%360-180);
    }
    private void move(double dx,double dy){center(at(getWidth()/2.0+dx,getHeight()/2.0+dy));}
    void zoomBy(int steps){changeZoom(steps,getWidth()/2f,getHeight()/2f);}
    private void changeZoom(double amount,float focusX,float focusY){
        if(!positioned)return;
        Boundary.Point original=at(focusX,focusY);zoom=Math.min(19,Math.max(3,zoom+amount));
        center(original);move(getWidth()/2.0-focusX,getHeight()/2.0-focusY);
    }
    void fit(){fit(false);}
    private void fit(boolean includePosition){
        if(shape.isEmpty()){if(marker!=null)center(marker);return;}
        Boundary.Point first=shape.get(0);double minX=0,maxX=0,minY=y(first.lat),maxY=minY;
        List<Boundary.Point> bounds=shape;
        if(includePosition && marker!=null){bounds=new ArrayList<>(shape);bounds.add(marker);}
        for(Boundary.Point p:bounds){double dx=Boundary.delta(p.lon,first.lon)/360;
            minX=Math.min(minX,dx);maxX=Math.max(maxX,dx);minY=Math.min(minY,y(p.lat));maxY=Math.max(maxY,y(p.lat));}
        center(new Boundary.Point(latitude((maxY+minY)/2),Boundary.delta(first.lon+(maxX+minX)*180,0)));
        if(getWidth()>0 && getHeight()>0){
            double w=(getWidth()*.80)/(Math.max(.000001,maxX-minX)*256*density);
            double h=(getHeight()*.72)/(Math.max(.000001,maxY-minY)*256*density);
            zoom=Math.max(3,Math.min(18,Math.log(Math.min(w,h))/Math.log(2)));
        }
        invalidate();
    }
    private float sx(Boundary.Point p){return (float)(getWidth()/2.0+Boundary.delta(p.lon,lon)/360*world());}
    private float sy(Boundary.Point p){return (float)(getHeight()/2.0+(y(p.lat)-y(lat))*world());}
    private void tile(String key){
        Long failed=failures.get(key);
        if(loading.size()>=16 || loading.contains(key) || (failed!=null && System.currentTimeMillis()-failed<60000))return;
        loading.add(key);
        images.execute(()->{
            Bitmap bitmap=null;HttpURLConnection c=null;
            try {
                c=(HttpURLConnection)new URL("https://tile.openstreetmap.org/"+key+".png").openConnection();
                c.setRequestProperty("User-Agent","SafeStepsFamily/0.4 (+https://github.com/RorriMaesu/SafeSteps)");
                c.setConnectTimeout(5000);c.setReadTimeout(6000);
                if(c.getResponseCode()==200)try(InputStream in=c.getInputStream()){bitmap=BitmapFactory.decodeStream(in);}
            } catch(IOException ignored){} finally {if(c!=null)c.disconnect();}
            final boolean ok=bitmap!=null;if(ok)cache.put(key,bitmap);
            new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{
                loading.remove(key);if(!ok){failures.put(key,System.currentTimeMillis());if(failures.size()>64) failures.remove(failures.keySet().iterator().next());}
                if(isAttachedToWindow()) {invalidate();if(!ok)postInvalidateDelayed(61000);}
            });
        });
    }
    protected void onDraw(Canvas c){
        super.onDraw(c);c.drawColor(0xffe9eee3);pen.setStyle(Paint.Style.FILL);
        int step=Math.max(1,(int)(24*density));pen.setColor(0xffcbd6c5);
        for(int ix=step/2;ix<getWidth();ix+=step)for(int iy=step/2;iy<getHeight();iy+=step)c.drawCircle(ix,iy,density,pen);
        if(!positioned){
            float cx=getWidth()/2f,cy=getHeight()/2f;pen.setColor(0xffd7e4cc);c.drawCircle(cx,cy-10*density,24*density,pen);
            android.graphics.drawable.Drawable empty=getContext().getDrawable(edit?R.drawable.ic_position:R.drawable.ic_map);
            int half=(int)(13*density);empty.setBounds((int)cx-half,(int)(cy-10*density)-half,(int)cx+half,(int)(cy-10*density)+half);empty.draw(c);
            String hint=edit?"Choose a map center":"No walk location yet";
            pen.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));pen.setTextSize(15*getResources().getDisplayMetrics().scaledDensity);
            pen.setColor(0xff385444);c.drawText(hint,cx-pen.measureText(hint)/2,cy+33*density,pen);
            return;
        }
        int z=(int)Math.floor(zoom),count=1<<z;double span=world()/count;
        double left=x(lon)*world()-getWidth()/2.0,top=y(lat)*world()-getHeight()/2.0;
        int x0=(int)Math.floor(left/span),y0=Math.max(0,(int)Math.floor(top/span));boolean missing=false,any=false;
        for(int i=x0;i<=(left+getWidth())/span;i++)for(int j=y0;j<count && j<=(top+getHeight())/span;j++){
            String key=z+"/"+Math.floorMod(i,count)+"/"+j;
            float l=(float)(i*span-left),t=(float)(j*span-top);
            Bitmap b=cache.get(key);
            if(b==null){missing|=failures.containsKey(key);tile(key);}
            else{pen.setColor(-1);c.drawBitmap(b,null,new RectF(l,t,(float)(l+span+.5),(float)(t+span+.5)),pen);any=true;}
        }
        if(pending && confirmed.size()>=3){
            Path old=new Path();old.moveTo(sx(confirmed.get(0)),sy(confirmed.get(0)));
            for(int i=1;i<confirmed.size();i++)old.lineTo(sx(confirmed.get(i)),sy(confirmed.get(i)));
            old.close();pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(4*density);pen.setColor(-1);c.drawPath(old,pen);
            pen.setStrokeWidth(2.5f*density);pen.setColor(0xff185641);c.drawPath(old,pen);pen.setStyle(Paint.Style.FILL);
        }
        if(!shape.isEmpty()){
            Path p=new Path();p.moveTo(sx(shape.get(0)),sy(shape.get(0)));
            for(int i=1;i<shape.size();i++)p.lineTo(sx(shape.get(i)),sy(shape.get(i)));
            if(shape.size()>=3){p.close();pen.setColor(0x22db5548);c.drawPath(p,pen);}
            if(pending)pen.setPathEffect(new DashPathEffect(new float[]{8*density,5*density},0));
            pen.setStyle(Paint.Style.STROKE);pen.setStrokeJoin(Paint.Join.ROUND);pen.setStrokeWidth(5*density);pen.setColor(0xddffffff);c.drawPath(p,pen);
            pen.setStrokeWidth(2.8f*density);pen.setColor(0xffac4237);c.drawPath(p,pen);
            pen.setPathEffect(null);pen.setStyle(Paint.Style.FILL);
            if(edit)for(Boundary.Point v:shape){pen.setColor(0xffac4237);c.drawCircle(sx(v),sy(v),5.5f*density,pen);pen.setColor(-1);c.drawCircle(sx(v),sy(v),3*density,pen);}
        }
        for(Boundary.Point check:checks){pen.setColor(-1);c.drawCircle(sx(check),sy(check),8*density,pen);
            pen.setColor(0xff915507);c.drawCircle(sx(check),sy(check),6*density,pen);}
        if(marker!=null){
            if(!stale && accuracy>0 && Double.isFinite(accuracy)){
                float radius=(float)(accuracy*world()/(40030228*Math.cos(Math.toRadians(marker.lat))));
                pen.setColor(0x392e765e);c.drawCircle(sx(marker),sy(marker),radius,pen);
            }
            pen.setColor(-1);c.drawCircle(sx(marker),sy(marker),9*density,pen);
            pen.setColor(stale?0xff727d7b:0xff136757);c.drawCircle(sx(marker),sy(marker),6*density,pen);
        }
        if(!any) caption(c,missing?"Street map unavailable":"Loading street map…",8,24);
        caption(c,"© OpenStreetMap contributors",6,getHeight()/density-7);
    }
    private void caption(Canvas c,String s,float x,float y){
        float px=x*density,py=y*density;pen.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));pen.setTextSize(12*density);pen.setColor(0xedffffff);
        c.drawRoundRect(px-3*density,py-14*density,px+pen.measureText(s)+4*density,py+3*density,3*density,3*density,pen);
        pen.setColor(0xff263f37);c.drawText(s,px,py,pen);
    }
}
