package org.petero.droidfish;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Pair;
import android.widget.Toast;
import org.petero.droidfish.engine.EngineUtil;
import org.petero.droidfish.gamelogic.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** GPL-3.0-or-later. Explicit offline review of the selected game line. */
final class MentorGameReview {
    private static final String[] NETS={"nn-b1a57edbea57.nnue","nn-baff1ede1f90.nnue"};
    private static final int MAX_MOVES=60, MIN_DEPTH=8;
    static final AtomicBoolean ACTIVE=new AtomicBoolean();
    private static final String PREF="mentor_game_review_v1";

    static void show(Activity a, Pair<Position,ArrayList<Move>> history, boolean defaultWhite) {
        if(ACTIVE.get()){Toast.makeText(a,"Rozbor již probíhá.",Toast.LENGTH_SHORT).show();return;}
        if(history.second.isEmpty()){Toast.makeText(a,"Přejdi na konec partie s alespoň jedním tahem.",Toast.LENGTH_LONG).show();return;}
        String[] sides={"Bílé tahy","Černé tahy"};
        final boolean[] white={defaultWhite};
        new AlertDialog.Builder(a).setTitle("Rozbor partie po hře – max. 60 tahů strany")
          .setSingleChoiceItems(sides,defaultWhite?0:1,(d,w)->white[0]=w==0)
          .setNegativeButton("Zrušit",null).setPositiveButton("Rozebrat",(d,w)->start(a,history,white[0])).show();
    }

