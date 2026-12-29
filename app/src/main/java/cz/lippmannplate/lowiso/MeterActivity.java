package cz.lippmannplate.lowiso;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.*;
import android.os.*;
import android.util.Size;
import android.util.Range;
import android.view.*;
import android.widget.*;
import android.graphics.Color;
import java.util.*;

public class MeterActivity extends Activity {
 private TextureView preview;
 private TextView reading, status, calibration, exposure, exposureDetail;
 private EditText filmIso, filmAperture;
 private Button use, calibrate, reset;
 private CameraDevice device;
 private CameraCaptureSession session;
 private Surface surface;
 private CameraCharacteristics chars;
 private String cameraId;
 private boolean active, opening;
 private int generation;
 private float fixedAperture=Float.NaN;
 private double raw=Double.NaN, offset=0;
 private final ArrayDeque<Double> recent=new ArrayDeque<>();
 private final Handler ui=new Handler(Looper.getMainLooper());
 private SharedPreferences prefs;
 private final Locale cs=new Locale("cs","CZ");
 private static final int REQUEST_CAMERA=41;
 private long lastFrame=0;
 private final Runnable watchdog=new Runnable(){
  public void run(){
   if(!active)return;
   if(lastFrame>0 && SystemClock.elapsedRealtime()-lastFrame>2500){
    recent.clear(); raw=Double.NaN; display("Měření přerušeno");
   }
   ui.postDelayed(this,500);
  }
 };
 @Override public void onCreate(Bundle b){
  super.onCreate(b);
  prefs=getSharedPreferences("lowiso",MODE_PRIVATE);
  LinearLayout root=new LinearLayout(this);
  root.setOrientation(LinearLayout.VERTICAL);
  root.setBackgroundColor(0xff141414);
  root.setPadding(dp(16),dp(24),dp(16),dp(16));
  if(Build.VERSION.SDK_INT>=35) root.setOnApplyWindowInsetsListener((v,i)->{
   android.graphics.Insets a=i.getInsets(WindowInsets.Type.systemBars());
   v.setPadding(dp(16)+a.left,dp(12)+a.top,dp(16)+a.right,dp(12)+a.bottom);return i;
  });
  TextView heading=text("EXPOZIMETR",20);root.addView(heading);
  LinearLayout fields=new LinearLayout(this);fields.setOrientation(LinearLayout.HORIZONTAL);
  root.addView(fields);
  filmIso=numberField(fields,"ISO FILMU / EI",prefs.getString("iso2","0,1"));
  filmAperture=numberField(fields,"CLONA f/",prefs.getString("f2","8"));
  root.addView(text("EXPOZIČNÍ ČAS",13));
  exposure=text("—",36);exposure.setTextColor(0xffc9e6d1);root.addView(exposure);
  exposureDetail=text("",13);root.addView(exposureDetail);
  preview=new TextureView(this);
  root.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
  reading=text("— EV100",18);root.addView(reading);
  status=text("Příprava fotoaparátu",15);root.addView(status);
  calibration=text("",14);root.addView(calibration);
  use=button(root,"Použít naměřenou expozici",()->{
   if(!fresh()||!Double.isFinite(liveTime()))return;
   Intent data=new Intent();data.putExtra("ev100",raw+offset);
   data.putExtra("filmIso",filmIso.getText().toString());
   data.putExtra("filmAperture",filmAperture.getText().toString());
   setResult(RESULT_OK,data);finish();
  });
  LinearLayout controls=new LinearLayout(this);controls.setOrientation(LinearLayout.HORIZONTAL);root.addView(controls);
  calibrate=button(controls,"Kalibrovat",this::calibrationDialog);
  reset=button(controls,"Zrušit kalibraci",()->{
   if(cameraId==null)return;offset=0;prefs.edit().remove("meterOffset:"+cameraId).apply();display(status.getText().toString());
  });
  calibrate.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
  reset.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
  android.text.TextWatcher watcher=new android.text.TextWatcher(){
   public void beforeTextChanged(CharSequence s,int start,int count,int after){}
   public void onTextChanged(CharSequence s,int start,int before,int count){display(status.getText().toString());}
   public void afterTextChanged(android.text.Editable e){}
  };
  filmIso.addTextChangedListener(watcher);filmAperture.addTextChangedListener(watcher);
  root.setFocusableInTouchMode(true);root.requestFocus();
  getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
  setContentView(root);
  getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  display("Příprava fotoaparátu");
  preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener(){
   public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){open();}
   public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){}
   public boolean onSurfaceTextureDestroyed(SurfaceTexture t){close();return true;}
   public void onSurfaceTextureUpdated(SurfaceTexture t){}
  });
 }
 private EditText numberField(LinearLayout row,String label,String initial){
  LinearLayout col=new LinearLayout(this);col.setOrientation(LinearLayout.VERTICAL);
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(4),0,dp(4),0);
  row.addView(col,lp);
  TextView l=text(label,14);l.setTextColor(0xffc9e6d1);col.addView(l);
  EditText e=new EditText(this);e.setSingleLine(true);e.setTextSize(25);e.setTextColor(Color.WHITE);
  e.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789.,"));
  e.setRawInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
  e.setSelectAllOnFocus(true);e.setText(initial);col.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;
 }
 private double liveTime(){
  try{
   double iso=ExposureMath.positive(filmIso.getText().toString());
   double n=ExposureMath.positive(filmAperture.getText().toString());
   double f=ExposureMath.parse(prefs.getString("focal","0")),d=ExposureMath.parse(prefs.getString("draw","0"));
   double nd=ExposureMath.parse(prefs.getString("nd","0")),p=ExposureMath.positive(prefs.getString("exponent","1")),ref=ExposureMath.positive(prefs.getString("threshold","1"));
   double t=n*n*100.0/iso/Math.pow(2,raw+offset);
   return ExposureMath.correct(ExposureMath.base(t,nd,ExposureMath.bellows(f,d)),p,ref);
  }catch(Exception e){return Double.NaN;}
 }
 private String formatTime(double t){
  if(t<1)return "1/"+String.format(cs,"%.2f",1/t)+" s";
  if(t<60)return String.format(cs,"%.2f s",t);
  if(t>9e15)return String.format(cs,"%.3g s",t);
  long s=Math.round(t);
  return (s/3600>0?s/3600+" h ":"")+(s%3600/60)+" min "+s%60+" s";
 }
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private TextView text(String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(Color.WHITE);v.setPadding(0,dp(3),0,dp(3));return v;}
 private Button button(LinearLayout l,String s,Runnable r){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setOnClickListener(v->r.run());l.addView(b);return b;}
 @Override protected void onResume(){
  super.onResume();active=true;
  if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
   requestPermissions(new String[]{Manifest.permission.CAMERA},REQUEST_CAMERA);
  }else if(preview.isAvailable())open();
  ui.removeCallbacks(watchdog);ui.post(watchdog);
 }
 @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){
  super.onRequestPermissionsResult(r,p,g);
  if(r==REQUEST_CAMERA){
   if(g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED)open();
   else display("Přístup k fotoaparátu nebyl povolen");
  }
 }
 @Override protected void onPause(){active=false;ui.removeCallbacks(watchdog);close();super.onPause();}
 private void close(){
  generation++;opening=false;
  if(session!=null){session.close();session=null;}
  if(device!=null){device.close();device=null;}
  if(surface!=null){surface.release();surface=null;}
  recent.clear();raw=Double.NaN;lastFrame=0;
  display("Měření zastaveno");
 }
 private void open(){
  if(!active||opening||device!=null||!preview.isAvailable()||checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)return;
  opening=true;final int token=++generation;
  try{
   CameraManager manager=(CameraManager)getSystemService(CAMERA_SERVICE);
   cameraId=null;
   for(String id:manager.getCameraIdList()){
    CameraCharacteristics c=manager.getCameraCharacteristics(id);
    Integer facing=c.get(CameraCharacteristics.LENS_FACING);
    if(facing!=null&&facing==CameraCharacteristics.LENS_FACING_BACK){cameraId=id;chars=c;break;}
   }
   if(cameraId==null){opening=false;display("Zadní fotoaparát není dostupný");return;}
   offset=prefs.getFloat("meterOffset:"+cameraId,0f);
   float[] apertures=chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES);
   fixedAperture=apertures!=null&&apertures.length==1?apertures[0]:Float.NaN;
   display("Čekám na automatickou expozici");
   manager.openCamera(cameraId,new CameraDevice.StateCallback(){
    public void onOpened(CameraDevice d){
     if(token!=generation||!active){d.close();return;}
     opening=false;device=d;startPreview(token);
    }
    public void onDisconnected(CameraDevice d){d.close();if(token==generation){close();display("Fotoaparát odpojen");}}
    public void onError(CameraDevice d,int error){d.close();if(token==generation){close();display("Chyba fotoaparátu: "+error);}}
   },ui);
  }catch(Exception e){close();display("Fotoaparát nelze otevřít");}
 }
 private void startPreview(final int token){
  try{
   SurfaceTexture st=preview.getSurfaceTexture();
   if(st==null){close();return;}
   android.hardware.camera2.params.StreamConfigurationMap map=chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
   Size[] sizes=map==null?null:map.getOutputSizes(SurfaceTexture.class);
   if(sizes==null||sizes.length==0){close();display("Náhled není podporován");return;}
   Size chosen=sizes[0];double best=Double.MAX_VALUE;
   for(Size s:sizes){
    double aspect=(double)s.getWidth()/s.getHeight();
    double cost=Math.abs(Math.log((double)s.getWidth()*s.getHeight()/(1280.0*960)))+2*Math.abs(aspect-4.0/3);
    if(cost<best){best=cost;chosen=s;}
   }
   st.setDefaultBufferSize(chosen.getWidth(),chosen.getHeight());
   surface=new Surface(st);
   final CaptureRequest.Builder request=device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
   request.addTarget(surface);
   request.set(CaptureRequest.CONTROL_MODE,CaptureRequest.CONTROL_MODE_AUTO);
   request.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON);
   request.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,0);
   request.set(CaptureRequest.FLASH_MODE,CaptureRequest.FLASH_MODE_OFF);
   int[] af=chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
   if(af!=null)for(int mode:af)if(mode==CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE){request.set(CaptureRequest.CONTROL_AF_MODE,mode);break;}
   device.createCaptureSession(Collections.singletonList(surface),new CameraCaptureSession.StateCallback(){
    public void onConfigured(CameraCaptureSession s){
     if(token!=generation||!active){s.close();return;}
     session=s;
     try{s.setRepeatingRequest(request.build(),new CameraCaptureSession.CaptureCallback(){
      @Override public void onCaptureCompleted(CameraCaptureSession se,CaptureRequest req,TotalCaptureResult r){
       if(token==generation&&active)measure(r);
      }
     },ui);}catch(Exception e){close();display("Automatickou expozici nelze spustit");}
    }
    public void onConfigureFailed(CameraCaptureSession s){s.close();if(token==generation){close();display("Náhled nelze spustit");}}
   },ui);
  }catch(Exception e){close();display("Náhled fotoaparátu není dostupný");}
 }
 private void measure(TotalCaptureResult r){
  lastFrame=SystemClock.elapsedRealtime();
  Long ns=r.get(CaptureResult.SENSOR_EXPOSURE_TIME);
  Integer iso=r.get(CaptureResult.SENSOR_SENSITIVITY);
  Float aperture=r.get(CaptureResult.LENS_APERTURE);
  double n=aperture!=null?aperture:fixedAperture;
  if(ns==null||iso==null||ns<=0||iso<=0||!Double.isFinite(n)||n<=0){
   recent.clear();raw=Double.NaN;display("Telefon neposkytuje potřebná expoziční metadata");return;
  }
  Integer ae=r.get(CaptureResult.CONTROL_AE_STATE);
  if(ae!=null&&ae!=CaptureResult.CONTROL_AE_STATE_CONVERGED&&ae!=CaptureResult.CONTROL_AE_STATE_LOCKED){
   recent.clear();raw=Double.NaN;display(ae==CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED?"Nedostatek světla pro automatickou expozici":"Měřím — čekám na ustálení");return;
  }
  double t=ns*1e-9;
  double ev=Math.log(n*n/t*100.0/iso)/Math.log(2);
  if(!Double.isFinite(ev)){raw=Double.NaN;recent.clear();display("Neplatná expozice");return;}
  recent.add(ev);while(recent.size()>8)recent.removeFirst();
  double min=Collections.min(recent),max=Collections.max(recent);
  if(recent.size()<5||max-min>0.35){raw=Double.NaN;display("Měřím — čekám na ustálení");return;}
  double[] values=new double[recent.size()];int i=0;for(double v:recent)values[i++]=v;Arrays.sort(values);
  raw=(values[(values.length-1)/2]+values[values.length/2])/2;
  String info=String.format(cs,"Snímač telefonu (AUTO): ISO %d · f/%.2f",iso,n);
  Range<Long> tr=chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
  Range<Integer> ir=chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
  if((tr!=null&&(ns>=tr.getUpper()*0.95||ns<=tr.getLower()*1.05))||(ir!=null&&iso>=ir.getUpper()*0.95))info+="\nPozor: možná hranice rozsahu snímače";
  if(ae==null)info+="\nStav AE není dostupný";
  display(info);
 }
 private boolean fresh(){return active&&Double.isFinite(raw)&&lastFrame>0&&SystemClock.elapsedRealtime()-lastFrame<2500;}
 private void display(String message){
  if(reading==null)return;
  boolean ok=fresh();
  reading.setText(ok?String.format(cs,"%.2f EV100",raw+offset):"— EV100");
  status.setText(message);
  calibration.setText(String.format(cs,"Kalibrace: %+.2f EV • odražené světlo",offset));
  double t=ok?liveTime():Double.NaN;
  boolean valid=Double.isFinite(t)&&t>0;
  exposure.setText(valid?formatTime(t):"—");
  exposureDetail.setText(valid?"Včetně nastavených korekcí":ok?"Zkontrolujte ISO filmu, clonu a korekce":"Čekám na platné měření světla");
  use.setEnabled(ok&&valid);calibrate.setEnabled(ok);reset.setEnabled(cameraId!=null);
 }
 private void calibrationDialog(){
  if(!fresh())return;
  final double captured=raw;
  EditText input=new EditText(this);
  input.setSingleLine(true);input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
  input.setHint("např. 12,5");
  input.setText(String.format(cs,"%.2f",captured+offset));
  new AlertDialog.Builder(this).setTitle("Referenční EV100")
   .setMessage(String.format(cs,"Telefon bez korekce: %.2f EV100. Zadejte údaj referenčního expozimetru pro stejnou scénu při ISO 100. Měření je v dialogu zachyceno.",captured))
   .setView(input).setNegativeButton("Zrušit",null).setPositiveButton("Uložit",(d,w)->{
    try{
     double target=Double.parseDouble(input.getText().toString().trim().replace(',','.'));
     double correction=target-captured;
     if(!Double.isFinite(correction)||Math.abs(correction)>10)throw new IllegalArgumentException();
     offset=correction;prefs.edit().putFloat("meterOffset:"+cameraId,(float)offset).apply();
     display(status.getText().toString());
    }catch(Exception e){Toast.makeText(this,"Neplatná kalibrace (max. ±10 EV)",Toast.LENGTH_LONG).show();}
   }).show();
 }
}
