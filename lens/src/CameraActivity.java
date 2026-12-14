package local.phoenix.clearcamera;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.*;
import android.hardware.camera2.params.MeteringRectangle;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.Size;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;

public final class CameraActivity extends Activity implements TextureView.SurfaceTextureListener {
    // SM-N986N: request a single camera. No automatic or logical rear camera fallback.
    static final String MAIN="0", ULTRA="2", SELFIE="1";
    static final int ACCENT=0xffffd60a, DARK=0xff0c0c0e, WHITE=0xfffafafa, MUTED=0xff8e8e93, RED=0xffff3b30;
    static final int FLASH_AUTO=0, FLASH_ON=1, FLASH_OFF=2;

    final Handler ui=new Handler(Looper.getMainLooper());
    String lens=MAIN;
    Mode mode=Mode.PHOTO;
    Studio studio=new Studio(this);
    final PanoramaSession pano=new PanoramaSession();
    final java.util.concurrent.ExecutorService writer=java.util.concurrent.Executors.newSingleThreadExecutor();
    SensorManager sensors;
    Sensor gyro;

    int shot, serial, angle, flashMode=FLASH_AUTO;
    boolean visible, movie, recording, busy, mic, ready, moreOpen;
    boolean hdr=true, uhd=true, showGrid=true, showHistogram=false;
    float zoom=1, maxZoom=1;
    long started;

    CameraManager manager;
    CameraDevice camera;
    CameraCharacteristics info;
    CameraCaptureSession session;
    CaptureRequest.Builder repeating;
    Rect activeCrop;
    Surface display;
    Size previewSize, movieSize;
    ImageReader reader;
    MediaRecorder recorder;
    Uri recent;
    boolean recentMovie;

    TextureView texture;
    ViewfinderOverlay overlay;
    MoreOverlay moreOverlay;
    ZoomBar zoomBar;
    ProDeck proDeck;
    ModeStrip modeStrip;
    ImageView galleryThumb;
    TextView message, resBadge;
    FrameLayout finder, galleryWrap;
    LinearLayout top;
    Button topCenter, micBtn, retry;
    ImageButton flashBtn, gridBtn, filterBtn, dotsBtn, flip;
    ShutterButton shutter;
    OrientationEventListener orientation;

    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    LinearLayout row(){
        LinearLayout l=new LinearLayout(this);
        l.setGravity(Gravity.CENTER);
        return l;
    }
    GradientDrawable pill(int color){
        GradientDrawable d=new GradientDrawable();
        d.setCornerRadius(dp(40)); d.setColor(color); return d;
    }
    GradientDrawable circle(int color, int strokeColor){
        GradientDrawable d=new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        if(strokeColor!=0)d.setStroke(Math.max(1,dp(1)),strokeColor);
        return d;
    }
    TextView label(String text,int size){
        TextView t=new TextView(this); t.setText(text); t.setGravity(Gravity.CENTER);
        t.setTextColor(WHITE); t.setTextSize(size); return t;
    }
    Button key(LinearLayout parent,String name,int width,Runnable action){
        Button b=new Button(this);
        b.setText(name); b.setAllCaps(false); b.setTextSize(12); b.setSingleLine(true);
        b.setPadding(0,0,0,0); b.setMinWidth(0); b.setMinimumWidth(0);
        b.setMinimumHeight(0); b.setMinHeight(0);
        Anim.springPress(b);
        b.setOnClickListener(v->action.run());
        style(b,false);
        if(parent!=null)parent.addView(b,new LinearLayout.LayoutParams(dp(width),dp(36)));
        return b;
    }
    ImageButton iconBtn(LinearLayout parent, int iconRes, String desc, Runnable action){
        ImageButton b=new ImageButton(this);
        b.setImageResource(iconRes);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setBackground(pill(Color.TRANSPARENT));
        b.setContentDescription(desc);
        Anim.springPress(b);
        b.setOnClickListener(v->action.run());
        if(parent!=null)parent.addView(b,new LinearLayout.LayoutParams(dp(40),dp(40)));
        return b;
    }
    void style(Button b,boolean live){
        b.setTextColor(live?DARK:WHITE); b.setBackground(pill(live?ACCENT:Color.TRANSPARENT));
    }