    private static void start(Activity a, Pair<Position,ArrayList<Move>> history, boolean white){
        if(!ACTIVE.compareAndSet(false,true))return;
        AtomicBoolean cancel=new AtomicBoolean();
        AlertDialog progress=new AlertDialog.Builder(a).setTitle("Stockfish – rozbor")
            .setMessage("Příprava enginu…").setNegativeButton("Zastavit",(d,w)->cancel.set(true)).create();
        progress.setOnCancelListener(d->cancel.set(true));
        progress.show();
        new Thread(()->{
            String result=null; String error=null;
            try(Engine sf=new Engine(a.getApplicationContext(),cancel)){
                Position pos=new Position(history.first);
                String root=TextIO.toFEN(pos), prefix="";
                ArrayList<String> details=new ArrayList<>();
                ArrayList<MentorPersonalStudy.Card> cards=new ArrayList<>();
                MentorLongitudinalProfile.Review review=new MentorLongitudinalProfile.Review(white);
                int examined=0, measured=0, totalLoss=0, inaccurate=0, mistakes=0, blunders=0, mates=0;
                for(Move m:history.second){
                    if(cancel.get()||examined>=MAX_MOVES)break;
                    String actual=TextIO.moveToUCIString(m);
                    if(pos.whiteMove==white){
                        examined++;
                        MentorLongitudinalProfile.Stats phase=review.phases[MentorLongitudinalProfile.phase(TextIO.toFEN(pos),pos.fullMoveCounter)];
                        phase.examined++;
                        final int n=examined;
                        a.runOnUiThread(()->{if(progress.isShowing())progress.setMessage("Hodnocení tahu "+n+" (nejvýše "+MAX_MOVES+")…");});
                        String position="position fen "+root+(prefix.isEmpty()?"":" moves"+prefix);
                        String san=TextIO.moveToString(pos,m,false,false);
                        String label=pos.fullMoveCounter+(white?". ":"... ")+san;
                        Search best=sf.search(position,null);
                        if(cancel.get())break;
                        if(actual.equals(best.bestMove)&&actual.equals(best.moves.get(best.deepest()))){
                            if(best.deepest()>=MIN_DEPTH){
                                Score score=best.scores.get(best.deepest());
                                if(score.mate)phase.stableMate++;
                                else{measured++;phase.cp(0);}
                            }else{phase.unresolved++;details.add(label+": nedostatečná hloubka.");}
                        }else{
                            Search played=sf.search(position,actual);
                            if(cancel.get())break;
                            Comparison c=compare(best,played,actual);
                            if(c!=null && actual.equals(played.moves.get(c.depth)) &&
                               (c.centipawns>=100 || (c.mateChange && MentorPersonalStudy.verdict(best.scores.get(c.depth),played.scores.get(c.depth))==0))) {
                                String alternative=best.moves.get(c.depth);
                                if(alternative!=null&&!actual.equals(alternative)){
                                    String cardId=UUID.nameUUIDFromBytes((position+"|"+actual).getBytes("UTF-8")).toString();
                                    String evidence="Původní rozbor d"+c.depth+": "+MentorPersonalStudy.score(best.scores.get(c.depth))+" vs "+MentorPersonalStudy.score(played.scores.get(c.depth))+" (strana na tahu)";
                                    cards.add(new MentorPersonalStudy.Card(cardId,TextIO.toFEN(pos),position,label,actual,alternative,played.pvs.get(c.depth),best.pvs.get(c.depth),evidence));
                                }
                            }
                            if(c==null){
                                int d=MentorPersonalStudy.commonDepth(best,played,actual);
                                if(d>=MIN_DEPTH&&best.scores.get(d).mate&&played.scores.get(d).mate&&
                                   Integer.signum(best.scores.get(d).value)==Integer.signum(played.scores.get(d).value))phase.stableMate++;
                                else{phase.unresolved++;details.add(label+": nesrovnatelné skóre (hloubka/meze).");}
                            }
                            else if(c.mateChange){mates++;phase.mate(best.scores.get(c.depth),played.scores.get(c.depth));details.add(label+": změna matové situace; nejlepší "+best.moves.get(c.depth)+" (d"+c.depth+").");}
                            else if(c.centipawns>=0){
                                measured++;totalLoss+=c.centipawns;phase.cp(c.centipawns);
                                if(c.centipawns>=200)blunders++;
                                else if(c.centipawns>=100)mistakes++;
                                else if(c.centipawns>=50)inaccurate++;
                                if(c.centipawns>=50)details.add(label+": −"+String.format(Locale.US,"%.2f",c.centipawns/100.0)+"; alternativa "+best.moves.get(c.depth)+" (d"+c.depth+").");
                            }
                        }
                    }
                    pos.makeMove(m,new UndoInfo());prefix+=" "+actual;
                }
                if(!cancel.get()){
                    StringBuilder b=new StringBuilder("Strana: "+(white?"bílá":"černá")+"\nPrověřeno: "+examined+"; srovnatelných CP: "+measured+"\n");
                    b.append("Průměrná ztráta CP: ").append(measured==0?"—":String.format(Locale.US,"%.1f",totalLoss/(double)measured)).append("\n");
                    b.append("Nepřesnosti 50–99 CP: ").append(inaccurate).append("\nChyby 100–199 CP: ").append(mistakes).append("\nHrubé chyby 200+ CP: ").append(blunders).append("\nZměny matové situace: ").append(mates).append("\n\n");
                    for(String line:details)b.append(line).append('\n');
                    b.append("\nOrientační hodnocení při omezeném propočtu. Nejde o Elo ani určení strategické příčiny.");
                    MentorPersonalStudy.save(a.getApplicationContext(),cards);
                    b.append("\nKritické pozice byly předány do osobního tréninku (nejvýše 300 různých cvičení).");
                    result=b.toString();
                    // Store one record per exact reviewed line + side. Repeating the same line replaces it.
                    String key=UUID.nameUUIDFromBytes((root+"|"+prefix+"|"+white).getBytes("UTF-8")).toString();
                    SharedPreferences p=a.getApplicationContext().getSharedPreferences(PREF,Context.MODE_PRIVATE);
                    SharedPreferences.Editor editor=p.edit().putString("last",result).putString("lastKey",key).putString("review_"+key,result);
                    MentorLongitudinalProfile.attach(p,editor,key,review);
                    editor.apply();
                }
            }catch(Exception e){if(!cancel.get())error=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();}
            finally{ACTIVE.set(false);}
            final String output=result, failure=error;
            a.runOnUiThread(()->{
                if(a.isFinishing()||cancel.get())return;
                progress.dismiss();
                if(output!=null)new AlertDialog.Builder(a).setTitle("Diagnostika partie").setMessage(output).setPositiveButton("Zavřít",null).show();
                else new AlertDialog.Builder(a).setTitle("Rozbor nedokončen").setMessage(failure==null?"Bez výsledku.":failure).setPositiveButton("OK",null).show();
            });
        },"mentor-review").start();
    }
    static void profile(Activity a){
        SharedPreferences p=a.getSharedPreferences(PREF,Context.MODE_PRIVATE);
        int n=0;for(String k:p.getAll().keySet())if(k.startsWith("review_"))n++;
        String last=p.getString("last","Zatím žádný dokončený rozbor.");
        new AlertDialog.Builder(a).setTitle("Diagnostický profil – "+n+" rozborů")
            .setItems(new String[]{"Dlouhodobý profil a výukové priority","Poslední rozbor"},(d,w)->{
                if(w==0)MentorLongitudinalProfile.show(a);
                else new AlertDialog.Builder(a).setTitle("Poslední rozbor").setMessage(last).setPositiveButton("Zavřít",null).show();
            }).setNegativeButton("Zavřít",null).show();
    }

