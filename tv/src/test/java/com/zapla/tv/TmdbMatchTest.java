package com.zapla.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.json.JSONObject;
import org.junit.Test;

public class TmdbMatchTest {
    private static final String ANSWER = "{\"results\":["
            + "{\"id\":1,\"name\":\"Kuruluş Osman\",\"first_air_date\":\"2019-11-20\",\"overview\":\"Osman Bey…\",\"genre_ids\":[18],\"poster_path\":\"/a.jpg\"},"
            + "{\"id\":2,\"name\":\"Osman\",\"first_air_date\":\"\",\"overview\":\"\"},"
            + "{\"id\":0,\"name\":\"bozuk\"}]}";

    @Test public void everyRealAnswerBecomesACandidate() throws Exception {
        List<JSONObject> l = Tmdb.parse(new JSONObject(ANSWER), true, new JSONObject("{\"18\":\"Dram\"}"), 6);
        assertEquals(2, l.size());
        assertEquals("Kuruluş Osman (2019)", Tmdb.label(l.get(0)));
        assertEquals("Dram", l.get(0).getJSONArray("genres").getString(0));
        assertTrue(l.get(0).getString("poster").endsWith("/a.jpg"));
        assertEquals("Osman", Tmdb.label(l.get(1)));
    }
    @Test public void maxIsRespected() throws Exception {
        assertEquals(1, Tmdb.parse(new JSONObject(ANSWER), true, null, 1).size());
    }
    @Test public void noAnswerNoCandidates() throws Exception {
        assertTrue(Tmdb.parse(null, true, null, 6).isEmpty());
        assertNull(Tmdb.label(null));
    }
}
