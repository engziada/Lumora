package com.firestick.aura.launcher.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public class FocusKeeperTest {
    @Test public void theSamePositionIsKeptWhenTheListStillHasIt() {
        assertEquals(3, FocusKeeper.index(3, 10));
        assertEquals(0, FocusKeeper.index(0, 1));
    }

    @Test public void aShorterListPullsTheHighlightInsideIt() {
        assertEquals(4, FocusKeeper.index(9, 5));
        assertEquals(0, FocusKeeper.index(7, 1));
    }

    @Test public void anEmptyListHasNothingToFocus() {
        assertEquals(-1, FocusKeeper.index(0, 0));
        assertEquals(-1, FocusKeeper.index(5, 0));
    }

    @Test public void aListThatGrowsKeepsTheHighlightWhereItWas() {
        assertEquals(2, FocusKeeper.index(2, 40));
        assertEquals(2, FocusKeeper.index(2, 3));
    }
}