    static final class Score {
        final boolean mate; final int value;
        Score(boolean mate,int value){this.mate=mate;this.value=value;}
    }
    static final class Search {
        final TreeMap<Integer,Score> scores=new TreeMap<>();
        final TreeMap<Integer,String> moves=new TreeMap<>();
        final TreeMap<Integer,String> pvs=new TreeMap<>();
        String bestMove="";
        int deepest(){return scores.isEmpty()?0:scores.lastKey();}
        void add(String line){
            if(!line.startsWith("info ")||line.contains(" lowerbound")||line.contains(" upperbound"))return;
            String[] t=line.split(" +");
            int d=0;Score s=null;String pv="", linePv="";
            try{
                for(int i=1;i<t.length;i++){
                    if(t[i].equals("depth")&&i+1<t.length)d=Integer.parseInt(t[++i]);
                    else if(t[i].equals("score")&&i+2<t.length){
                        String type=t[++i];int v=Integer.parseInt(t[++i]);
                        if(type.equals("cp")||type.equals("mate"))s=new Score(type.equals("mate"),v);
                    }else if(t[i].equals("pv")){if(i+1<t.length){pv=t[i+1];StringBuilder full=new StringBuilder();for(int k=i+1;k<t.length&&k<=i+8;k++){if(full.length()>0)full.append(" ");full.append(t[k]);}linePv=full.toString();}break;}
                }
                if(d>0&&s!=null&&!pv.isEmpty()){scores.put(d,s);moves.put(d,pv);pvs.put(d,linePv);}
            }catch(NumberFormatException ignored){}
        }
    }
    static final class Comparison{
        final int depth,centipawns;final boolean mateChange;
        Comparison(int d,int cp,boolean m){depth=d;centipawns=cp;mateChange=m;}
    }
    static Comparison compare(Search best,Search played){return compare(best,played,null);}
    static Comparison compare(Search best,Search played,String candidate){
        for(int d:best.scores.descendingKeySet()){
            if(d<MIN_DEPTH)break;
            Score a=best.scores.get(d),b=played.scores.get(d);
            if(b==null||(candidate!=null&&!candidate.equals(played.moves.get(d))))continue;
            if(a.mate||b.mate){
                boolean changed=a.mate!=b.mate||(a.mate&&b.mate&&Integer.signum(a.value)!=Integer.signum(b.value));
                return changed?new Comparison(d,-1,true):null;
            }
            return new Comparison(d,Math.max(0,Math.min(100000,a.value-b.value)),false);
        }
        return null;
    }

