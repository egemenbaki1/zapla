package com.zapla.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LibraryCopyTest {
    @Test public void offersOnlyToAnEmptyTv() {
        assertTrue(LibraryCopy.offer(0, 12, false));
        assertFalse(LibraryCopy.offer(3, 12, false));
    }
    @Test public void notWithAnEmptyCopy() { assertFalse(LibraryCopy.offer(0, 0, false)); }
    @Test public void notAgainAfterNotNow() { assertFalse(LibraryCopy.offer(0, 12, true)); }
    @Test public void fileNameIsSafe() {
        assertEquals("Oturma_odas__TV.json", LibraryCopy.fileName("Oturma odası TV"));
        assertEquals("tv.json", LibraryCopy.fileName(null));
        assertEquals("______etc_passwd.json", LibraryCopy.fileName("../../etc/passwd"));
    }
}
