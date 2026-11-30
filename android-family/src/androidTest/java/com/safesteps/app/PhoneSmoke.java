package com.safesteps.app;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import java.net.Socket;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.SSLServerSocket;
import org.json.JSONObject;

/** Exercises the real Android Keystore, pinned socket, and persisted state on a disposable emulator. */
public class PhoneSmoke extends Instrumentation {
    private boolean liveCloud;
    private String layoutMode;
    public void onCreate(Bundle args){super.onCreate(args);liveCloud=args!=null && "true".equals(args.getString("liveCloud"));layoutMode=args==null?null:args.getString("layoutMode");start();}
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    private Family isolated(String namespace){
        return new Family(new ContextWrapper(getTargetContext()){
            public SharedPreferences getSharedPreferences(String name,int mode){return super.getSharedPreferences(namespace+"."+name,mode);}
        });
    }
    public void onStart(){
        Bundle result=new Bundle();ExecutorService server=Executors.newSingleThreadExecutor();
        try{
            Activity screen=startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            check(screen!=null,"launcher");waitForIdleSync();
            if(layoutMode!=null){
                new LayoutPhoneTest(this,screen,"compact".equals(layoutMode)).run();
                result.putString("stream","SAFESTEPS_LAYOUT_OK "+layoutMode);finish(Activity.RESULT_OK,result);return;
            }
            if(liveCloud){
                CloudPhoneTest.run(this,screen,isolated("lte.child"),isolated("lte.other"));
                result.putString("stream","SAFESTEPS_LTE_OK: cellular pairing, fresh invitations, repair, encrypted reports and offline SOS receipt with the child activity closed");
                finish(Activity.RESULT_OK,result);return;
            }
            Family parent=isolated("test.parent"),child=isolated("test.child");
            parent.prefs.edit().clear().commit();child.prefs.edit().clear().commit();
            List<Family.Notice> notices=new ArrayList<>();
            try(SSLServerSocket listener=Link.listen()){
                Future<?> worker=server.submit(()->{
                    try{
                        // Initial pairing, retry, consumed invitation, wrong pin, two identical syncs, then revoked child.
                        for(int i=0;i<7;i++){
                            try(Socket socket=listener.accept()){
                                socket.setSoTimeout(6000);Link.write(socket,parent.receive(Link.read(socket),notices));
                            }catch(java.io.IOException badHandshake){android.util.Log.i("SafeStepsTest","Peer handshake "+i,badHandshake);}
                        }
                    }catch(Throwable e){android.util.Log.e("SafeStepsTest","Receiver failed",e);throw new RuntimeException(e);}
                });
                List<Boundary.Point> fence=Arrays.asList(new Boundary.Point(42,-122),new Boundary.Point(42.002,-122),
                        new Boundary.Point(42.002,-122.002),new Boundary.Point(42,-122.002));
                parent.saveFence(fence);
                String[] invite=Link.parse(Link.invite(parent,"127.0.0.1"));
                String key=Family.token();child.prefs.edit().putString("key",key).commit();
                JSONObject pair=Family.json("op","pair","invite",invite[3],"key",key);
                child.apply(Link.call(invite[1],invite[2],pair));
                child.apply(Link.call(invite[1],invite[2],pair));
                check(child.fence().size()==4,"boundary delivered");
                try{Link.call(invite[1],invite[2],Family.json("op","pair","invite",invite[3],"key",Family.token()));throw new AssertionError("invite reused");}
                catch(java.io.IOException expected){}
                try{Link.call(invite[1],"different",pair);throw new AssertionError("wrong host trusted");}catch(javax.net.ssl.SSLException expected){}
                child.addEvent("SOS");JSONObject payload=child.outgoing(true);
                Link.call(invite[1],invite[2],payload); // lost reply
                child.apply(Link.call(invite[1],invite[2],payload));
                check(notices.size()==1 && "SOS".equals(notices.get(0).kind),"duplicate or lost SOS");
                check(Family.array(child.str("pending")).length()==0 && child.num("sosDelivered")>0,"durable receipt");
                check(isolated("test.parent").flag("remoteActive"),"parent persisted latest walk");
                parent.forgetChild();
                try{Link.call(invite[1],invite[2],payload);throw new AssertionError("revoked phone accepted");}
                catch(java.io.IOException expected){}
                worker.get(8,TimeUnit.SECONDS);
            }
            WalkPhoneTest.run(this,isolated("test.walk-peer"));
            reviewFlows(isolated("review.parent"),isolated("review.child"));
            result.putString("stream","SAFESTEPS_OK • launcher, TLS pairing, fence, revocation, SOS replay, parent receiver, screen-off GPS and boundary crossing");
            finish(Activity.RESULT_OK,result);
        }catch(Throwable t){
            result.putString("stream",android.util.Log.getStackTraceString(t));finish(Activity.RESULT_CANCELED,result);
        }finally{server.shutdownNow();}
    }
    private void reviewFlows(Family parent,Family child)throws Exception{
        parent.prefs.edit().clear().putString("key","test").putString("role","parent").commit();
        child.prefs.edit().clear().putString("key","test").putString("role","child").commit();
        List<Boundary.Point> fence=Arrays.asList(new Boundary.Point(42,-122),new Boundary.Point(42.002,-122),new Boundary.Point(42.002,-122.002));
        List<Family.Notice> notices=new ArrayList<>();parent.saveFence(fence);
        child.apply(parent.receive(child.outgoing(false),notices));
        check(parent.num("confirmedRevision")==0,"sending settings never confirms application");
        child.addEvent("START");child.apply(parent.receive(child.outgoing(true),notices));check(parent.num("confirmedRevision")==1,"applied revision");
        parent.saveFence(fence,Arrays.asList(fence.get(0)));parent.mute(true);
        child.apply(parent.receive(child.outgoing(true),notices));check(parent.num("confirmedRevision")==1 && child.muted(),"pending boundary and walk-scoped mute");
        child.apply(parent.receive(child.outgoing(true),notices));check(parent.num("confirmedRevision")==2 && Family.array(child.str("checks")).length()==1,"confirmed reminder revision");
        child.addEvent("PRACTICE");child.addEvent("SOS");JSONObject repeat=child.outgoing(true);
        child.apply(parent.receive(repeat,notices));child.apply(parent.receive(repeat,notices));
        long first=child.num("lastSOS"),practice=child.num("lastPractice");
        check(Family.array(parent.str("requests")).length()==2 && child.num("seenSOS")==0,"distinct requests, deduplicated receipt");
        child.addEvent("SOS");child.apply(parent.receive(child.outgoing(true),notices));
        check(!parent.acknowledge("SOS",child.num("lastSOS")) && parent.acknowledge("SOS",first),"acknowledge only the displayed SOS");
        check(parent.acknowledge("PRACTICE",practice),"practice independently acknowledged");
        child.apply(parent.receive(child.outgoing(true),notices));check(child.num("seenSOS")==first && child.num("seenSOS")<child.num("lastSOS"),"an old human response cannot cover a new SOS");
        long next=child.num("lastSOS");check(parent.acknowledge("SOS",next),"current request acknowledged");
        child.addEvent("STOP");child.addEvent("START");check(!child.muted(),"walk mute expires locally even offline");
        child.apply(parent.receive(child.outgoing(true),notices));check(child.num("seenSOS")==next,"specific response reaches child");
        String code=FamilyCode.display(FamilyCode.create());android.graphics.Bitmap qr=InvitationQr.image(code);int[] pixels=new int[qr.getWidth()*qr.getHeight()];
        qr.getPixels(pixels,0,qr.getWidth(),0,0,qr.getWidth(),qr.getHeight());
        check(code.equals(InvitationQr.read(new com.google.zxing.RGBLuminanceSource(qr.getWidth(),qr.getHeight(),pixels))),"QR round trip");qr.recycle();
    }
}
