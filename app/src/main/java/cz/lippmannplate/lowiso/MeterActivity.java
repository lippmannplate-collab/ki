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
import android.text.*;
import java.util.*;

public class MeterActivity extends Activity {
 private TextureView preview;
 private Size previewSize;
 private long lastGood=0,lastPaint=0;
 private boolean liveReady=false;
 private static final long HOLD_MS=1500, PAINT_MS=250;
 private TextView reading,status,exposure,summary,timer,apLabel;
 private EditText filmIso,filmAperture;
 private Button lockButton,timerButton,recipButton;
 private CameraDevice device;
 private CameraCaptureSession session;
 private Surface surface;
 private CameraCharacteristics chars;
 private String cameraId;
 private boolean active,opening,locked,manualMode,editing;
 private int generation;
 private float fixedAperture=Float.NaN;
 private double raw=Double.NaN,offset=0,lockedEV=Double.NaN,manualEV=12;
 private ExposureMath.Result current;
 private final ArrayDeque<Double> recent=new ArrayDeque<>();
 private final Handler ui=new Handler(Looper.getMainLooper());
 private SharedPreferences prefs;
 private final Locale cs=new Locale("cs","CZ");
 private static final int REQUEST_CAMERA=41;
 private long lastFrame=0,timerEnd=0;
 private String lastStatus="Příprava fotoaparátu";
 private final Runnable watchdog=new Runnable(){
  public void run(){
   if(!active)return;
   if(lastFrame>0&&SystemClock.elapsedRealtime()-lastFrame>2500){
    recent.clear();raw=Double.NaN;liveReady=false;lastGood=0;display("Měření přerušeno");
   }
   ui.postDelayed(this,500);
  }
 };
 private final Runnable tick=new Runnable(){
  public void run(){
   if(timerEnd==0)return;
   long ms=Math.max(0,timerEnd-SystemClock.elapsedRealtime());
   timer.setText("Zbývá: "+formatTime(Math.ceil(ms/1000.0)));
   if(ms>0)ui.postDelayed(this,150);
   else{
    timerEnd=0;timerButton.setText("Spustit časovač");timer.setText("Expozice dokončena");
    try{
     android.media.ToneGenerator g=new android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC,90);
     g.startTone(android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD,800);
     ui.postDelayed(g::release,1000);
    }catch(Exception ignored){}
   }
  }
 };
 @Override public void onCreate(Bundle b){
  super.onCreate(b);
  prefs=getSharedPreferences("lowiso",MODE_PRIVATE);
  if(!prefs.getBoolean("v2migrated",false)){
   SharedPreferences.Editor e=prefs.edit();
   try{if(ExposureMath.parse(prefs.getString("focal","0"))>0&&ExposureMath.parse(prefs.getString("draw","0"))>0)e.putBoolean("bellOn",true);}catch(Exception ignored){}
   try{if(ExposureMath.parse(prefs.getString("nd","0"))!=0)e.putBoolean("manualOn",true).putString("manualCorrection",prefs.getString("nd","0"));}catch(Exception ignored){}
   try{if(ExposureMath.parse(prefs.getString("exponent","1"))>1)e.putBoolean("recipOn",true);}catch(Exception ignored){}
   e.putBoolean("v2migrated",true).apply();
  }
  if(!prefs.contains("recipMode")){
   // Preserve deliberately configured custom curves/exponents; otherwise offer auto by default.
   String mode=b("recipOn")?(b("curveOn")?"curve":"exponent"):"auto";
   prefs.edit().putString("recipMode",mode).apply();
  }
  ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
  LinearLayout root=column();root.setBackgroundColor(0xff141414);root.setPadding(dp(16),dp(16),dp(16),dp(16));
  scroll.addView(root);setContentView(scroll);
  if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,i)->{
   android.graphics.Insets a=i.getInsets(WindowInsets.Type.systemBars());
   v.setPadding(dp(16)+a.left,dp(12)+a.top,dp(16)+a.right,dp(12)+a.bottom);return i;
  });
  root.addView(text("LOW ISO  •  EXPOZIMETR",20));
  LinearLayout fields=row(root);
  filmIso=numberField(fields,"ISO FILMU / EI",s("iso2","0,1"),true);
  LinearLayout col=column();fields.addView(col,new LinearLayout.LayoutParams(0,-2,1));
  apLabel=text("CLONA OBJEKTIVU f/",13);col.addView(apLabel);
  filmAperture=edit(col,s("f2","8"),true);filmAperture.setTextSize(27);
  filmAperture.setSelectAllOnFocus(true);
  root.addView(text("KONEČNÝ EXPOZIČNÍ ČAS",13));
  exposure=text("—",38);exposure.setTextColor(0xffc9e6d1);
  exposure.setSingleLine(true);exposure.setGravity(Gravity.CENTER_VERTICAL);
  if(Build.VERSION.SDK_INT>=26)exposure.setAutoSizeTextTypeUniformWithConfiguration(18,38,1,android.util.TypedValue.COMPLEX_UNIT_SP);
  else exposure.setEllipsize(android.text.TextUtils.TruncateAt.END);
  root.addView(exposure,new LinearLayout.LayoutParams(-1,dp(62)));
  FrameLayout finder=new FrameLayout(this);finder.setBackgroundColor(Color.BLACK);
  root.addView(finder,new LinearLayout.LayoutParams(-1,dp(240)));
  preview=new TextureView(this);finder.addView(preview,new FrameLayout.LayoutParams(-1,-1));
  reading=text("— EV100",16);reading.setSingleLine(true);root.addView(reading);
  status=text("Příprava fotoaparátu",13);status.setMaxLines(2);status.setMinLines(2);root.addView(status);
  summary=text("",14);root.addView(summary);
  recipButton=button(root,"Reciprocita",this::reciprocityDialog);
  LinearLayout r1=row(root);
  lockButton=halfButton(r1,"Aretovat",()->{
   if(locked){locked=false;lockedEV=Double.NaN;}
   else if((manualMode||fresh())&&Double.isFinite(effectiveEV())){lockedEV=effectiveEV();locked=true;}
   display(lastStatus);
  });
  halfButton(r1,"Živě / ručně",this::manualDialog);
  LinearLayout r2=row(root);halfButton(r2,"Optika / pinhole",this::opticsDialog);halfButton(r2,"Korekce",this::correctionsDialog);
  LinearLayout r3=row(root);halfButton(r3,"Profily filmu",this::profilesDialog);halfButton(r3,"Kalibrace",this::calibrationDialog);
  timerButton=button(root,"Spustit časovač",()->{
   if(timerEnd!=0){timerEnd=0;ui.removeCallbacks(tick);timer.setText("Časovač zastaven");display(lastStatus);return;}
   if(current==null||current.finalTime>31536000||(!locked&&!manualMode&&!fresh()))return;
   timerEnd=SystemClock.elapsedRealtime()+Math.max(1,Math.round(current.finalTime*1000));
   if(!locked){lockedEV=effectiveEV();locked=true;}
   ui.removeCallbacks(tick);tick.run();display(lastStatus);
  });
  timer=text("",18);root.addView(timer);
  TextWatcher watcher=new TextWatcher(){
   public void beforeTextChanged(CharSequence a,int st,int c,int after){}
   public void onTextChanged(CharSequence a,int st,int before,int c){
    if(editing)return;
    try{ExposureMath.positive(filmIso.getText().toString());prefs.edit().putString("iso2",filmIso.getText().toString()).apply();}catch(Exception ignored){}
    if(!b("pinholeOn"))try{ExposureMath.positive(filmAperture.getText().toString());prefs.edit().putString("f2",filmAperture.getText().toString()).apply();}catch(Exception ignored){}
    display(lastStatus);
   }
   public void afterTextChanged(Editable e){}
  };
  filmIso.addTextChangedListener(watcher);filmAperture.addTextChangedListener(watcher);
  refreshOptics();
  root.setFocusableInTouchMode(true);root.requestFocus();
  getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
  getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  display(lastStatus);
  preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener(){
   public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){open();}
   public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){configurePreview(w,h);}
   public boolean onSurfaceTextureDestroyed(SurfaceTexture t){close();return true;}
   public void onSurfaceTextureUpdated(SurfaceTexture t){}
  });
 }
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private String s(String k,String d){return prefs.getString(k,d);}
 private boolean b(String k){return prefs.getBoolean(k,false);}
 private double number(String k,String d){return ExposureMath.parse(s(k,d));}
 private double val(EditText e){return ExposureMath.parse(e.getText().toString());}
 private String str(EditText e){return e.getText().toString().trim();}
 private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(1);return l;}
 private LinearLayout row(LinearLayout parent){LinearLayout l=new LinearLayout(this);l.setOrientation(0);parent.addView(l);return l;}
 private TextView text(String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(Color.WHITE);v.setPadding(0,dp(3),0,dp(3));return v;}
 private Button button(LinearLayout l,String s,Runnable r){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setOnClickListener(v->r.run());l.addView(b);return b;}
 private Button halfButton(LinearLayout row,String s,Runnable r){Button b=button(row,s,r);b.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));return b;}
 private EditText edit(LinearLayout parent,String value,boolean numeric){
  EditText e=new EditText(this);e.setSingleLine(true);e.setTextColor(Color.WHITE);e.setTextSize(20);
  if(numeric){e.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789.,-"));e.setRawInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);}
  e.setText(value);parent.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;
 }
 private EditText numberField(LinearLayout row,String label,String initial,boolean numeric){
  LinearLayout col=column();LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(0,0,dp(6),0);row.addView(col,lp);
  col.addView(text(label,13));EditText e=edit(col,initial,numeric);e.setTextSize(27);e.setSelectAllOnFocus(true);return e;
 }
 private EditText field(LinearLayout l,String label,String initial,boolean numeric){l.addView(text(label,14));return edit(l,initial,numeric);}
 private EditText multi(LinearLayout l,String label,String initial){
  l.addView(text(label,14));EditText e=new EditText(this);e.setTextColor(Color.WHITE);e.setText(initial);
  e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);e.setMinLines(2);e.setMaxLines(5);l.addView(e);return e;
 }
 private CheckBox check(LinearLayout l,String label,boolean checked){CheckBox c=new CheckBox(this);c.setText(label);c.setTextColor(Color.WHITE);c.setChecked(checked);l.addView(c);return c;}
 private LinearLayout dialogBody(){LinearLayout l=column();l.setPadding(dp(18),dp(8),dp(18),dp(8));return l;}
 private ScrollView scroll(LinearLayout l){ScrollView v=new ScrollView(this);v.addView(l);return v;}
 private void notice(String t){Toast.makeText(this,t,Toast.LENGTH_LONG).show();}
 private interface Save {void run() throws Exception;}
 private void settingsDialog(String title,LinearLayout l,Save save){
  AlertDialog d=new AlertDialog.Builder(this).setTitle(title).setView(scroll(l)).setNegativeButton("Zrušit",null).setPositiveButton("Uložit",null).create();
  d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
   try{save.run();d.dismiss();display(lastStatus);}catch(Exception e){notice(e.getMessage()==null?"Zkontrolujte hodnoty":e.getMessage());}
  }));d.show();
 }
 private void refreshOptics(){
  editing=true;boolean pin=b("pinholeOn");filmAperture.setEnabled(!pin);
  apLabel.setText(pin?"PINHOLE f/":"CLONA OBJEKTIVU f/");
  if(pin)try{filmAperture.setText(String.format(cs,"%.3f",number("pinL","150")/number("pinD","0,3")));}catch(Exception e){filmAperture.setText("");}
  else filmAperture.setText(s("f2","8"));
  editing=false;
 }
 private void opticsDialog(){
  LinearLayout l=dialogBody();CheckBox pin=check(l,"Dírková komora (pinhole)",b("pinholeOn"));
  EditText n=field(l,"Clona objektivu f/ (libovolná kladná hodnota)",s("f2","8"),true);
  l.addView(text("Logaritmická stupnice f/1 – f/4096",13));
  SeekBar bar=new SeekBar(this);bar.setMax(1200);try{bar.setProgress((int)Math.max(0,Math.min(1200,Math.round(100*Math.log(ExposureMath.positive(str(n)))/Math.log(2)))));}catch(Exception ignored){}l.addView(bar);
  bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
   public void onStartTrackingTouch(SeekBar s){}
   public void onStopTrackingTouch(SeekBar s){}
   public void onProgressChanged(SeekBar s,int progress,boolean from){if(from)n.setText(String.format(cs,"%.3f",Math.pow(2,progress/100.0)));}
  });
  EditText len=field(l,"Vzdálenost otvoru od filmu (mm)",s("pinL","150"),true);
  EditText dia=field(l,"Průměr otvoru (mm)",s("pinD","0,3"),true);
  l.addView(text("V režimu pinhole se výtah měchu a transmise objektivu neuplatňují. Clona = vzdálenost / průměr.",14));
  settingsDialog("Optika",l,()->{
   ExposureMath.positive(str(n));ExposureMath.positive(str(len));ExposureMath.positive(str(dia));
   prefs.edit().putBoolean("pinholeOn",pin.isChecked()).putString("f2",str(n)).putString("pinL",str(len)).putString("pinD",str(dia)).apply();refreshOptics();
  });
 }
 private void correctionsDialog(){
  LinearLayout l=dialogBody();
  CheckBox bell=check(l,"Výtah měchu (pouze objektiv)",b("bellOn"));
  EditText f=field(l,"Ohnisko (mm)",s("focal","250"),true),d=field(l,"Výtah (mm)",s("draw","250"),true);
  CheckBox filters=check(l,"Filtry",b("filtersOn"));
  EditText filter=multi(l,"Více filtrů: ND:0,6; EV:1; X:2 (násobek)",s("filters",""));
  CheckBox trans=check(l,"Ztráty objektivu",b("transOn")),tstop=check(l,"Použít T-stop místo propustnosti",b("tstopOn"));
  EditText tr=field(l,"Propustnost (%)",s("trans","100"),true),tn=field(l,"T-stop při pracovní cloně",s("tNumber",s("f2","8")),true);
  CheckBox edge=check(l,"Pinhole – korekce okrajové expozice (cos⁴)",b("edgeOn"));
  EditText angle=field(l,"Úhel od optické osy (°)",s("edgeAngle","0"),true);
  l.addView(text("Pouze přibližná lokální korekce; prodloužení může přeexponovat střed. Nevyrovná vinětaci.",13));
  CheckBox manual=check(l,"Vlastní korekce EV",b("manualOn"));EditText ev=field(l,"Korekce (+ prodlouží čas)",s("manualCorrection","0"),true);
  button(l,"Model reciprocity se nastavuje na hlavní obrazovce",()->notice("Po uložení korekcí klepněte na Reciprocita."));
  settingsDialog("Expoziční korekce",l,()->{
   if(bell.isChecked()){ExposureMath.positive(str(f));ExposureMath.positive(str(d));}
   if(filters.isChecked())ExposureMath.filterFactor(str(filter));
   if(trans.isChecked()){
    if(tstop.isChecked())ExposureMath.positive(str(tn));
    else if(ExposureMath.positive(str(tr))>100)throw new IllegalArgumentException("Propustnost nejvýše 100 %");
   }
   if(edge.isChecked()&&(val(angle)<0||val(angle)>=90))throw new IllegalArgumentException("Úhel musí být 0 až méně než 90°");
   if(manual.isChecked())val(ev);
   prefs.edit().putBoolean("bellOn",bell.isChecked()).putString("focal",str(f)).putString("draw",str(d))
    .putBoolean("filtersOn",filters.isChecked()).putString("filters",str(filter))
    .putBoolean("transOn",trans.isChecked()).putBoolean("tstopOn",tstop.isChecked()).putString("trans",str(tr)).putString("tNumber",str(tn))
    .putBoolean("edgeOn",edge.isChecked()).putString("edgeAngle",str(angle)).putBoolean("manualOn",manual.isChecked()).putString("manualCorrection",str(ev))
    .apply();
  });
 }
 private String reciprocityLabel(){
  switch(s("recipMode","auto")){
   case "off":return "Reciprocita: vypnuto";
   case "curve":return "Reciprocita: individuální křivka";
   case "exponent":return "Reciprocita: p = "+s("exponent","1,3");
   default:return "Reciprocita: AUTO (odhad p = 1,3)";
  }
 }
 private void reciprocityDialog(){
  LinearLayout l=dialogBody();
  l.addView(text("AUTO je pracovní odhad neznámé emulze, nikoli fyzikální charakteristika filmu. Od 1 s používá p = 1,3 a zobrazuje varianty p = 1,1 až 1,7.",14));
  RadioGroup group=new RadioGroup(this);group.setOrientation(1);l.addView(group);
  String[] keys={"auto","off","exponent","curve"};
  String[] labels={"AUTO — orientační odhad","Vypnuto — bez korekce","Vlastní exponent / předvolba","Individuální křivka emulze"};
  for(int i=0;i<keys.length;i++){
   RadioButton r=new RadioButton(this);r.setId(100+i);r.setText(labels[i]);r.setTextColor(Color.WHITE);group.addView(r);
   if(keys[i].equals(s("recipMode","auto")))group.check(100+i);
  }
  if(group.getCheckedRadioButtonId()==-1)group.check(100);
  LinearLayout exp=column();l.addView(exp);
  EditText p=field(exp,"Exponent p (≥ 1)",s("exponent","1,3"),true);
  EditText ref=field(exp,"Referenční čas (s)",s("threshold","1"),true);
  Spinner presets=new Spinner(this);
  String[] presetLabels={"Předvolby exponentu","1,0 — bez odchylky","1,1 — velmi slabá","1,2 — slabá","1,3 — střední","1,5 — silná","1,7 — velmi silná"};
  String[] presetValues={"","1,0","1,1","1,2","1,3","1,5","1,7"};
  ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,presetLabels);
  adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);presets.setAdapter(adapter);exp.addView(presets);
  presets.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
   public void onItemSelected(AdapterView<?> parent,View view,int pos,long id){if(pos>0){p.setText(presetValues[pos]);ref.setText("1");}}
   public void onNothingSelected(AdapterView<?> parent){}
  });
  LinearLayout tab=column();l.addView(tab);
  EditText curve=multi(tab,"Křivka: nominální;korigovaný čas (s), jeden pár za řádek.",s("curve",""));
  Runnable show=()->{int i=group.getCheckedRadioButtonId();exp.setVisibility(i==102?View.VISIBLE:View.GONE);tab.setVisibility(i==103?View.VISIBLE:View.GONE);};
  group.setOnCheckedChangeListener((g,id)->show.run());show.run();
  settingsDialog("Schwarzschildův jev",l,()->{
   String mode=keys[group.getCheckedRadioButtonId()-100];
   if(mode.equals("exponent"))ExposureMath.correct(1,val(p),ExposureMath.positive(str(ref)));
   if(mode.equals("curve")){
    String first=str(curve).split("\\r?\\n")[0].split(";")[0];ExposureMath.curveTime(ExposureMath.positive(first),str(curve));
   }
   SharedPreferences.Editor e=prefs.edit().putString("recipMode",mode).putBoolean("recipOn",!mode.equals("off")).putBoolean("curveOn",mode.equals("curve"));
   if(mode.equals("exponent"))e.putString("exponent",str(p)).putString("threshold",str(ref));
   if(mode.equals("curve"))e.putString("curve",str(curve));
   e.apply();
  });
 }
 private ExposureMath.Options options(){
  ExposureMath.Options o=new ExposureMath.Options();o.iso=ExposureMath.positive(str(filmIso));
  o.pinhole=b("pinholeOn");
  if(o.pinhole){o.length=number("pinL","150");o.diameter=number("pinD","0,3");}else o.aperture=ExposureMath.positive(str(filmAperture));
  o.bell=b("bellOn");if(o.bell&&!o.pinhole){o.focal=number("focal","250");o.draw=number("draw","250");}
  o.filters=b("filtersOn");o.filterText=s("filters","");
  o.transmission=b("transOn");o.tstop=b("tstopOn");if(o.transmission&&!o.pinhole){if(o.tstop)o.tNumber=number("tNumber","8");else o.trans=number("trans","100");}
  o.edge=b("edgeOn");if(o.edge&&o.pinhole)o.angle=number("edgeAngle","0");
  o.manual=b("manualOn");if(o.manual)o.ev=number("manualCorrection","0");
  String mode=s("recipMode","auto");
  o.reciprocity=!mode.equals("off");o.auto=mode.equals("auto");o.table=mode.equals("curve");o.curve=s("curve","");
  if(o.reciprocity&&!o.table&&!o.auto){o.exponent=number("exponent","1,3");o.ref=number("threshold","1");}
  return o;
 }
 private void manualDialog(){
  LinearLayout l=dialogBody();
  EditText ev=field(l,"Ruční EV100",String.format(cs,"%.3f",Double.isFinite(effectiveEV())?effectiveEV():manualEV),true);
  l.addView(text("Nebo přepočet z externího expozimetru:",14));
  EditText i=field(l,"Referenční ISO","100",true),n=field(l,"Referenční clona f/","8",true),t=field(l,"Referenční čas (s nebo 1/125)","1/125",false);
  button(l,"Přepočítat na EV100",()->{try{ev.setText(String.format(java.util.Locale.US,"%.6f",ExposureMath.ev100(val(i),val(n),val(t))));}catch(Exception e){notice("Neplatné referenční hodnoty");}});
  new AlertDialog.Builder(this).setTitle("Zdroj měření").setView(scroll(l)).setNeutralButton("Živé měření",(x,y)->{manualMode=false;locked=false;lockedEV=Double.NaN;display(lastStatus);open();}).setNegativeButton("Zrušit",null)
  .setPositiveButton("Použít ručně",(x,y)->{
   try{manualEV=val(ev);manualMode=true;locked=false;lockedEV=Double.NaN;display(lastStatus);}catch(Exception e){notice("Neplatné EV100");}
  }).show();
 }
 private void profilesDialog(){
  LinearLayout l=dialogBody();EditText name=field(l,"Název profilu",s("profileName","Vlastní emulze"),false);
  l.addView(text("Profil ukládá ISO a model reciprocity. Optiku a ostatní korekce nemění.",14));
  button(l,"Uložit aktuální profil",()->{
   try{
    String key=str(name);if(key.isEmpty())throw new IllegalArgumentException();
    ExposureMath.positive(str(filmIso));
    org.json.JSONObject j=new org.json.JSONObject();
    j.put("iso",str(filmIso)).put("mode",s("recipMode","auto")).put("recip",!s("recipMode","auto").equals("off")).put("table",s("recipMode","auto").equals("curve")).put("p",s("exponent","1")).put("ref",s("threshold","1")).put("curve",s("curve",""));
    prefs.edit().putString("profile2:"+key,j.toString()).putString("profileName",key).apply();notice("Profil uložen");
   }catch(Exception e){notice("Neplatný profil");}
  });
  TreeSet<String> names=new TreeSet<>();
  for(String k:prefs.getAll().keySet())if(k.startsWith("profile2:"))names.add(k.substring(9));else if(k.startsWith("profile:"))names.add(k.substring(8));
  for(String key:names)button(l,"Načíst: "+key,()->{
   try{
    String json=prefs.getString("profile2:"+key,null);
    String iso,p,r,c="",mode;boolean recip,table=false;
    if(json!=null){org.json.JSONObject j=new org.json.JSONObject(json);iso=j.getString("iso");recip=j.getBoolean("recip");table=j.getBoolean("table");p=j.getString("p");r=j.getString("ref");c=j.getString("curve");mode=j.optString("mode",recip?(table?"curve":"exponent"):"off");}
    else{String[] a=s("profile:"+key,"").split("\\|",-1);iso=a[0];p=a[1];r=a[2];recip=ExposureMath.parse(p)>1;mode=recip?"exponent":"off";}
    ExposureMath.positive(iso);
    prefs.edit().putString("iso2",iso).putString("profileName",key).putString("recipMode",mode).putBoolean("recipOn",recip).putBoolean("curveOn",table).putString("exponent",p).putString("threshold",r).putString("curve",c).apply();
    filmIso.setText(iso);name.setText(key);display(lastStatus);notice("Profil načten");
   }catch(Exception e){notice("Profil nelze načíst");}
  });
  new AlertDialog.Builder(this).setTitle("Fotografické materiály").setView(scroll(l)).setPositiveButton("Zavřít",null).show();
 }
 @Override protected void onResume(){
  super.onResume();active=true;
  if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
   if(!b("cameraAsked")){prefs.edit().putBoolean("cameraAsked",true).apply();requestPermissions(new String[]{Manifest.permission.CAMERA},REQUEST_CAMERA);}
   else display("Fotoaparát nepovolen – lze měřit ručně");
  }else if(preview.isAvailable())open();
  ui.removeCallbacks(watchdog);ui.post(watchdog);
 }
 @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){
  super.onRequestPermissionsResult(r,p,g);
  if(r==REQUEST_CAMERA){if(g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED)open();else display("Fotoaparát nepovolen – lze měřit ručně");}
 }
 @Override protected void onPause(){active=false;ui.removeCallbacks(watchdog);close();super.onPause();}
 @Override protected void onDestroy(){ui.removeCallbacks(tick);ui.removeCallbacks(watchdog);super.onDestroy();}
 private void close(){
  generation++;opening=false;
  if(session!=null){session.close();session=null;}if(device!=null){device.close();device=null;}if(surface!=null){surface.release();surface=null;}
  recent.clear();raw=Double.NaN;lastFrame=0;lastGood=0;liveReady=false;lastPaint=0;display("Měření zastaveno");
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
 private void configurePreview(int w,int h){
  if(previewSize==null||chars==null||w<=0||h<=0)return;
  Integer sensor=chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
  int orientation=sensor==null?90:sensor;
  int rotation=getWindowManager().getDefaultDisplay().getRotation()*90;
  boolean naturalSwap=orientation%180!=0;
  float bw=naturalSwap?previewSize.getHeight():previewSize.getWidth();
  float bh=naturalSwap?previewSize.getWidth():previewSize.getHeight();
  boolean displaySwap=rotation%180!=0;
  float rw=displaySwap?bh:bw,rh=displaySwap?bw:bh;
  float scale=Math.min(w/rw,h/rh);
  android.graphics.Matrix matrix=new android.graphics.Matrix();
  matrix.setScale(bw*scale/w,bh*scale/h,w/2f,h/2f);
  matrix.postRotate(-rotation,w/2f,h/2f);
  preview.setTransform(matrix);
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
   previewSize=chosen;
   st.setDefaultBufferSize(chosen.getWidth(),chosen.getHeight());
   configurePreview(preview.getWidth(),preview.getHeight());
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
 private void publish(String message){
  lastStatus=message;
  long now=SystemClock.elapsedRealtime();
  if(now-lastPaint>=PAINT_MS){lastPaint=now;display(message);}
 }
 private void unstable(String message,boolean clear){
  if(clear)recent.clear();
  liveReady=false;
  if(SystemClock.elapsedRealtime()-lastGood>HOLD_MS)raw=Double.NaN;
  publish(message);
 }
 private void measure(TotalCaptureResult r){
  lastFrame=SystemClock.elapsedRealtime();
  Long ns=r.get(CaptureResult.SENSOR_EXPOSURE_TIME);
  Integer iso=r.get(CaptureResult.SENSOR_SENSITIVITY);
  Float aperture=r.get(CaptureResult.LENS_APERTURE);
  double n=aperture!=null?aperture:fixedAperture;
  if(ns==null||iso==null||ns<=0||iso<=0||!Double.isFinite(n)||n<=0){
   unstable("Telefon neposkytuje potřebná expoziční metadata",true);return;
  }
  Integer ae=r.get(CaptureResult.CONTROL_AE_STATE);
  if(ae!=null&&ae!=CaptureResult.CONTROL_AE_STATE_CONVERGED&&ae!=CaptureResult.CONTROL_AE_STATE_LOCKED){
   unstable(ae==CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED?"Nedostatek světla":"Měřím — čekám na ustálení",true);return;
  }
  double t=ns*1e-9;
  double ev=Math.log(n*n/t*100.0/iso)/Math.log(2);
  if(!Double.isFinite(ev)){unstable("Neplatná expozice",true);return;}
  recent.add(ev);while(recent.size()>8)recent.removeFirst();
  double min=Collections.min(recent),max=Collections.max(recent);
  if(recent.size()<5||max-min>0.35){unstable("Měřím — čekám na ustálení",false);return;}
  double[] values=new double[recent.size()];int i=0;for(double v:recent)values[i++]=v;Arrays.sort(values);
  double median=(values[(values.length-1)/2]+values[values.length/2])/2;
  if(!Double.isFinite(raw)||Math.abs(median-raw)>0.7)raw=median;
  else if(Math.abs(median-raw)>0.04)raw=0.8*raw+0.2*median;
  liveReady=true;lastGood=lastFrame;
  String info="Měření ustáleno";
  Range<Long> tr=chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
  Range<Integer> ir=chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
  if((tr!=null&&(ns>=tr.getUpper()*0.95||ns<=tr.getLower()*1.05))||(ir!=null&&iso>=ir.getUpper()*0.95))info="Pozor: možná hranice měřicího rozsahu";
  if(ae==null)info+=" • stabilita ověřena jen z hodnot";
  publish(info);
 }

 private boolean fresh(){return active&&liveReady&&Double.isFinite(raw)&&lastGood>0&&SystemClock.elapsedRealtime()-lastGood<1000;}
 private boolean held(){return active&&Double.isFinite(raw)&&lastGood>0&&SystemClock.elapsedRealtime()-lastGood<=HOLD_MS;}
 private double effectiveEV(){return locked?lockedEV:manualMode?manualEV:(fresh()||held())?raw+offset:Double.NaN;}
 private void setText(TextView view,String value){if(!android.text.TextUtils.equals(view.getText(),value))view.setText(value);}
 private String formatTime(double t){
  if(!Double.isFinite(t)||t<0)return "—";if(t==0)return "0 s";
  if(t<1)return "1/"+String.format(cs,"%.2f",1/t)+" s";
  if(t<60)return String.format(cs,"%.2f s",t);
  if(t>9e15)return String.format(cs,"%.3g s",t);
  long sec=Math.round(t),days=sec/86400,hours=sec%86400/3600;
  return (days>0?days+" d ":"")+(days>0||hours>0?hours+" h ":"")+(sec%3600/60)+" min "+sec%60+" s";
 }
 private String factor(double x){return String.format(cs,"%.3g×",x);}
 private void display(String message){
  lastStatus=message;if(reading==null)return;
  double ev=effectiveEV();
  setText(reading,Double.isFinite(ev)?String.format(cs,"%.2f EV100 • %s",ev,locked?"ARETOVÁNO":manualMode?"RUČNĚ":fresh()?"ŽIVĚ":"POSLEDNÍ ÚDAJ"):"— EV100");
  setText(status,locked?"Měření aretováno":manualMode?"Externí nebo ruční měření":message);
  setText(lockButton,locked?"Uvolnit":"Aretovat");lockButton.setEnabled(locked||((manualMode||fresh())&&Double.isFinite(ev)));
  current=null;
  setText(recipButton,reciprocityLabel());
  try{
   if(!Double.isFinite(ev))throw new IllegalArgumentException("Čekám na platné měření světla");
   current=ExposureMath.calculate(ev,options());
   setText(exposure,formatTime(current.finalTime));
   String detail="Základ: "+formatTime(current.basic)+"  •  lineární "+factor(current.total())+"\nMěch "+factor(current.bell)+" · filtry "+factor(current.filters)+" · transmise "+factor(current.transmission)+"\nOkraj "+factor(current.edge)+" · EV "+factor(current.manual)+" · reciprocita "+factor(current.reciprocity);
   if(s("recipMode","auto").equals("auto")){
    detail+="\nAUTO – orientační odhad, bez korekce: "+formatTime(current.linear);
    if(current.linear>1)detail+="\nVarianty p 1,1 – 1,7: "+formatTime(current.estimateLow)+" až "+(Double.isFinite(current.estimateHigh)?formatTime(current.estimateHigh):"mimo rozsah");
   }
   setText(summary,detail);
  }catch(Exception e){setText(exposure,"—");setText(summary,e.getMessage()==null?"Neplatné nastavení":e.getMessage());}
  timerButton.setEnabled(timerEnd!=0||(current!=null&&current.finalTime<=31536000&&(locked||manualMode||fresh())));setText(timerButton,timerEnd!=0?"Zastavit časovač":"Spustit časovač");
 }
 private void calibrationDialog(){
  LinearLayout l=dialogBody();l.addView(text(String.format(cs,"Korekce telefonu: %+.2f EV",offset),14));
  if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
   button(l,"Povolit fotoaparát v nastavení Androidu",()->startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName()))));
  }
  final double captured=fresh()?raw:Double.NaN;final String id=cameraId;
  EditText target=field(l,"Referenční EV100 stejné scény",Double.isFinite(captured)?String.format(cs,"%.2f",captured+offset):"",true);
  l.addView(text("Kalibrace vyžaduje ustálené živé měření stejné scény. Posun se ukládá pro konkrétní fotoaparát.",14));
  new AlertDialog.Builder(this).setTitle("Kalibrace expozimetru").setView(scroll(l)).setNegativeButton("Zavřít",null)
   .setNeutralButton("Vynulovat",(d,w)->{if(id!=null){offset=0;prefs.edit().remove("meterOffset:"+id).apply();display(lastStatus);}})
   .setPositiveButton("Uložit",(d,w)->{try{
    if(id==null||!Double.isFinite(captured))throw new IllegalArgumentException();
    double correction=val(target)-captured;if(Math.abs(correction)>10)throw new IllegalArgumentException();
    offset=correction;prefs.edit().putFloat("meterOffset:"+id,(float)offset).apply();display(lastStatus);
   }catch(Exception e){notice("Kalibrace vyžaduje platné živé měření a posun do ±10 EV");}}).show();
 }
}
