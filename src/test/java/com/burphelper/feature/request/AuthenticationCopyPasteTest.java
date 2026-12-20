package com.burphelper.feature.request;

import java.util.List;
import junit.framework.TestCase;

public class AuthenticationCopyPasteTest extends TestCase {
    public void testHeaderNamesDedupeCaseInsensitive() {
        assertEquals(List.of("X-Api-Key", "authorization", "Cookie"),
                AuthenticationCopyPasteActionMenuHandler.authHeaderNames(" X-Api-Key, authorization ,, "));
    }

    public void testPasteKeepsOnlyAllowedHeadersAndBodyValue() {
        var pasted = AuthenticationCopyPasteActionMenuHandler.parseClipboard(
                "cookie: a=1; b=x: y\r\n\"junk\": 1\r\nX-Other: z\r\n\r\neyJtoken",
                List.of("Authorization", "Cookie"));
        assertEquals(1, pasted.headers().size());
        assertEquals("cookie", pasted.headers().get(0)[0]);
        assertEquals("a=1; b=x: y", pasted.headers().get(0)[1]);
        assertEquals("eyJtoken", pasted.bodyValue());
    }

    public void testPasteOfUnrelatedTextAppliesNoHeader() {
        var pasted = AuthenticationCopyPasteActionMenuHandler.parseClipboard(
                "Host: evil\n{\"a\": 1}", List.of("Authorization", "Cookie"));
        assertTrue(pasted.headers().isEmpty());
        assertNull(pasted.bodyValue());
    }
}
