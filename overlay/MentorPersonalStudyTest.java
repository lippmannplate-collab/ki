package org.petero.droidfish;
import org.junit.Test;
import static org.junit.Assert.*;
public class MentorPersonalStudyTest {
    private static MentorGameReview.Score cp(int v){return new MentorGameReview.Score(false,v);}
    private static MentorGameReview.Score mate(int v){return new MentorGameReview.Score(true,v);}
    @Test public void acceptsEquivalentMoves(){
        assertEquals(1,MentorPersonalStudy.verdict(cp(100),cp(50)));
        assertEquals(0,MentorPersonalStudy.verdict(cp(100),cp(49)));
        assertEquals(1,MentorPersonalStudy.verdict(cp(-100),cp(-80)));
        assertEquals(-1,MentorPersonalStudy.verdict(null,cp(0)));
    }
    @Test public void distinguishesMate(){
        assertEquals(0,MentorPersonalStudy.verdict(mate(3),cp(800)));
        assertEquals(1,MentorPersonalStudy.verdict(mate(3),mate(5)));
        assertEquals(1,MentorPersonalStudy.verdict(cp(100),mate(5)));
        assertEquals(0,MentorPersonalStudy.verdict(cp(100),mate(-5)));
        assertEquals(1,MentorPersonalStudy.verdict(mate(-3),mate(-5)));
        assertEquals(0,MentorPersonalStudy.verdict(mate(-3),mate(-2)));
        assertEquals(-1,MentorPersonalStudy.verdict(mate(0),cp(5)));
    }
    @Test public void schedulesIndependentAndAssisted(){
        assertEquals(600000L,MentorPersonalStudy.interval(0,false,false));
        assertEquals(86400000L,MentorPersonalStudy.interval(0,true,true));
        assertEquals(86400000L,MentorPersonalStudy.interval(1,true,false));
        assertEquals(3*86400000L,MentorPersonalStudy.interval(2,true,false));
        assertEquals(30*86400000L,MentorPersonalStudy.interval(9,true,false));
    }
    @Test public void matchesDepthAndCandidate(){
        MentorGameReview.Search a=new MentorGameReview.Search(), b=new MentorGameReview.Search();
        a.add("info depth 11 score cp 100 pv e2e4 e7e5");
        a.add("info depth 10 score cp 90 pv e2e4 e7e5");
        b.add("info depth 11 score cp 30 pv d2d4 d7d5");
        b.add("info depth 10 score cp 50 pv c2c4 e7e5");
        assertEquals(10,MentorPersonalStudy.commonDepth(a,b,"c2c4"));
        assertEquals(-1,MentorPersonalStudy.commonDepth(a,b,"b2b4"));
        assertEquals("e2e4 e7e5",a.pvs.get(11));
    }
}
