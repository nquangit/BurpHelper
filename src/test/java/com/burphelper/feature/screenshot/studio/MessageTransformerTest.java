package com.burphelper.feature.screenshot.studio;

import junit.framework.TestCase;

import java.util.List;

public class MessageTransformerTest extends TestCase {
    public void testHidesNamedAndNoisyHeadersWithoutTouchingFirstLine() {
        Profile profile = Profile.defaults();
        profile.hiddenRequestHeaders.add("x-secret");
        profile.hideNoisyHeaders = true;
        String message = "X-Secret: request-line\r\nX-Secret: value\r\nSec-Fetch-Site: same-origin\r\nAccept-Language: en\r\nHost: example.test\r\n\r\nbody";

        MessageTransformer.Result result = MessageTransformer.transform(message, profile, Side.REQUEST, List.of());

        assertEquals("X-Secret: request-line\r\nHost: example.test\r\n\r\nbody", result.text());
    }

    public void testRemovedLinesAreMergedAndKeepLastRemovedLineEnding() {
        String message = "one\r\ntwo\r\nthree\nfour\r\nfive";

        MessageTransformer.Result result = MessageTransformer.transform(
                message, Profile.defaults(), Side.REQUEST, List.of(new int[]{2, 3}, new int[]{4, 4}));

        assertEquals("one\r\n... [3 lines hidden] ...\r\nfive", result.text());
    }

    public void testHeaderAndRegexRulesMaskInOrderAndCountMatches() {
        Profile profile = Profile.defaults();
        profile.rules.clear();
        profile.rules.add(new Rule("host", Rule.Kind.HEADER, "Host", 0, Rule.Scope.REQUEST, true));
        profile.rules.add(new Rule("digits", Rule.Kind.REGEX, "id=(\\d+)", 1, Rule.Scope.BOTH, true));
        profile.rules.add(new Rule("off", Rule.Kind.REGEX, "body", 0, Rule.Scope.BOTH, false));
        profile.maskText = "MASK";
        String message = "GET /?id=12 HTTP/1.1\nHoSt: example.test\nX-Ids: id=34 id=56\n\nbody id=78";

        MessageTransformer.Result result = MessageTransformer.transform(message, profile, Side.REQUEST, List.of());

        assertEquals("GET /?id=MASK HTTP/1.1\nHoSt: MASK\nX-Ids: id=MASK id=MASK\n\nbody id=MASK", result.text());
        assertEquals(1, result.matchCounts()[0]);
        assertEquals(4, result.matchCounts()[1]);
        assertEquals(0, result.matchCounts()[2]);
    }

    public void testHeaderRuleNeverMasksFirstLine() {
        Profile profile = Profile.defaults();
        profile.rules.clear();
        profile.rules.add(new Rule("host", Rule.Kind.HEADER, "Host", 0, Rule.Scope.BOTH, true));

        MessageTransformer.Result result = MessageTransformer.transform(
                "Host: request-line\r\nHost: example.test\r\n\r\n", profile, Side.REQUEST, List.of());

        assertEquals("Host: request-line\r\nHost: [REDACTED]\r\n\r\n", result.text());
        assertEquals(1, result.matchCounts()[0]);
    }

    public void testInvalidRegexIsReportedAndSkipped() {
        Profile profile = Profile.defaults();
        profile.rules.clear();
        profile.rules.add(new Rule("broken", Rule.Kind.REGEX, "[", 0, Rule.Scope.BOTH, true));

        MessageTransformer.Result result = MessageTransformer.transform("GET / HTTP/1.1\r\n\r\nbody", profile, Side.REQUEST, List.of());

        assertEquals("GET / HTTP/1.1\r\n\r\nbody", result.text());
        assertEquals(1, result.errors().size());
        assertTrue(result.errors().get(0).startsWith("broken: "));
    }

    public void testCatastrophicRegexTimesOut() {
        Profile profile = Profile.defaults();
        profile.rules.clear();
        profile.rules.add(new Rule("evil", Rule.Kind.REGEX, "(a+)+$", 0, Rule.Scope.BOTH, true));
        String message = "GET / HTTP/1.1\n\n" + "a".repeat(50000) + "!";

        long started = System.nanoTime();
        MessageTransformer.Result result = MessageTransformer.transform(message, profile, Side.REQUEST, List.of());
        long elapsedMillis = (System.nanoTime() - started) / 1_000_000;

        assertTrue("transform took " + elapsedMillis + " ms", elapsedMillis < 1500);
        assertEquals(List.of("evil: timeout"), result.errors());
    }

