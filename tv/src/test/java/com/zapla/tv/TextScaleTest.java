package com.zapla.tv;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TextScaleTest {
    @Test public void theTvTextSizeIsFollowedUpToAThird() {
        assertEquals(1f, Ui.textScale(0.85f), 0f);    // smaller than normal: never shrinks below the design
        assertEquals(1.15f, Ui.textScale(1.15f), 0f);
        assertEquals(1.3f, Ui.textScale(2f), 0f);     // the layout holds up to 1.3
    }
}
