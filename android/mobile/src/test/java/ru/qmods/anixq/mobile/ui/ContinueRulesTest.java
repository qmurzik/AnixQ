package ru.qmods.anixq.mobile.ui;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ContinueRulesTest {
    private static final class Ep {
        final int id; final String n;
        Ep(int id, String n) { this.id = id; this.n = n; }
    }
    private final List<Ep> eps = Arrays.asList(new Ep(9,"3"), new Ep(5,"4.0"), new Ep(8,"4"), new Ep(7,"4.5"), new Ep(11,"OVA"));
    private int match(int id, String n, boolean own) {
        return ContinueRules.index(eps, e -> e.id, e -> e.n, id, n, own);
    }

    @Test public void matchStableIdAndNumber() {
        assertEquals(2, match(8,"4.0",true));
        assertEquals(3, match(7,"4.50",true));
        assertEquals(4, match(11,"OVA",true));
    }
    @Test public void neverGuessAliasOrCollision() {
        assertEquals(-1, match(5,"4",false)); // duplicate number, ID in different catalog is meaningless
        assertEquals(-1, match(5,"99",true)); // reused ID with different number
        assertEquals(3, match(5,"4.5",false)); // unique verified number, not an ID collision
        assertEquals(-1, match(7,"",false));
    }
    @Test public void nextMustBeListedAndNotAlreadyWatched() {
        assertEquals(3, ContinueRules.following(eps, 1, e -> e.n, e -> false)); // skip duplicate number
        assertEquals(4, ContinueRules.following(eps, 1, e -> e.n, e -> e.n.equals("4.5")));
        assertEquals(-1, ContinueRules.following(eps, 4, e -> e.n, e -> false));
        assertEquals(-1, ContinueRules.following(eps, -1, e -> e.n, e -> false));
    }
    @Test public void unknownTimesAreNotInventedAndCompletionMatchesPlayer() {
        assertFalse(ContinueRules.finished(92,100));
        assertTrue(ContinueRules.finished(92.1,100));
        assertFalse(ContinueRules.finished(900,0));
        assertFalse(ContinueRules.finished(Double.NaN,100));
        assertNull(ContinueRules.remaining(0,0));
        assertNull(ContinueRules.remaining(2,Double.POSITIVE_INFINITY));
        assertEquals("осталось 1 мин",ContinueRules.remaining(80,99));
        assertEquals("осталось 1 ч 2 мин",ContinueRules.remaining(20,3701));
    }
}
