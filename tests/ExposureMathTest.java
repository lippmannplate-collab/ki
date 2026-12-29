package cz.lippmannplate.lowiso;
public class ExposureMathTest {
 static void eq(double a,double b){if(Math.abs(a-b)>1e-8*Math.max(1,Math.abs(b)))throw new AssertionError(a+" != "+b);}
 static void fails(Runnable r){try{r.run();}catch(IllegalArgumentException e){return;}throw new AssertionError("Expected failure");}
 public static void main(String[] args){
  ExposureMath.Options o=new ExposureMath.Options();o.iso=.1;o.aperture=16;
  eq(ExposureMath.calculate(12,o).finalTime,62.5);
  o.bell=true;o.focal=250;o.draw=350;o.filters=true;o.filterText="ND:0,6;EV:1;X:2";o.transmission=true;o.trans=80;
  double linear=62.5*1.96*Math.pow(10,.6)*4*1.25;
  eq(ExposureMath.calculate(12,o).linear,linear);
  o.reciprocity=true;o.exponent=1.3;o.ref=1;eq(ExposureMath.calculate(12,o).finalTime,Math.pow(linear,1.3));
  o.pinhole=true;o.length=150;o.diameter=.3;o.filters=false;o.reciprocity=false;
  ExposureMath.Result r=ExposureMath.calculate(12,o);eq(r.n,500);eq(r.bell,1);eq(r.transmission,1);
  o.edge=true;o.angle=45;eq(ExposureMath.calculate(12,o).edge,4);
  o.pinhole=false;o.edge=false;o.bell=false;o.tstop=true;o.tNumber=20;eq(ExposureMath.calculate(12,o).transmission,1.5625);
  eq(ExposureMath.curveTime(Math.sqrt(10),"1;1\n10;20"),Math.sqrt(20));
  fails(()->ExposureMath.curveTime(100,"1;1\n10;20"));
  eq(ExposureMath.ev100(100,8,1.0/64),12);
  fails(()->ExposureMath.filterFactor("ND:-1"));
  ExposureMath.Options auto=new ExposureMath.Options();auto.iso=100;auto.aperture=8;auto.reciprocity=true;auto.auto=true;
  ExposureMath.Result estimate=ExposureMath.calculate(0,auto);
  eq(estimate.linear,64);eq(estimate.finalTime,Math.pow(64,1.3));eq(estimate.estimateLow,Math.pow(64,1.1));eq(estimate.estimateHigh,Math.pow(64,1.7));
  ExposureMath.Result shortTime=ExposureMath.calculate(8,auto);eq(shortTime.finalTime,.25);eq(shortTime.estimateHigh,.25);
  auto.filters=true;auto.filterText="X:2";eq(ExposureMath.calculate(0,auto).finalTime,Math.pow(128,1.3));
  System.out.println("Exposure math tests passed");
 }
}