    static final class Engine implements Closeable {
        private final AtomicBoolean cancel;
        private final LinkedBlockingQueue<String> lines=new LinkedBlockingQueue<>(4096);
        private final Process process;
        private final BufferedWriter writer;
        private final Thread reader;
        Engine(Context context,AtomicBoolean cancel)throws Exception{
            this.cancel=cancel;
            File dir=new File(context.getFilesDir(),"mentor-review-engine");
            if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Nelze založit adresář enginu.");
            File exe=new File(dir,"stockfish");
            copy(context,EngineUtil.internalStockFishName(),exe);
            if(!exe.setExecutable(true,true))throw new IOException("Stockfish nelze spustit.");
            for(String net:NETS)copy(context,net,new File(dir,net));
            process=new ProcessBuilder(exe.getAbsolutePath()).directory(dir).redirectErrorStream(true).start();
            writer=new BufferedWriter(new OutputStreamWriter(process.getOutputStream(),"UTF-8"));
            reader=new Thread(()->{
                try(BufferedReader br=new BufferedReader(new InputStreamReader(process.getInputStream(),"UTF-8"))){
                    String line;while((line=br.readLine())!=null)lines.put(line);
                }catch(Exception ignored){}finally{lines.offer("__EOF__");}
            },"mentor-uci-reader");reader.setDaemon(true);reader.start();
            try{
                send("uci");await("uciok",20000);
                send("setoption name Threads value 1");send("setoption name Hash value 32");
                send("setoption name MultiPV value 1");send("setoption name Skill Level value 20");
                send("setoption name UCI_LimitStrength value false");
                send("setoption name EvalFile value "+new File(dir,NETS[0]).getAbsolutePath());
                send("setoption name EvalFileSmall value "+new File(dir,NETS[1]).getAbsolutePath());
                send("isready");await("readyok",30000);
            }catch(Exception e){close();throw e;}
        }
        static void copy(Context c,String asset,File dest)throws IOException{
            // Always refresh to match the currently installed APK, never share with the playing engine.
            File tmp=new File(dest.getParentFile(),dest.getName()+".tmp");
            try(InputStream in=c.getAssets().open(asset);OutputStream out=new FileOutputStream(tmp)){
                byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
            }
            if(dest.exists()&&!dest.delete())throw new IOException("Nelze obnovit "+dest.getName());
            if(!tmp.renameTo(dest))throw new IOException("Nelze zapsat "+dest.getName());
        }
        void send(String s)throws IOException{writer.write(s);writer.newLine();writer.flush();}
        String next(long deadline)throws Exception{
            while(android.os.SystemClock.elapsedRealtime()<deadline){
                if(cancel.get())throw new InterruptedException("Rozbor zrušen.");
                String s=lines.poll(200,TimeUnit.MILLISECONDS);
                if("__EOF__".equals(s))throw new IOException("Stockfish ukončen.");
                if(s!=null)return s;
            }
            throw new IOException("Stockfish neodpověděl v limitu.");
        }
        void await(String expected,long ms)throws Exception{
            long deadline=android.os.SystemClock.elapsedRealtime()+ms;
            while(!next(deadline).equals(expected)){}
        }
        Search search(String position,String actual)throws Exception{
            // Clear previous search history so the two searches have similar conditions.
            send("ucinewgame");send("isready");await("readyok",10000);
            send(position);send("go depth 12 movetime 1500"+(actual==null?"":" searchmoves "+actual));
            Search result=new Search();long deadline=android.os.SystemClock.elapsedRealtime()+12000;
            for(;;){
                String s=next(deadline);
                if(s.startsWith("bestmove ")){result.bestMove=s.split(" +")[1];return result;}
                result.add(s);
            }
        }
        @Override public void close(){
            try{send("quit");}catch(IOException ignored){}
            process.destroy();reader.interrupt();
            try{writer.close();}catch(IOException ignored){}
        }
    }
}