    public void testBodyIsTruncatedAfterConfiguredNumberOfLines() {
        Profile profile = Profile.defaults();
        profile.maxBodyLines = 2;

        MessageTransformer.Result result = MessageTransformer.transform(
                "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\n\r\na\r\nb\nc\r\nd", profile, Side.RESPONSE, List.of());

        assertEquals("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\n\r\na\r\nb\n... [2 more lines] ...", result.text());
    }

    public void testTransformTargetMasksHostAndRegexValues() {
        Profile profile = Profile.defaults();
        profile.rules.clear();
        profile.rules.add(new Rule("host", Rule.Kind.HEADER, "Host", 0, Rule.Scope.REQUEST, true));
        profile.rules.add(new Rule("digits", Rule.Kind.REGEX, "(8443)", 1, Rule.Scope.RESPONSE, true));
        profile.maskText = "X";

        assertEquals("https://X:X", MessageTransformer.transformTarget("https://example.test:8443", profile));
    }

    public void testParseRangesAndRejectsInvalidSyntax() {
        List<int[]> ranges = MessageTransformer.parseRanges("3-5, 9");
        assertEquals(2, ranges.size());
        assertRange(ranges.get(0), 3, 5);
        assertRange(ranges.get(1), 9, 9);
        assertTrue(MessageTransformer.parseRanges("").isEmpty());

        assertInvalidRange("5-3");
        assertInvalidRange("0");
        assertInvalidRange("1-");
        assertInvalidRange("one");
    }

    public void testHeaderNamesAreOrderedAndCaseInsensitiveUnique() {
        assertEquals(List.of("Host", "x-test"), MessageTransformer.headerNames(
                "GET / HTTP/1.1\nHost: one\nx-test: two\nHOST: three\n\nHost: body"));
    }

    public void testMaskIsConvertedToAscii() {
        Profile profile = Profile.defaults();
        profile.rules.clear();
        profile.rules.add(new Rule("host", Rule.Kind.HEADER, "Host", 0, Rule.Scope.BOTH, true));
        profile.maskText = "Aé😀Z";

        MessageTransformer.Result result = MessageTransformer.transform(
                "GET / HTTP/1.1\r\nHost: example.test\r\n\r\n", profile, Side.REQUEST, List.of());

        assertEquals("GET / HTTP/1.1\r\nHost: A***Z\r\n\r\n", result.text());
    }

    private static void assertRange(int[] actual, int start, int end) {
        assertEquals(start, actual[0]);
        assertEquals(end, actual[1]);
    }

