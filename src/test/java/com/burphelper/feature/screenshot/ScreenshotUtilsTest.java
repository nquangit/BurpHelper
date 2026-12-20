package com.burphelper.feature.screenshot;

import junit.framework.TestCase;

public class ScreenshotUtilsTest extends TestCase {
    public void testUnwrappedTextKeepsEveryLineWhole() {
        assertEquals(3000, ScreenshotUtils.captureWidth(3000, 900, 400, false));
        assertEquals(200, ScreenshotUtils.captureWidth(200, 900, 400, false));
    }

    public void testWrappedTextWidensANarrowPaneUpToTheCap() {
        assertEquals(900, ScreenshotUtils.captureWidth(3000, 900, 400, true));
        assertEquals(600, ScreenshotUtils.captureWidth(600, 900, 400, true));
        assertEquals(1400, ScreenshotUtils.captureWidth(3000, 900, 1400, true));
    }

    public void testExpandTabs() {
        assertEquals("a   b", ScreenshotUtils.expandTabs("a\tb", 4));
        assertEquals("plain", ScreenshotUtils.expandTabs("plain", 4));
    }
}
