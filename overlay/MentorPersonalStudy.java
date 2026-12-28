package org.petero.droidfish;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.*;
import android.view.Gravity;
import org.petero.droidfish.gamelogic.*;
import org.json.JSONObject;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** GPL-3.0-or-later. Personal exercises from completed Stockfish reviews. */
final class MentorPersonalStudy {
    static final String PREF="mentor_personal_study_v1";
    static final long DAY=86400000L, MINUTE=60000L;
    static final int LIMIT=300;

    static final class Card {
        final String id,fen,position,label,actual,best,playedPv,bestPv,evidence;
        Card(String id,String fen,String position,String label,String actual,String best,String playedPv,String bestPv,String evidence) {
            this.id=id;this.fen=fen;this.position=position;this.label=label;this.actual=actual;this.best=best;this.playedPv=playedPv;this.bestPv=bestPv;this.evidence=evidence;
        }
        JSONObject json() throws Exception {
            return new JSONObject().put("id",id).put("fen",fen).put("position",position).put("label",label).put("actual",actual).put("best",best).put("playedPv",playedPv).put("bestPv",bestPv).put("evidence",evidence);
        }
        static Card parse(String raw)throws Exception{
            JSONObject j=new JSONObject(raw);
            return new Card(j.getString("id"),j.getString("fen"),j.getString("position"),j.getString("label"),j.getString("actual"),j.getString("best"),j.getString("playedPv"),j.getString("bestPv"),j.getString("evidence"));
        }
    }
    static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREF,Context.MODE_PRIVATE);}
    static void save(Context c,List<Card> cards){
        SharedPreferences p=prefs(c);SharedPreferences.Editor edit=p.edit();
        int existing=0;for(String k:p.getAll().keySet())if(k.startsWith("card_"))existing++;
        Set<String> seen=new HashSet<>();
        for(Card card:cards){
            String key="card_"+card.id;
            if(!seen.add(key))continue;
            if(!p.contains(key)&&existing>=LIMIT)continue;
            try{edit.putString(key,card.json().toString());if(!p.contains(key))existing++;}catch(Exception ignored){}
        }
        edit.apply();
    }
    static long interval(int streak,boolean success,boolean assisted){
        if(!success)return 10*MINUTE;
        if(assisted)return DAY;
        long[] days={1,3,7,14,30};
        return days[Math.max(0,Math.min(days.length-1,streak-1))]*DAY;
    }
    // Return 1 accepted, 0 weaker, -1 insufficient evidence. No arbitrary single-answer requirement.
    static int verdict(MentorGameReview.Score best,MentorGameReview.Score chosen){
        if(best==null||chosen==null)return -1;
        if((best.mate&&best.value==0)||(chosen.mate&&chosen.value==0))return -1;
        if(best.mate&&best.value>0)return chosen.mate&&chosen.value>0?1:0;
        if(chosen.mate&&chosen.value>0)return 1;
        if(best.mate&&best.value<0)return !chosen.mate||chosen.value<=best.value?1:0;
        if(chosen.mate)return 0;
        return (long)best.value-chosen.value<=50?1:0;
    }
    static int commonDepth(MentorGameReview.Search a,MentorGameReview.Search b,String candidate){
        for(int d:a.scores.descendingKeySet()){
            if(d<8)break;
            if(b.scores.containsKey(d)&&candidate.equals(b.moves.get(d)))return d;
        }return -1;
    }
    static String score(MentorGameReview.Score s){
        return s.mate?"mat "+s.value:String.format(Locale.US,"%+.2f",s.value/100.0);
    }
    static void show(Activity a){showPhase(a,-1);}
    static void showPhase(Activity a,int phase){
        SharedPreferences p=prefs(a);ArrayList<Card> cards=new ArrayList<>();
        for(Map.Entry<String,?> entry:p.getAll().entrySet())if(entry.getKey().startsWith("card_")&&entry.getValue() instanceof String){
            try{Card c=Card.parse((String)entry.getValue());if(entry.getKey().equals("card_"+c.id)&&(phase<0||MentorLongitudinalProfile.phase(c.fen)==phase))cards.add(c);}catch(Exception ignored){}
        }
        if(cards.isEmpty()){
            new AlertDialog.Builder(a).setTitle("Moje kritické pozice")
              .setMessage(phase<0?"Nejprve dokonči rozbor vlastní partie. Významné chyby se automaticky uloží jako cvičení.":"Pro tuto fázi nejsou dosud uložena cvičení.")
              .setPositiveButton("OK",null).show();return;
        }
        Collections.sort(cards,(x,y)->{int cmp=Long.compare(p.getLong("due_"+x.id,0),p.getLong("due_"+y.id,0));return cmp!=0?cmp:x.id.compareTo(y.id);});
        long now=System.currentTimeMillis();String[] labels=new String[cards.size()];int due=0;
        for(int i=0;i<cards.size();i++){Card c=cards.get(i);boolean ready=p.getLong("due_"+c.id,0)<=now;if(ready)due++;labels[i]=(ready?"K opakování":"Naplánováno")+" · pozice "+(i+1)+" · pokusy "+p.getInt("attempt_"+c.id,0);}
        new AlertDialog.Builder(a).setTitle((phase<0?"Moje kritické pozice":MentorLongitudinalProfile.PHASES[phase])+" – "+due+"/"+cards.size())
          .setItems(labels,(d,w)->practice(a,cards.get(w))).setNegativeButton("Zavřít",null).show();
    }
    static void practice(Activity a,Card c){
        final Position pos;try{pos=TextIO.readFEN(c.fen);}catch(Exception e){Toast.makeText(a,"Neplatná uložená pozice.",Toast.LENGTH_LONG).show();return;}
        ArrayList<Move> moves=new MoveGen().legalMoves(pos);
        if(moves.isEmpty()){Toast.makeText(a,"Pozice nemá legální tah.",Toast.LENGTH_LONG).show();return;}
        Collections.sort(moves,(m,n)->TextIO.moveToString(pos,m,false,false).compareTo(TextIO.moveToString(pos,n,false,false)));
        String[] labels=new String[moves.size()];for(int i=0;i<moves.size();i++)labels[i]=TextIO.moveToString(pos,moves.get(i),false,false);
        LinearLayout layout=new LinearLayout(a);layout.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(12*a.getResources().getDisplayMetrics().density);layout.setPadding(pad,pad,pad,pad);
        ChessBoardPlay board=new ChessBoardPlay(a,null){
            @Override protected int getMaxHeightPercentage(){return 100;}
            @Override protected int getMaxWidthPercentage(){return 100;}
        };
        board.setPosition(pos);board.setFlipped(!pos.whiteMove);board.setDrawSquareLabels(true);
        int size=Math.min(a.getResources().getDisplayMetrics().widthPixels-6*pad,a.getResources().getDisplayMetrics().heightPixels/2);
        size=Math.max(80,size/8*8);
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(size,size);bp.gravity=Gravity.CENTER;layout.addView(board,bp);
        TextView instruction=new TextView(a);instruction.setText((pos.whiteMove?"Bílý":"Černý")+" na tahu. Zvaž hrozby, kandidátní tahy a nejlepší odpověď soupeře. Vyber svůj tah.");layout.addView(instruction);
        final int[] selected={-1};final boolean[] assisted={false};
        Button pick=new Button(a);pick.setText("Vybrat legální tah");layout.addView(pick);
        pick.setOnClickListener(v->new AlertDialog.Builder(a).setTitle("Tvůj tah").setItems(labels,(d,w)->{selected[0]=w;pick.setText(labels[w]);}).setNegativeButton("Zrušit",null).show());
        Button hint=new Button(a);hint.setText("Zobrazit původní doporučení (s nápovědou)");layout.addView(hint);
        hint.setOnClickListener(v->{assisted[0]=true;hint.setText("Původní doporučení: "+c.best);hint.setEnabled(false);});
        ScrollView scroll=new ScrollView(a);scroll.addView(layout);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Cvičení z vlastní partie").setView(scroll).setNegativeButton("Zavřít",null).setPositiveButton("Ověřit tah",null).create();
        dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(selected[0]<0){Toast.makeText(a,"Nejprve vyber tah.",Toast.LENGTH_SHORT).show();return;}
            if(MentorGameReview.ACTIVE.get()){Toast.makeText(a,"Již probíhá rozbor.",Toast.LENGTH_SHORT).show();return;}
            String candidate=TextIO.moveToUCIString(moves.get(selected[0]));dialog.dismiss();evaluate(a,c,candidate,assisted[0]);
        });
    }
    static void evaluate(Activity a,Card c,String candidate,boolean assisted){
        if(!MentorGameReview.ACTIVE.compareAndSet(false,true))return;
        AtomicBoolean cancel=new AtomicBoolean();
        AlertDialog progress=new AlertDialog.Builder(a).setTitle("Stockfish").setMessage("Ověření kandidátního tahu…")
            .setNegativeButton("Zastavit",(d,w)->cancel.set(true)).create();
        progress.setOnCancelListener(d->cancel.set(true));progress.show();
        new Thread(()->{
            String output="",prompt="";int result=-1;
            try(MentorGameReview.Engine sf=new MentorGameReview.Engine(a.getApplicationContext(),cancel)){
                MentorGameReview.Search best=sf.search(c.position,null);
                MentorGameReview.Search played=sf.search(c.position,candidate);
                int depth=commonDepth(best,played,candidate);
                if(depth>=8){
                    MentorGameReview.Score bs=best.scores.get(depth),ps=played.scores.get(depth);
                    result=verdict(bs,ps);
                    String evidence="Hloubka "+depth+", perspektiva strany na tahu.\nTvůj tah "+candidate+": "+score(ps)+"; PV "+played.pvs.get(depth)+"\nReferenční tah "+best.moves.get(depth)+": "+score(bs)+"; PV "+best.pvs.get(depth);
                    output=(result==1?"Přijatelný tah":result==0?"Slabší tah":"Nerozhodný výsledek")+"\n"+evidence+"\n\nPůvodní chyba: "+c.actual+"\n"+c.evidence;
                    prompt="Konkrétní kritická pozice z dokončené partie. FEN: "+c.fen+"\nPůvodní tah "+c.actual+", původní doporučení "+c.best+"\nPůvodní varianty UCI: "+c.playedPv+" / "+c.bestPv+"\n"+c.evidence+"\nNový pokus: "+(assisted?"s nápovědou":"samostatně")+"; "+(result==1?"přijatelný":result==0?"slabší":"nerozhodný")+"\n"+evidence;
                }else output="Nedostatečně srovnatelný propočet. Výsledek se nezapočítá.";
                if(!cancel.get()&&result>=0){
                    SharedPreferences p=prefs(a.getApplicationContext());
                    int streak=result==1&&!assisted?Math.min(5,p.getInt("streak_"+c.id,0)+1):0;
                    String kind=assisted?"assisted_":"independent_", correct=assisted?"assistedOK_":"independentOK_";
                    p.edit().putInt("attempt_"+c.id,p.getInt("attempt_"+c.id,0)+1)
                        .putInt(kind+c.id,p.getInt(kind+c.id,0)+1)
                        .putInt(correct+c.id,p.getInt(correct+c.id,0)+(result==1?1:0))
                        .putInt("streak_"+c.id,streak).putLong("due_"+c.id,System.currentTimeMillis()+interval(streak,result==1,assisted)).apply();
                }
            }catch(Exception e){output="Ověření nedokončeno: "+e.getMessage();}
            finally{MentorGameReview.ACTIVE.set(false);}
            final String message=output,request=prompt;
            a.runOnUiThread(()->{
                if(cancel.get()||a.isFinishing())return;
                progress.dismiss();
                AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle("Výsledek cvičení").setMessage(message).setPositiveButton("Zavřít",null);
                if(!request.isEmpty())b.setNeutralButton("Zahájit výukový dialog",(d,w)->MentorSessionCoach.start(a,"Kritická pozice – "+MentorLongitudinalProfile.PHASES[MentorLongitudinalProfile.phase(c.fen)],request));
                b.show();
            });
        },"mentor-personal-study").start();
    }
}
