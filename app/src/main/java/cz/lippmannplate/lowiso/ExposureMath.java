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
}
