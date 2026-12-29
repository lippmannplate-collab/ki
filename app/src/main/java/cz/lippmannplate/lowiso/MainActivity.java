package cz.lippmannplate.lowiso;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import android.text.*;
import java.util.Locale;

public class MainActivity extends Activity {
 private LinearLayout root;
 private TextView result, detail, timer;
 private EditText iso1, iso2, t1, f1, f2, nd, focal, draw, exponent, threshold, name;
 private final Handler handler = new Handler(Looper.getMainLooper());
 private long end = 0;
 private double seconds = Double.NaN;
 private Tone tone;
 private final Locale cs = new Locale("cs","CZ");
 private android.content.SharedPreferences prefs;
 private final Runnable tick = new Runnable() {
  public void run() {
   if(end == 0) return;
   long ms = Math.max(0, end-SystemClock.elapsedRealtime());
   timer.setText("Zbývá: "+format(Math.ceil(ms/1000.0)));
   if(ms > 0) handler.postDelayed(this, 200);
   else {
    end=0; prefs.edit().remove("timerEnd").apply();
    timer.setText("Expozice dokončena");
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    try { tone = new Tone(); tone.play(); } catch(Exception ignored) {}
   }
  }
 };
 static class Tone {
  void play() {
   android.media.ToneGenerator g = new android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC,90);
   g.startTone(android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD,800);
   new Handler(Looper.getMainLooper()).postDelayed(g::release,1000);
  }
 }
 @Override public void onCreate(Bundle b) {
  super.onCreate(b);
  prefs=getSharedPreferences("lowiso",MODE_PRIVATE);
  ScrollView scroll=new ScrollView(this);
  scroll.setFillViewport(true);
  root=new LinearLayout(this); root.setOrientation(1); root.setPadding(dp(20),dp(32),dp(20),dp(32)); root.setBackgroundColor(0xff141414);
  scroll.addView(root); setContentView(scroll);
  if(Build.VERSION.SDK_INT>=35) root.setOnApplyWindowInsetsListener((v,i)->{ android.graphics.Insets a=i.getInsets(WindowInsets.Type.systemBars()); v.setPadding(dp(20)+a.left,dp(20)+a.top,dp(20)+a.right,dp(20)+a.bottom); return i; });
  title("LOW ISO",32); title("Expoziční kalkulátor",16);
  title("FOTOGRAFICKÝ MATERIÁL",20);
  iso2=field("ISO filmu / EI (pevně nastavené)","0,1","iso2");
  f2=field("Pracovní clona f/","8","f2");
  button("Změřit světlo fotoaparátem",()->startActivityForResult(new Intent(this,MeterActivity.class),101));
  title("NAMĚŘENÁ EXPOZICE — RUČNĚ",20);
  iso1=field("Referenční ISO externího expozimetru","100","iso1");
  t1=field("Čas v sekundách (např. 1/125)","1/125","t1");
  f1=field("Referenční clona externího expozimetru f/","8","f1");
  title("KOREKCE",20);
  nd=field("Filtr / dodatečná korekce (EV)","0","nd");
  focal=field("Ohnisko objektivu (mm; 0 = vypnuto)","0","focal");
  draw=field("Výtah měchu (mm; 0 = vypnuto)","0","draw");
  exponent=field("Exponent reciprocity (1 = bez korekce)","1","exponent");
  threshold=field("Referenční čas reciprocity (s)","1","threshold");
  result=title("",36); result.setTextColor(0xffc9e6d1);
  detail=title("",16);
  title("ČASOVAČ",20);
  timer=title("Připraven",25);
  button("Spustit vypočtený čas",()->{
   calculate();
   if(!Double.isFinite(seconds)||seconds<=0||seconds>31536000) { toast("Neplatný čas nebo čas delší než jeden rok."); return; }
   end=SystemClock.elapsedRealtime()+Math.max(1,Math.round(seconds*1000));
   prefs.edit().putLong("timerEnd",end).apply();
   getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
   handler.removeCallbacks(tick); tick.run();
  });
  button("Zastavit časovač",()->{ end=0; handler.removeCallbacks(tick); prefs.edit().remove("timerEnd").apply(); timer.setText("Zastaveno"); getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); });
  title("PROFIL MATERIÁLU",20);
  name=field("Název profilu","Vlastní emulze","profileName");
  button("Uložit profil",()->{
   String n=name.getText().toString().trim(); calculate();
   if(n.isEmpty()||!Double.isFinite(seconds)){toast("Zkontrolujte název a hodnoty.");return;}
   prefs.edit().putString("profile:"+n,iso2.getText()+"|"+exponent.getText()+"|"+threshold.getText()).apply(); toast("Profil uložen");
  });
  button("Načíst profil",()->{
   java.util.ArrayList<String> names=new java.util.ArrayList<>();
   for(String k:prefs.getAll().keySet()) if(k.startsWith("profile:")) names.add(k.substring(8));
   java.util.Collections.sort(names);
   if(names.isEmpty()){toast("Žádné uložené profily");return;}
   new AlertDialog.Builder(this).setTitle("Profily materiálu").setItems(names.toArray(new String[0]),(d,n)->{
    String key=names.get(n); String[] a=prefs.getString("profile:"+key,"").split("\\|",-1);
    if(a.length==3){name.setText(key);iso2.setText(a[0]);exponent.setText(a[1]);threshold.setText(a[2]);calculate();}
   }).show();
  });
  title("Reciprocita: použijte údaje výrobce nebo vlastní kalibraci. ISO/EI není samo o sobě podkladem pro exponent. Výtah měchu je aproximace.",14);
  calculate();
  long saved=prefs.getLong("timerEnd",0);
  if(saved>SystemClock.elapsedRealtime()) {end=saved;getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);tick.run();}
  else prefs.edit().remove("timerEnd").apply();
 }
 @Override protected void onActivityResult(int request,int code,Intent data){
  super.onActivityResult(request,code,data);
  if(request==101 && code==RESULT_OK && data!=null){
   double ev=data.getDoubleExtra("ev100",Double.NaN);
   double t=64.0/Math.pow(2,ev);
   if(Double.isFinite(t)&&t>0){
    String film=data.getStringExtra("filmIso"), aperture=data.getStringExtra("filmAperture");
    if(film!=null)iso2.setText(film);
    if(aperture!=null)f2.setText(aperture);
    iso1.setText("100"); f1.setText("8"); t1.setText(Double.toString(t)); calculate();
    toast("Měření přeneseno do kalkulátoru");
   }
  }
 }
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 TextView title(String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(Color.WHITE);v.setPadding(0,dp(12),0,dp(5));root.addView(v);return v;}
 EditText field(String label,String init,String key){
  title(label,14);
  EditText e=new EditText(this);e.setSingleLine(true);e.setTextColor(Color.WHITE);e.setTextSize(20);
  e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
  e.setText(prefs.getString(key,init));root.addView(e,new LinearLayout.LayoutParams(-1,-2));
  e.addTextChangedListener(new TextWatcher(){
   public void beforeTextChanged(CharSequence s,int st,int c,int a){}
   public void onTextChanged(CharSequence s,int st,int b,int c){prefs.edit().putString(key,s.toString()).apply();if(result!=null)calculate();}
   public void afterTextChanged(Editable s){}
  }); return e;
 }
 void button(String text,Runnable r){Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setOnClickListener(v->r.run());root.addView(b);}
 void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
 double num(EditText e){
  String[] a=e.getText().toString().trim().replace(',','.').split("/",-1);
  double v;
  if(a.length==1)v=Double.parseDouble(a[0]);
  else if(a.length==2)v=Double.parseDouble(a[0])/Double.parseDouble(a[1]);
  else throw new IllegalArgumentException();
  if(!Double.isFinite(v))throw new IllegalArgumentException();
  return v;
 }
 double positive(EditText e){double x=num(e);if(x<=0)throw new IllegalArgumentException();return x;}
 void calculate(){
  try{
   double a=positive(iso1), b=positive(iso2), t=positive(t1), n1=positive(f1), n2=positive(f2);
   double ev=num(nd), f=num(focal), d=num(draw), p=positive(exponent), ref=positive(threshold);
   double bell=ExposureMath.bellows(f,d);
   double base=ExposureMath.base(t*a/b*Math.pow(n2/n1,2),ev,bell);
   seconds=ExposureMath.correct(base,p,ref);
   if(!Double.isFinite(seconds)||seconds<=0)throw new IllegalArgumentException();
   result.setText(format(seconds));
   detail.setText("Bez reciprocity: "+format(base)+"\nKorekce: "+String.format(cs,"%+.2f EV",Math.log(seconds/t)/Math.log(2))+"\nFaktor měchu: "+String.format(cs,"%.3f×",bell));
  }catch(Exception e){seconds=Double.NaN;result.setText("—");detail.setText("Zkontrolujte kladné hodnoty, výtah měchu a exponent ≥ 1.");}
 }
 String format(double t){
  if(t==0)return "0 s";
  if(t<1)return "1/"+String.format(cs,"%.2f",1/t)+" s";
  if(t<60)return String.format(cs,"%.2f s",t);
  if(t>9e15)return String.format(cs,"%.3g s",t);
  long s=Math.round(t);return (s/3600>0?s/3600+" h ":"")+(s%3600/60)+" min "+s%60+" s";
 }
 @Override protected void onDestroy(){handler.removeCallbacks(tick);super.onDestroy();}
}
