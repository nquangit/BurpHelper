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

    public void testHostHeaderStopsAtBody() {
        assertEquals("a.example:8443", ScreenshotUtils.hostHeader("GET / HTTP/1.1\nhost: a.example:8443\n\nx"));
        assertNull(ScreenshotUtils.hostHeader("POST / HTTP/1.1\r\nX: 1\r\n\r\nHost: body.example"));
        assertNull(ScreenshotUtils.hostHeader(""));
    }

    public void testComparableIgnoresPrettyLayoutOnly() {
        String raw = "POST / HTTP/1.1\r\nHost: a\r\n\r\n{\"k\":\"v\"}";
        assertEquals(ShownMessages.comparable(raw), ShownMessages.comparable("POST / HTTP/1.1\nHost: a\n\n{\n  \"k\":\"v\"\n}"));
        assertFalse(ShownMessages.comparable(raw).equals(ShownMessages.comparable(raw.replace("v", "w"))));
    }

    public void testShownContentFollowsTheSelectedTab() {
        javax.swing.JTextArea pretty = new javax.swing.JTextArea();
        pretty.setName(Constants.SYNTAX_TEXT_AREA);
        javax.swing.JPanel prettyCard = new javax.swing.JPanel();
        prettyCard.add(new javax.swing.JScrollPane(pretty));
        javax.swing.JLabel page = new javax.swing.JLabel();
        javax.swing.JPanel renderCard = new javax.swing.JPanel();
        renderCard.add(new javax.swing.JScrollPane(page));
        javax.swing.JPanel editor = new javax.swing.JPanel();
        editor.add(prettyCard);
        editor.add(renderCard);
        assertSame(pretty, ComponentFinder.shownContent(editor));
        prettyCard.setVisible(false);
        assertSame(page, ComponentFinder.shownContent(editor));
    }

    public void testRenderedPageKeepsTheScrolledPlace() {
        assertEquals(0, RenderedPage.top(0, 3000, 1000));
        assertEquals(1500, RenderedPage.top(0.5, 3000, 1000));
        assertEquals("stops at the last screenful", 2000, RenderedPage.top(0.9, 3000, 1000));
        assertEquals("short page", 0, RenderedPage.top(0.9, 800, 800));
    }
}
