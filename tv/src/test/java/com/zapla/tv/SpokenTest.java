package com.zapla.tv;

import static org.junit.Assert.assertEquals;

import java.util.Locale;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class SpokenTest {
    private Locale was;
    @Before public void tr() { was = Locale.getDefault(); Locale.setDefault(new Locale("tr", "TR")); }
    @After public void back() { Locale.setDefault(was); }

    @Test public void navDropsTheSymbol() {
        assertEquals("Ana Sayfa", Spoken.nav("⌂    Ana Sayfa"));
        assertEquals("Çıkış", Spoken.nav("✕    Çıkış"));
        assertEquals("İzlenenler", Spoken.nav("✓    İzlenenler"));
        assertEquals("Diziler", Spoken.nav("Diziler"));
        assertEquals("Sıradaki, 1. Sezon 2. Bölüm", Spoken.nav("▶   Sıradaki  ·  1. Sezon 2. Bölüm"));
    }

    @Test public void episodesInWords() {
        assertEquals("1. sezon 3. bölüm", Spoken.episode("S01E03"));
        assertEquals("2. sezon 10. bölüm", Spoken.episode("2x10"));
        assertEquals("1. Sezon, 2. Bölüm", Spoken.episode("1. Sezon · 2. Bölüm"));
        assertEquals("Gece Treni 1. sezon 3. bölüm", Spoken.episode("Gece Treni S01E03"));
        assertEquals("", Spoken.episode(""));
    }

    @Test public void cardSkipsBlanks() {
        assertEquals("Gece Treni, 1. sezon 3. bölüm, 1 dakika kaldı", Spoken.card("Gece Treni", "S01E03", Spoken.duration("1 dk") + " kaldı"));
        assertEquals("Liman Gecesi, telefondan, sonra izle", Spoken.card("Liman Gecesi", "", "telefondan, sonra izle"));
        assertEquals("1 saat 5 dakika", Spoken.duration("1 sa 5 dk"));
        assertEquals("1 minute", Spoken.duration("1 min"));
        assertEquals("11 minutes", Spoken.duration("11 min"));
        assertEquals("Gece Treni 1. sezon 3. bölüm, 1 dakika kaldı", Spoken.card("Gece Treni S01E03", "", "1 dakika kaldı"));
    }

    @org.junit.Test public void toggleSaysItsState() {
        assertEquals("Telefon klavyesi, kapalı. Açmak için seçin", Spoken.toggle("Telefon klavyesi", false, "Açmak için seçin"));
        assertEquals("Başka uygulama açıkken de yayın açılması, açık", Spoken.toggle("●   Başka uygulama açıkken de yayın açılması", true, null));
    }
}
