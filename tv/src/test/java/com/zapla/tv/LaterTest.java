package com.zapla.tv;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONObject;
import org.junit.Test;

public class LaterTest {
    @Test public void newestFirstAndASecondSendMovesItUp() {
        List<JSONObject> l = new ArrayList<>();
        l = Library.withLater(l, "https://a.example/1", "Bir", 1);
        l = Library.withLater(l, "https://a.example/2", "İki", 2);
        l = Library.withLater(l, "https://a.example/1", "Bir", 3);
        assertEquals(2, l.size());
        assertEquals("https://a.example/1", l.get(0).optString("page"));
        assertEquals(3, l.get(0).optLong("time"));
    }

    @Test public void keepsAtMostTheLimit() {
        List<JSONObject> l = new ArrayList<>();
        for (int i = 0; i < Library.LATER_MAX + 5; i++) l = Library.withLater(l, "https://a.example/" + i, "", i);
        assertEquals(Library.LATER_MAX, l.size());
        assertEquals("https://a.example/" + (Library.LATER_MAX + 4), l.get(0).optString("page"));
    }
}
