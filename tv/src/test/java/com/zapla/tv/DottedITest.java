package com.zapla.tv;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class DottedITest {
    @Test public void literal() { assertEquals("f[iİ]lm[iİ]", TitleParser.dottedI("filmi")); }
    @Test public void insideClass() { assertEquals("[ıiİ]", TitleParser.dottedI("[ıi]")); }
    @Test public void escapesUntouched() { assertEquals("\\b\\d\\s\\p{Lisu}", TitleParser.dottedI("\\b\\d\\s\\p{Lisu}")); }
    @Test public void escapedBracket() { assertEquals("\\[[iİ]", TitleParser.dottedI("\\[i")); }
}
