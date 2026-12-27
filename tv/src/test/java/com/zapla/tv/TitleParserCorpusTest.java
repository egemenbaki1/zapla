package com.zapla.tv;

import static org.junit.Assert.assertTrue;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/**
 * Measures the catalog's sorting on sets of real-world-style titles (docs/HEDEF.md: at least 98%).
 * Each line: expected kind|show|season|episode|year, title, page. For "other" only the kind is graded:
 * its name is the title as shown.
 * basliklar.tsv was written alongside the parser; basliklar-kor.tsv was written blind, without the parser's
 * code, and is the honest measure.
 */
public class TitleParserCorpusTest {
    @Test public void tuned() throws Exception { measure("basliklar.tsv"); }

    @Test public void blind() throws Exception { measure("basliklar-kor.tsv"); }

    /** The newest blind set, written after the parser's last change: the honest number. */
    @Test public void blind2() throws Exception { measure("basliklar-kor2.tsv"); }

    /** Third blind set (23 Dec 2026): new formats (SxxExx, 1x05, English season words, URLs only, emoji, channels). */
    @Test public void blind3() throws Exception { measure("basliklar-kor3.tsv"); }

    /** Fourth blind set (23 Dec 2026): no-space Turkish, season-less episodes, anime releases, [year], URL paths. */
    @Test public void blind4() throws Exception { measure("basliklar-kor4.tsv"); }

    /** Fifth blind set (25 Dec 2026): site suffixes, roman numerals, ordinal seasons, "Ep."/"#5", release names, numbers in names. */
    @Test public void blind5() throws Exception { measure("basliklar-kor5.tsv"); }

    /** Sixth blind set (26 Dec 2026): written by an agent that never saw the parser; mixed sites, file names, sequels, anime. */
    @Test public void blind6() throws Exception { measure("basliklar-kor6.tsv"); }

    /** Seventh blind set (27 Dec 2026): other languages' episode words, streaming services, Turkish platforms, home-server files, numbered names. */
    @Test public void blind7() throws Exception { measure("basliklar-kor7.tsv"); }

    /** Traps for the rules added after blind set 7: films with "Chapter", car codes like E46, podcasts, banners. */
    @Test public void foreignTraps() throws Exception { measure("basliklar-tuzak-yabanci.tsv"); }

    /** Traps for the film-site cue (26 Dec 2026): episodes, lists, home pages and trailers on sites named "...film...". */
    @Test public void filmSiteTraps() throws Exception { measure("basliklar-tuzak-filmsite.tsv"); }

    private void measure(String file) throws Exception {
        InputStream in = getClass().getClassLoader().getResourceAsStream(file);
        assertTrue(file + " missing", in != null);
        int total = 0, right = 0;
        List<String> wrong = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] f = line.split("\t", -1);
                String expected = f[0].trim(), title = f.length > 1 ? f[1] : "", page = f.length > 2 && !f[2].trim().isEmpty() ? f[2].trim() : null;
                TitleParser.Parsed got = TitleParser.parse(title, page);
                total++;
                boolean ok = expected.startsWith(TitleParser.OTHER + "|")
                        ? TitleParser.OTHER.equals(got.kind)
                        : got.toString().equals(expected);
                if (ok) right++;
                else wrong.add("  " + title + (page == null ? "" : "  <" + page + ">") + "\n    beklenen " + expected + "\n    bulunan  " + got);
            }
        }
        double rate = 100.0 * right / total;
        System.out.println(String.format("%s: %d/%d = %.1f%%", file, right, total, rate));
        for (String w : wrong) System.out.println(w);
        assertTrue(String.format("%s doğruluk %.1f%% < 98%%\n%s", file, rate, String.join("\n", wrong)), rate >= 98.0);
    }
}
