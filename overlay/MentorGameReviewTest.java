package org.petero.droidfish;

import org.junit.Test;
import static org.junit.Assert.*;

public class MentorGameReviewTest {
    private static MentorGameReview.Search search(String... lines){
        MentorGameReview.Search s=new MentorGameReview.Search();
        for(String line:lines)s.add(line);
        return s;
    }
    @Test public void sameRootCentipawnLoss(){
        MentorGameReview.Comparison c=MentorGameReview.compare(
          search("info depth 10 score cp 155 pv e2e4", "info depth 12 score cp 180 pv d2d4"),
          search("info depth 10 score cp 30 pv a2a3", "info depth 11 score cp -300 pv a2a3"));
        assertNotNull(c);assertEquals(10,c.depth);assertEquals(125,c.centipawns);assertFalse(c.mateChange);
    }
    @Test public void rejectBoundsAndShallow(){
        assertNull(MentorGameReview.compare(search("info depth 7 score cp 150 pv e2e4"),search("info depth 7 score cp 0 pv a2a3")));
        assertNull(MentorGameReview.compare(search("info depth 10 score cp 150 lowerbound pv e2e4"),search("info depth 10 score cp 0 pv a2a3")));
        assertNull(MentorGameReview.compare(search("info depth 10 score cp 150 pv e2e4"),search("info depth 10 score cp 0 upperbound pv a2a3")));
    }
    @Test public void noNegativeLoss(){
        MentorGameReview.Comparison c=MentorGameReview.compare(search("info depth 9 score cp -60 pv e2e4"),search("info depth 9 score cp -20 pv a2a3"));
        assertEquals(0,c.centipawns);
    }
    @Test public void mateSeparateFromCp(){
        MentorGameReview.Comparison c=MentorGameReview.compare(search("info depth 11 score mate 2 pv e2e4"),search("info depth 11 score cp 150 pv a2a3"));
        assertTrue(c.mateChange);assertEquals(-1,c.centipawns);
        assertNull(MentorGameReview.compare(search("info depth 11 score mate -2 pv e2e4"),search("info depth 11 score mate -1 pv a2a3")));
        assertTrue(MentorGameReview.compare(search("info depth 11 score mate 2 pv e2e4"),search("info depth 11 score mate -3 pv a2a3")).mateChange);
    }
    @Test public void rejectMalformedOrNoPv(){
        assertEquals(0,search("info depth 12 score cp notnum pv e2e4","info depth 12 score cp 12","info string score cp 12").deepest());
        assertEquals("d2d4",search("info depth 12 score cp 15 pv d2d4 d7d5").moves.get(12));
    }
}
