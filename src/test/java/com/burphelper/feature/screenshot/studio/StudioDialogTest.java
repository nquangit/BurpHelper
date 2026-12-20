package com.burphelper.feature.screenshot.studio;

import burp.api.montoya.http.HttpService;
import junit.framework.TestCase;

public class StudioDialogTest extends TestCase {

    public void testTargetOmitsDefaultPortOnly() {
        assertEquals("https://example.com", StudioDialog.targetOf(service("example.com", 443, true)));
        assertEquals("http://example.com", StudioDialog.targetOf(service("example.com", 80, false)));
        assertEquals("https://example.com:8443", StudioDialog.targetOf(service("example.com", 8443, true)));
        assertEquals("http://example.com:443", StudioDialog.targetOf(service("example.com", 443, false)));
    }

    private static HttpService service(String host, int port, boolean secure) {
        return new HttpService() {
            public String host() { return host; }
            public int port() { return port; }
            public boolean secure() { return secure; }
            public String ipAddress() { return null; }
        };
    }
}
