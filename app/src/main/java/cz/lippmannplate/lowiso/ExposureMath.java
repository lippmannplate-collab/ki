package cz.lippmannplate.lowiso;
final class ExposureMath {
 static double parse(String text){
  String[] a=text.trim().replace(',','.').split("/",-1);
  double v;
  if(a.length==1)v=Double.parseDouble(a[0]);
  else if(a.length==2)v=Double.parseDouble(a[0])/Double.parseDouble(a[1]);
  else throw new IllegalArgumentException();
  if(!Double.isFinite(v))throw new IllegalArgumentException();
  return v;
 }
 static double positive(String s){double v=parse(s);if(v<=0)throw new IllegalArgumentException();return v;}
 static double bellows(double f,double d){
  if(!Double.isFinite(f)||!Double.isFinite(d)||f<0||d<0||(f==0)!=(d==0))throw new IllegalArgumentException();
  return f==0?1:Math.pow(d/f,2);
 }
 static double base(double t,double ev,double bell){double v=t*Math.pow(2,ev)*bell;if(!Double.isFinite(v)||v<=0)throw new IllegalArgumentException();return v;}
 static double correct(double t,double p,double ref){
  if(!Double.isFinite(p)||p<1||!Double.isFinite(ref)||ref<=0||!Double.isFinite(t)||t<=0)throw new IllegalArgumentException();
  double v=t>ref?ref*Math.pow(t/ref,p):t;
  if(!Double.isFinite(v)||v<=0)throw new IllegalArgumentException();
  return v;
 }