    private static void assertInvalidRange(String value) {
        try {
            MessageTransformer.parseRanges(value);
            fail("Expected invalid range: " + value);
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    public void testOmitLeavesAMarkerWhereTextOrWholeLinesWereCut() {
        Profile profile = Profile.defaults();
        profile.omitTerms.add("; csrftoken=abc");
        profile.omitTerms.add("X-Trace-Id: 1");
        profile.omitTerms.add("debug=1");
        profile.omitTerms.add("");
        String message = "GET /debug=1 HTTP/1.1\r\nCookie: s=1; csrftoken=abc\r\nX-Trace-Id: 1\r\n\r\nok\r\ndebug=1\r\nend";

        MessageTransformer.Result result = MessageTransformer.transform(message, profile, Side.REQUEST, List.of());

        assertEquals("GET /[...] HTTP/1.1\r\nCookie: s=1[...]\r\n... [1 line omitted] ...\r\n\r\nok\r\n"
                + "... [1 line omitted] ...\r\nend", result.text());
        assertEquals(4, result.omittedTerms());
    }

    public void testRemoveCutsWithoutAMarkerAndDropsLinesLeftEmpty() {
        Profile profile = Profile.defaults();
        profile.removeTerms.add("X-Trace-Id: 1");
        profile.removeTerms.add("\"debug\":true,");
        profile.removeTerms.add("}");
        profile.removeTerms.add("  ");
        profile.removeRequestTerms.add("; csrftoken=abc");
        profile.omitTerms.add("s=1");
        String text = "GET / HTTP/1.1\r\nX-Trace-Id: 1\r\nCookie: s=1; csrftoken=abc\r\n\r\n{\"debug\":true,\"a\":  {}}";

        MessageTransformer.Result request = MessageTransformer.transform(text, profile, Side.REQUEST, List.of());

        assertEquals("GET / HTTP/1.1\r\nCookie: [...]\r\n\r\n{\"a\":  {}}", request.text());
        assertEquals(3, request.removedTerms());
        assertEquals(1, request.omittedTerms());
        assertEquals("GET / HTTP/1.1\r\nCookie: [...]; csrftoken=abc\r\n\r\n{\"a\":  {}}",
                MessageTransformer.transform(text, profile, Side.RESPONSE, List.of()).text());
        assertFalse(profile.toJson().toString().contains("csrftoken"));
    }

    public void testOmitInJsonBodyCollapsesWholeLinesAndMarksInlineCuts() {
        Profile profile = Profile.defaults();
        profile.omitTerms.add("  \"token\": \"abc\",");
        profile.omitTerms.add("  \"debug\": true,");
        profile.omitTerms.add("\"secret\":\"s\",");
        profile.maskTerms.add("...");
        String message = "HTTP/1.1 200 OK\n\n{\n  \"id\": 1,\n  \"token\": \"abc\",\n  \"debug\": true,\n  \"ok\": 1\n}\n"
                + "{\"a\":1,\"secret\":\"s\",\"b\":2}";

        MessageTransformer.Result result = MessageTransformer.transform(message, profile, Side.RESPONSE, List.of());

        // The mask term "..." must not hit the "[...]" marker.
        assertEquals("HTTP/1.1 200 OK\n\n{\n  \"id\": 1,\n... [2 lines omitted] ...\n  \"ok\": 1\n}\n"
                + "{\"a\":1,[...]\"b\":2}", result.text());
        assertEquals(3, result.omittedTerms());
    }

    public void testMaskTermsReplaceEveryLiteralOccurrenceLongestFirst() {
        Profile profile = Profile.defaults();
        profile.maskText = "***";
        profile.maskTerms.add("abc");
        profile.maskTerms.add("abc123");
        String message = "GET /?t=abc123 HTTP/1.1\nX: abc abc\n\nabc123.*";

        MessageTransformer.Result result = MessageTransformer.transform(message, profile, Side.RESPONSE, List.of());

        assertEquals("GET /?t=*** HTTP/1.1\nX: *** ***\n\n***.*", result.text());
        assertEquals(4, result.maskedTerms());
    }

    public void testMaskTermsApplyToTarget() {
        Profile profile = Profile.defaults();
        profile.maskTerms.add("internal.corp");
        assertEquals("https://[REDACTED]:8443", MessageTransformer.transformTarget("https://internal.corp:8443", profile));
    }

    public void testOneSidedTermsLeaveTheOtherSideAlone() {
        Profile profile = Profile.defaults();
        profile.omitRequestTerms.add("token-in-request");
        profile.maskResponseTerms.add("token-in-response");
        profile.maskRequestTerms.add("internal.corp");
        String message = "first\nA: token-in-request|\nB: token-in-response|";

        String request = MessageTransformer.transform(message, profile, Side.REQUEST, List.of()).text();
        String response = MessageTransformer.transform(message, profile, Side.RESPONSE, List.of()).text();

        assertEquals("first\nA: [...]|\nB: token-in-response|", request);
        assertEquals("first\nA: token-in-request|\nB: [REDACTED]|", response);
        assertEquals("https://[REDACTED]", MessageTransformer.transformTarget("https://internal.corp", profile));
        assertEquals(1, MessageTransformer.stillShown(profile.omitRequestTerms, profile.maskRequestTerms, response));
        assertEquals(0, MessageTransformer.stillShown(List.of("first"), List.of(), response));
    }

    public void testFreeTextTermsAreNeverPersisted() {
        Profile profile = Profile.defaults();
        profile.omitRequestTerms.add("one-sided-secret");
        profile.omitResponseTerms.add("one-sided-secret");
        profile.maskRequestTerms.add("one-sided-secret");
        profile.maskResponseTerms.add("one-sided-secret");
        profile.maskTerms.add("secret-token");
        profile.omitTerms.add("X-Trace");
        String json = profile.toJson().toString();
        assertFalse(json.contains("secret-token"));
        assertFalse(json.contains("X-Trace"));
        assertFalse(json.contains("one-sided-secret"));
        assertTrue(Profile.fromJson(json).maskTerms.isEmpty());
    }
}
