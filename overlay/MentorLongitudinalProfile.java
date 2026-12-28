package org.petero.droidfish;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.*;

/** GPL-3.0-or-later. Longitudinal observations, not inferred psychological causes. */
final class MentorLongitudinalProfile {
    static final String[] PHASES={"Zahájení","Střední hra","Koncovka"};
    static final String RECORD="structured_v1_";
    static final String PREF="mentor_game_review_v1";
    static final int MIN_SAMPLE=20;

    // Conventional material-phase weights: queen=4, rook=2, bishop/knight=1.
    // The classification is a reproducible heuristic, not a chess-theoretical verdict.
    static int phase(String fen,int fullMove){
        String board=fen.split(" ")[0].toLowerCase(Locale.ROOT);
        int weight=0;
        for(char c:board.toCharArray()){
            if(c=='q')weight+=4;else if(c=='r')weight+=2;else if(c=='b'||c=='n')weight++;
        }
        if(weight<=8)return 2;
        if(fullMove<=12&&weight>=18)return 0;
        return 1;
    }
    static int phase(String fen){
        String[] parts=fen.split(" ");int full=99;
        try{full=Integer.parseInt(parts[5]);}catch(RuntimeException ignored){}
        return phase(fen,full);
    }
    static final class Stats {
        long examined,cpCount,cpLoss,inaccurate,mistakes,blunders,missMate,allowMate,otherMate,stableMate,unresolved;
        void cp(int loss){
            cpCount++;cpLoss+=Math.max(0,loss);
            if(loss>=200)blunders++;else if(loss>=100)mistakes++;else if(loss>=50)inaccurate++;
        }
        void mate(MentorGameReview.Score best,MentorGameReview.Score played){
            if(best==null||played==null){unresolved++;return;}
            boolean missed=best.mate&&best.value>0&&(!played.mate||played.value<=0);
            boolean allowed=played.mate&&played.value<0&&(!best.mate||best.value>=0);
            if(missed)missMate++;
            if(allowed)allowMate++;
            if(!missed&&!allowed)otherMate++;
        }
        long major(){return mistakes+blunders;}
        double mean(){return cpCount==0?Double.NaN:cpLoss/(double)cpCount;}
        double rate(){return cpCount==0?Double.NaN:100.0*major()/cpCount;}
        void add(Stats s){
            examined+=s.examined;cpCount+=s.cpCount;cpLoss+=s.cpLoss;inaccurate+=s.inaccurate;
            mistakes+=s.mistakes;blunders+=s.blunders;missMate+=s.missMate;allowMate+=s.allowMate;
            otherMate+=s.otherMate;stableMate+=s.stableMate;unresolved+=s.unresolved;
        }
        JSONObject json()throws Exception{
            return new JSONObject().put("examined",examined).put("cpCount",cpCount).put("cpLoss",cpLoss)
                .put("inaccurate",inaccurate).put("mistakes",mistakes).put("blunders",blunders)
                .put("missMate",missMate).put("allowMate",allowMate).put("otherMate",otherMate)
                .put("stableMate",stableMate).put("unresolved",unresolved);
        }
        static Stats parse(JSONObject j)throws Exception{
            Stats s=new Stats();s.examined=j.getLong("examined");s.cpCount=j.getLong("cpCount");s.cpLoss=j.getLong("cpLoss");
            s.inaccurate=j.getLong("inaccurate");s.mistakes=j.getLong("mistakes");s.blunders=j.getLong("blunders");
            s.missMate=j.getLong("missMate");s.allowMate=j.getLong("allowMate");s.otherMate=j.getLong("otherMate");
            s.stableMate=j.getLong("stableMate");s.unresolved=j.getLong("unresolved");
            if(s.examined<0||s.cpCount<0||s.cpCount>s.examined||s.cpLoss<0||s.inaccurate<0||s.mistakes<0||s.blunders<0||
               s.inaccurate+s.major()>s.cpCount||s.missMate<0||s.allowMate<0||s.otherMate<0||s.stableMate<0||s.unresolved<0)
                throw new IllegalArgumentException("Invalid statistics");
            return s;
        }
    }
    static final class Review {
        long firstReviewed,updated;boolean white;
        final Stats[] phases={new Stats(),new Stats(),new Stats()};
        Review(boolean white){this.white=white;}
        JSONObject json()throws Exception{
            JSONArray a=new JSONArray();for(Stats s:phases)a.put(s.json());
            return new JSONObject().put("schema",1).put("firstReviewed",firstReviewed).put("updated",updated).put("white",white).put("phases",a);
        }
        static Review parse(String raw)throws Exception{
            JSONObject j=new JSONObject(raw);if(j.getInt("schema")!=1)throw new IllegalArgumentException("schema");
            Review r=new Review(j.getBoolean("white"));r.firstReviewed=j.getLong("firstReviewed");r.updated=j.getLong("updated");
            JSONArray a=j.getJSONArray("phases");if(a.length()!=3)throw new IllegalArgumentException("phases");
            for(int i=0;i<3;i++)r.phases[i]=Stats.parse(a.getJSONObject(i));return r;
        }
    }
    static void attach(SharedPreferences p,SharedPreferences.Editor e,String id,Review r)throws Exception{
        long now=System.currentTimeMillis();r.firstReviewed=now;r.updated=now;
        String old=p.getString(RECORD+id,null);
        if(old!=null)try{r.firstReviewed=Review.parse(old).firstReviewed;}catch(Exception ignored){}
        // Re-running the identical variation and side replaces it, not doubles it.
        e.putString(RECORD+id,r.json().toString());
    }
    static Stats[] aggregate(List<Review> records){
        Stats[] result={new Stats(),new Stats(),new Stats()};
        for(Review r:records)for(int i=0;i<3;i++)result[i].add(r.phases[i]);
        return result;
    }
    static int priority(Stats[] stats){
        int best=-1;
        for(int i=0;i<3;i++){
            Stats s=stats[i];
            if(s.cpCount<MIN_SAMPLE||s.major()<3)continue;
            if(best<0||s.rate()>stats[best].rate()||(s.rate()==stats[best].rate()&&s.mean()>stats[best].mean()))best=i;
        }
        return best;
    }
    static String number(double n){return Double.isNaN(n)?"—":String.format(Locale.US,"%.1f",n);}
    static String describe(List<Review> records,int legacy,SharedPreferences study){
        Stats[] all=aggregate(records);StringBuilder b=new StringBuilder();
        b.append("Rozbory: ").append(records.size()).append(" různých větví a stran od verze 0.9.\n");
        if(legacy>0)b.append("Starší textové rozbory: ").append(legacy).append(" (bez strukturovaných dat; nutný nový rozbor).\n");
        b.append("Fáze určuje materiálová heuristika. Údaje nejsou Elo ani důkaz příčin chyb.\n");
        long[] independent=new long[3],independentOK=new long[3],assisted=new long[3],assistedOK=new long[3],oldAttempts=new long[3],due=new long[3];
        int[] cards=new int[3];
        for(Map.Entry<String,?> entry:study.getAll().entrySet()){
            if(!entry.getKey().startsWith("card_")||!(entry.getValue() instanceof String))continue;
            try{
                MentorPersonalStudy.Card c=MentorPersonalStudy.Card.parse((String)entry.getValue());
                if(!entry.getKey().equals("card_"+c.id))continue;
                int f=phase(c.fen);cards[f]++;
                int i=study.getInt("independent_"+c.id,0),h=study.getInt("assisted_"+c.id,0);
                independent[f]+=i;assisted[f]+=h;
                independentOK[f]+=study.getInt("independentOK_"+c.id,0);
                assistedOK[f]+=study.getInt("assistedOK_"+c.id,0);
                oldAttempts[f]+=Math.max(0,study.getInt("attempt_"+c.id,0)-i-h);
                if(study.getLong("due_"+c.id,0)<=System.currentTimeMillis())due[f]++;
            }catch(Exception ignored){}
        }
        for(int i=0;i<3;i++){
            Stats s=all[i];b.append("\n").append(PHASES[i]).append("\n");
            b.append("Prověřené tahy: ").append(s.examined).append("; srovnatelné CP: ").append(s.cpCount).append("\n");
            b.append("Průměrná ztráta CP: ").append(number(s.mean())).append("\n");
            b.append("Nepřesnosti / chyby / hrubé chyby: ").append(s.inaccurate).append(" / ").append(s.mistakes).append(" / ").append(s.blunders).append("\n");
            b.append("Podíl chyb ≥100 CP: ").append(number(s.rate())).append("%");
            if(s.cpCount<MIN_SAMPLE)b.append(" (malý vzorek)");
            b.append("\nMat dle omezeného propočtu: přehlédnutý ").append(s.missMate).append("; umožněný soupeři ").append(s.allowMate)
                .append("; ostatní změny ").append(s.otherMate).append("; zachovaný ").append(s.stableMate).append("\n");
            b.append("Bez srovnatelného skóre: ").append(s.unresolved).append("\n");
            b.append("Cvičení k opakování: ").append(due[i]).append("/").append(cards[i]).append("\n");
            b.append("Samostatně přijatelné tahy: ").append(independentOK[i]).append("/").append(independent[i]).append("; s nápovědou: ").append(assistedOK[i]).append("/").append(assisted[i]).append("\n");
            if(oldAttempts[i]>0)b.append("Starší pokusy bez rozlišení: ").append(oldAttempts[i]).append("\n");
        }
        int n=Math.min(10,records.size()/2);
        if(n>=5){
            ArrayList<Review> sorted=new ArrayList<>(records);
            Collections.sort(sorted,(x,y)->Long.compare(y.firstReviewed,x.firstReviewed));
            Stats[] recent=aggregate(sorted.subList(0,n)),prior=aggregate(sorted.subList(n,2*n));
            b.append("\nVývoj: posledních ").append(n).append(" poprvé rozebraných větví proti předchozím ").append(n).append(".\n");
            for(int i=0;i<3;i++){
                b.append(PHASES[i]).append(": ");
                if(recent[i].cpCount<MIN_SAMPLE||prior[i].cpCount<MIN_SAMPLE)b.append("nedostatek dat");
                else b.append(number(prior[i].mean())).append(" → ").append(number(recent[i].mean())).append(" CP/tah; chyby ≥100 CP: ")
                    .append(number(prior[i].rate())).append("% → ").append(number(recent[i].rate())).append("%");
                b.append("\n");
            }
        }else b.append("\nPro časové srovnání je třeba nejméně 10 různých rozborů.\n");
        int recommend=priority(all);
        if(recommend>=0)b.append("\nDoporučená oblast opakování: ").append(PHASES[recommend]).append(" (nejvyšší pozorovaný podíl chyb ≥100 CP při dostatečném vzorku).");
        else b.append("\nZatím není dost důkazů k upřednostnění fáze; pokračuj v rozboru a opakování.");
        return b.toString();
    }
    static void show(Activity a){
        SharedPreferences p=a.getSharedPreferences(PREF,Context.MODE_PRIVATE);
        Map<String,?> entries=p.getAll();ArrayList<Review> records=new ArrayList<>();int legacy=0;
        for(Map.Entry<String,?> entry:entries.entrySet()){
            if(entry.getKey().startsWith(RECORD)&&entry.getValue() instanceof String){
                try{records.add(Review.parse((String)entry.getValue()));}catch(Exception ignored){}
            }else if(entry.getKey().startsWith("review_")&&!entries.containsKey(RECORD+entry.getKey().substring(7)))legacy++;
        }
        Stats[] stats=aggregate(records);int target=priority(stats);
        String report=describe(records,legacy,MentorPersonalStudy.prefs(a));
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle("Dlouhodobý diagnostický profil").setMessage(report).setNegativeButton("Zavřít",null);
        b.setPositiveButton("Rozebrat s AI učitelem",(d,w)->ChessMentor.preview(a,
            "Jsi český individuální šachový učitel. Z tohoto agregovaného profilu navrhni 3 konkrétní kroky výuky. Odděl pozorování od hypotéz o strategii a taktice. Nepřisuzuj příčiny bez konkrétních pozic; vyžádej si je. Zohledni velikost vzorku.\n\n"+report,true));
        if(target>=0)b.setNeutralButton("Procvičit doporučenou fázi",(d,w)->MentorPersonalStudy.showPhase(a,target));
        b.show();
    }
}