 static final class Options {
  boolean pinhole,bell,filters,transmission,tstop,edge,manual,reciprocity,table,auto;
  double iso=0.1, aperture=8, length=150, diameter=0.3, focal=250, draw=250, trans=100, tNumber=8, angle=0, ev=0, exponent=1, ref=1;
  String filterText="", curve="";
 }
 static final class Result {
  double n, basic, bell=1,filters=1,transmission=1,edge=1,manual=1,linear,finalTime,reciprocity=1;
  double estimateLow=Double.NaN,estimateHigh=Double.NaN;
  double total(){return linear/basic;}
 }
 static double requirePositive(double x,String label){
  if(!Double.isFinite(x)||x<=0)throw new IllegalArgumentException(label);return x;
 }
 static double ev100(double iso,double n,double seconds){
  return Math.log(requirePositive(n,"Clona")*n/requirePositive(seconds,"Čas")*100/requirePositive(iso,"ISO"))/Math.log(2);
 }
 static double filterFactor(String text){
  double factor=1;
  for(String line:text.split("[;\\n]+")){
   line=line.trim();if(line.isEmpty())continue;
   String[] p=line.split(":",2);
   if(p.length!=2)throw new IllegalArgumentException("Filtry: ND:0,6; EV:1; X:2");
   double v=parse(p[1]);String kind=p[0].trim().toUpperCase(java.util.Locale.ROOT);
   switch(kind){
    case "ND": if(v<0)throw new IllegalArgumentException("ND musí být nezáporné");factor*=Math.pow(10,v);break;
    case "EV": if(v<0)throw new IllegalArgumentException("Filtrační EV musí být nezáporné");factor*=Math.pow(2,v);break;
    case "X": if(v<1)throw new IllegalArgumentException("Filtrační faktor musí být ≥ 1");factor*=v;break;
    default:throw new IllegalArgumentException("Neznámý typ filtru: "+kind);
   }
  }
  return requirePositive(factor,"Neplatný filtrační faktor");
 }
 static double curveTime(double t,String curve){
  java.util.TreeMap<Double,Double> values=new java.util.TreeMap<>();
  for(String line:curve.split("\\r?\\n")){
   if(line.trim().isEmpty())continue;
   String[] p=line.split(";",-1);
   if(p.length!=2)throw new IllegalArgumentException("Křivka: čas;korigovaný čas (sekundy)");
   double x=positive(p[0]),y=positive(p[1]);
   if(y<x||values.put(x,y)!=null)throw new IllegalArgumentException("Neplatný nebo duplicitní bod křivky");
  }
  if(values.size()<2)throw new IllegalArgumentException("Křivka vyžaduje alespoň dva body");
  double previous=0;
  for(double y:values.values()){if(y<=previous)throw new IllegalArgumentException("Křivka musí být rostoucí");previous=y;}
  java.util.Map.Entry<Double,Double> lo=values.floorEntry(t),hi=values.ceilingEntry(t);
  if(lo==null){
   if(Math.abs(values.firstEntry().getValue()/values.firstKey()-1)<1e-9)return t;
   throw new IllegalArgumentException("Čas pod kalibrovaným rozsahem reciprocity");
  }
  if(hi==null)throw new IllegalArgumentException("Čas nad kalibrovaným rozsahem reciprocity");
  if(lo.getKey().equals(hi.getKey()))return lo.getValue();
  double a=Math.log(t/lo.getKey())/Math.log(hi.getKey()/lo.getKey());
  return requirePositive(Math.exp(Math.log(lo.getValue())+a*Math.log(hi.getValue()/lo.getValue())),"Neplatná křivka");
 }
 static final double AUTO_EXPONENT=1.3, AUTO_LOW=1.1, AUTO_HIGH=1.7, AUTO_REF=1.0;
 static double estimate(double t,double p){
  try{return correct(t,p,AUTO_REF);}catch(IllegalArgumentException e){return Double.POSITIVE_INFINITY;}
 }
 static Result calculate(double ev100,Options o){
  if(!Double.isFinite(ev100))throw new IllegalArgumentException("Chybí měření");
  Result r=new Result();
  r.n=o.pinhole?requirePositive(o.length,"Vzdálenost otvoru")/requirePositive(o.diameter,"Průměr otvoru"):requirePositive(o.aperture,"Clona");
  r.basic=requirePositive(r.n*r.n*100/requirePositive(o.iso,"ISO filmu")/Math.pow(2,ev100),"Expoziční čas mimo rozsah");
  if(o.bell&&!o.pinhole)r.bell=bellows(requirePositive(o.focal,"Ohnisko"),requirePositive(o.draw,"Výtah"));
  if(o.filters)r.filters=filterFactor(o.filterText);
  if(o.transmission&&!o.pinhole){
   if(o.tstop){
    if(o.tNumber<r.n)throw new IllegalArgumentException("T musí být ≥ nastavené cloně");
    r.transmission=Math.pow(requirePositive(o.tNumber,"T-stop")/r.n,2);
   }else{
    if(o.trans>100)throw new IllegalArgumentException("Propustnost nejvýše 100 %");
    r.transmission=100/requirePositive(o.trans,"Propustnost");
   }
  }
  if(o.pinhole&&o.edge){
   if(!Double.isFinite(o.angle)||o.angle<0||o.angle>=90)throw new IllegalArgumentException("Úhel musí být od 0 do méně než 90°");
   r.edge=1/Math.pow(Math.cos(Math.toRadians(o.angle)),4);
  }
  if(o.manual)r.manual=Math.pow(2,o.ev);
  r.linear=requirePositive(r.basic*r.bell*r.filters*r.transmission*r.edge*r.manual,"Lineární čas mimo rozsah");
  if(o.reciprocity&&o.auto){
   r.finalTime=correct(r.linear,AUTO_EXPONENT,AUTO_REF);
   r.estimateLow=estimate(r.linear,AUTO_LOW);
   r.estimateHigh=estimate(r.linear,AUTO_HIGH);
  }else r.finalTime=o.reciprocity?(o.table?curveTime(r.linear,o.curve):correct(r.linear,o.exponent,o.ref)):r.linear;
  r.reciprocity=r.finalTime/r.linear;
  return r;
 }
}
