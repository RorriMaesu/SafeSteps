package com.safesteps.app;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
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
    private static final int INK=0xff142f27, GREEN=0xff185641, PAPER=0xfff7f7f1, MUTED=0xff52655b, RED=0xffa93632;
    private static final int FOREST=0xff153e32, LIME=0xffe0efaa, LINE=0xffd8dfd4, MIST=0xffedf2e7, WHITE=0xffffffff;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private Family f;
    private LinearLayout page,root,dock,connectionStrip,latestAlert;
    private LinearLayout contacts;
    private TextView status,detail,connection,delivery,alertSummary;
    private TextView boundaryState,practiceState,requestTitle,requestTime;
    private LinearLayout requestCard;
    private Button seenButton,practiceButton,urgentCall;
    private String requestKind="";
    private long requestSeq;
    private android.speech.tts.TextToSpeech sampleVoice;
    private ImageView stateIcon;
    private Button action;
    private WalkMap map;
    private EditText invitationInput;
    private boolean visible,pairing;
    private String screen="",lastShape="",lastHistory="";
    private long lastSync;
    private Runnable afterPermission;
    private LocationListener pendingLocation;
    private Runnable locationTimeout;
    private final Runnable update=new Runnable(){
        public void run(){if(!visible)return;refresh();ui.postDelayed(this,1500);}
    };
    public void onCreate(Bundle state){
        super.onCreate(state);f=new Family(this);
        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);getWindow().setNavigationBarColor(PAPER);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        if(state!=null && state.containsKey("draftCorners") && "parent".equals(f.str("role")))editor(state);
        else if(state!=null && state.containsKey("typedCode")){join();invitationInput.setText(state.getString("typedCode"));}
        else home();
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        if(Alerts.OPEN_ALERT.equals(intent.getAction()) && "parent".equals(f.str("role"))){
            if("editor".equals(screen)){confirm("Open walk alert?","Opening the alert leaves this boundary draft.","Open alert",this::parent);}
            else parent();
        }
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        if("editor".equals(screen) && map!=null){
            state.putString("draftCorners",Family.coordinates(map.vertices()).toString());
            state.putString("draftChecks",Family.coordinates(map.checks()).toString());
            state.putDoubleArray("viewport",map.viewport());
        }
        if("join".equals(screen))state.putString("typedCode",invitationInput.getText().toString());
    }
    protected void onResume(){super.onResume();visible=true;ui.removeCallbacks(update);ui.post(update);}
    protected void onPause(){visible=false;ui.removeCallbacks(update);super.onPause();}
    protected void onDestroy(){cancelLocation();if(sampleVoice!=null)sampleVoice.shutdown();super.onDestroy();}
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private GradientDrawable bg(int color,int radius){GradientDrawable s=new GradientDrawable();s.setColor(color);s.setCornerRadius(dp(radius));return s;}
    private GradientDrawable surface(int color,int radius,int stroke){
        GradientDrawable shape=bg(color,radius);if(stroke!=0)shape.setStroke(dp(1),stroke);return shape;
    }
    private RippleDrawable press(int color,int radius,int stroke){
        return new RippleDrawable(ColorStateList.valueOf(color==GREEN || color==RED?0x40ffffff:0x18104030),surface(color,radius,stroke),null);
    }
    private LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout horizontal(){LinearLayout v=new LinearLayout(this);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private boolean compact(){return getResources().getConfiguration().screenWidthDp<345 || getResources().getConfiguration().fontScale>1.3f;}
    private int bodyWidth(){return getResources().getConfiguration().screenWidthDp>640?dp(620):-1;}
    private void pad(View v,int h,int top,int bottom){v.setPadding(dp(h),dp(top),dp(h),dp(bottom));}
    private ImageView icon(int res,int tone,int size){
        ImageView v=new ImageView(this);v.setImageResource(res);v.setColorFilter(tone);v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return v;
    }
    private void space(LinearLayout group,int size){
        Space s=new Space(this);boolean vertical=group.getOrientation()==LinearLayout.VERTICAL;
        group.addView(s,vertical?1:dp(size),vertical?dp(size):1);
    }
    private void layout(String name){
        requestCard=null;boundaryState=practiceState=null;seenButton=practiceButton=urgentCall=null;requestSeq=0;requestKind="";
        cancelLocation();screen=name;map=null;contacts=connectionStrip=latestAlert=null;status=detail=connection=delivery=alertSummary=null;action=null;stateIcon=null;lastShape=lastHistory="";
        root=column();root.setGravity(Gravity.CENTER_HORIZONTAL);root.setBackgroundColor(PAPER);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;
        });
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll,new LinearLayout.LayoutParams(bodyWidth(),0,1));
        page=column();pad(page,20,14,20);scroll.addView(page);
        dock=column();dock.setVisibility(View.GONE);root.addView(dock,bodyWidth(),-2);
        setContentView(root);root.requestApplyInsets();
        LinearLayout bar=horizontal();page.addView(bar,-1,-2);
        ImageView mark=icon(R.drawable.brand_route,LIME,34);mark.setBackground(bg(FOREST,11));mark.setPadding(dp(7),dp(7),dp(7),dp(7));bar.addView(mark);
        space(bar,8);TextView brand=text(bar,"SafeSteps",21,INK,true);brand.setLetterSpacing(-.045f);
        bar.addView(new Space(this),new LinearLayout.LayoutParams(0,1,1));
        String role=f.str("role");
        if(!role.isEmpty() || "join".equals(name)){
            TextView label=text(bar,"parent".equals(role)?"Parent phone":"Child phone",12,GREEN,true);label.setBackground(bg(MIST,20));pad(label,12,6,6);
        }
        gap(18);
    }
    private TextView text(LinearLayout group,String value,int size,int color,boolean bold){
        TextView v=new TextView(this);v.setText(value);v.setTextColor(color);v.setTextSize(size);v.setIncludeFontPadding(true);
        v.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));v.setIncludeFontPadding(false);
        v.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);group.addView(v);return v;
    }
    private void gap(int size){Space s=new Space(this);page.addView(s,1,dp(size));}
    private TextView heading(LinearLayout group,String value,int size,int tone){
        TextView t=text(group,value,size,tone,false);t.setTypeface(Typeface.create("serif",Typeface.NORMAL));t.setLetterSpacing(-.04f);
        if(Build.VERSION.SDK_INT>=28)t.setAccessibilityHeading(true);return t;
    }
    private void title(String value){
        heading(page,value,36,INK);gap(16);
    }
    private LinearLayout card(){
        LinearLayout v=column();pad(v,16,14,14);v.setBackground(surface(WHITE,18,LINE));page.addView(v);return v;
    }
    private LinearLayout row(){LinearLayout r=compact()?column():horizontal();page.addView(r);return r;}
    private Button button(LinearLayout group,String label,int color,Runnable tap){
        Button b=new Button(this);boolean light=color==0;b.setAllCaps(false);b.setText(label);b.setTextSize(16);
        b.setTextColor(light?INK:WHITE);b.setBackgroundTintList(null);b.setBackground(press(light?WHITE:color,14,light?LINE:0));
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));b.setStateListAnimator(null);b.setLetterSpacing(0);
        b.setPadding(dp(10),dp(8),dp(10),dp(8));b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setMinWidth(0);
        boolean across=group.getOrientation()==LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(across?0:-1,-2,across?1:0);
        p.setMargins(across && group.getChildCount()>0?dp(8):0,dp(3),0,dp(3));group.addView(b,p);
        b.setOnClickListener(v->tap.run());return b;
    }
    private void symbol(Button button,int res,int color){
        Drawable d=getDrawable(res).mutate();d.setTint(color);d.setBounds(0,0,dp(18),dp(18));button.setCompoundDrawables(d,null,null,null);button.setCompoundDrawablePadding(dp(4));button.setPadding(dp(12),dp(7),dp(12),dp(7));
    }
    private void section(String name){gap(16);text(page,name,19,INK,true);gap(7);}
    private void item(LinearLayout group,int glyph,String name,String description,Runnable tap){
        LinearLayout line=horizontal();pad(line,12,11,11);line.setMinimumHeight(dp(56));line.setBackground(press(WHITE,14,0));group.addView(line,-1,-2);
        ImageView badge=icon(glyph,GREEN,36);badge.setPadding(dp(8),dp(8),dp(8),dp(8));badge.setBackground(bg(MIST,12));line.addView(badge);space(line,12);
        LinearLayout words=column();line.addView(words,new LinearLayout.LayoutParams(0,-2,1));text(words,name,17,INK,true);
        if(description!=null){space(words,3);text(words,description,14,MUTED,false);}
        space(line,6);line.addView(icon(R.drawable.ic_arrow,MUTED,16));line.setOnClickListener(v->tap.run());line.setFocusable(true);
    }
    private void rule(LinearLayout group){View line=new View(this);line.setBackgroundColor(LINE);group.addView(line,-1,dp(1));}
    private void mapControl(LinearLayout bar,int glyph,String label,String accessible,Runnable run){
        LinearLayout target=horizontal();target.setGravity(Gravity.CENTER);pad(target,3,4,4);target.setMinimumHeight(dp(48));target.setBackground(press(WHITE,12,0));
        bar.addView(target,new LinearLayout.LayoutParams(0,-2,1));target.addView(icon(glyph,GREEN,18));space(target,5);
        text(target,label,14,INK,true).setGravity(Gravity.CENTER);
        target.setContentDescription(accessible);target.setFocusable(true);target.setOnClickListener(v->run.run());
    }
    private LinearLayout list(){LinearLayout v=column();pad(v,2,2,2);v.setBackground(surface(WHITE,18,LINE));page.addView(v);return v;}
    private void parentNav(){
        dock.setVisibility(View.VISIBLE);dock.setBackgroundColor(PAPER);rule(dock);LinearLayout tabs=horizontal();pad(tabs,6,3,3);dock.addView(tabs,-1,-2);
        tab(tabs,"parent","Walk",R.drawable.ic_map,this::parent);tab(tabs,"editor","Boundary",R.drawable.ic_boundary,this::editor);
        tab(tabs,"history","History",R.drawable.ic_activity,this::history);tab(tabs,"settings","Settings",R.drawable.ic_settings,this::settings);
    }
    private void tab(LinearLayout tabs,String id,String label,int res,Runnable open){
        boolean selected=screen.equals(id);LinearLayout t=column();t.setGravity(Gravity.CENTER);pad(t,1,5,5);t.setMinimumHeight(dp(54));
        t.setBackground(press(selected?MIST:PAPER,14,0));tabs.addView(t,new LinearLayout.LayoutParams(0,-2,1));t.addView(icon(res,selected?GREEN:MUTED,20));
        space(t,3);text(t,label,12,selected?GREEN:MUTED,selected).setGravity(Gravity.CENTER);t.setContentDescription(label);t.setSelected(selected);t.setFocusable(true);
        t.setOnClickListener(v->{if(selected)return;if("editor".equals(screen) && (!Family.coordinates(map.vertices()).toString().equals(Family.coordinates(f.fence()).toString()) ||
                !Family.coordinates(map.checks()).toString().equals(Family.array(f.str("checks")).toString())))
            confirm("Leave the editor?","Your unsaved corners will be lost.","Leave",open);else open.run();});
    }
    private void message(String text){new AlertDialog.Builder(this).setMessage(text).setPositiveButton("OK",null).show();}
    private void confirm(String heading,String body,String yes,Runnable task){
        new AlertDialog.Builder(this).setTitle(heading).setMessage(body).setNegativeButton("Cancel",null).setPositiveButton(yes,(d,w)->task.run()).show();
    }
    private void home(){
        switch(f.str("role")){case "parent": parent();break;case "child": child();break;default:welcome();}
    }
    private void welcome(){
        layout("welcome");
        LinearLayout hero=column();hero.setBackground(bg(FOREST,24));hero.setClipToOutline(true);page.addView(hero,-1,-2);
        ImageView landscape=new ImageView(this);landscape.setImageResource(R.drawable.family_trail);landscape.setScaleType(ImageView.ScaleType.CENTER_CROP);
        landscape.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        hero.addView(landscape,-1,dp(Math.min(220,Math.max(134,(getResources().getConfiguration().screenWidthDp-40)*.47f))));
        LinearLayout intro=column();pad(intro,22,19,22);hero.addView(intro);
        TextView eyebrow=text(intro,"FAMILY SETUP",11,LIME,true);eyebrow.setLetterSpacing(.13f);space(intro,6);
        heading(intro,"Who carries this phone?",32,WHITE);
        gap(16);LinearLayout choices=list();
        item(choices,R.drawable.ic_family,"Parent phone","Set the boundary and receive walk alerts.",()->confirm("Set up a family receiver?","During a walk, the child phone uses its GPS and shares its latest position and alerts with you over mobile data or Wi-Fi. The phones encrypt walk details before sending them through Firebase. Map tiles come from OpenStreetMap.","Set up",()->{
            f.prefs.edit().putString("role","parent").putBoolean("cloudMode",true).commit();parent();startReceiver();}));
        rule(choices);item(choices,R.drawable.ic_walk,"Child phone","Get walking guidance and ask for help.",this::join);
    }
    private void join(){
        layout("join");title("Join your family");
        LinearLayout pairingCard=card();text(pairingCard,"Family invitation",19,INK,true);space(pairingCard,5);
        text(pairingCard,"Scan the invitation on the parent phone or enter its six groups.",16,MUTED,false);space(pairingCard,8);
        button(pairingCard,"Scan invitation",0,()->{if(!pairing)startActivityForResult(new Intent(this,ScanActivity.class),30);});space(pairingCard,8);
        invitationInput=new EditText(this);invitationInput.setHint("Paste invitation code");invitationInput.setSingleLine(false);
        invitationInput.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        invitationInput.setText(f.str("invitation"));invitationInput.setTextSize(18);invitationInput.setTextColor(INK);invitationInput.setHintTextColor(MUTED);
        invitationInput.setBackground(surface(PAPER,12,LINE));pad(invitationInput,14,14,14);pairingCard.addView(invitationInput);space(pairingCard,10);
        action=button(pairingCard,"Pair with parent",GREEN,()->{
            if(pairing)return;pairing=true;action.setEnabled(false);action.setText("Connecting…");
            ChildLink.pair(f,invitationInput.getText().toString().trim(),()->runOnUiThread(()->{pairing=false;if(!isDestroyed())home();}),
                    error->runOnUiThread(()->{pairing=false;if(isDestroyed() || !"join".equals(screen))return;action.setEnabled(true);action.setText("Pair with parent");invitationInput.setError(error);invitationInput.requestFocus();}));
        });
        gap(10);button(page,"Back",0,()->{if(!pairing){if(f.str("role").equals("child"))child();else welcome();}});
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==30 && result==RESULT_OK && data!=null && "join".equals(screen)){
            invitationInput.setText(data.getStringExtra("code"));invitationInput.setError(null);action.requestFocus();
        }
    }
    private void board(String role,String heading){
        layout(role);title(heading);
        LinearLayout panel=column();panel.setBackground(surface(WHITE,22,LINE));panel.setClipToOutline(true);page.addView(panel,-1,-2);
        LinearLayout state=horizontal();pad(state,16,14,14);state.setBackgroundColor(FOREST);panel.addView(state,-1,-2);
        stateIcon=icon(R.drawable.ic_position,LIME,36);stateIcon.setPadding(dp(7),dp(7),dp(7),dp(7));stateIcon.setBackground(bg(0xff305749,12));state.addView(stateIcon);space(state,12);
        LinearLayout info=column();state.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        status=text(info,"Waiting for an update",20,WHITE,true);space(info,4);detail=text(info,"",13,0xffd2e2d6,false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        map=new WalkMap(this,f.fence(),false);panel.addView(map,-1,dp(Math.min(320,Math.max(155,getResources().getConfiguration().screenHeightDp*.28f))));
        lastShape=f.str("fence");
        LinearLayout r=horizontal();pad(r,4,2,2);panel.addView(r,-1,-2);
        mapControl(r,R.drawable.ic_boundary,"Fit area","Fit walking boundary",()->{if(f.fence().isEmpty())message("The parent can draw a walking area in Boundary.");else map.fit();});
        View divider=new View(this);divider.setBackgroundColor(LINE);r.addView(divider,dp(1),dp(22));
        mapControl(r,R.drawable.ic_position,"Locate","Center last position",()->{
            JSONObject fix=Family.object(f.str("fix"));if(fix.has("lat"))map.center(point(fix));else message("No location has arrived yet.");});
        gap(12);connectionStrip=horizontal();pad(connectionStrip,12,8,8);connectionStrip.setBackground(bg(MIST,14));page.addView(connectionStrip,-1,-2);
        connectionStrip.addView(icon(R.drawable.ic_signal,GREEN,20));space(connectionStrip,9);connection=text(connectionStrip,"",14,INK,false);
        connection.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        if("child".equals(role)){page.removeView(connectionStrip);panel.addView(connectionStrip,1,new LinearLayout.LayoutParams(-1,-2));}
    }
    private void parent(){
        board("parent","Family walk");
        requestCard=column();pad(requestCard,14,12,12);requestCard.setBackground(surface(0xffffeee9,16,0xffd5a398));
        LinearLayout.LayoutParams requestSize=new LinearLayout.LayoutParams(-1,-2);requestSize.bottomMargin=dp(10);
        page.addView(requestCard,page.indexOfChild((View)map.getParent()),requestSize);
        requestTitle=text(requestCard,"",20,INK,true);requestTime=text(requestCard,"",14,MUTED,false);
        requestCard.setVisibility(View.GONE);
        action=button(connectionStrip,"Start",0,()->{if(FamilyService.running)
            confirm("Pause the receiver?","The child can still hear local guidance. New locations and SOS requests reach you when the connection resumes.","Pause",()->stopService(new Intent(this,FamilyService.class)));
            else startReceiver();});
        if(compact())connectionStrip.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams receiverSize=new LinearLayout.LayoutParams(compact()?-1:-2,-2);action.setLayoutParams(receiverSize);
        if(compact())connection.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
        boundaryState=text(page,"",15,GREEN,true);pad(boundaryState,4,8,4);
        if(f.str("key").isEmpty() || !CloudWalk.enabled(f)){
            section("Family setup");LinearLayout setup=list();
            item(setup,R.drawable.ic_link,CloudWalk.enabled(f)?"Invite child phone":"Switch to mobile data","Get a private pairing code.",this::invite);
            if(f.fence().isEmpty()){rule(setup);item(setup,R.drawable.ic_boundary,"Draw a boundary","Choose the area for a walk.",this::editor);}
        }
        if(f.str("callback").isEmpty()){gap(6);item(list(),R.drawable.ic_phone,"Add parent contact number","Enables direct calls and texts from the child phone.",()->editContact(this::parent));}
        latestAlert=column();latestAlert.setVisibility(View.GONE);page.addView(latestAlert,-1,-2);space(latestAlert,12);
        LinearLayout alert=horizontal();pad(alert,14,12,12);alert.setBackground(press(WHITE,16,LINE));latestAlert.addView(alert,-1,-2);
        alert.addView(icon(R.drawable.ic_activity,GREEN,22));space(alert,10);LinearLayout info=column();alert.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        text(info,"Latest alert",14,MUTED,true);space(info,3);alertSummary=text(info,"",16,INK,true);
        alert.addView(icon(R.drawable.ic_arrow,MUTED,16));alert.setOnClickListener(v->history());alert.setFocusable(true);
        parentNav();refresh();
    }
    private void startReceiver(){notifications(()->{startForegroundService(new Intent(this,FamilyService.class));ui.postDelayed(this::refresh,500);});}
    private void child(){
        board("child","My walk");
        DeliveryJob.ensure(this,f);
        dock.setVisibility(View.VISIBLE);dock.setBackgroundColor(PAPER);rule(dock);
        delivery=text(dock,"",14,INK,true);pad(delivery,18,8,3);delivery.setVisibility(View.GONE);
        LinearLayout walkActions=horizontal();pad(walkActions,14,6,6);dock.addView(walkActions,-1,-2);
        action=button(walkActions,"Start walk",GREEN,()->{
            if(WalkService.running)confirm("End this walk?","Live location sharing and spoken guidance will stop.","End walk",()->{
                stopService(new Intent(this,WalkService.class));ui.postDelayed(this::refresh,300);
            });else beginWalk();
        });
        Button help=button(walkActions,"SOS",RED,()->{
            if(f.flag("pairingLost")){message("SOS cannot reach your parent through this pairing. Call or text your parent directly.");return;}
            confirm("Ask your parent for help?","Your paired parent phone can receive the request when both phones can connect.","Send SOS",()->{
                if(!ChildLink.record(this,f,"SOS")){message("Could not queue this alert. Call your parent directly.");return;}
                ChildLink.sync(f);refresh();
            });
        });
        help.setContentDescription("SOS. Ask your parent for help");symbol(help,R.drawable.ic_sos,WHITE);
        symbol(action,R.drawable.ic_walk,WHITE);
        urgentCall=button(dock,"Call parent",0,()->contact(false));urgentCall.setVisibility(View.GONE);
        contacts=row();symbol(button(contacts,"Call parent",0,()->contact(false)),R.drawable.ic_phone,GREEN);
        symbol(button(contacts,"Text parent",0,()->contact(true)),R.drawable.ic_message,GREEN);
        gap(10);LinearLayout rehearsal=card();text(rehearsal,"Practice together",20,INK,true);
        button(rehearsal,"Hear a sample",0,this::hearSample);
        practiceButton=button(rehearsal,"Send practice alert",0,()->{
            if(ChildLink.record(this,f,"PRACTICE")){ChildLink.sync(f);refresh();}else message("Could not save the practice alert. Try again later.");
        });
        practiceState=text(rehearsal,"",15,MUTED,false);
        gap(10);item(list(),R.drawable.ic_settings,"Connection settings",null,this::settings);refresh();
    }
    private void hearSample(){
        String phrase="Practice voice. You are close to your walking boundary. Check your map.";
        if(sampleVoice!=null){sampleVoice.speak(phrase,android.speech.tts.TextToSpeech.QUEUE_FLUSH,null,"sample");return;}
        sampleVoice=new android.speech.tts.TextToSpeech(this,result->ui.post(()->{
            if(isDestroyed() || sampleVoice==null)return;
            if(result==android.speech.tts.TextToSpeech.SUCCESS)sampleVoice.speak(phrase,android.speech.tts.TextToSpeech.QUEUE_FLUSH,null,"sample");
            else{sampleVoice.shutdown();sampleVoice=null;message("Speech is unavailable. Check the phone's text-to-speech settings.");}
        }));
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
    private String age(long time,long now){
        long seconds=(now-time)/1000;
        if(time<=0 || seconds<0 || seconds>=86400)return when(time);
        if(seconds<10)return "just now";
        if(seconds<60)return seconds+" s ago";
        if(seconds<3600)return seconds/60+" min ago";
        return seconds/3600+" h ago";
    }
    private void refresh(){
        boolean parent=screen.equals("parent"), child=screen.equals("child");
        if((!parent && !child) || status==null)return;
        long now=System.currentTimeMillis(),contact=f.num("contact");
        if(child && !WalkService.running && now-lastSync>10000){lastSync=now;ChildLink.sync(f);}
        boolean active=parent?f.flag("remoteActive"):WalkService.running;
        boolean linked=contact>0 && now-contact>=0 && now-contact<=Family.STALE_MS;
        JSONObject fix=Family.object(f.str("fix"));long time=fix.optLong("time");
        long sent=f.num("lastSOS"),delivered=f.num("deliveredSOS"),seen=f.num("seenSOS");
        boolean waiting=sent>delivered;
        if(!waiting && sent==0 && child){
            JSONArray queued=Family.array(f.str("pending"));for(int i=0;i<queued.length();i++)if("SOS".equals(queued.optJSONObject(i).optString("kind")))waiting=true;
        }
        boolean unanswered=child && (waiting || (sent>0 && seen<sent && f.num("peerVersion")>0));
        boolean current=active && Boundary.reliableAccuracy(fix.optDouble("accuracy")) && now-time>=-5000 && now-time<45000 && (!parent || (linked && FamilyService.running));
        String shape=f.str("fence");if(!shape.equals(lastShape)){map.setShape(f.fence());lastShape=shape;}
        map.accuracy(fix.optDouble("accuracy"));map.setChecks(Family.points(Family.array(f.str("checks"))));
        boolean boundaryWaiting=parent && f.num("revision")>0 && f.num("confirmedRevision")!=f.num("revision");
        map.showConfirmation(boundaryWaiting,Family.points(Family.array(f.str("confirmedFence"))));
        if(fix.has("lat"))map.mark(point(fix),!current);
        if(boundaryState!=null){
            String legend=f.str("confirmedFence").isEmpty()?"Dashed line: saved here.":"Solid green: last confirmed. Dashed red: saved here.";
            boundaryState.setText(f.fence().isEmpty()?"Draw a walking area in Boundary.":boundaryWaiting?
                    "Boundary saved · Waiting for child phone\n"+legend:"Boundary active on both phones");
            if(!f.str("checks").isEmpty() && Family.array(f.str("checks")).length()>0 && f.num("peerVersion")==0)boundaryState.append("\nUpdate the child app for check reminders.");
        }
        String headline;
        if(unanswered)headline=waiting?(f.flag("pairingLost")?"SOS could not be delivered":"SOS waiting to send"):"SOS received on parent phone";
        else if(parent && f.str("key").isEmpty())headline="Ready to pair";
        else if(parent && !FamilyService.running)headline="Receiver paused";
        else if(parent && active && !linked)headline="Walk connection lost";
        else if(child && f.fence().isEmpty())headline="Waiting for a walking area";
        else if(child && !getSystemService(LocationManager.class).isProviderEnabled(LocationManager.GPS_PROVIDER))headline="Turn on location";
        else if(child && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED)headline="Allow precise location";
        else if(child && !active && Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)headline="Allow walk notifications";
        else if(!active)headline=parent?"No active walk":"Walk guidance available";
        else if(f.fence().isEmpty())headline="Waiting for a boundary";
        else if(!current || f.str("zone").equals("WAITING") || f.str("zone").isEmpty())headline="Waiting for reliable GPS";
        else if("INSIDE".equals(f.str("zone")))headline="Inside boundary";
        else if("NEAR".equals(f.str("zone")))headline="Near boundary";
        else if("OUTSIDE".equals(f.str("zone")))headline="Outside boundary";
        else headline="Waiting for reliable GPS";
        boolean caution=headline.startsWith("Outside") || headline.startsWith("Near") || headline.contains("lost");
        boolean outside=headline.startsWith("Outside"),lost=headline.contains("lost");
        int tone=unanswered || outside?0xffffb5a9:caution?0xffffd6a6:WHITE;
        status.setText(headline);status.setTextColor(tone);
        stateIcon.setImageResource(unanswered?R.drawable.ic_sos:lost?R.drawable.ic_signal:outside?R.drawable.ic_alert:
                headline.startsWith("Near")?R.drawable.ic_boundary:current?R.drawable.ic_position:R.drawable.ic_map);
        stateIcon.setColorFilter(tone);
        double accuracy=fix.optDouble("accuracy");
        detail.setText(fix.has("lat")?"Last location "+age(time,now)+(accuracy>0?"  ·  ±"+Math.round(accuracy)+" m":"  ·  Accuracy unknown"):"No position reported yet");
        if(fix.has("lat"))detail.setContentDescription(detail.getText()+". Recorded "+when(time));
        else detail.setContentDescription(null);
        String line=parent?(FamilyService.running?"Receiver on":"Receiver paused"):(linked && f.str("error").isEmpty()?"Parent phone connected":"Updates to parent are waiting");
        if(parent && !f.str("hostError").isEmpty())line=f.str("hostError");
        if(child && f.flag("pairingLost"))line="Pairing lost · Open connection settings";
        if(!parent || !f.str("key").isEmpty())line+="\nLast contact "+age(contact,now);
        if(child){
            if(contacts!=null)contacts.setVisibility(f.str("callback").isEmpty()?View.GONE:View.VISIBLE);
            String receipt=waiting?(f.flag("pairingLost")?"SOS undelivered · Call your parent":"Waiting to send · Keep mobile data on"):
                    sent>0 && seen>=sent?"Your parent saw this SOS":f.num("sosDelivered")>0?"Received on parent phone · "+when(f.num("sosDelivered")):"";
            delivery.setText(receipt);delivery.setTextColor(unanswered?RED:GREEN);delivery.setVisibility(receipt.isEmpty()?View.GONE:View.VISIBLE);
            urgentCall.setVisibility(unanswered && !f.str("callback").isEmpty()?View.VISIBLE:View.GONE);
            long practice=f.num("lastPractice");
            boolean supported=f.num("peerVersion")>0 && !f.flag("pairingLost");
            practiceButton.setEnabled(supported && (practice==0 || f.num("seenPractice")>=practice));
            practiceState.setText(!supported?"Update and connect both phones to practice together.":practice==0?"Try a clearly labeled alert with your parent.":
                    f.num("seenPractice")>=practice?"Your parent saw the practice alert.":f.num("deliveredPractice")>=practice?"Practice received on parent phone.":"Practice alert waiting to send.");
        }
        if(f.muted())line+="\n"+muteLabel();
        connection.setText(line);
        if(parent){
            JSONArray requests=Family.array(f.str("requests"));JSONObject first=null;
            for(int i=0;i<requests.length();i++){JSONObject e=requests.optJSONObject(i);if(first==null)first=e;if("SOS".equals(e.optString("kind"))){first=e;break;}}
            requestCard.setVisibility(first==null?View.GONE:View.VISIBLE);
            if(first!=null){
                final String kind=first.optString("kind");final long seq=first.optLong("seq");
                requestTitle.setText("SOS".equals(kind)?"Your child asked for help":"Practice alert");
                requestTime.setText("Requested "+when(first.optLong("time")));
                if(seq!=requestSeq || !kind.equals(requestKind)){
                    if(seenButton!=null)requestCard.removeView(seenButton);
                    requestKind=kind;requestSeq=seq;
                    seenButton=button(requestCard,"I saw this","SOS".equals(kind)?RED:GREEN,()->{
                        if(f.acknowledge(kind,seq)){refresh();if(!FamilyService.running)startReceiver();}
                    });
                }
            }
        }
        if(parent && latestAlert!=null && !lastHistory.equals(f.str("history"))){
            lastHistory=f.str("history");latestAlert.setVisibility(View.GONE);JSONArray entries=Family.array(lastHistory);
            for(int i=entries.length()-1;i>=0;i--){
                JSONObject entry=entries.optJSONObject(i);if(entry==null)continue;
                String kind=entry.optString("kind");
                if(!"SOS".equals(kind) && !"OUTSIDE".equals(kind) && !"NEAR".equals(kind))continue;
                String name="SOS".equals(kind)?"Help requested":"OUTSIDE".equals(kind)?"Outside boundary":"Near boundary";
                alertSummary.setText(name+"\n"+when(entry.optLong("time")));latestAlert.setVisibility(View.VISIBLE);break;
            }
        }
        if(action!=null){
            action.setText(parent?(FamilyService.running?"Pause receiver":"Start receiver"):(active?"End walk":"Start walk"));
            if(parent)action.setContentDescription(FamilyService.running?"Pause receiver":"Start receiver");
        }
    }
    private void editor(){editor(null);}
    private void editor(Bundle saved){
        layout("editor");title("Boundary");
        text(page,"Tap to add corners. Drag a corner to adjust it.",16,MUTED,false);gap(12);
        map=new WalkMap(this,saved==null?f.fence():Family.points(Family.array(saved.getString("draftCorners","[]"))),true);
        map.setChecks(Family.points(Family.array(saved==null?f.str("checks"):saved.getString("draftChecks","[]"))));
        if(saved!=null)map.restoreViewport(saved.getDoubleArray("viewport"));
        map.setBackground(bg(MIST,18));map.setClipToOutline(true);page.addView(map,-1,dp(Math.min(380,Math.max(200,getResources().getConfiguration().screenHeightDp*.38f))));
        LinearLayout r=row();button(r,"My location",0,()->precise(this::locate));button(r,"Coordinates",0,this::coords);
        LinearLayout z=row();button(z,"Zoom in",0,()->map.zoomBy(1));button(z,"Zoom out",0,()->map.zoomBy(-1));
        button(page,"Edit corners and reminders",0,this::editPoints);
        button(page,"Add a check reminder",0,()->{
            if(!map.positioned()){message("Center the map first, or add a reminder by coordinates in Edit corners and reminders.");return;}
            map.addCheckOnTap();Toast.makeText(this,"Tap the place to say ‘Stop and check.’",Toast.LENGTH_LONG).show();
        });
        LinearLayout edits=row();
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
        dock.setVisibility(View.VISIBLE);LinearLayout save=column();pad(save,14,4,2);dock.addView(save,-1,-2);
        LinearLayout tools=horizontal();save.addView(tools);TextView count=text(tools,"",14,MUTED,true);
        count.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        Button undo=button(tools,"Undo corner",0,()->map.undo());
        Button saveButton=button(save,"Save boundary",GREEN,()->{
            if(!Boundary.valid(map.vertices())){message("Use at least three distinct corners, draw them in order without crossing lines, and cover at least 100 square meters.");return;}
            f.saveFence(map.vertices(),map.checks());parent();
        });
        map.onChange=()->{int n=map.vertices().size();boolean valid=Boundary.valid(map.vertices());
            count.setText(n<3?"Add "+(3-n)+" more "+(n==2?"corner":"corners"):valid?n+" corners":"Use 100 m² or more with no crossing edges");
            undo.setEnabled(n>0);saveButton.setEnabled(valid);saveButton.setAlpha(valid?1f:.55f);
        };map.onChange.run();parentNav();
        if(!map.positioned() && f.fence().isEmpty() && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)locate();
    }
    private void editPoints(){
        List<Boundary.Point> corners=map.vertices(),checks=map.checks();List<String> labels=new ArrayList<>();
        for(int i=0;i<corners.size();i++)labels.add("Corner "+(i+1));
        for(int i=0;i<checks.size();i++)labels.add("Check reminder "+(i+1));
        labels.add("Add corner by coordinates");labels.add("Add reminder by coordinates");
        new AlertDialog.Builder(this).setTitle("Corners and reminders").setItems(labels.toArray(new String[0]),(d,i)->{
            boolean add=i>=corners.size()+checks.size();boolean reminder=add?i==labels.size()-1:i>=corners.size();
            List<Boundary.Point> points=reminder?checks:corners;int index=add?points.size():reminder?i-corners.size():i;
            if(add && points.size()>=80){message("This boundary supports up to 80 of each point.");return;}
            EditText input=new EditText(this);input.setSingleLine();input.setHint("Latitude, longitude");
            if(!add){Boundary.Point old=points.get(index);input.setText(old.lat+", "+old.lon);}
            Runnable update=()->{if(reminder)map.setChecks(points);else map.setShape(points);map.onChange.run();};
            AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle(labels.get(i)).setView(input).setNegativeButton("Cancel",null).setPositiveButton("Apply",null);
            if(!add)builder.setNeutralButton("Remove",(dialog,w)->{points.remove(index);update.run();});
            AlertDialog dialog=builder.show();dialog.getButton(-1).setOnClickListener(v->{
                try{String[] pair=input.getText().toString().trim().split(",",-1);
                    if(pair.length!=2)throw new IllegalArgumentException();double lat=Double.parseDouble(pair[0]),lon=Double.parseDouble(pair[1]);
                    if(!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>85||Math.abs(lon)>180)throw new IllegalArgumentException();
                    Boundary.Point p=new Boundary.Point(lat,lon);if(add)points.add(p);else points.set(index,p);update.run();
                    if(!map.positioned())map.center(p);dialog.dismiss();
                }catch(IllegalArgumentException error){input.setError("Enter latitude and longitude, separated by a comma.");}
            });
        }).setNegativeButton("Done",null).show();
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
                    LinearLayout content=column();pad(content,20,4,8);
                    try{ImageView qr=new ImageView(this);qr.setImageBitmap(InvitationQr.image(code));qr.setContentDescription("Scan this invitation with the child phone");content.addView(qr,-1,dp(138));}
                    catch(com.google.zxing.WriterException ignored){}
                    TextView display=text(content,code,17,INK,true);display.setTextIsSelectable(true);display.setGravity(Gravity.CENTER);
                    text(content,"Scan or enter this code on the child phone. It expires in 10 minutes and pairs one child.",15,MUTED,false);
                    new AlertDialog.Builder(this).setTitle("Child phone invitation").setView(content)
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
    private String muteLabel(){
        return f.str("muteWalk").isEmpty()?"Boundary alerts muted until "+clock(f.num("muteUntil")):"Boundary alerts muted until this walk ends";
    }
    private String clock(long time){return DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(time));}
    private void editContact(Runnable done){
        EditText input=new EditText(this);input.setSingleLine();input.setInputType(InputType.TYPE_CLASS_PHONE);input.setText(f.str("callback"));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Parent contact number").setMessage("The child can call or text this number directly.").setView(input)
                .setNegativeButton("Cancel",null).setPositiveButton("Save",null).show();
        dialog.getButton(-1).setOnClickListener(v->{String number=input.getText().toString().replaceAll("[ ()-]","");
            if(!number.isEmpty() && !number.matches("[+]?[0-9]{7,15}")){input.setError("Enter 7 to 15 digits.");return;}
            f.prefs.edit().putString("callback",number).commit();dialog.dismiss();done.run();
        });
    }
    private void settings(){
        boolean parent=f.str("role").equals("parent");layout("settings");title(parent?"Family settings":"Connection settings");
        boolean cloud=CloudWalk.enabled(f);
        LinearLayout account=card();text(account,parent?(f.str("key").isEmpty()?"No child paired":"One child phone paired"):(f.flag("pairingLost")?"Family pairing needs attention":cloud?"Paired over mobile data or Wi-Fi":"Paired to "+f.str("host")),20,INK,true);space(account,6);
        text(account,cloud?"Each phone uses its own internet connection. Keep the parent receiver on for alerts. The child’s GPS guidance also works offline.":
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
            LinearLayout familyOptions=list();
            item(familyOptions,R.drawable.ic_phone,"Parent contact number",f.str("callback").isEmpty()?"Add a number for calls and texts.":f.str("callback"),()->editContact(this::settings));
            rule(familyOptions);item(familyOptions,R.drawable.ic_boundary,f.muted()?"Resume boundary alerts":"Mute boundary alerts",f.muted()?muteLabel():null,()->{
                if(f.muted()){f.prefs.edit().putBoolean("muted",false).commit();settings();return;}
                boolean active=f.flag("remoteActive") && !f.str("walkId").isEmpty() && System.currentTimeMillis()-f.num("contact")<Family.STALE_MS;
                String[] options=active?new String[]{"For 30 minutes","Until this walk ends (up to 12 hours)"}:new String[]{"For 30 minutes"};
                new AlertDialog.Builder(this).setTitle("Mute boundary guidance").setItems(options,(dialog,index)->{f.mute(index==1);settings();}).setNegativeButton("Cancel",null).show();
            });
            section("Pairing");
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
        section("This phone");button(page,"Reset this phone",0,()->confirm("Erase this phone’s SafeSteps data?","This removes the pairing, saved boundary, and local records. To pair again, also remove the old pairing on the other phone.","Erase",()->{
            if(WalkService.running || FamilyService.running){message("End the walk or pause the receiver first.");return;}
            unlink(true);
        }));if(parent)parentNav();else button(page,"Back to my walk",GREEN,this::home);
    }
    private void history(){
        layout("history");title("Walk history");JSONArray a=Family.array(f.str("history"));
        if(a.length()==0){LinearLayout c=card();c.addView(icon(R.drawable.ic_activity,GREEN,30));space(c,12);text(c,"No walks yet",21,INK,true);space(c,6);text(c,"Walks and SOS requests appear here when the child phone checks in.",16,MUTED,false);}
        LinkedHashMap<String,List<JSONObject>> groups=new LinkedHashMap<>();String inferred="";int legacy=0;
        for(int i=0;i<a.length();i++){
            JSONObject e=a.optJSONObject(i);if(e==null)continue;
            String kind=e.optString("kind"),key=e.optString("walk");
            if(kind.equals("START"))inferred=key.isEmpty()?"legacy-"+(++legacy):key;
            if(key.isEmpty())key=e.has("walk") || inferred.isEmpty()?"event-"+i:inferred;
            groups.computeIfAbsent(key,k->new ArrayList<>()).add(e);
            if(kind.equals("STOP"))inferred="";
        }
        List<List<JSONObject>> walks=new ArrayList<>(groups.values());Collections.reverse(walks);
        for(List<JSONObject> walk:walks){
            JSONObject first=walk.get(0),last=walk.get(walk.size()-1);long start=first.optLong("time");
            String day=DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(start));
            String heading=first.optString("kind").equals("START")?"Walk · "+day+" · "+clock(start):"Reports · "+day;
            if(last.optString("kind").equals("STOP"))heading+=" – "+clock(last.optLong("time"));
            gap(12);text(page,heading,16,INK,true);gap(7);LinearLayout group=list();
            for(int i=walk.size()-1;i>=0;i--){
            JSONObject e=walk.get(i);String kind=e.optString("kind");long recorded=e.optLong("time"),received=e.optLong("received");
            if(i<walk.size()-1)rule(group);
            boolean alert="SOS".equals(kind)||"OUTSIDE".equals(kind),near="NEAR".equals(kind);LinearLayout entry=horizontal();pad(entry,14,13,13);group.addView(entry);
            int glyph="SOS".equals(kind)?R.drawable.ic_sos:alert||near?R.drawable.ic_alert:"INSIDE".equals(kind)?R.drawable.ic_check:"STOP".equals(kind)?R.drawable.ic_pause:R.drawable.ic_walk;
            entry.addView(icon(glyph,alert?RED:near?0xff87581b:GREEN,22));space(entry,12);
            LinearLayout words=column();entry.addView(words,new LinearLayout.LayoutParams(0,-2,1));text(words,Alerts.event(kind),16,INK,true);space(words,3);String time=received-recorded>Family.STALE_MS?"Occurred "+when(recorded)+" · Received "+when(received):clock(recorded);
            text(words,time,13,MUTED,false);
            }
        }
        parentNav();
    }
    public void onBackPressed(){if(pairing)return;if(screen.equals("editor")){confirm("Leave the editor?","Any unsaved changes will be lost.","Leave",this::parent);return;}
        if(screen.equals("settings")||screen.equals("history")||screen.equals("join"))home();else super.onBackPressed();}
}