    int batteryLevel(){
        BatteryManager bm=getSystemService(BatteryManager.class);
        return bm!=null?bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY):-1;
    }

    void buildUi(){
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout root=new LinearLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        // Top Bar matching Image 1 & 2: Flash | Grid | HDR / 4K+Mic | Filters | Dots Menu
        top=row();
        top.setBackgroundColor(0xff0a0a0c);
        top.setPadding(dp(14),0,dp(14),0);

        flashBtn=iconBtn(top,R.drawable.ic_flash,"Flash mode",()->{flashMode=(flashMode+1)%3;apply();refresh();});
        top.addView(new Space(this),new LinearLayout.LayoutParams(0,0,1));

        gridBtn=iconBtn(top,R.drawable.ic_grid,"Grid lines",()->{showGrid=!showGrid;refresh();});
        top.addView(new Space(this),new LinearLayout.LayoutParams(0,0,1));

        topCenter=key(top,"HDR\nAUTO",62,this::toggleTopCenter);
        topCenter.setSingleLine(false);
        topCenter.setLineSpacing(0f,0.9f);
        topCenter.setTypeface(Typeface.DEFAULT_BOLD);

        micBtn=key(top,"Mic",48,this::toggleAudio);
        micBtn.setTextSize(11);
        ((LinearLayout.LayoutParams)micBtn.getLayoutParams()).leftMargin=dp(6);

        top.addView(new Space(this),new LinearLayout.LayoutParams(0,0,1));

        filterBtn=iconBtn(top,R.drawable.ic_filters,"Filters and histogram",()->studio.filtersSheet());
        top.addView(new Space(this),new LinearLayout.LayoutParams(0,0,1));

        dotsBtn=iconBtn(top,R.drawable.ic_menu_dots,"More modes",()->toggleMore(!moreOpen));
        root.addView(top,-1,dp(52));

        // Viewfinder container
        finder=new FrameLayout(this);
        finder.setBackgroundColor(Color.BLACK);

        texture=new TextureView(this);
        finder.addView(texture,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        texture.setSurfaceTextureListener(this);
        finder.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fit());

        overlay=new ViewfinderOverlay(this);
        finder.addView(overlay,new FrameLayout.LayoutParams(-1,-1));

        resBadge=label("",11);
        resBadge.setTypeface(Typeface.DEFAULT_BOLD);
        resBadge.setPadding(dp(10),dp(4),dp(10),dp(4));
        resBadge.setBackground(pill(0x66000000));
        FrameLayout.LayoutParams resLp=new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER_HORIZONTAL|Gravity.TOP);
        resLp.topMargin=dp(10);
        finder.addView(resBadge,resLp);

        message=label("",14);
        message.setPadding(dp(16),dp(8),dp(16),dp(8));
        message.setBackground(pill(0xb8000000));
        FrameLayout.LayoutParams note=new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER_HORIZONTAL|Gravity.TOP);
        note.topMargin=dp(44); finder.addView(message,note);

        retry=key(null,"Retry",110,this::reopen);
        style(retry,true);
        finder.addView(retry,new FrameLayout.LayoutParams(dp(120),dp(44),Gravity.CENTER));

        // Bottom viewfinder stack: ZoomBar above ProDeck (when in Pro mode)
        LinearLayout vfBottom=new LinearLayout(this);
        vfBottom.setOrientation(LinearLayout.VERTICAL);
        vfBottom.setGravity(Gravity.CENTER_HORIZONTAL);

        zoomBar=new ZoomBar(this,new ZoomBar.Listener(){
            @Override public void onSelectLens(String lensId,float targetZoom){choose(lensId,targetZoom);}
            @Override public void onScrubZoom(float z){
                if(!ready||busy||mode==Mode.PANORAMA||mode.slow())return;
                zoom=Math.min(maxZoom,Math.max(1f,z));
                apply();
                zoomBar.update(lens,zoom,maxZoom,mode.mainOnly(),mode!=Mode.PANORAMA&&!mode.slow(),!recording&&!busy);
            }
        });
        LinearLayout.LayoutParams zlp=new LinearLayout.LayoutParams(-2,-2);
        zlp.bottomMargin=dp(10);
        vfBottom.addView(zoomBar,zlp);

        proDeck=new ProDeck(this,studio,()->{apply();refresh();});
        proDeck.setVisibility(View.GONE);
        vfBottom.addView(proDeck,new LinearLayout.LayoutParams(-1,-2));

        FrameLayout.LayoutParams vfBotLp=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);
        finder.addView(vfBottom,vfBotLp);

        // Full-viewfinder translucent frosted MORE grid (Image 1 middle screen)
        moreOverlay=new MoreOverlay(this,studio.hasExpertRaw(),new MoreOverlay.Listener(){
            @Override public void onPickMode(Mode m){
                toggleMore(false);
                select(m);
            }
            @Override public void onOpenExpertRaw(){
                toggleMore(false);
                studio.launchExpertRaw();
            }
            @Override public void onDismiss(){
                toggleMore(false);
            }
        });
        finder.addView(moreOverlay,new FrameLayout.LayoutParams(-1,-1));

        root.addView(finder,new LinearLayout.LayoutParams(-1,0,1));

        // Animated mode carousel: NIGHT | VIDEO | PHOTO | PORTRAIT | MORE  or  [ PRO × ]
        modeStrip=new ModeStrip(this,new ModeStrip.Listener(){
            @Override public void onModeSelected(Mode m){
                toggleMore(false);
                if(mode!=m)select(m);
            }
            @Override public void onMoreClicked(){
                toggleMore(!moreOpen);
            }
            @Override public void onExitSubMode(){
                toggleMore(false);
                select(movie?Mode.VIDEO:Mode.PHOTO);
            }
        });
        modeStrip.setBackgroundColor(Color.BLACK);
        root.addView(modeStrip,-1,dp(46));

        // Bottom capture bar: Circular Gallery (left), Shutter (center), Circular Flip (right)
        LinearLayout bar=row();
        bar.setBackgroundColor(Color.BLACK);
        bar.setPadding(dp(28),0,dp(28),dp(12));

        galleryWrap=new FrameLayout(this);
        galleryWrap.setBackground(circle(0xff1c1c1e,0xff48484a));
        galleryWrap.setClipToOutline(true);
        galleryWrap.setClickable(true);galleryWrap.setFocusable(true);
        galleryWrap.setContentDescription("Last capture");
        Anim.springPress(galleryWrap);
        galleryWrap.setOnClickListener(v->showRecent());
        galleryThumb=new ImageView(this);
        galleryThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        galleryWrap.addView(galleryThumb,new FrameLayout.LayoutParams(-1,-1));
        bar.addView(galleryWrap,dp(48),dp(48));

        bar.addView(new Space(this),new LinearLayout.LayoutParams(0,0,1));

        shutter=new ShutterButton(this);
        shutter.setOnClickListener(v->{
            if(moreOpen){toggleMore(false);return;}
            press();
        });
        bar.addView(shutter,dp(72),dp(72));

        bar.addView(new Space(this),new LinearLayout.LayoutParams(0,0,1));

        flip=new ImageButton(this);
        flip.setImageResource(R.drawable.ic_flip);
        flip.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        flip.setBackground(circle(0xff26262a,0xff3a3a3c));
        flip.setContentDescription("Switch camera");
        Anim.springPress(flip);
        flip.setOnClickListener(v->{
            if(moreOpen)toggleMore(false);
            choose(SELFIE.equals(lens)?MAIN:SELFIE,1);
        });
        bar.addView(flip,dp(48),dp(48));

        root.addView(bar,-1,dp(98));

        ScaleGestureDetector pinch=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector g){
                if(ready&&!busy&&!moreOpen&&mode!=Mode.PANORAMA&&!mode.slow()){
                    zoom=Math.min(maxZoom,Math.max(1,zoom*g.getScaleFactor()));
                    apply();
                    zoomBar.update(lens,zoom,maxZoom,mode.mainOnly(),true,!recording&&!busy);
                }
                return true;
            }
        });
        GestureDetector tap=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onSingleTapUp(MotionEvent e){
                if(moreOpen){toggleMore(false);return true;}
                if(ready&&!busy&&texture.getWidth()>0&&texture.getHeight()>0){
                    focusAt(e.getX()/texture.getWidth(),e.getY()/texture.getHeight());
                }
                return true;
            }
        });
        texture.setOnTouchListener((v,e)->{
            pinch.onTouchEvent(e);
            tap.onTouchEvent(e);
            return true;
        });

        setContentView(root);
        refresh();
    }

    void toggleMore(boolean open){
        if(recording||busy)return;
        if(moreOpen==open)return;
        moreOpen=open;
        moreOverlay.setOpen(open,mode);
        refresh();
    }

    void toggleTopCenter(){
        if(busy||recording)return;
        if(movie){
            if(mode.slow())return;
            uhd=!uhd;
            refresh();
            reopen();
        }else{
            hdr=!hdr;
            apply();
            refresh();
        }
    }

    void refresh(){
        boolean change=!recording&&!busy&&!pano.isActive();
        for(View v:new View[]{flip,filterBtn,dotsBtn,topCenter,micBtn,flashBtn,gridBtn})
            v.setEnabled(change);

        boolean flashAvailable=info!=null&&Boolean.TRUE.equals(info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE));
        flashBtn.setVisibility(flashAvailable&&mode!=Mode.PANORAMA?View.VISIBLE:View.INVISIBLE);
        flashBtn.setEnabled(ready&&!busy&&!pano.isActive());
        flashBtn.setImageResource(flashMode==FLASH_OFF?R.drawable.ic_flash_off:R.drawable.ic_flash);
        flashBtn.setColorFilter(flashMode==FLASH_ON?ACCENT:flashMode==FLASH_OFF?MUTED:WHITE);

        gridBtn.setColorFilter(showGrid?ACCENT:MUTED);

        if(movie){
            boolean is4k=uhd&&!SELFIE.equals(lens)&&!mode.slow();
            topCenter.setText(mode.slow()?"720p":is4k?"4K":"1080p");
            topCenter.setBackground(null);
            topCenter.setTextColor(is4k?ACCENT:WHITE);
            topCenter.setVisibility(View.VISIBLE);
        }else{
            topCenter.setText(hdr?"HDR\nAUTO":"HDR\nOFF");
            topCenter.setBackground(null);
            topCenter.setTextColor(hdr?ACCENT:MUTED);
            topCenter.setVisibility(mode.pro()||mode==Mode.NIGHT||mode==Mode.SPORTS||mode==Mode.PANORAMA?View.INVISIBLE:View.VISIBLE);
        }

        micBtn.setVisibility(mode.sound()?View.VISIBLE:View.GONE);
        micBtn.setText(mic?"Mic on":"Mic off");
        micBtn.setTextColor(mic?ACCENT:MUTED);
        micBtn.setBackground(pill(0xff1c1c1e));

        filterBtn.setColorFilter(studio.filter!=0||showHistogram?ACCENT:WHITE);
        dotsBtn.setColorFilter(moreOpen?ACCENT:WHITE);

        boolean showZoom=!SELFIE.equals(lens)&&!recording&&!moreOpen&&!pano.isActive();
        Anim.fadePanel(zoomBar,showZoom,150);
        zoomBar.update(lens,zoom,maxZoom,mode.mainOnly(),mode!=Mode.PANORAMA&&!mode.slow(),change);

        boolean showPro=mode.pro()&&!moreOpen&&!recording;
        Anim.slideOverlay(proDeck,showPro,dp(18),180);
        if(mode.pro())proDeck.refresh(movie);

        modeStrip.update(mode,moreOpen,change);

        flip.setVisibility(mode.mainOnly()||mode==Mode.PANORAMA?View.INVISIBLE:View.VISIBLE);
        boolean activeCapture=recording||pano.isActive();
        shutter.setEnabled(ready&&!busy);
        shutter.setMode(movie||pano.isActive(),activeCapture);
        shutter.setAlpha(shutter.isEnabled()?1f:0.35f);
        shutter.setContentDescription(pano.isActive()?"Finish panorama":recording?"Stop recording":movie?"Record video":"Take photo");

        galleryWrap.setEnabled(change&&recent!=null);
        galleryWrap.setAlpha(galleryWrap.isEnabled()?1f:0.4f);

        String badge=SELFIE.equals(lens)?"FRONT":ULTRA.equals(lens)?"0.5× WIDE":
                (movie?(uhd&&!mode.slow()?"4K UHD":"1080p"):(mode==Mode.PHOTO?"12 MP":mode.title.toUpperCase(Locale.US)));
        resBadge.setText(badge);
        resBadge.setVisibility(ready&&!moreOpen&&!recording&&!pano.isActive()?View.VISIBLE:View.GONE);

        long elapsed=recording?(SystemClock.elapsedRealtime()-started)/1000:0;
        boolean histVisible=(mode.pro()||showHistogram)&&!moreOpen&&!recording&&mode!=Mode.PANORAMA;
        overlay.setState(showGrid&&mode!=Mode.PANORAMA&&!moreOpen,movie,recording,histVisible,
                mode==Mode.PANORAMA&&!moreOpen,batteryLevel(),elapsed);
        if(mode==Mode.PANORAMA&&!moreOpen){
            overlay.setPanoramaState(pano.isActive(),pano.direction(),pano.sliceCount(),
                    pano.totalRatio()+Math.abs(pano.currentDxRatio()),pano.currentDyRatio(),
                    pano.tooFast(),pano.previewStrip());
        }
    }

    boolean granted(String p){return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
    final SensorEventListener gyroListener=new SensorEventListener(){
        @Override public void onSensorChanged(SensorEvent e){
            if(pano.isActive())pano.updateGyro(e.values[1]);
        }
        @Override public void onAccuracyChanged(Sensor s,int accuracy){}
    };
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        manager=getSystemService(CameraManager.class);
        sensors=getSystemService(SensorManager.class);
        if(sensors!=null)gyro=sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        orientation=new OrientationEventListener(this){
            @Override public void onOrientationChanged(int degrees){
                if(degrees>=0)angle=((degrees+45)/90*90)%360;
            }
        };
        buildUi();
        if(!granted(Manifest.permission.CAMERA))requestPermissions(new String[]{Manifest.permission.CAMERA},1);
    }
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] results){
        super.onRequestPermissionsResult(code,p,results);
        if(code==2){mic=granted(Manifest.permission.RECORD_AUDIO);refresh();}
        if(code==1&&visible)reopen();
    }
    void toggleAudio(){
        if(!mic&&!granted(Manifest.permission.RECORD_AUDIO))requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},2);
        else {mic=!mic;refresh();}
    }
    @Override protected void onResume(){
        super.onResume();visible=true;orientation.enable();
        if(sensors!=null&&gyro!=null)sensors.registerListener(gyroListener,gyro,SensorManager.SENSOR_DELAY_GAME);
        reopen();
    }
    @Override protected void onPause(){
        visible=false;orientation.disable();
        if(sensors!=null)sensors.unregisterListener(gyroListener);
        closeCamera();super.onPause();
    }
    @Override public void onSurfaceTextureAvailable(SurfaceTexture s,int w,int h){reopen();}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s){closeCamera();return true;}
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s,int w,int h){}
    @Override public void onSurfaceTextureUpdated(SurfaceTexture s){}

    void choose(String id,float crop){
        if(busy||recording)return;
        if(id.equals(lens)&&ready){zoom=Math.min(maxZoom,Math.max(1f,crop));apply();refresh();return;}
        lens=id;zoom=Math.max(1f,crop);if(flashMode==FLASH_ON&&movie)flashMode=FLASH_AUTO;reopen();
    }
    void select(Mode m){
        if(busy||recording||pano.isActive())return;
        mode=m;movie=m.video;studio.reset();zoom=1;
        if(flashMode==FLASH_ON&&movie)flashMode=FLASH_AUTO;
        if(m.mainOnly()||(m==Mode.PANORAMA&&SELFIE.equals(lens)))lens=MAIN;
        reopen();
    }
    String tip(){
        if(mode==Mode.PANORAMA)return pano.isActive()?"":"Tap shutter and pan smoothly left or right";
        if(mode==Mode.PHOTO||mode==Mode.VIDEO||mode==Mode.PRO||mode==Mode.PRO_VIDEO||mode==Mode.MONO||mode==Mode.SPORTS)return "";
        return mode.summary;
    }
    @Override protected void onDestroy(){writer.shutdown();super.onDestroy();}

    void fit(){
        if(previewSize==null||finder.getWidth()==0||finder.getHeight()==0)return;
        float aspect=(float)previewSize.getHeight()/previewSize.getWidth();
        int w=Math.min(finder.getWidth(),Math.round(finder.getHeight()*aspect));
        int h=Math.round(w/aspect);
        FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)texture.getLayoutParams();
        if(w!=p.width||h!=p.height){p.width=w;p.height=h;texture.setLayoutParams(p);}
        int left=(finder.getWidth()-w)/2;
        int topPad=(finder.getHeight()-h)/2;
        overlay.setPreviewBounds(left,topPad,left+w,topPad+h);
    }

    void note(String s,boolean offerRetry){
        message.setText(s);message.setVisibility(s.isEmpty()?View.GONE:View.VISIBLE);
        retry.setVisibility(offerRetry?View.VISIBLE:View.GONE);
    }
    void fail(String reason){closeCamera();note(reason,true);refresh();}
    void closeCamera(){
        serial++;ready=false;busy=false;
        pano.reset();
        ui.removeCallbacks(tick);
        ui.removeCallbacks(histTick);
        ui.removeCallbacks(panoTick);
        if(recording)finishMovie();
        if(session!=null){session.close();session=null;}
        repeating=null;activeCrop=null;
        if(camera!=null){camera.close();camera=null;}
        if(recorder!=null){recorder.release();recorder=null;}
        if(reader!=null){reader.close();reader=null;}
        if(display!=null){display.release();display=null;}
        info=null;
    }

    void reopen(){
        closeCamera();refresh();
        if(!visible||!texture.isAvailable())return;
        if(!granted(Manifest.permission.CAMERA)){
            note("Camera permission required",true);
            retry.setOnClickListener(v->requestPermissions(new String[]{Manifest.permission.CAMERA},1));
            return;
        }
        retry.setOnClickListener(v->reopen());
        note("Opening camera…",false);
        int generation=serial;
        try{
            if(!Arrays.asList(MAIN,ULTRA,SELFIE).contains(lens)||!Arrays.asList(manager.getCameraIdList()).contains(lens)){
                fail("This lens is unavailable. Try another lens.");return;
            }
            info=manager.getCameraCharacteristics(lens);
            int facing=SELFIE.equals(lens)?CameraCharacteristics.LENS_FACING_FRONT:CameraCharacteristics.LENS_FACING_BACK;
            if(!Integer.valueOf(facing).equals(info.get(CameraCharacteristics.LENS_FACING))||
                !info.getPhysicalCameraIds().isEmpty()){fail("Unexpected camera configuration");return;}
            Float max=info.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
            maxZoom=max==null?1:Math.min(8,max);zoom=Math.min(zoom,maxZoom);
            manager.openCamera(lens,new CameraDevice.StateCallback(){
                @Override public void onOpened(CameraDevice device){
                    if(generation!=serial){device.close();return;}
                    camera=device;configure(generation);
                }
                @Override public void onDisconnected(CameraDevice d){
                    d.close();if(generation==serial)fail("Disconnected. Wait a few seconds, then retry.");
                }
                @Override public void onError(CameraDevice d,int error){
                    d.close();if(generation==serial)fail("Camera error "+error+". Close other camera apps and retry.");
                }
            },ui);
        }catch(Exception e){fail("Unable to open this lens. Try 1×.");}
    }

    static Size pick(Size[] choices,int target,double aspect){
        if(choices==null||choices.length==0)throw new IllegalArgumentException();
        return Collections.min(Arrays.asList(choices),Comparator.comparingDouble(s->
            10000*Math.abs((double)s.getWidth()/s.getHeight()-aspect)+Math.abs(s.getWidth()-target)));
    }
    int rotation(){return (info.get(CameraCharacteristics.SENSOR_ORIENTATION)+(SELFIE.equals(lens)?-angle:angle)+360)%360;}

    void configure(int gen){
        try{
            StreamConfigurationMap streams=info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            List<Surface> outputs=new ArrayList<>();
            Size size;
            if(movie){
                int targetW=(uhd&&!SELFIE.equals(lens))?3840:1920;
                movieSize=pick(streams.getOutputSizes(MediaRecorder.class),targetW,16.0/9);
                if(mode.slow()){
                    movieSize=null;
                    android.util.Range<Integer> fixed=new android.util.Range<>(mode.fps(),mode.fps());
                    for(Size sz:streams.getHighSpeedVideoSizes()){
                        if(sz.getWidth()==1280&&sz.getHeight()==720&&Arrays.asList(streams.getHighSpeedVideoFpsRangesFor(sz)).contains(fixed))movieSize=sz;
                    }
                    if(movieSize==null){fail("This frame rate is unavailable");return;}
                }
                size=movieSize;
            }else{
                size=pick(streams.getOutputSizes(ImageFormat.JPEG),4000,4.0/3);
                reader=ImageReader.newInstance(size.getWidth(),size.getHeight(),ImageFormat.JPEG,2);
                reader.setOnImageAvailableListener(r->{
                    if(gen!=serial)return;
                    try(Image im=r.acquireLatestImage()){
                        if(im==null)return;
                        ByteBuffer b=im.getPlanes()[0].getBuffer();
                        byte[] data=new byte[b.remaining()];b.get(data);
                        saveImage(data,mode,studio.filter,gen);
                    }catch(Exception e){busy=false;refresh();note("Photo could not be read",false);}
                },ui);
                outputs.add(reader.getSurface());
            }
            previewSize=mode.slow()?movieSize:pick(streams.getOutputSizes(SurfaceTexture.class),
                    mode==Mode.PANORAMA?1920:(movie?1280:1440),(double)size.getWidth()/size.getHeight());
            fit();
            SurfaceTexture st=texture.getSurfaceTexture();
            st.setDefaultBufferSize(previewSize.getWidth(),previewSize.getHeight());
            display=new Surface(st);
            outputs.add(display);
            openSession(gen,outputs,false);
        }catch(Exception e){fail("Preview unavailable. Try another lens.");}
    }

    void openSession(int gen,List<Surface> outputs,boolean startVideo)throws CameraAccessException{
        CameraCaptureSession.StateCallback callback=new CameraCaptureSession.StateCallback(){
            @Override public void onConfigured(CameraCaptureSession s){
                if(gen!=serial){s.close();return;}
                session=s;
                try{
                    repeating=camera.createCaptureRequest(startVideo?CameraDevice.TEMPLATE_RECORD:CameraDevice.TEMPLATE_PREVIEW);
                    repeating.addTarget(display);
                    if(startVideo)repeating.addTarget(outputs.get(1));
                    controls(repeating);
                    repeat();
                    if(startVideo){
                        recorder.start();recording=true;
                        started=SystemClock.elapsedRealtime();tick.run();
                        if(mode==Mode.HIGHLIGHTS)highlights(gen);
                    }
                    ready=true;busy=false;
                    overlay.showFocus(0.5f,0.5f,false);
                    note(recording?"":tip(),false);refresh();
                    ui.postDelayed(histTick,260);
                }catch(Exception e){fail(startVideo?"Unable to record. Try turning off the mic.":"Preview failed");}
            }
            @Override public void onConfigureFailed(CameraCaptureSession s){
                if(gen==serial)fail("Stream configuration unavailable");
            }
        };
        if(mode.slow()&&startVideo)camera.createConstrainedHighSpeedCaptureSession(outputs,callback,ui);
        else camera.createCaptureSession(outputs,callback,ui);
    }

    void repeat()throws CameraAccessException{
        if(session instanceof CameraConstrainedHighSpeedCaptureSession hs){
            int rate=mode.fps();
            repeating.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,new android.util.Range<>(rate,rate));
            hs.setRepeatingBurst(hs.createHighSpeedRequestList(repeating.build()),null,ui);
        }else session.setRepeatingRequest(repeating.build(),null,ui);
    }

    void controls(CaptureRequest.Builder b){
        int focus=movie?CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO:CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE;
        int[] supported=info.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        if(supported!=null)for(int f:supported)if(f==focus)b.set(CaptureRequest.CONTROL_AF_MODE,f);

        if(Boolean.TRUE.equals(info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))){
            int[] aeModes=info.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES);
            if(movie){
                b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON);
                b.set(CaptureRequest.FLASH_MODE,flashMode==FLASH_ON?CaptureRequest.FLASH_MODE_TORCH:CaptureRequest.FLASH_MODE_OFF);
            }else if(flashMode==FLASH_AUTO&&Studio.supports(aeModes,CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH)){
                b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH);
                b.set(CaptureRequest.FLASH_MODE,CaptureRequest.FLASH_MODE_OFF);
            }else if(flashMode==FLASH_ON&&Studio.supports(aeModes,CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH)){
                b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH);
                b.set(CaptureRequest.FLASH_MODE,CaptureRequest.FLASH_MODE_OFF);
            }else{
                b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON);
                b.set(CaptureRequest.FLASH_MODE,flashMode==FLASH_ON?CaptureRequest.FLASH_MODE_TORCH:CaptureRequest.FLASH_MODE_OFF);
            }
        }
        Rect a=info.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if(a!=null){
            int x=(int)(a.width()*(1-1/zoom)/2), y=(int)(a.height()*(1-1/zoom)/2);
            activeCrop=new Rect(a.left+x,a.top+y,a.right-x,a.bottom-y);
            b.set(CaptureRequest.SCALER_CROP_REGION,activeCrop);
        }
        if(mode==Mode.PANORAMA&&pano.isActive()){
            b.set(CaptureRequest.CONTROL_AE_LOCK,true);
            b.set(CaptureRequest.CONTROL_AWB_LOCK,true);
        }else{
            b.set(CaptureRequest.CONTROL_AE_LOCK,false);
            b.set(CaptureRequest.CONTROL_AWB_LOCK,false);
        }
        studio.apply(b);
    }

    void focusAt(float nx,float ny){
        overlay.showFocus(nx,ny,true);
        final int gen=serial;
        ui.postDelayed(()->{if(gen==serial)overlay.showFocus(nx,ny,false);},1600);
        if(!ready||info==null||session==null||repeating==null||mode.slow())return;
        Rect active=info.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        Integer ori=info.get(CameraCharacteristics.SENSOR_ORIENTATION);
        if(active==null||ori==null)return;
        MeteringRectangle[] mr={ViewfinderOverlay.focusRegion(nx,ny,activeCrop,active,ori,SELFIE.equals(lens))};
        Integer maxAf=info.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
        Integer maxAe=info.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);
        try{
            if(maxAe!=null&&maxAe>0)repeating.set(CaptureRequest.CONTROL_AE_REGIONS,mr);
            if(maxAf!=null&&maxAf>0&&studio.focus<0){
                repeating.set(CaptureRequest.CONTROL_AF_REGIONS,mr);
                repeating.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_AUTO);
                CaptureRequest.Builder trig=camera.createCaptureRequest(movie?CameraDevice.TEMPLATE_RECORD:CameraDevice.TEMPLATE_PREVIEW);
                trig.addTarget(display);
                controls(trig);
                if(maxAe!=null&&maxAe>0)trig.set(CaptureRequest.CONTROL_AE_REGIONS,mr);
                trig.set(CaptureRequest.CONTROL_AF_REGIONS,mr);
                trig.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_AUTO);
                trig.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_START);
                session.capture(trig.build(),null,ui);
            }
            repeat();
        }catch(Exception ignored){}
    }

    void apply(){
        if(!ready||session==null||repeating==null)return;
        try{controls(repeating);repeat();}
        catch(Exception e){fail("Camera controls unavailable");}
    }
    @Override public boolean onKeyDown(int key,KeyEvent e){
        if(key==KeyEvent.KEYCODE_VOLUME_DOWN||key==KeyEvent.KEYCODE_VOLUME_UP){
            if(e.getRepeatCount()==0)press();return true;
        }
        return super.onKeyDown(key,e);
    }

    void press(){
        if(!ready||busy)return;
        if(recording){
            if(SystemClock.elapsedRealtime()-started<800)return;
            finishMovie();reopen();return;
        }
        if(mode==Mode.PANORAMA){panorama();return;}
        busy=true;refresh();final int gen=serial, token=++shot;
        try{
            if(movie){beginMovie(gen);return;}
            CaptureRequest.Builder still=camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            still.addTarget(reader.getSurface());controls(still);
            still.set(CaptureRequest.JPEG_ORIENTATION,rotation());
            still.set(CaptureRequest.JPEG_QUALITY,(byte)96);
            note("Saving…",false);
            session.capture(still.build(),new CameraCaptureSession.CaptureCallback(){
                @Override public void onCaptureFailed(CameraCaptureSession s,CaptureRequest q,CaptureFailure f){
                    if(gen==serial){busy=false;refresh();note("Photo failed. Try again.",false);}
                }
            },ui);
            ui.postDelayed(()->{if(gen==serial&&token==shot&&busy&&!movie)fail("No image received");},15000);
        }catch(Exception e){fail(movie?"Video setup failed":"Photo capture failed");}
    }

    Uri addMedia(boolean isVideo)throws IOException{
        ContentValues v=new ContentValues();
        String name="Clear_"+System.currentTimeMillis()+(isVideo?".mp4":".jpg");
        v.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
        v.put(MediaStore.MediaColumns.MIME_TYPE,isVideo?"video/mp4":"image/jpeg");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH,"DCIM/ClearCamera");
        v.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri collection=isVideo?MediaStore.Video.Media.EXTERNAL_CONTENT_URI:MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        Uri result=getContentResolver().insert(collection,v);
        if(result==null)throw new IOException("No media destination");
        return result;
    }
    void publish(Uri target,boolean clip)throws IOException{
        ContentValues ok=new ContentValues();ok.put(MediaStore.MediaColumns.IS_PENDING,0);
        if(getContentResolver().update(target,ok,null,null)!=1)throw new IOException("Could not publish media");
        Bitmap previewThumb=null;
        try{previewThumb=getContentResolver().loadThumbnail(target,new Size(160,160),null);}catch(Exception ignored){}
        final Bitmap thumb=previewThumb;
        ui.post(()->{
            recent=target;recentMovie=clip;
            if(thumb!=null)galleryThumb.setImageBitmap(thumb);
            refresh();
            if(!movie&&!clip&&ready)note(tip(),false);
            Toast.makeText(this,clip?"Video saved":"Photo saved",Toast.LENGTH_SHORT).show();
        });
    }
    void writePhoto(byte[] bytes)throws IOException{
        Uri target=addMedia(false);
        try(OutputStream out=getContentResolver().openOutputStream(target,"w")){out.write(bytes);}
        publish(target,false);
    }
    void completeShot(int generation,boolean ok){
        ui.post(()->{
            if(generation!=serial)return;
            busy=false;refresh();note(ok?tip():"Image could not be saved",false);
        });
    }
    void saveImage(byte[] bytes,Mode style,int filter,int generation){
        writer.execute(()->{
            try{writePhoto(Effects.process(bytes,style,filter));completeShot(generation,true);}
            catch(Exception|OutOfMemoryError e){completeShot(generation,false);}
        });
    }

    void panorama(){
        if(!pano.isActive()){
            Bitmap first=texture.getBitmap(PanoramaSession.CAPTURE_W,PanoramaSession.CAPTURE_H);
            if(first==null){note("Preview unavailable",false);return;}
            try{
                pano.start(first);
            }catch(Exception e){
                first.recycle();pano.reset();note("Could not start panorama",false);return;
            }
            first.recycle();
            apply();
            note("",false);
            refresh();
            ui.removeCallbacks(panoTick);
            ui.postDelayed(panoTick,85);
            return;
        }
        finishPanorama();
    }
    void finishPanorama(){
        ui.removeCallbacks(panoTick);
        if(pano.sliceCount()<2){
            pano.reset();
            apply();
            refresh();
            note("Pan smoothly left or right before stopping",false);
            return;
        }
        busy=true;
        apply();
        refresh();
        note("Stitching "+pano.sliceCount()+" slices…",false);
        final int gen=serial;
        writer.execute(()->{
            try{
                byte[] jpg=pano.stitchAndEncode();
                writePhoto(jpg);
                completeShot(gen,true);
            }catch(Exception|OutOfMemoryError e){
                pano.reset();
                completeShot(gen,false);
            }
        });
    }
    final Runnable panoTick=new Runnable(){
        @Override public void run(){
            if(!ready||!visible||mode!=Mode.PANORAMA||!pano.isActive())return;
            Bitmap small=texture.getBitmap(PanoramaSession.TRACK_W,PanoramaSession.TRACK_H);
            if(small!=null){
                boolean needSlice=pano.trackPreview(small);
                small.recycle();
                if(needSlice){
                    Bitmap slice=texture.getBitmap(PanoramaSession.CAPTURE_W,PanoramaSession.CAPTURE_H);
                    if(slice!=null){
                        try{pano.addFrame(slice);}catch(Exception ignored){}
                        slice.recycle();
                    }
                }
            }
            overlay.setPanoramaState(pano.isActive(),pano.direction(),pano.sliceCount(),
                    pano.totalRatio()+Math.abs(pano.currentDxRatio()),pano.currentDyRatio(),
                    pano.tooFast(),pano.previewStrip());
            if(pano.sliceCount()>=PanoramaSession.MAX_SLICES){
                finishPanorama();
                return;
            }
            ui.postDelayed(this,85);
        }
    };
    void highlights(int gen){
        for(int ms:new int[]{1000,4000,7000})ui.postDelayed(()->{
            if(serial!=gen||!recording)return;
            Bitmap frame=texture.getBitmap(720,1280);
            if(frame==null)return;
            writer.execute(()->{
                try{writePhoto(Effects.jpeg(frame));}
                catch(Exception e){ui.post(()->note("Still image unavailable",false));}
                finally{frame.recycle();}
            });
        },ms);
        ui.postDelayed(()->{if(gen==serial&&recording)press();},8000);
    }
    void showRecent(){
        if(recent==null)return;
        try{
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(recent,recentMovie?"video/mp4":"image/jpeg")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }catch(ActivityNotFoundException e){note("Open DCIM/ClearCamera in Gallery",false);}
    }

    final Runnable tick=new Runnable(){
        @Override public void run(){
            if(recording){
                long s=(SystemClock.elapsedRealtime()-started)/1000;
                overlay.setTimer(s);
                ui.postDelayed(this,500);
            }
        }
    };
    final Runnable histTick=new Runnable(){
        @Override public void run(){
            if(ready&&visible&&!recording&&!moreOpen&&(mode.pro()||showHistogram)){
                Bitmap sample=texture.getBitmap(48,36);
                if(sample!=null){
                    int[] bins=new int[16];
                    int[] px=new int[48*36];
                    sample.getPixels(px,0,48,0,0,48,36);
                    sample.recycle();
                    for(int c:px){
                        int luma=(((c>>16)&255)+2*((c>>8)&255)+(c&255))>>2;
                        bins[Math.min(15,luma>>4)]++;
                    }
                    overlay.setHistogram(bins);
                }
            }
            if(ready&&visible)ui.postDelayed(this,300);
        }
    };

    Uri filmUri;
    void beginMovie(int generation)throws Exception{
        ready=false;
        session.stopRepeating();session.close();session=null;
        recorder=new MediaRecorder(this);
        boolean sound=mode.sound()&&mic&&granted(Manifest.permission.RECORD_AUDIO);
        if(sound)recorder.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setVideoSize(movieSize.getWidth(),movieSize.getHeight());
        recorder.setVideoEncodingBitRate(movieSize.getWidth()>=3840?35000000:movieSize.getWidth()>=1920?14000000:7000000);
        recorder.setVideoFrameRate(30);
        if(mode.slow())recorder.setCaptureRate(mode.fps());
        if(mode==Mode.LAPSE)recorder.setCaptureRate(3.0);
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        if(sound){
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(44100);recorder.setAudioEncodingBitRate(128000);
        }
        recorder.setOrientationHint(rotation());
        recorder.setOnErrorListener((r,what,extra)->{if(generation==serial&&r==recorder)fail("Recording interrupted");});
        filmUri=addMedia(true);
        try(ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(filmUri,"rw")){
            recorder.setOutputFile(fd.getFileDescriptor());recorder.prepare();
        }
        openSession(generation,Arrays.asList(display,recorder.getSurface()),true);
    }
    void finishMovie(){
        recording=false;
        ui.removeCallbacks(tick);
        try{if(session!=null)session.stopRepeating();}catch(Exception ignored){}
        try{
            recorder.stop();
            publish(filmUri,true);
        }catch(Exception e){
            Toast.makeText(this,"Video could not be saved",Toast.LENGTH_LONG).show();
        }
        filmUri=null;
    }
}
