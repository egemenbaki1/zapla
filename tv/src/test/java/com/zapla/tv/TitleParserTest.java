package com.zapla.tv;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TitleParserTest {
    private static void is(String expected, String title, String page) {
        assertEquals(title, expected, TitleParser.parse(title, page).toString());
    }

    @Test public void sxxexx() { is("series|Breaking Bad|2|5|0", "Breaking Bad S02E05 - Breakage | Netflix", "https://www.netflix.com/watch/1"); }
    @Test public void turkishSeasonEpisode() { is("series|Kuruluş Osman|5|164|0", "Kuruluş Osman 5. Sezon 164. Bölüm izle", "https://www.atv.com.tr/kurulus-osman/164-bolum"); }
    @Test public void turkishEpisodeOnly() { is("series|Yalı Çapkını|1|42|0", "Yalı Çapkını 42. Bölüm Full HD izle - Dizibox", "https://www.dizibox.com/yali-capkini-42-bolum"); }
    @Test public void nxm() { is("series|Friends|3|12|0", "Friends 3x12 The One With All the Jealousy", null); }
    @Test public void seasonEpisodeWords() { is("series|The Office|2|1|0", "The Office Season 2 Episode 1", null); }
    @Test public void urlOnly() { is("series|Dark|2|4|0", "Dark", "https://site.example/dark-2-sezon-4-bolum"); }
    @Test public void filmWithYear() { is("film|Inception|0|0|2010", "Inception (2010) Türkçe Dublaj izle", "https://example.com/inception"); }
    @Test public void filmWord() { is("film|Kelebeğin Rüyası|0|0|0", "Kelebeğin Rüyası Filmi izle", null); }
    @Test public void other() { is("other|Kediler piyano çalıyor|0|0|0", "Kediler piyano çalıyor", "https://www.youtube.com/watch?v=x"); }
    @Test public void siteSegmentDropped() { is("other|Doğa belgeseli|0|0|0", "Doğa belgeseli - example.com", "https://example.com/v/1"); }
    @Test public void resolutionIsNotAYear() { is("other|Gece manzarası|0|0|0", "Gece manzarası 1080p", null); }
    @Test public void emptyTitleUsesHost() { is("other|Vimeo|0|0|0", "", "https://vimeo.com/123"); }

    @Test public void fileNameDotsAndExtension() { is("series|Breaking Bad|5|14|0", "Breaking.Bad.S05E14.Ozymandias.1080p.mkv", "https://cdn.example/x.mkv"); }
    @Test public void lowercaseFileNameCapitalised() { is("series|House Of The Dragon|2|1|0", "house.of.the.dragon.s02e01.720p.mp4", null); }
    @Test public void fileNameFilm() { is("film|Avatar The Way of Water|0|0|2022", "Avatar.The.Way.of.Water.2022.1080p.WEB-DL.mkv", null); }
    @Test public void bareFileName() { is("other|Video|0|0|0", "video.mp4", "https://cdn.example/video.mp4"); }
    @Test public void trailerIsNotAnEpisode() { is("other|Kardeşlerim 2. Sezon 60. Bölüm Fragmanı|0|0|0", "Kardeşlerim 2. Sezon 60. Bölüm Fragmanı", null); }
    @Test public void seasonFromAddress() { is("series|Teşkilat|5|120|0", "Teşkilat 120. Bölüm izle | TRT İzle", "https://www.trtizle.com/dizi/teskilat/sezon-5/bolum-120"); }
    @Test public void yearIsTheName() { is("film|2012|0|0|0", "2012 filmi izle", "https://site.example/2012-filmi"); }

    @Test public void showKeyIgnoresCaseAndPunctuation() {
        assertEquals(TitleParser.showKey("series", "The Office"), TitleParser.showKey("series", "the office!"));
    }

    @Test public void canonicalSeasonForms() {
        org.junit.Assert.assertEquals("Gibi 2. Sezon 4. Bölüm", TitleParser.canonical("Gibi İkinci Sezon 4. Bölüm"));
        org.junit.Assert.assertEquals("Vikings Season 4 Episode 15", TitleParser.canonical("Vikings Season IV Episode 15"));
        org.junit.Assert.assertEquals("Kuruluş Osman S06 E05", TitleParser.canonical("TR | Kuruluş Osman S06 E05"));
        org.junit.Assert.assertEquals("Dune: Part 2 (2024)", TitleParser.canonical("Dune: Part 2 (2024)"));   // a film's part stays
        org.junit.Assert.assertEquals(9, TitleParser.roman("IX"));
        org.junit.Assert.assertEquals(4, TitleParser.roman("iv"));
    }
}
