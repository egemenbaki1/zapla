package com.zapla.tv;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PlayerMenuTest {
    @Test public void opensOnTheValueInUse() {
        assertEquals(2, PlayerMenu.nearest(PlayerMenu.SPEEDS, 1.0));
        assertEquals(3, PlayerMenu.nearest(PlayerMenu.SPEEDS, 1.3));
        assertEquals(7, PlayerMenu.nearest(PlayerMenu.DELAYS, 0));
        assertEquals(0, PlayerMenu.nearest(PlayerMenu.DELAYS, -3));
    }

    @Test public void stepsWrapBothWays() {
        assertEquals(0, PlayerMenu.step(3, 4, 1));
        assertEquals(3, PlayerMenu.step(0, 4, -1));
        assertEquals(2, PlayerMenu.step(1, 4, 1));
    }
}
