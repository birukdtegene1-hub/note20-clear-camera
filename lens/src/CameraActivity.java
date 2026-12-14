package local.phoenix.clearcamera;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.Range;
import android.util.Size;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.*;

public final class CameraActivity extends Activity implements TextureView.SurfaceTextureListener {
    // SM-N986N: request a single camera. No automatic or logical rear camera fallback.
    static final String MAIN="0", ULTRA="2", SELFIE="1";
    static final int ACCENT=0xffffd60a, DARK=0xff0c0c0e, WHITE=0xfffafafa, MUTED=0xff8e8e93, RED=0xffff3b30;
    static final int FLASH_AUTO=0, FLASH_ON=1, FLASH_OFF=2;

    final Handler ui=new Handler(Looper.getMainLooper());
    String lens=MAIN;
    Mode mode=Mode.PHOTO;
    Prefs prefs;
    Studio studio;
    final PanoramaSession pano=new PanoramaSession();
    final java.util.concurrent.ExecutorService writer=java.util.concurrent.Executors.newSingleThreadExecutor();

    SensorManager sensors;
    Sensor gyro, gravity;
    MediaActionSound sound;

    int shot, serial, angle, flashMode=FLASH_AUTO;
    int countdownLeft=0, burstCount=0;
    boolean visible, movie, recording, recPaused, busy, mic, ready, moreOpen;
    boolean aeAfLocked=false, burstActive=false, rawFallback=false, wasLevel=false;
    boolean slowForce720=false, slowUseUltra=false;
    boolean draggingEv=false;
    float zoom=1, maxZoom=1;
    float focusNx=0.5f, focusNy=0.5f, lastFaceX=0.5f, lastFaceY=0.5f;
    float evStartY=0f;
    int evStartVal=0;
    long started, pauseStarted, pausedTotalMs, lastTelemetryMs=0;

    CameraManager manager;
    CameraDevice camera;
    CameraCharacteristics info;
    CameraCaptureSession session;
    CaptureRequest.Builder repeating;
    Rect activeCrop;
    Surface display;
    Size previewSize, movieSize;
    ImageReader reader, rawReader;
    MediaRecorder recorder;
    Uri recent;
    boolean recentMovie;

    // Pending RAW pairing by sensor timestamp
    final Map<Long, TotalCaptureResult> rawResults=Collections.synchronizedMap(new LinkedHashMap<>());
    final Map<Long, Image> rawImages=Collections.synchronizedMap(new LinkedHashMap<>());

