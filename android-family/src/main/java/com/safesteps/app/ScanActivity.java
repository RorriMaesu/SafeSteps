package com.safesteps.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.Camera;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import com.google.zxing.PlanarYUVLuminanceSource;
import java.util.List;

/** Frames are decoded on this device and are never saved or sent. */
@SuppressWarnings("deprecation")
public final class ScanActivity extends Activity implements SurfaceHolder.Callback {
    private SurfaceView preview;
    private Camera camera;
    private TextView hint;
    private boolean resumed,ready;
    private final java.util.concurrent.ExecutorService decoder=java.util.concurrent.Executors.newSingleThreadExecutor();
    public void onCreate(Bundle saved){
        super.onCreate(saved);LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(0xff153e32);hint=new TextView(this);hint.setPadding(24,24,24,24);hint.setTextSize(19);hint.setTextColor(-1);
        hint.setText("Point the camera at the invitation on the parent phone.");layout.addView(hint);
        preview=new SurfaceView(this);layout.addView(preview,new LinearLayout.LayoutParams(-1,0,1));preview.getHolder().addCallback(this);
        Button back=new Button(this);back.setText("Enter code instead");back.setOnClickListener(v->finish());layout.addView(back);setContentView(layout);
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.CAMERA},1);
    }
    public void onRequestPermissionsResult(int id,String[] p,int[] result){super.onRequestPermissionsResult(id,p,result);if(result.length>0 && result[0]==PackageManager.PERMISSION_GRANTED)open();else hint.setText("Camera access is off. You can enter or paste the invitation code.");}
    protected void onResume(){super.onResume();resumed=true;open();}
    protected void onPause(){resumed=false;close();super.onPause();}
    protected void onDestroy(){decoder.shutdownNow();super.onDestroy();}
    public void surfaceCreated(SurfaceHolder holder){ready=true;open();}
    public void surfaceChanged(SurfaceHolder holder,int f,int w,int h){}
    public void surfaceDestroyed(SurfaceHolder holder){ready=false;close();}
    private void close(){if(camera!=null){camera.setOneShotPreviewCallback(null);camera.release();camera=null;}}
    private void open(){
        if(camera!=null || !ready || !resumed || checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)return;
        try{
            Camera.CameraInfo info=new Camera.CameraInfo();int index=0;
            for(;index<Camera.getNumberOfCameras();index++){Camera.getCameraInfo(index,info);if(info.facing==Camera.CameraInfo.CAMERA_FACING_BACK)break;}
            if(index==Camera.getNumberOfCameras()){index=0;Camera.getCameraInfo(index,info);}
            camera=Camera.open(index);int display=getWindowManager().getDefaultDisplay().getRotation()*90;
            camera.setDisplayOrientation(info.facing==Camera.CameraInfo.CAMERA_FACING_BACK?(info.orientation-display+360)%360:(360-(info.orientation+display)%360)%360);
            Camera.Parameters p=camera.getParameters();List<String> focus=p.getSupportedFocusModes();
            if(focus!=null && focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            p.setPreviewFormat(android.graphics.ImageFormat.NV21);camera.setParameters(p);camera.setPreviewDisplay(preview.getHolder());camera.startPreview();next();
        }catch(Exception e){close();hint.setText("Camera unavailable. Enter the invitation code instead.");}
    }
    private void next(){
        if(camera==null || isFinishing())return;
        camera.setOneShotPreviewCallback((frame,device)->{
            if(device!=camera || frame==null)return;
            Camera.Size size=device.getParameters().getPreviewSize();
            decoder.execute(()->{
                String result=null;
                try{result=InvitationQr.read(new PlanarYUVLuminanceSource(frame,size.width,size.height,0,0,size.width,size.height,false));}
                catch(com.google.zxing.ReaderException | IllegalArgumentException ignored){}
                final String code=result;
                runOnUiThread(()->{
                    if(camera!=device || isFinishing())return;
                    if(code==null)preview.postDelayed(()->{if(camera==device)next();},150);
                    else{setResult(RESULT_OK,new Intent().putExtra("code",code));finish();}
                });
            });
        });
    }
}
