package com.safesteps.app;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.*;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.text.DateFormat;
import java.util.*;

public final class MainActivity extends Activity {
    private static final int INK=0xff183830, GREEN=0xff176551, PAPER=0xfff6f7f1, MUTED=0xff49615a, RED=0xffa53936;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private Family f;
    private LinearLayout page;
    private LinearLayout contacts;
    private TextView status,detail,connection;
    private Button action;
    private WalkMap map;
    private EditText invitationInput;
    private boolean visible,pairing;
    private String screen="",lastShape="";
    private long lastSync;
    private Runnable afterPermission;
    private LocationListener pendingLocation;
    private Runnable locationTimeout;
    private final Runnable update=new Runnable(){
        public void run(){if(!visible)return;refresh();ui.postDelayed(this,1500);}
    };
    public void onCreate(Bundle state){
        super.onCreate(state);f=new Family(this);
        if(Build.VERSION.SDK_INT>=26){getWindow().setNavigationBarColor(PAPER);getWindow().setStatusBarColor(PAPER);
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);}
        home();
    }
    protected void onResume(){super.onResume();visible=true;ui.removeCallbacks(update);ui.post(update);}
    protected void onPause(){visible=false;ui.removeCallbacks(update);super.onPause();}
    protected void onDestroy(){cancelLocation();super.onDestroy();}
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private GradientDrawable bg(int color,int radius){GradientDrawable s=new GradientDrawable();s.setColor(color);s.setCornerRadius(dp(radius));return s;}
    private void layout(String name){
        cancelLocation();screen=name;map=null;contacts=null;status=detail=connection=null;action=null;lastShape="";
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(PAPER);
        scroll.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;
        });
        page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(dp(18),dp(16),dp(18),dp(24));
        scroll.addView(page);setContentView(scroll);
    }
    private TextView text(LinearLayout group,String value,int size,int color,boolean bold){
        TextView v=new TextView(this);v.setText(value);v.setTextColor(color);v.setTextSize(size);v.setIncludeFontPadding(true);
        v.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));group.addView(v);return v;
    }
    private void gap(int size){Space s=new Space(this);page.addView(s,1,dp(size));}
    private void title(String label,String heading){
        text(page,label,14,GREEN,true);gap(4);text(page,heading,32,INK,true);gap(12);
    }
    private LinearLayout card(){
        LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);v.setPadding(dp(16),dp(13),dp(16),dp(13));v.setBackground(bg(-1,16));page.addView(v);return v;
    }
    private LinearLayout row(){LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.HORIZONTAL);page.addView(r);return r;}
    private Button button(LinearLayout group,String label,int color,Runnable tap){
        Button b=new Button(this);boolean light=color==0;b.setAllCaps(false);b.setText(label);b.setTextSize(16);
        b.setTextColor(light?GREEN:-1);b.setBackgroundTintList(null);b.setBackground(bg(light?0xffe3eee6:color,12));
        b.setPadding(dp(10),dp(8),dp(10),dp(8));b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setMinWidth(0);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(group.getOrientation()==LinearLayout.HORIZONTAL?0:-1,-2,
                group.getOrientation()==LinearLayout.HORIZONTAL?1:0);p.setMargins(dp(2),dp(3),dp(2),dp(3));group.addView(b,p);
        b.setOnClickListener(v->tap.run());return b;
    }
    private void message(String text){new AlertDialog.Builder(this).setMessage(text).setPositiveButton("OK",null).show();}
    private void confirm(String heading,String body,String yes,Runnable task){
        new AlertDialog.Builder(this).setTitle(heading).setMessage(body).setNegativeButton("Cancel",null).setPositiveButton(yes,(d,w)->task.run()).show();
    }
    private void home(){
        switch(f.str("role")){case "parent": parent();break;case "child": child();break;default:welcome();}
    }
    private void welcome(){
        layout("welcome");title("SafeSteps","Set up this phone");
        LinearLayout c=card();text(c,"Who carries this phone?",22,INK,true);
        text(c,"The parent draws the walking area. The child can see the boundary, hear guidance and ask for help.",16,MUTED,false);gap(14);
        button(page,"Parent phone",GREEN,()->confirm("Set up a family receiver?","During a walk, the child phone uses its GPS and shares its latest position and alerts with you over mobile data or Wi-Fi. The phones encrypt walk details before sending them through Firebase. Map tiles come from OpenStreetMap.","Set up",()->{
            f.prefs.edit().putString("role","parent").putBoolean("cloudMode",true).commit();parent();startReceiver();}));
        button(page,"Child phone",0,this::join);
    }
    private void join(){
        layout("join");title("SafeSteps / Child phone","Join your family");
        text(page,"Enter or paste the private code from the parent phone. Each phone can use its own mobile data or Wi-Fi.",16,MUTED,false);gap(10);
        invitationInput=new EditText(this);invitationInput.setHint("Paste family invitation");invitationInput.setSingleLine(false);
        invitationInput.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        invitationInput.setText(f.str("invitation"));page.addView(invitationInput);
        action=button(page,"Pair with parent",GREEN,()->{
            if(pairing)return;pairing=true;action.setEnabled(false);action.setText("Connecting…");
            ChildLink.pair(f,invitationInput.getText().toString().trim(),()->runOnUiThread(()->{pairing=false;if(!isDestroyed())home();}),
                    error->runOnUiThread(()->{pairing=false;if(isDestroyed())return;join();message(error);}));
        });
        button(page,"Back",0,()->{if(!pairing){if(f.str("role").equals("child"))child();else welcome();}});
    }
    private void board(String role,String heading){
        layout(role);title("SafeSteps / "+(role.equals("parent")?"Parent phone":"Child phone"),heading);
        LinearLayout c=card();status=text(c,"Waiting for an update",21,INK,true);detail=text(c,"",15,MUTED,false);
        gap(12);map=new WalkMap(this,f.fence(),false);page.addView(map,-1,dp(235));
        lastShape=f.str("fence");
        LinearLayout r=row();button(r,"Boundary",0,()->map.fit());button(r,"Last position",0,()->{
            JSONObject fix=Family.object(f.str("fix"));if(fix.has("lat"))map.center(point(fix));else message("No location has arrived yet.");});
        gap(6);connection=text(page,"",15,MUTED,false);gap(6);
    }
    private void parent(){
        board("parent","Family walk");
        action=button(page,"Start receiver",GREEN,()->{if(FamilyService.running)
            confirm("Pause the receiver?","The child can still hear local guidance. New locations and SOS requests reach you when the connection resumes.","Pause",()->stopService(new Intent(this,FamilyService.class)));
            else startReceiver();});
        LinearLayout r=row();button(r,"Edit boundary",0,this::editor);button(r,"Family settings",0,this::settings);
        if(f.str("key").isEmpty() || !CloudWalk.enabled(f))button(page,CloudWalk.enabled(f)?"Invite child phone":"Switch to mobile data",GREEN,this::invite);
        button(page,"Walk history",0,this::history);refresh();
    }
    private void startReceiver(){notifications(()->{startForegroundService(new Intent(this,FamilyService.class));ui.postDelayed(this::refresh,500);});}
    private void child(){
        board("child","My walk");
        DeliveryJob.ensure(this,f);
        action=button(page,"Start walk",GREEN,()->{
            if(WalkService.running)confirm("End this walk?","Live location sharing and spoken guidance will stop.","End walk",()->{
                stopService(new Intent(this,WalkService.class));ui.postDelayed(this::refresh,300);
            });else beginWalk();
        });
        button(page,"SOS • Ask for help",RED,()->{
            if(f.flag("pairingLost")){message("SOS cannot reach your parent through this pairing. Call or text your parent directly.");return;}
            confirm("Ask your parent for help?","Your paired parent phone can receive the request when both phones can connect.","Send SOS",()->{
                if(!ChildLink.record(this,f,"SOS")){message("Could not queue this alert. Call your parent directly.");return;}
                ChildLink.sync(f);refresh();message("SOS queued. Check the delivery status below the map. Call your parent directly if you need help now.");
            });
        });
        contacts=row();button(contacts,"Call parent",0,()->contact(false));button(contacts,"Text parent",0,()->contact(true));
        button(page,"Connection settings",0,this::settings);refresh();
    }
    private void contact(boolean sms){
        String phone=f.str("callback");
        if(phone.isEmpty()){message("Your parent can add a contact number in Family settings.");return;}
        Intent i=new Intent(sms?Intent.ACTION_SENDTO:Intent.ACTION_DIAL,
                android.net.Uri.fromParts(sms?"smsto":"tel",phone,null));
        if(sms)i.putExtra("sms_body","I need help. Please call me.");
        try{startActivity(i);}catch(ActivityNotFoundException e){message("No phone or messaging app is available on this device.");}
    }
    private void beginWalk(){
        if(f.fence().size()<3){message("Your parent needs to save a boundary first. Connect to the receiver to get it.");ChildLink.sync(f);return;}
        precise(()->notifications(()->{
            LocationManager lm=getSystemService(LocationManager.class);
            if(!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)){confirm("Turn on location","Precise location is needed for boundary guidance.","Open settings",()->startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)));return;}
            startForegroundService(new Intent(this,WalkService.class));ui.postDelayed(this::refresh,500);
        }));
    }
    private void notifications(Runnable task){
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            afterPermission=task;requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},12);
        }else task.run();
    }
    private void precise(Runnable task){
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED){task.run();return;}
        afterPermission=task;requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},11);
    }
    public void onRequestPermissionsResult(int id,String[] perms,int[] result){
        super.onRequestPermissionsResult(id,perms,result);Runnable next=afterPermission;afterPermission=null;
        boolean ok=id==11?checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED:
                Build.VERSION.SDK_INT<33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;
        if(ok && next!=null)next.run();
        else if(!ok)confirm("Permission needed",id==11?"Allow precise location to use GPS here. You can also center the boundary editor by coordinates.":
                "Enable SafeSteps notifications to receive walk and help alerts.","App settings",()->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName()))));
    }
    private static Boundary.Point point(JSONObject fix){return new Boundary.Point(fix.optDouble("lat"),fix.optDouble("lon"));}
    private String when(long time){return time<=0?"never":DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.MEDIUM).format(new Date(time));}
    private void refresh(){
        boolean parent=screen.equals("parent"), child=screen.equals("child");
        if((!parent && !child) || status==null)return;
        long now=System.currentTimeMillis(),contact=f.num("contact");
        if(child && !WalkService.running && now-lastSync>10000){lastSync=now;ChildLink.sync(f);}
        boolean active=parent?f.flag("remoteActive"):WalkService.running;
        boolean linked=contact>0 && now-contact>=0 && now-contact<=Family.STALE_MS;
        JSONObject fix=Family.object(f.str("fix"));long time=fix.optLong("time");
        boolean current=active && Boundary.reliableAccuracy(fix.optDouble("accuracy")) && now-time>=-5000 && now-time<45000 && (!parent || (linked && FamilyService.running));
        String shape=f.str("fence");if(!shape.equals(lastShape)){map.setShape(f.fence());lastShape=shape;}
        if(fix.has("lat"))map.mark(point(fix),!current);
        String headline;
        if(parent && f.str("key").isEmpty())headline="Ready to pair";
        else if(parent && !FamilyService.running)headline="Receiver paused";
        else if(parent && active && !linked)headline="Walk connection lost";
        else if(!active)headline=parent?"No active walk":"Ready for a walk";
        else if(f.fence().isEmpty())headline="Waiting for a boundary";
        else if(!current || f.str("zone").equals("WAITING") || f.str("zone").isEmpty())headline="Waiting for reliable GPS";
        else headline=Alerts.event(f.str("zone")).replace(".","");
        status.setText(headline);status.setTextColor(headline.startsWith("Outside")||headline.contains("lost")?RED:INK);
        detail.setText(fix.has("lat")?"Last position "+when(time)+" • ±"+Math.round(fix.optDouble("accuracy"))+" m":"No position reported yet.");
        String line=parent?(FamilyService.running?"Receiver on":"Receiver paused"):(linked && f.str("error").isEmpty()?"Parent connected":"Waiting for parent connection");
        if(parent && !f.str("hostError").isEmpty())line=f.str("hostError");
        if(child && CloudWalk.enabled(f) && !f.str("error").isEmpty())line=f.str("error");
        if(!parent || !f.str("key").isEmpty())line+="\nLast contact "+when(contact);
        if(child){
            if(contacts!=null)contacts.setVisibility(f.str("callback").isEmpty()?View.GONE:View.VISIBLE);
            JSONArray q=Family.array(f.str("pending"));int sos=0;
            for(int i=0;i<q.length();i++)if("SOS".equals(q.optJSONObject(i).optString("kind")))sos++;
            if(sos>0)line+="\n"+(f.flag("pairingLost")?"SOS undelivered. Call or text your parent.":"SOS awaiting delivery ("+sos+")");
            else if(f.num("sosDelivered")>0)line+="\nSOS received by parent phone "+when(f.num("sosDelivered"));
        }
        if(f.flag("muted"))line+="\nBoundary alerts muted by parent";
        connection.setText(line);
        if(action!=null)action.setText(parent?(FamilyService.running?"Pause receiver":"Start receiver"):(active?"End walk":"Start walk"));
    }
    private void editor(){
        layout("editor");title("SafeSteps / Parent phone","Walking boundary");
        text(page,"Tap corners in order. Drag a corner to adjust it or drag the map to pan. The red line closes the walking area.",16,MUTED,false);gap(8);
        map=new WalkMap(this,f.fence(),true);page.addView(map,-1,dp(320));
        LinearLayout r=row();button(r,"My location",0,()->precise(this::locate));button(r,"Coordinates",0,this::coords);
        LinearLayout z=row();button(z,"Zoom in",0,()->map.zoomBy(1));button(z,"Zoom out",0,()->map.zoomBy(-1));
        TextView count=text(page,"",15,MUTED,false);map.onChange=()->count.setText(map.vertices().size()+" corners");map.onChange.run();
        LinearLayout edits=row();button(edits,"Undo corner",0,()->map.undo());
        button(edits,"Redraw",0,()->confirm("Redraw the boundary?","Your saved area stays active until you save the new one.","Redraw",()->{map.setShape(new ArrayList<>());map.onChange.run();}));
        Button snap=button(page,"Snap corners to sidewalks",0,()->{});
        snap.setOnClickListener(v->{
            WalkMap draftMap=map;List<Boundary.Point> draft=map.vertices();
            if(!Boundary.valid(draft)){message("Draw a complete boundary before checking for sidewalks.");return;}
            confirm("Look up mapped sidewalks?","This sends the area around your drawn boundary to the OpenStreetMap Overpass service. Corners within 12 meters of a mapped sidewalk can be adjusted.","Look up",()->{
                snap.setEnabled(false);snap.setText("Looking for sidewalks…");
                new Thread(()->{
                    try{Sidewalks.Match match=Sidewalks.find(draft);
                        runOnUiThread(()->{
                            if(isDestroyed() || map!=draftMap)return;snap.setEnabled(true);snap.setText("Snap corners to sidewalks");
                            if(!map.vertices().equals(draft)){message("The draft changed during lookup. Check sidewalks again.");return;}
                            if(match.matched==0 || !Boundary.valid(match.points)){message("No usable sidewalk match. Your drawn boundary is unchanged.");return;}
                            confirm("Adjust "+match.matched+" of "+draft.size()+" corners?","Review the red line before saving. Each edge still runs straight between its corners.","Apply",()->{draftMap.setShape(match.points);draftMap.onChange.run();});
                        });
                    }catch(Exception e){runOnUiThread(()->{if(!isDestroyed() && map==draftMap){snap.setEnabled(true);snap.setText("Snap corners to sidewalks");message("Sidewalk lookup unavailable. You can still adjust and save the boundary by hand.");}});}
                },"sidewalk-lookup").start();
            });
        });
        button(page,"Save boundary",GREEN,()->{
            if(!Boundary.valid(map.vertices())){message("Use at least three distinct corners, draw them in order without crossing lines, and cover at least 100 square meters.");return;}
            f.saveFence(map.vertices());parent();
        });button(page,"Cancel",0,this::parent);
        if(f.fence().isEmpty() && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)locate();
    }
    private void coords(){
        EditText t=new EditText(this);t.setHint("Latitude, longitude");t.setSingleLine();
        new AlertDialog.Builder(this).setTitle("Center by coordinates").setView(t).setNegativeButton("Cancel",null).setPositiveButton("Center",(d,w)->{
            try{String[] a=t.getText().toString().trim().split(",");double lat=Double.parseDouble(a[0]),lon=Double.parseDouble(a[1]);
                if(a.length!=2 || !Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>85||Math.abs(lon)>180)throw new IllegalArgumentException();
                map.center(new Boundary.Point(lat,lon));
            }catch(RuntimeException e){message("Enter a latitude and longitude separated by a comma.");}
        }).show();
    }
    private void cancelLocation(){
        if(locationTimeout!=null){ui.removeCallbacks(locationTimeout);locationTimeout=null;}
        if(pendingLocation!=null){getSystemService(LocationManager.class).removeUpdates(pendingLocation);pendingLocation=null;}
    }
    private void locate(){
        if(!screen.equals("editor"))return;cancelLocation();LocationManager lm=getSystemService(LocationManager.class);
        if(!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)){message("Turn on GPS, or use Coordinates to center the map.");return;}
        Toast.makeText(this,"Finding your location…",Toast.LENGTH_SHORT).show();
        pendingLocation=new LocationListener(){
            public void onLocationChanged(Location l){cancelLocation();if(screen.equals("editor"))map.center(new Boundary.Point(l.getLatitude(),l.getLongitude()));}
            public void onStatusChanged(String p,int s,Bundle b){} public void onProviderDisabled(String p){}public void onProviderEnabled(String p){}
        };
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER,0,0,pendingLocation);
        locationTimeout=()->{cancelLocation();if(screen.equals("editor"))message("No GPS fix yet. Try outdoors or enter coordinates.");};ui.postDelayed(locationTimeout,25000);
    }
    private void invite(){
        if(!CloudWalk.enabled(f) && !f.str("key").isEmpty()){
            confirm("Switch this family to mobile data?","Your saved boundary stays here. Have the child phone join with the new code before the next walk.","Create code",this::makeCloudInvite);
        }else makeCloudInvite();
    }
    private void makeCloudInvite(){
        if(pairing)return;pairing=true;
        Toast.makeText(this,"Preparing a private invitation…",Toast.LENGTH_SHORT).show();
        ChildLink.network.execute(()->{
            try{
                String code=CloudWalk.invite(f);
                runOnUiThread(()->{pairing=false;if(isDestroyed())return;
                    parent();
                    new AlertDialog.Builder(this).setTitle("Child phone invitation")
                        .setMessage(code+"\n\nEnter this code on the child phone or share it privately. It accepts one child and expires in 10 minutes. Requesting another code replaces this one.")
                        .setNegativeButton("Done",null).setNeutralButton("Copy code",(d,w)->{
                            android.content.ClipData clip=android.content.ClipData.newPlainText("SafeSteps pairing code",code);
                            if(Build.VERSION.SDK_INT>=33){
                                android.os.PersistableBundle extras=new android.os.PersistableBundle();
                                extras.putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE,true);
                                clip.getDescription().setExtras(extras);
                            }
                            getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);
                        }).setPositiveButton("Share code",(d,w)->{
                            Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,code);
                            startActivity(Intent.createChooser(send,"Send to child phone"));
                        }).show();
                });
            }catch(Exception e){runOnUiThread(()->{pairing=false;if(!isDestroyed())message(cloudError(e));});}
        });
    }
    private String cloudError(Exception e){
        if(e instanceof FirebaseClient.Denied)return e.getMessage();
        if(e instanceof java.io.IOException && "A child phone is already paired.".equals(e.getMessage()))return e.getMessage();
        if(e instanceof java.io.IOException && "The invitation changed. Check the parent screen and try again.".equals(e.getMessage()))return e.getMessage();
        return "Could not reach Firebase. Check mobile data or Wi-Fi and try again.";
    }
    private void unlink(boolean reset){
        if(pairing)return;pairing=true;
        ChildLink.network.execute(()->{
            try{
                if(f.str("role").equals("parent") && (CloudWalk.enabled(f) || !f.str("draftCode").isEmpty()))CloudWalk.revoke(f);
                else if(!reset)f.forgetChild();
                if(reset){
                    if(!f.str("fbUid").isEmpty())new FirebaseClient(f).deleteIdentity();
                    synchronized(Family.LOCK){f.prefs.edit().clear().commit();}
                }
                runOnUiThread(()->{pairing=false;if(!isDestroyed())home();});
            }catch(Exception e){runOnUiThread(()->{pairing=false;if(!isDestroyed())message("Could not revoke the cloud pairing. Reconnect and try again.");});}
        });
    }
    private void settings(){
        boolean parent=f.str("role").equals("parent");layout("settings");title("SafeSteps / Family","Connection settings");
        boolean cloud=CloudWalk.enabled(f);
        text(page,parent?(f.str("key").isEmpty()?"No child paired":"One child phone paired"):(f.flag("pairingLost")?"Family pairing needs attention":cloud?"Paired over mobile data or Wi-Fi":"Paired to "+f.str("host")),20,INK,true);gap(8);
        text(page,cloud?"Both phones use their own internet connection. Leave the parent receiver on for alerts. Local GPS guidance continues if the child temporarily loses service.":
                "This phone uses an older direct connection. Switch both phones to mobile data using a new invitation from the parent.",16,MUTED,false);
        if(!cloud && !f.str("key").isEmpty())button(page,"Switch to mobile data",GREEN,()->{
            if(parent)invite();
            else if(WalkService.running)message("End the current walk before changing the pairing.");
            else confirm("Pair over mobile data?","Use the new code from your parent. A successful pairing clears this phone's old queued reports. Send any pending SOS first.","Enter code",this::join);
        });
        if(!parent && cloud && f.flag("pairingLost"))button(page,"Enter new family code",GREEN,()->{
            if(WalkService.running){message("End the walk before changing the pairing.");return;}
            confirm("Pair with a new code?","A successful pairing clears undelivered reports for the old pairing, including SOS requests. Call or text your parent about any outstanding request.","Enter code",this::join);
        });
        gap(10);
        if(parent){
            button(page,"Parent contact number",0,()->{
                EditText phone=new EditText(this);phone.setInputType(InputType.TYPE_CLASS_PHONE);phone.setSingleLine();phone.setText(f.str("callback"));
                new AlertDialog.Builder(this).setTitle("Call or text fallback").setMessage("The child can open the dialer or send a text to this number even when the SafeSteps receiver is unreachable.").setView(phone).setNegativeButton("Cancel",null)
                        .setPositiveButton("Save",(d,w)->{String number=phone.getText().toString().replaceAll("[ ()-]","");
                            if(!number.isEmpty() && !number.matches("[+]?[0-9]{7,15}")){message("Enter a phone number with 7–15 digits.");return;}
                            f.prefs.edit().putString("callback",number).apply();settings();}).show();
            });
            button(page,f.flag("muted")?"Resume boundary alerts":"Mute boundary alerts",0,()->{f.prefs.edit().putBoolean("muted",!f.flag("muted")).apply();settings();});
            if(f.str("key").isEmpty())button(page,"Invite child phone",GREEN,this::invite);
            else button(page,"Unpair child and clear history",0,()->confirm("Unpair this child?","This revokes access and clears the last position and walk history on this phone.","Unpair",()->unlink(false)));
        }else if(!cloud){
            button(page,"Change parent address",0,()->{
                EditText input=new EditText(this);input.setSingleLine();input.setText(f.str("host"));
                new AlertDialog.Builder(this).setTitle("Parent phone IPv4 address").setView(input).setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{
                    String host=input.getText().toString().trim();if(!Link.validHost(host)){message("Enter a valid IPv4 address.");return;}
                    f.prefs.edit().putString("host",host).remove("contact").apply();ChildLink.sync(f);child();
                }).show();
            });
        }
        button(page,"Reset this phone",0,()->confirm("Erase this phone’s SafeSteps data?","This removes the pairing, saved boundary, and local records. To pair again, also remove the old pairing on the other phone.","Erase",()->{
            if(WalkService.running || FamilyService.running){message("End the walk or pause the receiver first.");return;}
            unlink(true);
        }));button(page,"Back",GREEN,this::home);
    }
    private void history(){
        layout("history");title("SafeSteps / Parent phone","Walk history");JSONArray a=Family.array(f.str("history"));
        if(a.length()==0)text(page,"Events appear here when the child phone checks in.",16,MUTED,false);
        for(int i=a.length()-1;i>=0;i--){JSONObject e=a.optJSONObject(i);LinearLayout c=card();text(c,Alerts.event(e.optString("kind")),17,INK,true);text(c,when(e.optLong("time")),14,MUTED,false);gap(5);}
        button(page,"Back to walk",GREEN,this::parent);
    }
    public void onBackPressed(){if(pairing)return;if(screen.equals("editor")){confirm("Leave the editor?","Any unsaved changes will be lost.","Leave",this::parent);return;}
        if(screen.equals("settings")||screen.equals("history")||screen.equals("join"))home();else super.onBackPressed();}
}