    TextureView texture;
    ViewfinderOverlay overlay;
    MoreOverlay moreOverlay;
    ZoomBar zoomBar;
    ProDeck proDeck;
    ModeStrip modeStrip;
    ImageView galleryThumb, timerIcon;
    ShutterButton floatingBtn;
    TextView message, resBadge, timerLabel;
    FrameLayout finder, galleryWrap;
    LinearLayout top, timerWrap;
    Button topCenter, micBtn, rawBtn, retry;
    ImageButton settingsBtn, flashBtn, filterBtn, flip, pauseBtn, snapBtn;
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
        if(parent!=null)parent.addView(b,new LinearLayout.LayoutParams(dp(38),dp(38)));
        return b;
    }
    void style(Button b,boolean live){
        b.setTextColor(live?DARK:WHITE); b.setBackground(pill(live?ACCENT:Color.TRANSPARENT));
    }
    void haptic(int kind){
        if(prefs.haptics&&shutter!=null)shutter.performHapticFeedback(kind);
    }
    void playCue(int cue){
        if(prefs.shutterSound&&sound!=null)try{sound.play(cue);}catch(Exception ignored){}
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

        // Top Bar: Settings | Flash | Timer | Ratio / Quality (+Mic/RAW) | Filters
        top=row();
        top.setBackgroundColor(0xff0a0a0c);
        top.setPadding(dp(10),0,dp(10),0);

        settingsBtn=iconBtn(top,R.drawable.ic_settings,"Camera settings",()->studio.settingsSheet());
        top.addView(new Space(this),new LinearLayout.LayoutParams(0,0,1));

        flashBtn=iconBtn(top,R.drawable.ic_flash,"Flash mode",()->{
            flashMode=(flashMode+1)%3;haptic(HapticFeedbackConstants.CLOCK_TICK);apply();refresh();
        });
        top.addView(new Space(this),new LinearLayout.LayoutParams(0,0,1));

        timerWrap=row();
        timerWrap.setClickable(true);timerWrap.setFocusable(true);
        timerWrap.setContentDescription("Self-timer");
        Anim.springPress(timerWrap);
        timerWrap.setOnClickListener(v->{
            prefs.timerIdx=(prefs.timerIdx+1)%Prefs.TIMERS.length;
            prefs.save();haptic(HapticFeedbackConstants.CLOCK_TICK);refresh();
        });
        timerIcon=new ImageView(this);timerIcon.setImageResource(R.drawable.ic_timer);
        timerWrap.addView(timerIcon,dp(20),dp(20));
        timerLabel=label("",11);timerLabel.setTypeface(Typeface.DEFAULT_BOLD);
        timerLabel.setPadding(dp(3),0,0,0);
        timerWrap.addView(timerLabel);
        top.addView(timerWrap,new LinearLayout.LayoutParams(dp(48),dp(36)));
        top.addView(new Space(this),new LinearLayout.LayoutParams(0,0,1));

        topCenter=key(top,"3:4",56,this::toggleTopCenter);
        topCenter.setTypeface(Typeface.DEFAULT_BOLD);

        micBtn=key(top,"Mic",44,this::toggleAudio);
        micBtn.setTextSize(11);
        ((LinearLayout.LayoutParams)micBtn.getLayoutParams()).leftMargin=dp(4);

        rawBtn=key(top,"RAW",44,()->{
            prefs.rawCopies=!prefs.rawCopies;prefs.save();reopen();
        });
        rawBtn.setTextSize(11);
        ((LinearLayout.LayoutParams)rawBtn.getLayoutParams()).leftMargin=dp(4);

        top.addView(new Space(this),new LinearLayout.LayoutParams(0,0,1));

        filterBtn=iconBtn(top,R.drawable.ic_filters,"Filters and quick tools",()->studio.filtersSheet());
        root.addView(top,-1,dp(52));

        // Viewfinder container
        finder=new FrameLayout(this);
        finder.setBackgroundColor(Color.BLACK);

        texture=new TextureView(this);
        finder.addView(texture,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        texture.setSurfaceTextureListener(this);
        finder.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{fit();positionFloating();});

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

        // Floating movable shutter button
        floatingBtn=new ShutterButton(this);
        floatingBtn.setContentDescription("Floating shutter");
        setupFloatingTouch();
        finder.addView(floatingBtn,new FrameLayout.LayoutParams(dp(56),dp(56)));

        // Bottom viewfinder stack: ZoomBar above ProDeck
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

        proDeck=new ProDeck(this,studio,prefs,()->{apply();refresh();});
        proDeck.setVisibility(View.GONE);
        vfBottom.addView(proDeck,new LinearLayout.LayoutParams(-1,-2));

        finder.addView(vfBottom,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));

        moreOverlay=new MoreOverlay(this,studio.hasExpertRaw(),new MoreOverlay.Listener(){
            @Override public void onPickMode(Mode m){toggleMore(false);select(m);}
            @Override public void onOpenExpertRaw(){toggleMore(false);studio.launchExpertRaw();}
            @Override public void onDismiss(){toggleMore(false);}
        });
        finder.addView(moreOverlay,new FrameLayout.LayoutParams(-1,-1));

        root.addView(finder,new LinearLayout.LayoutParams(-1,0,1));

        modeStrip=new ModeStrip(this,new ModeStrip.Listener(){
            @Override public void onModeSelected(Mode m){toggleMore(false);if(mode!=m)select(m);}
            @Override public void onMoreClicked(){toggleMore(!moreOpen);}
            @Override public void onExitSubMode(){toggleMore(false);select(movie?Mode.VIDEO:Mode.PHOTO);}
        });
        modeStrip.setBackgroundColor(Color.BLACK);
        root.addView(modeStrip,-1,dp(46));

        // Bottom capture bar: Gallery/Pause (left), Shutter (center), Flip/VideoSnap (right)
        LinearLayout bar=row();
        bar.setBackgroundColor(Color.BLACK);
        bar.setPadding(dp(28),0,dp(28),dp(12));

        FrameLayout leftSlot=new FrameLayout(this);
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
        leftSlot.addView(galleryWrap,new FrameLayout.LayoutParams(dp(48),dp(48)));

        pauseBtn=new ImageButton(this);
        pauseBtn.setImageResource(R.drawable.ic_pause);
        pauseBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        pauseBtn.setBackground(circle(0xff26262a,0xff48484a));
        pauseBtn.setContentDescription("Pause or resume recording");
        pauseBtn.setVisibility(View.GONE);
        Anim.springPress(pauseBtn);
        pauseBtn.setOnClickListener(v->togglePauseRecording());
        leftSlot.addView(pauseBtn,new FrameLayout.LayoutParams(dp(48),dp(48)));
        bar.addView(leftSlot,dp(48),dp(48));

        bar.addView(new Space(this),new LinearLayout.LayoutParams(0,0,1));

        shutter=new ShutterButton(this);
        shutter.setOnClickListener(v->{
            if(moreOpen){toggleMore(false);return;}
            if(burstActive)return;
            press();
        });
        shutter.setOnLongClickListener(v->{
            if(moreOpen||mode!=Mode.PHOTO||recording||busy||!ready||prefs.timerSeconds()>0)return false;
            startBurst();
            return true;
        });
        shutter.setOnRelease(()->{if(burstActive)stopBurst();});
        bar.addView(shutter,dp(72),dp(72));

        bar.addView(new Space(this),new LinearLayout.LayoutParams(0,0,1));

        FrameLayout rightSlot=new FrameLayout(this);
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
        rightSlot.addView(flip,new FrameLayout.LayoutParams(dp(48),dp(48)));

        snapBtn=new ImageButton(this);
        snapBtn.setImageResource(R.drawable.ic_snap);
        snapBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        snapBtn.setBackground(circle(0xff26262a,0xff48484a));
        snapBtn.setContentDescription("Take video snapshot");
        snapBtn.setVisibility(View.GONE);
        Anim.springPress(snapBtn);
        snapBtn.setOnClickListener(v->captureVideoSnapshot());
        rightSlot.addView(snapBtn,new FrameLayout.LayoutParams(dp(48),dp(48)));
        bar.addView(rightSlot,dp(48),dp(48));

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
                    aeAfLocked=false;
                    focusAt(e.getX()/texture.getWidth(),e.getY()/texture.getHeight(),false);
                }
                return true;
            }
            @Override public void onLongPress(MotionEvent e){
                if(moreOpen||!ready||busy||mode==Mode.PANORAMA||texture.getWidth()<=0||texture.getHeight()<=0)return;
                aeAfLocked=!aeAfLocked;
                haptic(HapticFeedbackConstants.LONG_PRESS);
                focusAt(e.getX()/texture.getWidth(),e.getY()/texture.getHeight(),aeAfLocked);
            }
            @Override public boolean onFling(MotionEvent e1,MotionEvent e2,float vx,float vy){
                if(e1==null||e2==null||moreOpen||recording||busy||pano.isActive()||mode.mainOnly()||mode==Mode.PANORAMA)return false;
                float dy=e2.getY()-e1.getY(), dx=e2.getX()-e1.getX();
                if(Math.abs(dy)>dp(70)&&Math.abs(dy)>Math.abs(dx)*1.6f){
                    choose(SELFIE.equals(lens)?MAIN:SELFIE,1);
                    return true;
                }
                return false;
            }
        });
        texture.setOnTouchListener((v,e)->{
            pinch.onTouchEvent(e);
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                float vx=texture.getLeft()+e.getX(), vy=texture.getTop()+e.getY();
                if(ready&&!busy&&!moreOpen&&overlay.isNearEvBar(vx,vy)){
                    draggingEv=true;
                    evStartY=e.getY();
                    evStartVal=studio.ev;
                    return true;
                }
            }else if(action==MotionEvent.ACTION_MOVE&&draggingEv){
                float delta=(evStartY-e.getY())/dp(4);
                studio.ev=Math.max(-20,Math.min(20,evStartVal+Math.round(delta)));
                overlay.updateEvBar((studio.ev+20)/40f);
                apply();
                if(mode.pro())proDeck.refresh(movie);
                return true;
            }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                if(draggingEv){draggingEv=false;return true;}
            }
            tap.onTouchEvent(e);
            return true;
        });

        setContentView(root);
        refresh();
    }

    void setupFloatingTouch(){
        floatingBtn.setOnTouchListener(new View.OnTouchListener(){
            float downX, downY, origX, origY;
            boolean moved;
            @Override public boolean onTouch(View v,MotionEvent e){
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        moved=false;
                        downX=e.getRawX(); downY=e.getRawY();
                        origX=v.getX(); origY=v.getY();
                        v.animate().scaleX(0.90f).scaleY(0.90f).setDuration(90).start();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx=e.getRawX()-downX, dy=e.getRawY()-downY;
                        if(Math.hypot(dx,dy)>dp(8))moved=true;
                        if(moved&&finder.getWidth()>v.getWidth()&&finder.getHeight()>v.getHeight()){
                            float nx=Math.max(dp(8),Math.min(finder.getWidth()-v.getWidth()-dp(8),origX+dx));
                            float ny=Math.max(dp(8),Math.min(finder.getHeight()-v.getHeight()-dp(8),origY+dy));
                            v.setX(nx); v.setY(ny);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(Anim.SPRING).start();
                        if(moved&&finder.getWidth()>0&&finder.getHeight()>0){
                            prefs.floatX=v.getX()/finder.getWidth();
                            prefs.floatY=v.getY()/finder.getHeight();
                            prefs.save();
                        }else if(e.getActionMasked()==MotionEvent.ACTION_UP){
                            press();
                        }
                        return true;
                }
                return false;
            }
        });
    }

    void positionFloating(){
        if(finder.getWidth()<=0||finder.getHeight()<=0||floatingBtn.getWidth()<=0)return;
        float x=prefs.floatX>=0?prefs.floatX*finder.getWidth():(finder.getWidth()-floatingBtn.getWidth()-dp(22));
        float y=prefs.floatY>=0?prefs.floatY*finder.getHeight():(finder.getHeight()*0.55f);
        x=Math.max(dp(8),Math.min(finder.getWidth()-floatingBtn.getWidth()-dp(8),x));
        y=Math.max(dp(8),Math.min(finder.getHeight()-floatingBtn.getHeight()-dp(8),y));
        floatingBtn.setX(x); floatingBtn.setY(y);
    }

    void toggleMore(boolean open){
        if(recording||busy||pano.isActive()||countdownLeft>0)return;
        if(moreOpen==open)return;
        moreOpen=open;
        moreOverlay.setOpen(open,mode);
        refresh();
    }

    void toggleTopCenter(){
        if(busy||recording||pano.isActive())return;
        haptic(HapticFeedbackConstants.CLOCK_TICK);
        if(movie){
            if(mode.slow())return;
            prefs.uhd=!prefs.uhd;
        }else{
            prefs.ratio=(prefs.ratio+1)%Prefs.RATIO_LABELS.length;
        }
        prefs.save();
        reopen();
    }

    void refresh(){
        boolean idle=!recording&&!busy&&!pano.isActive()&&countdownLeft==0;
        for(View v:new View[]{settingsBtn,flip,filterBtn,topCenter,micBtn,rawBtn,timerWrap,flashBtn})
            v.setEnabled(idle);

        boolean flashAvailable=info!=null&&Boolean.TRUE.equals(info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE));
        flashBtn.setVisibility(flashAvailable&&mode!=Mode.PANORAMA?View.VISIBLE:View.INVISIBLE);
        flashBtn.setEnabled(ready&&!busy&&!pano.isActive());
        flashBtn.setImageResource(flashMode==FLASH_OFF?R.drawable.ic_flash_off:R.drawable.ic_flash);
        flashBtn.setColorFilter(flashMode==FLASH_ON?ACCENT:flashMode==FLASH_OFF?MUTED:WHITE);

        int tSec=prefs.timerSeconds();
        timerWrap.setVisibility(movie||mode==Mode.PANORAMA||mode==Mode.SPORTS?View.INVISIBLE:View.VISIBLE);
        timerLabel.setText(tSec==0?"":(tSec+"s"));
        timerLabel.setVisibility(tSec==0?View.GONE:View.VISIBLE);
        timerLabel.setTextColor(ACCENT);
        timerIcon.setColorFilter(tSec>0?ACCENT:WHITE);
        timerWrap.setBackground(pill(tSec>0?0x33FFD60A:Color.TRANSPARENT));

        if(movie){
            boolean is4k=prefs.uhd&&!SELFIE.equals(lens)&&!mode.slow();
            topCenter.setText(mode.slow()?(movieSize!=null&&movieSize.getHeight()>=1080?"1080p":"720p"):is4k?"4K":"FHD");
            topCenter.setTextColor(is4k?ACCENT:WHITE);
            topCenter.setBackground(pill(0xff1c1c1e));
            topCenter.setVisibility(View.VISIBLE);
        }else if(mode==Mode.PANORAMA){
            topCenter.setVisibility(View.INVISIBLE);
        }else{
            topCenter.setText(Prefs.RATIO_LABELS[prefs.ratio]);
            topCenter.setTextColor(WHITE);
            topCenter.setBackground(pill(0xff1c1c1e));
            topCenter.setVisibility(View.VISIBLE);
        }

        micBtn.setVisibility(mode.sound()&&!recording?View.VISIBLE:View.GONE);
        micBtn.setText(mic?"Mic":"Mute");
        micBtn.setTextColor(mic?ACCENT:MUTED);
        micBtn.setBackground(pill(0xff1c1c1e));

        boolean showRawBtn=mode==Mode.PRO&&supportsRaw()&&!recording;
        rawBtn.setVisibility(showRawBtn?View.VISIBLE:View.GONE);
        rawBtn.setTextColor(prefs.rawCopies?ACCENT:MUTED);
        rawBtn.setBackground(pill(prefs.rawCopies?0x33FFD60A:0xff1c1c1e));

        filterBtn.setColorFilter(studio.filter!=0||prefs.histogram||!prefs.hdr?ACCENT:WHITE);

        boolean showZoom=!SELFIE.equals(lens)&&!recording&&!moreOpen&&!pano.isActive()&&countdownLeft==0;
        Anim.fadePanel(zoomBar,showZoom,150);
        zoomBar.update(lens,zoom,maxZoom,mode.mainOnly(),mode!=Mode.PANORAMA&&!mode.slow(),idle);

        boolean showPro=mode.pro()&&!moreOpen&&!recording;
        Anim.slideOverlay(proDeck,showPro,dp(18),180);
        if(mode.pro())proDeck.refresh(movie);

        modeStrip.update(mode,moreOpen,idle);

        // Recording vs idle capture controls
        galleryWrap.setVisibility(recording?View.GONE:View.VISIBLE);
        pauseBtn.setVisibility(recording?View.VISIBLE:View.GONE);
        pauseBtn.setImageResource(recPaused?R.drawable.ic_play:R.drawable.ic_pause);
        flip.setVisibility(recording||mode.mainOnly()||mode==Mode.PANORAMA?View.GONE:View.VISIBLE);
        snapBtn.setVisibility(recording?View.VISIBLE:View.GONE);

        boolean activeCapture=recording||pano.isActive()||countdownLeft>0;
        shutter.setEnabled(ready&&!busy);
        shutter.setMode(movie||pano.isActive(),activeCapture);
        shutter.setAlpha(shutter.isEnabled()?1f:0.35f);
        shutter.setContentDescription(pano.isActive()?"Finish panorama":recording?"Stop recording":movie?"Record video":"Take photo");

        floatingBtn.setMode(movie||pano.isActive(),activeCapture);
        floatingBtn.setVisibility(prefs.floatingShutter&&ready&&!moreOpen?View.VISIBLE:View.GONE);
        positionFloating();

        galleryWrap.setEnabled(idle&&recent!=null);
        galleryWrap.setAlpha(galleryWrap.isEnabled()?1f:0.4f);

        String badge=SELFIE.equals(lens)?"FRONT":ULTRA.equals(lens)?"0.5× WIDE":
                (movie?(prefs.uhd&&!mode.slow()?"4K UHD":"FHD 1080p"):
                (mode==Mode.PHOTO?(prefs.hdr?"HDR · "+Prefs.RATIO_LABELS[prefs.ratio]:Prefs.RATIO_LABELS[prefs.ratio]):
                mode.title.toUpperCase(Locale.US)));
        resBadge.setText(badge);
        resBadge.setVisibility(ready&&!moreOpen&&!recording&&!pano.isActive()&&countdownLeft==0?View.VISIBLE:View.GONE);

        long elapsed=recording?elapsedRecordingSec():0;
        boolean histVisible=(mode.pro()||prefs.histogram)&&!moreOpen&&!recording&&mode!=Mode.PANORAMA;
        overlay.setState(prefs.grid&&mode!=Mode.PANORAMA&&!moreOpen,prefs.level&&!moreOpen,movie,recording,recPaused,
                histVisible,mode==Mode.PANORAMA&&!moreOpen,batteryLevel(),elapsed);
        overlay.setCountdown(countdownLeft);
        overlay.setBurstCount(burstCount);
        if(mode==Mode.PANORAMA&&!moreOpen){
            overlay.setPanoramaState(pano.isActive(),pano.direction(),pano.sliceCount(),
                    pano.totalRatio()+Math.abs(pano.currentDxRatio()),pano.currentDyRatio(),
                    pano.tooFast(),pano.previewStrip());
        }
    }

    boolean supportsRaw(){
        if(info==null||SELFIE.equals(lens))return false;
        int[] caps=info.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
        return Studio.supports(caps,CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW);
    }

    long elapsedRecordingSec(){
        long now=recPaused?pauseStarted:SystemClock.elapsedRealtime();
        return Math.max(0,(now-started-pausedTotalMs)/1000);
    }

    boolean granted(String p){return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}

    final SensorEventListener sensorListener=new SensorEventListener(){
        @Override public void onSensorChanged(SensorEvent e){
            if(e.sensor==gyro&&pano.isActive()){
                pano.updateGyro(e.values[1]);
            }else if(e.sensor==gravity&&prefs.level&&ready&&!moreOpen){
                float gx=e.values[0], gy=e.values[1], gz=e.values[2];
                float mag=(float)Math.hypot(Math.hypot(gx,gy),gz);
                if(mag>1f){
                    float roll=(float)Math.toDegrees(Math.atan2(gx,gy));
                    float pitch=(float)Math.toDegrees(Math.acos(Math.min(1f,Math.abs(gz)/mag)));
                    float overheadPitch=90f-pitch;
                    overlay.setLevel(roll,overheadPitch,gx/mag,gy/mag);
                    boolean isLevel=Math.abs(overheadPitch)>=70f?(Math.hypot(gx/mag,gy/mag)<0.045f):(Math.min(Math.abs(roll%90f),90f-Math.abs(roll%90f))<=1.5f);
                    if(isLevel&&!wasLevel)haptic(HapticFeedbackConstants.CLOCK_TICK);
                    wasLevel=isLevel;
                }
            }
        }
        @Override public void onAccuracyChanged(Sensor s,int accuracy){}
    };

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=new Prefs(this);
        studio=new Studio(this);
        manager=getSystemService(CameraManager.class);
        sensors=getSystemService(SensorManager.class);
        if(sensors!=null){
            gyro=sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
            gravity=sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
        }
        sound=new MediaActionSound();
        try{
            sound.load(MediaActionSound.SHUTTER_CLICK);
            sound.load(MediaActionSound.START_VIDEO_RECORDING);
            sound.load(MediaActionSound.STOP_VIDEO_RECORDING);
        }catch(Exception ignored){}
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
        if(sensors!=null){
            if(gyro!=null)sensors.registerListener(sensorListener,gyro,SensorManager.SENSOR_DELAY_GAME);
            if(gravity!=null)sensors.registerListener(sensorListener,gravity,SensorManager.SENSOR_DELAY_UI);
        }
        reopen();
    }
    @Override protected void onPause(){
        visible=false;orientation.disable();
        if(sensors!=null)sensors.unregisterListener(sensorListener);
        cancelCountdown();
        stopBurst();
        closeCamera();super.onPause();
    }
    @Override public void onSurfaceTextureAvailable(SurfaceTexture s,int w,int h){reopen();}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s){closeCamera();return true;}
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s,int w,int h){
        if(previewSize!=null)s.setDefaultBufferSize(previewSize.getWidth(),previewSize.getHeight());
    }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture s){}

    void choose(String id,float crop){
        if(busy||recording||countdownLeft>0)return;
        aeAfLocked=false;rawFallback=false;
        if(id.equals(lens)&&ready){zoom=Math.min(maxZoom,Math.max(1f,crop));apply();refresh();return;}
        lens=id;zoom=Math.max(1f,crop);if(flashMode==FLASH_ON&&movie)flashMode=FLASH_AUTO;reopen();
    }
    void select(Mode m){
        if(busy||recording||pano.isActive()||countdownLeft>0)return;
        mode=m;movie=m.video;studio.reset();zoom=1;aeAfLocked=false;rawFallback=false;
        slowForce720=(m==Mode.SLOW8);slowUseUltra=false;
        if(flashMode==FLASH_ON&&movie)flashMode=FLASH_AUTO;
        if(m.mainOnly()||(m==Mode.PANORAMA&&SELFIE.equals(lens)))lens=MAIN;
        reopen();
    }
    String tip(){
        if(mode==Mode.PANORAMA)return pano.isActive()?"":"Tap shutter and pan smoothly left or right";
        if(mode==Mode.PHOTO||mode==Mode.VIDEO||mode==Mode.PRO||mode==Mode.PRO_VIDEO||mode==Mode.MONO||mode==Mode.SPORTS)return "";
        return mode.summary;
    }
    @Override protected void onDestroy(){
        writer.shutdown();
        if(sound!=null)sound.release();
        super.onDestroy();
    }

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
        serial++;ready=false;busy=false;recPaused=false;
        cancelCountdown();stopBurst();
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
        if(rawReader!=null){rawReader.close();rawReader=null;}
        rawResults.clear();
        for(Image im:rawImages.values())try{im.close();}catch(Exception ignored){}
        rawImages.clear();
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
                    d.close();
                    if(generation!=serial)return;
                    if(mode.slow()&&!slowForce720){
                        slowForce720=true;reopen();return;
                    }
                    if(mode.slow()&&!slowUseUltra){
                        slowUseUltra=true;lens=ULTRA;reopen();return;
                    }
                    fail("Camera error "+error+". Close other camera apps and retry.");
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
                int targetW=(prefs.uhd&&!SELFIE.equals(lens))?3840:1920;
                movieSize=pick(streams.getOutputSizes(MediaRecorder.class),targetW,16.0/9);
                if(mode.slow()){
                    movieSize=null;
                    Range<Integer> fixed=new Range<>(mode.fps(),mode.fps());
                    int[] prefWidths=slowForce720?new int[]{1280}:new int[]{1920,1280};
                    for(int prefW:prefWidths){
                        int prefH=prefW==1920?1080:720;
                        for(Size sz:streams.getHighSpeedVideoSizes()){
                            if(sz.getWidth()==prefW&&sz.getHeight()==prefH&&Arrays.asList(streams.getHighSpeedVideoFpsRangesFor(sz)).contains(fixed)){
                                movieSize=sz;break;
                            }
                        }
                        if(movieSize!=null)break;
                    }
                    if(movieSize==null){fail("This frame rate is unavailable");return;}
                }
                size=movieSize;
            }else{
                double aspect=mode==Mode.PANORAMA?(4.0/3.0):prefs.photoAspect();
                int targetW=aspect>2.0?4000:(aspect<1.1?3000:4000);
                size=pick(streams.getOutputSizes(ImageFormat.JPEG),targetW,aspect);
                reader=ImageReader.newInstance(size.getWidth(),size.getHeight(),ImageFormat.JPEG,4);
                reader.setOnImageAvailableListener(r->{
                    if(gen!=serial)return;
                    try(Image im=r.acquireLatestImage()){
                        if(im==null)return;
                        ByteBuffer b=im.getPlanes()[0].getBuffer();
                        byte[] data=new byte[b.remaining()];b.get(data);
                        saveImage(data,mode,studio.filter,gen,burstActive?burstCount:0);
                    }catch(Exception e){busy=false;refresh();note("Photo could not be read",false);}
                },ui);
                outputs.add(reader.getSurface());

                if(mode==Mode.PRO&&prefs.rawCopies&&supportsRaw()&&!rawFallback){
                    Size[] rawSizes=streams.getOutputSizes(ImageFormat.RAW_SENSOR);
                    if(rawSizes!=null&&rawSizes.length>0){
                        Size rawSz=rawSizes[0];
                        rawReader=ImageReader.newInstance(rawSz.getWidth(),rawSz.getHeight(),ImageFormat.RAW_SENSOR,2);
                        rawReader.setOnImageAvailableListener(r->{
                            if(gen!=serial)return;
                            Image im=r.acquireNextImage();
                            if(im!=null)pairRawImage(im);
                        },ui);
                        outputs.add(rawReader.getSurface());
                    }
                }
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

    void pairRawImage(Image im){
        long ts=im.getTimestamp();
        TotalCaptureResult res=rawResults.remove(ts);
        if(res!=null)writeDngAsync(im,res);
        else rawImages.put(ts,im);
    }
    void pairRawResult(TotalCaptureResult res){
        Long ts=res.get(CaptureResult.SENSOR_TIMESTAMP);
        if(ts==null)return;
        Image im=rawImages.remove(ts);
        if(im!=null)writeDngAsync(im,res);
        else {
            rawResults.put(ts,res);
            while(rawResults.size()>6){
                Iterator<Long> it=rawResults.keySet().iterator();
                if(it.hasNext()){it.next();it.remove();}
            }
        }
    }
    void writeDngAsync(Image im, TotalCaptureResult res){
        final CameraCharacteristics ch=info;
        final int ori=rotation();
        writer.execute(()->{
            try(Image img=im; DngCreator dng=new DngCreator(ch,res)){
                int exifOri=ori==90?ExifInterface.ORIENTATION_ROTATE_90:
                            ori==180?ExifInterface.ORIENTATION_ROTATE_180:
                            ori==270?ExifInterface.ORIENTATION_ROTATE_270:ExifInterface.ORIENTATION_NORMAL;
                dng.setOrientation(exifOri);
                Uri target=addMedia("IMG_"+stamp()+".dng","image/x-adobe-dng",MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
                try(OutputStream out=getContentResolver().openOutputStream(target,"w")){
                    dng.writeImage(out,img);
                }
                ContentValues ok=new ContentValues();ok.put(MediaStore.MediaColumns.IS_PENDING,0);
                getContentResolver().update(target,ok,null,null);
            }catch(Exception ignored){}
        });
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
                        recorder.start();recording=true;recPaused=false;pausedTotalMs=0;
                        started=SystemClock.elapsedRealtime();tick.run();
                        if(mode==Mode.HIGHLIGHTS)highlights(gen);
                    }
                    ready=true;busy=false;
                    overlay.showFocus(0.5f,0.5f,false,false,(studio.ev+20)/40f);
                    note(recording?"":tip(),false);refresh();
                    ui.postDelayed(histTick,260);
                }catch(Exception e){fail(startVideo?"Unable to record. Try turning off the mic.":"Preview failed");}
            }
            @Override public void onConfigureFailed(CameraCaptureSession s){
                if(gen!=serial)return;
                if(mode.slow()&&!slowForce720){
                    slowForce720=true;
                    reopen();
                    return;
                }
                if(mode.slow()&&!slowUseUltra){
                    slowUseUltra=true;
                    lens=ULTRA;
                    reopen();
                    return;
                }
                if(rawReader!=null&&!rawFallback){
                    rawFallback=true;
                    reopen();
                    return;
                }
                fail("Stream configuration unavailable");
            }
        };
        if(mode.slow()&&startVideo){
            List<OutputConfiguration> cfgs=new ArrayList<>();
            for(Surface s:outputs)cfgs.add(new OutputConfiguration(s));
            SessionConfiguration sc=new SessionConfiguration(
                    SessionConfiguration.SESSION_HIGH_SPEED,cfgs,getMainExecutor(),callback);
            CaptureRequest.Builder sp=camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
            sp.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,new Range<>(mode.fps(),mode.fps()));
            sc.setSessionParameters(sp.build());
            camera.createCaptureSession(sc);
        }else camera.createCaptureSession(outputs,callback,ui);
    }

    final CameraCaptureSession.CaptureCallback previewCb=new CameraCaptureSession.CaptureCallback(){
        @Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest req,TotalCaptureResult res){
            if(!ready||info==null||mode.slow())return;
            if(prefs.faceDetect){
                Face[] raw=res.get(CaptureResult.STATISTICS_FACES);
                Rect active=info.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                Integer ori=info.get(CameraCharacteristics.SENSOR_ORIENTATION);
                if(active!=null&&ori!=null){
                    List<RectF> mapped=ViewfinderOverlay.mapFaces(raw,active,ori,SELFIE.equals(lens));
                    if(!mapped.isEmpty()){
                        RectF first=mapped.get(0);
                        lastFaceX=first.centerX();
                        lastFaceY=first.centerY();
                    }else{
                        lastFaceX=0.5f;lastFaceY=0.5f;
                    }
                    overlay.setFaces(mapped);
                }
            }else{
                overlay.setFaces(null);
            }
            if(mode.pro()&&!studio.manual){
                long now=SystemClock.elapsedRealtime();
                if(now-lastTelemetryMs>220){
                    lastTelemetryMs=now;
                    Integer isoVal=res.get(CaptureResult.SENSOR_SENSITIVITY);
                    Long expVal=res.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                    proDeck.updateTelemetry(isoVal!=null?isoVal:0,expVal!=null?expVal:0L);
                }
            }
        }
    };

    void repeat()throws CameraAccessException{
        if(session instanceof CameraConstrainedHighSpeedCaptureSession hs){
            int rate=mode.fps();
            repeating.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,new Range<>(rate,rate));
            hs.setRepeatingBurst(hs.createHighSpeedRequestList(repeating.build()),null,ui);
        }else session.setRepeatingRequest(repeating.build(),previewCb,ui);
    }

    void controls(CaptureRequest.Builder b){
        if(mode.slow()){
            b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON);
            b.set(CaptureRequest.FLASH_MODE,CaptureRequest.FLASH_MODE_OFF);
            b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,new Range<>(mode.fps(),mode.fps()));
            int[] supported=info.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
            if(Studio.supports(supported,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)){
                b.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
            }
            Rect a=info.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            if(a!=null){
                activeCrop=a;
                b.set(CaptureRequest.SCALER_CROP_REGION,a);
            }
            return;
        }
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
        if(prefs.faceDetect&&Studio.supports(info.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES),
                CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE)){
            b.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE,CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE);
        }
        if(prefs.stabilization&&!mode.slow()){
            if(Studio.supports(info.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION),
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)){
                b.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON);
            }
            if(movie&&Studio.supports(info.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES),
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)){
                b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON);
            }
        }
        boolean lockAe=(mode==Mode.PANORAMA&&pano.isActive())||aeAfLocked;
        b.set(CaptureRequest.CONTROL_AE_LOCK,lockAe);
        b.set(CaptureRequest.CONTROL_AWB_LOCK,mode==Mode.PANORAMA&&pano.isActive());
        studio.apply(b);
    }

    void focusAt(float nx,float ny,boolean lock){
        focusNx=nx; focusNy=ny;
        overlay.showFocus(nx,ny,true,lock,(studio.ev+20)/40f);
        final int gen=serial;
        ui.postDelayed(()->{if(gen==serial&&!aeAfLocked)overlay.showFocus(nx,ny,false,false,(studio.ev+20)/40f);},2200);
        if(!ready||info==null||session==null||repeating==null||mode.slow())return;
        Rect active=info.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        Integer ori=info.get(CameraCharacteristics.SENSOR_ORIENTATION);
        if(active==null||ori==null)return;
        int halfFrac=prefs.metering==2?24:(prefs.metering==1?12:6);
        MeteringRectangle[] mr={ViewfinderOverlay.focusRegion(nx,ny,activeCrop,active,ori,SELFIE.equals(lens),halfFrac)};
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
            controls(repeating);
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
            if(prefs.volumeAction==2)return super.onKeyDown(key,e);
            if(prefs.volumeAction==1){
                if(!ready||busy||mode==Mode.PANORAMA||mode.slow())return true;
                float step=key==KeyEvent.KEYCODE_VOLUME_UP?0.35f:-0.35f;
                if(ULTRA.equals(lens)&&step>0){choose(MAIN,1f);return true;}
                if(MAIN.equals(lens)&&zoom<=1.05f&&step<0&&!mode.mainOnly()){choose(ULTRA,1f);return true;}
                zoom=Math.min(maxZoom,Math.max(1f,zoom+step));
                apply();
                zoomBar.update(lens,zoom,maxZoom,mode.mainOnly(),true,!recording&&!busy);
                return true;
            }
            if(e.getRepeatCount()==0)press();
            return true;
        }
        return super.onKeyDown(key,e);
    }

    void press(){
        if(!ready||busy)return;
        if(countdownLeft>0){cancelCountdown();refresh();return;}
        if(recording){
            if(SystemClock.elapsedRealtime()-started<800)return;
            playCue(MediaActionSound.STOP_VIDEO_RECORDING);
            finishMovie();reopen();return;
        }
        if(mode==Mode.PANORAMA){panorama();return;}
        if(!movie&&mode!=Mode.SPORTS&&prefs.timerSeconds()>0){
            startCountdown(prefs.timerSeconds());
            return;
        }
        captureSingle();
    }

    void startCountdown(int sec){
        countdownLeft=sec;
        haptic(HapticFeedbackConstants.CLOCK_TICK);
        refresh();
        ui.removeCallbacks(countdownTick);
        ui.postDelayed(countdownTick,1000);
    }
    void cancelCountdown(){
        countdownLeft=0;
        ui.removeCallbacks(countdownTick);
        if(flashMode!=FLASH_ON&&ready)apply();
    }
    final Runnable countdownTick=new Runnable(){
        @Override public void run(){
            if(countdownLeft<=0||!ready||!visible)return;
            countdownLeft--;
            haptic(HapticFeedbackConstants.CLOCK_TICK);
            if(countdownLeft==0){
                refresh();
                captureSingle();
                return;
            }
            // Brief torch pulse on final 2 seconds like Samsung timer
            if(countdownLeft<=2&&flashMode!=FLASH_OFF&&info!=null
                    &&Boolean.TRUE.equals(info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))
                    &&repeating!=null&&session!=null){
                try{
                    repeating.set(CaptureRequest.FLASH_MODE,CaptureRequest.FLASH_MODE_TORCH);
                    repeat();
                    ui.postDelayed(()->{
                        if(ready&&repeating!=null&&session!=null&&flashMode!=FLASH_ON){
                            try{repeating.set(CaptureRequest.FLASH_MODE,CaptureRequest.FLASH_MODE_OFF);repeat();}
                            catch(Exception ignored){}
                        }
                    },160);
                }catch(Exception ignored){}
            }
            refresh();
            ui.postDelayed(this,1000);
        }
    };

    void startBurst(){
        burstActive=true;burstCount=0;
        haptic(HapticFeedbackConstants.LONG_PRESS);
        ui.removeCallbacks(burstTick);
        burstTick.run();
    }
    void stopBurst(){
        if(!burstActive)return;
        burstActive=false;
        ui.removeCallbacks(burstTick);
        ui.postDelayed(()->{burstCount=0;overlay.setBurstCount(0);},900);
        refresh();
    }
    final Runnable burstTick=new Runnable(){
        @Override public void run(){
            if(!burstActive||!ready||!visible||burstCount>=20){stopBurst();return;}
            burstCount++;
            overlay.setBurstCount(burstCount);
            haptic(HapticFeedbackConstants.CLOCK_TICK);
            fireStillRequest(serial,false);
            ui.postDelayed(this,190);
        }
    };

    void captureSingle(){
        busy=true;refresh();final int gen=serial, token=++shot;
        try{
            if(movie){
                playCue(MediaActionSound.START_VIDEO_RECORDING);
                beginMovie(gen);
                return;
            }
            fireStillRequest(gen,true);
            ui.postDelayed(()->{if(gen==serial&&token==shot&&busy&&!movie)fail("No image received");},15000);
        }catch(Exception e){fail(movie?"Video setup failed":"Photo capture failed");}
    }

    void fireStillRequest(int gen,boolean showSavingNote){
        try{
            playCue(MediaActionSound.SHUTTER_CLICK);
            if(showSavingNote)haptic(HapticFeedbackConstants.VIRTUAL_KEY);
            CaptureRequest.Builder still=camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            still.addTarget(reader.getSurface());
            boolean withRaw=mode==Mode.PRO&&prefs.rawCopies&&rawReader!=null&&!rawFallback;
            if(withRaw)still.addTarget(rawReader.getSurface());
            controls(still);
            still.set(CaptureRequest.JPEG_ORIENTATION,rotation());
            still.set(CaptureRequest.JPEG_QUALITY,(byte)96);
            if(showSavingNote)note("Saving…",false);
            session.capture(still.build(),new CameraCaptureSession.CaptureCallback(){
                @Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest q,TotalCaptureResult res){
                    if(withRaw&&gen==serial)pairRawResult(res);
                }
                @Override public void onCaptureFailed(CameraCaptureSession s,CaptureRequest q,CaptureFailure f){
                    if(gen==serial&&!burstActive){busy=false;refresh();note("Photo failed. Try again.",false);}
                }
            },ui);
        }catch(Exception e){
            if(!burstActive)fail("Photo capture failed");
        }
    }

    static String stamp(){
        return new SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(new Date());
    }

    Uri addMedia(String name,String mime,Uri collection)throws IOException{
        ContentValues v=new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
        v.put(MediaStore.MediaColumns.MIME_TYPE,mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH,"DCIM/Camera");
        v.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri result=getContentResolver().insert(collection,v);
        if(result==null)throw new IOException("No media destination");
        return result;
    }

    void publish(Uri target,boolean clip,boolean silentToast)throws IOException{
        ContentValues ok=new ContentValues();ok.put(MediaStore.MediaColumns.IS_PENDING,0);
        if(getContentResolver().update(target,ok,null,null)!=1)throw new IOException("Could not publish media");
        Bitmap previewThumb=null;
        try{previewThumb=getContentResolver().loadThumbnail(target,new Size(160,160),null);}catch(Exception ignored){}
        final Bitmap thumb=previewThumb;
        ui.post(()->{
            recent=target;recentMovie=clip;
            if(thumb!=null)galleryThumb.setImageBitmap(thumb);
            refresh();
            if(!movie&&!clip&&ready&&!burstActive)note(tip(),false);
            if(!silentToast)Toast.makeText(this,clip?"Video saved":"Photo saved",Toast.LENGTH_SHORT).show();
        });
    }
    void writePhoto(byte[] bytes,int burstIdx)throws IOException{
        String suffix=burstIdx>0?("_BURST"+burstIdx):"";
        Uri target=addMedia("IMG_"+stamp()+suffix+".jpg","image/jpeg",MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        try(OutputStream out=getContentResolver().openOutputStream(target,"w")){out.write(bytes);}
        publish(target,false,burstIdx>1);
    }
    void completeShot(int generation,boolean ok){
        ui.post(()->{
            if(generation!=serial)return;
            busy=false;refresh();note(ok?tip():"Image could not be saved",false);
        });
    }
    void saveImage(byte[] bytes,Mode style,int filter,int generation,int burstIdx){
        final boolean mirror=SELFIE.equals(lens)&&prefs.mirrorSelfie;
        final boolean wm=prefs.watermark&&!SELFIE.equals(lens);
        final float fx=lastFaceX, fy=lastFaceY;
        writer.execute(()->{
            try{
                writePhoto(Effects.process(bytes,style,filter,mirror,wm,fx,fy),burstIdx);
                completeShot(generation,true);
            }catch(Exception|OutOfMemoryError e){completeShot(generation,false);}
        });
    }

    void togglePauseRecording(){
        if(!recording||recorder==null)return;
        haptic(HapticFeedbackConstants.CLOCK_TICK);
        try{
            if(!recPaused){
                recorder.pause();
                recPaused=true;
                pauseStarted=SystemClock.elapsedRealtime();
            }else{
                recorder.resume();
                pausedTotalMs+=SystemClock.elapsedRealtime()-pauseStarted;
                recPaused=false;
            }
            refresh();
        }catch(Exception ignored){}
    }

    void captureVideoSnapshot(){
        if(!recording||previewSize==null)return;
        playCue(MediaActionSound.SHUTTER_CLICK);
        haptic(HapticFeedbackConstants.VIRTUAL_KEY);
        Bitmap frame=texture.getBitmap(previewSize.getHeight(),previewSize.getWidth());
        if(frame==null)return;
        writer.execute(()->{
            try{
                writePhoto(Effects.jpeg(frame),0);
                ui.post(()->Toast.makeText(this,"Snapshot saved",Toast.LENGTH_SHORT).show());
            }catch(Exception ignored){}
            finally{frame.recycle();}
        });
    }

    void panorama(){
        if(!pano.isActive()){
            Bitmap first=texture.getBitmap(PanoramaSession.CAPTURE_W,PanoramaSession.CAPTURE_H);
            if(first==null){note("Preview unavailable",false);return;}
            try{
                playCue(MediaActionSound.START_VIDEO_RECORDING);
                haptic(HapticFeedbackConstants.VIRTUAL_KEY);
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
        playCue(MediaActionSound.STOP_VIDEO_RECORDING);
        busy=true;
        apply();
        refresh();
        note("Stitching "+pano.sliceCount()+" slices…",false);
        final int gen=serial;
        writer.execute(()->{
            try{
                byte[] jpg=pano.stitchAndEncode();
                writePhoto(jpg,0);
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
                        try{if(pano.addFrame(slice))haptic(HapticFeedbackConstants.CLOCK_TICK);}
                        catch(Exception ignored){}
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
                try{writePhoto(Effects.jpeg(frame),0);}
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
        }catch(ActivityNotFoundException e){note("Open DCIM/Camera in Gallery",false);}
    }

    final Runnable tick=new Runnable(){
        @Override public void run(){
            if(recording){
                overlay.setTimer(elapsedRecordingSec());
                ui.postDelayed(this,500);
            }
        }
    };
    final Runnable histTick=new Runnable(){
        @Override public void run(){
            if(ready&&visible&&!recording&&!moreOpen&&(mode.pro()||prefs.histogram)){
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
        if(display!=null){display.release();display=null;}
        SurfaceTexture st=texture.getSurfaceTexture();
        st.setDefaultBufferSize(movieSize.getWidth(),movieSize.getHeight());
        display=new Surface(st);
        recorder=new MediaRecorder(this);
        boolean soundOn=mode.sound()&&mic&&granted(Manifest.permission.RECORD_AUDIO);
        if(soundOn)recorder.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setVideoSize(movieSize.getWidth(),movieSize.getHeight());
        recorder.setVideoEncodingBitRate(movieSize.getWidth()>=3840?35000000:movieSize.getWidth()>=1920?14000000:7000000);
        recorder.setVideoFrameRate(30);
        if(mode.slow())recorder.setCaptureRate(mode.fps());
        if(mode==Mode.LAPSE)recorder.setCaptureRate(3.0);
        recorder.setVideoEncoder(prefs.hevc&&!mode.slow()?MediaRecorder.VideoEncoder.HEVC:MediaRecorder.VideoEncoder.H264);
        if(soundOn){
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(44100);recorder.setAudioEncodingBitRate(128000);
        }
        recorder.setOrientationHint(rotation());
        recorder.setOnErrorListener((r,what,extra)->{if(generation==serial&&r==recorder)fail("Recording interrupted");});
        filmUri=addMedia("VID_"+stamp()+".mp4","video/mp4",MediaStore.Video.Media.EXTERNAL_CONTENT_URI);
        try(ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(filmUri,"rw")){
            recorder.setOutputFile(fd.getFileDescriptor());recorder.prepare();
        }
        openSession(generation,Arrays.asList(display,recorder.getSurface()),true);
    }
    void finishMovie(){
        boolean hadFrames=recording&&(SystemClock.elapsedRealtime()-started)>350;
        recording=false;recPaused=false;
        ui.removeCallbacks(tick);
        try{if(session!=null)session.stopRepeating();}catch(Exception ignored){}
        try{
            recorder.stop();
            publish(filmUri,true,false);
        }catch(Exception e){
            if(hadFrames)Toast.makeText(this,"Video could not be saved",Toast.LENGTH_LONG).show();
        }
        filmUri=null;
    }
}
