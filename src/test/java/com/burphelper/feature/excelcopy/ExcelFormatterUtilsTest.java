package com.burphelper.feature.excelcopy;

import java.nio.charset.StandardCharsets;
import java.util.List;
import junit.framework.TestCase;

public class ExcelFormatterUtilsTest extends TestCase {
    private static List<List<String>> row(String... cells) {
        return List.of(List.of(cells));
    }

    public void testTextKeepsContentAndOnlyDoublesQuotes() {
        assertEquals("\"GET\"\t\"it's\t\"\"a\"\" & <b>\nx\"",
                ExcelFormatterUtils.toText(row("GET", "it's\t\"a\" & <b>\r\nx")));
        assertEquals("\"a\"\n\"b\"", ExcelFormatterUtils.toText(List.of(List.of("a"), List.of("b"))));
    }

    public void testTextNeverStartsWithAFormula() {
        for (String cell : List.of("=1+1", "+1", "-1", "--boundary", "@SUM(1)", "\r\n=1")) {
            assertEquals("\" " + cell.strip() + "\"", ExcelFormatterUtils.toText(row(cell)));
        }
    }

    public void testXmlEscapesMarkupAndKeepsWhitespace() {
        assertTrue(ExcelFormatterUtils.toXml(row("<a href='x'>&#39;\tb\r\n\u0000\uFFFF")).contains(
                "<Data ss:Type=\"String\">&lt;a href='x'&gt;&amp;#39;&#9;b&#10;</Data>"));
    }

    public void testXmlIsOfferedOnlyWhenExcelWouldMangleTheText() {
        assertFalse(ExcelFormatterUtils.textIsMangled(row("GET", "/api", "{\"a\": 1}", "")));
        for (String cell : List.of("x <html>", "--boundary", "=1+1", "00123", "true", "\n-1")) {
            assertTrue(cell, ExcelFormatterUtils.textIsMangled(row("GET", cell)));
        }
    }

    public void testCellStaysWithinExcelLimit() {
        assertEquals(29000, ExcelFormatterUtils.cell("'\t".repeat(20000)).length());
    }

    public void testNonAsciiTextIsNotBinary() {
        assertFalse(ExcelFormatterUtils.isBinaryContent("\u1780\u17B6\u179A".repeat(50)));
        assertFalse(ExcelFormatterUtils.isBinaryContent(""));
        byte[] bytes = new byte[4096];
        new java.util.Random(1).nextBytes(bytes);
        assertTrue(ExcelFormatterUtils.isBinaryContent(new String(bytes, StandardCharsets.UTF_8)));
    }

    public void testBoundary() {
        assertEquals("a+(b", ExcelFormatterUtils.extractBoundary("multipart/form-data; Boundary=\"a+(b\"; charset=utf-8"));
        assertEquals("ab", ExcelFormatterUtils.extractBoundary("multipart/form-data; boundary=ab; charset=utf-8"));
        String body = "--a+(b\r\nX: 1\r\n\r\nhi\r\n--a+(b--\r\n";
        assertEquals("--a+(b\r\nX: 1\r\n\r\nhi\r\n--a+(b--", ExcelFormatterUtils.sanitizeMultipartBody(body, "a+(b"));
    }

    public void testJsonIsIndentedWithoutChangingValues() {
        assertEquals("{\n  \"z\": 1.0,\n  \"a\": [\n    \"</b>, {\\\"\",\n    {},\n    []\n  ]\n}",
                ExcelFormatterUtils.prettyPrintJson("{\"z\":1.0,\"a\":[\"</b>, {\\\"\",{ },[]]}"));
        assertEquals("[\n  1\n]", ExcelFormatterUtils.prettyPrintJson("[1]"));
        for (String other : List.of("{a:1} trailing", "a=1&b=2", "{\"a\":1} x", "")) {
            assertEquals(other, ExcelFormatterUtils.prettyPrintJson(other));
        }
    }
}
