package com.zapla.tv;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LCountTest {
    @Test public void singularForOne() { assertEquals("1 season", L.n(1, "season", "seasons")); }
    @Test public void pluralOtherwise() {
        assertEquals("2 episodes", L.n(2, "episode", "episodes"));
        assertEquals("0 episodes", L.n(0, "episode", "episodes"));
    }
}
