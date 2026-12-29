package com.burphelper.feature.excelcopy;

import burp.api.montoya.http.HttpService;
import burp.api.montoya.http.message.Cookie;
import burp.api.montoya.http.message.HttpHeader;
import burp.api.montoya.http.message.HttpRequestResponse;
import burp.api.montoya.http.message.params.HttpParameterType;
import burp.api.montoya.http.message.params.ParsedHttpParameter;
import burp.api.montoya.http.message.requests.HttpRequest;
import burp.api.montoya.http.message.responses.HttpResponse;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONParserConfiguration;

import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.SystemFlavorMap;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class ExcelFormatterUtils {
    private static final int MAX_EXCEL_CELL_LENGTH = 29000;
    private static final String REDACTED_TEXT = "REDACTED";
    private static final String BINARY_DATA_TEXT = "[BINARY DATA]";
    private static final double BINARY_THRESHOLD = 0.1;
    private static final DataFlavor XML_SPREADSHEET = xmlSpreadsheetFlavor();

    private ExcelFormatterUtils() {
    }

    /** One row of cells per message. */
    public static List<List<String>> rows(List<HttpRequestResponse> requestResponses, boolean includeBody) {
        return requestResponses.stream().map(message -> formatRequestResponse(message, includeBody)).toList();
    }

    public static void copyToClipboard(List<List<String>> rows) {
        String text = toText(rows);
        Transferable contents = textIsMangled(rows) ? new SpreadsheetSelection(text, toXml(rows)) : new StringSelection(text);
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(contents, null);
    }

    /**
     * Excel renders pasted text that holds HTML tags as a web page, and reads =, +, -, @ and digits at the start of a
     * cell as a formula or number (true/false as a boolean). The XML format avoids both but resets the look of the target cells, so it is only
     * offered for such rows.
     */
    static boolean textIsMangled(List<List<String>> rows) {
        return rows.stream().flatMap(List::stream).map(ExcelFormatterUtils::cell)
                .anyMatch(cell -> cell.contains("<") || cell.matches("(?is)[=+\\-@.\\d].*|true|false"));
    }

    /** Tab-separated text, for every program that does not take the XML format. */
    static String toText(List<List<String>> rows) {
        return rows.stream()
                .map(row -> row.stream().map(ExcelFormatterUtils::textCell).collect(Collectors.joining("\t")))
                .collect(Collectors.joining("\n"));
    }

    private static String textCell(String data) {
        String cell = cell(data);
        // The space keeps a captured body from running as a formula.
        String guard = cell.matches("(?s)[=+\\-@].*") ? " " : "";
        return "\"" + guard + cell.replace("\"", "\"\"") + "\"";
    }

    /** Excel's "XML Spreadsheet" clipboard format: every cell is typed as text, so nothing is interpreted. */
    static String toXml(List<List<String>> rows) {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\"?>"
                + "<Workbook xmlns=\"urn:schemas-microsoft-com:office:spreadsheet\""
                + " xmlns:ss=\"urn:schemas-microsoft-com:office:spreadsheet\">"
                + "<Worksheet ss:Name=\"PCopy\"><Table>");
        for (List<String> row : rows) {
            xml.append("<Row>");
            for (String data : row) {
                xml.append("<Cell><Data ss:Type=\"String\">")
                        .append(cell(data).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                                .replace("\n", "&#10;").replace("\t", "&#9;"))
                        .append("</Data></Cell>");
            }
            xml.append("</Row>");
        }
        return xml.append("</Table></Worksheet></Workbook>").toString();
    }

    /** The text as it must show in the cell: within Excel's size limit, LF line ends, no control characters. */
    static String cell(String data) {
        data = data.stripLeading();
        if (data.length() > MAX_EXCEL_CELL_LENGTH) {
            data = data.substring(0, MAX_EXCEL_CELL_LENGTH);
        }
        return data.replace("\r\n", "\n").replace('\r', '\n')
                .replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F\\uFFFE\\uFFFF]", "");
    }

    private static DataFlavor xmlSpreadsheetFlavor() {
        DataFlavor flavor = new DataFlavor("application/x-xml-spreadsheet;class=java.io.InputStream", "XML Spreadsheet");
        ((SystemFlavorMap) SystemFlavorMap.getDefaultFlavorMap()).addUnencodedNativeForFlavor(flavor, "XML Spreadsheet");
        return flavor;
    }

    private record SpreadsheetSelection(String text, String xml) implements Transferable {
        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[]{XML_SPREADSHEET, DataFlavor.stringFlavor};
        }

        @Override
        public boolean isDataFlavorSupported(DataFlavor flavor) {
            return XML_SPREADSHEET.equals(flavor) || DataFlavor.stringFlavor.equals(flavor);
        }

        @Override
        public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException, IOException {
            if (XML_SPREADSHEET.equals(flavor)) {
                return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
            }
            if (DataFlavor.stringFlavor.equals(flavor)) {
                return text;
            }
            throw new UnsupportedFlavorException(flavor);
        }
    }

    /** Many control characters or bytes that are not UTF-8 (decoded as U+FFFD); text in any language is not binary. */
    static boolean isBinaryContent(String data) {
        String sample = data.substring(0, Math.min(data.length(), 8192));
        long nonText = sample.chars()
                .filter(c -> c == 0xFFFD || c == 127 || (c < 32 && c != '\t' && c != '\n' && c != '\r'))
                .count();
        return nonText > sample.length() * BINARY_THRESHOLD;
    }

    static String sanitizeMultipartBody(String bodyString, String boundary) {
        if (bodyString == null || boundary == null || boundary.isEmpty()) {
            return bodyString;
        }

        String delimiter = "--" + boundary;
        String[] parts = bodyString.split(Pattern.quote(delimiter));
        StringBuilder result = new StringBuilder();

        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];

            if (part.equals("--") || part.equals("--\r\n") || part.equals("--\n")) {
                result.append(delimiter).append("--");
                continue;
            }

            if (part.trim().isEmpty() && i == 0) {
                continue;
            }

            if (i > 0) {
                result.append(delimiter);
            }

            int headerEndIndex = part.indexOf("\r\n\r\n");
            String separator = "\r\n\r\n";
            if (headerEndIndex == -1) {
                headerEndIndex = part.indexOf("\n\n");
                separator = "\n\n";
            }

            if (headerEndIndex != -1) {
                String partHeaders = part.substring(0, headerEndIndex);
                String partContent = part.substring(headerEndIndex + separator.length());

                result.append(partHeaders);
                result.append(separator);

                if (isBinaryContent(partContent)) {
                    result.append(BINARY_DATA_TEXT);
                    result.append("\n");
                } else {
                    result.append(partContent);
                }
            } else {
                result.append(part);
            }
        }

        return result.toString();
    }

    static String extractBoundary(String contentType) {
        if (contentType == null) {
            return null;
        }

        String boundaryPrefix = "boundary=";
        int boundaryIndex = contentType.toLowerCase().indexOf(boundaryPrefix);
        if (boundaryIndex == -1) {
            return null;
        }

        String boundary = contentType.substring(boundaryIndex + boundaryPrefix.length());
        int end = boundary.startsWith("\"") ? boundary.indexOf('"', 1) : boundary.indexOf(';');
        if (end != -1) {
            boundary = boundary.substring(0, end);
        }
        if (boundary.startsWith("\"")) {
            boundary = boundary.substring(1);
        }

        return boundary.trim();
    }

    private static String processBodyContent(byte[] bodyBytes, String contentType) {
        if (bodyBytes == null || bodyBytes.length == 0) {
            return "";
        }

        String bodyString = new String(bodyBytes, StandardCharsets.UTF_8);

        if (contentType != null && contentType.toLowerCase().contains("multipart/")) {
            String boundary = extractBoundary(contentType);
            if (boundary != null) {
                return sanitizeMultipartBody(bodyString, boundary);
            }
        }

        if (isBinaryContent(bodyString)) {
            return BINARY_DATA_TEXT;
        }

        return prettyPrintJson(bodyString);
    }

    /** Indents valid JSON by changing whitespace only: org.json would reorder keys and rewrite numbers and escapes. */
    static String prettyPrintJson(String json) {
        String trimmed = json.trim();
        try {
            JSONParserConfiguration strict = new JSONParserConfiguration().withStrictMode(true);
            if (trimmed.startsWith("{")) {
                new JSONObject(trimmed, strict);
            } else if (trimmed.startsWith("[")) {
                new JSONArray(trimmed, strict);
            } else {
                return json;
            }
        } catch (JSONException e) {
            return json;
        }

        StringBuilder out = new StringBuilder();
        int depth = 0;
        boolean inString = false;
        boolean opened = false;
        // The cell is cut at that length anyway.
        for (int i = 0; i < trimmed.length() && out.length() < MAX_EXCEL_CELL_LENGTH; i++) {
            char c = trimmed.charAt(i);
            if (inString) {
                out.append(c);
                if (c == '\\') {
                    out.append(trimmed.charAt(++i));
                } else if (c == '"') {
                    inString = false;
                }
            } else if (Character.isWhitespace(c)) {
                continue;
            } else if (c == '}' || c == ']') {
                depth--;
                if (!opened) {
                    newLine(out, depth);
                }
                opened = false;
                out.append(c);
            } else {
                if (opened) {
                    newLine(out, depth);
                }
                opened = c == '{' || c == '[';
                out.append(c);
                if (opened) {
                    depth++;
                } else if (c == ',') {
                    newLine(out, depth);
                } else if (c == ':') {
                    out.append(' ');
                }
                inString = c == '"';
            }
        }
        return out.toString();
    }

    private static void newLine(StringBuilder out, int depth) {
        out.append('\n').append("  ".repeat(depth));
    }

    private static List<String> formatRequestResponse(HttpRequestResponse requestResponse, boolean includeBody) {
        HttpRequest request = requestResponse.request();
        HttpResponse response = requestResponse.response();
        HttpService service = requestResponse.httpService();
        return List.of(
                request.method(),
                service == null ? "" : service.host() + ":" + service.port(),
                request.path().split("\\?", 2)[0],
                formatRequestSection(requestResponse, request.method(), request.path(), includeBody),
                response == null ? "" : formatResponseSection(requestResponse, includeBody),
                includeBody ? processBodyContent(request.body().getBytes(), request.headerValue("Content-Type")) : REDACTED_TEXT,
                response == null ? "" : includeBody
                        ? processBodyContent(response.body().getBytes(), response.headerValue("Content-Type")) : REDACTED_TEXT,
                buildRawSummary(requestResponse));
    }

    private static String formatRequestSection(HttpRequestResponse requestResponse, String method, String path, boolean includeBody) {
        List<HttpHeader> headers = requestResponse.request().headers();
        String headersString = headers.stream()
                .map(HttpHeader::toString)
                .collect(Collectors.joining("\n"));

        String firstLine = method + " " + path + " " + requestResponse.request().httpVersion() + "\n";

        if (includeBody) {
            byte[] bodyBytes = requestResponse.request().body().getBytes();
            String contentType = requestResponse.request().headerValue("Content-Type");
            String prettyBody = "\n" + processBodyContent(bodyBytes, contentType);
            return firstLine + headersString + "\n" + prettyBody;
        }

        return firstLine + headersString + "\n\n" + REDACTED_TEXT;
    }

    private static String formatResponseSection(HttpRequestResponse requestResponse, boolean includeBody) {
        List<HttpHeader> headers = requestResponse.response().headers();
        String headersString = headers.stream()
                .map(HttpHeader::toString)
                .collect(Collectors.joining("\n"));

        String firstLine = requestResponse.response().toString().split("\n", 2)[0];

        if (includeBody) {
            byte[] bodyBytes = requestResponse.response().body().getBytes();
            String contentType = requestResponse.response().headerValue("Content-Type");
            String prettyBody = "\n" + processBodyContent(bodyBytes, contentType);
            return firstLine + "\n" + headersString + "\n" + prettyBody;
        }

        return firstLine + "\n" + headersString + "\n\n" + REDACTED_TEXT;
    }

    private static String buildRawSummary(HttpRequestResponse requestResponse) {
        StringBuilder summary = new StringBuilder();
        HttpResponse response = requestResponse.response();

        summary.append("______ REQUEST ______\n");

        summary.append("GET Params\n");
        appendParameterNames(summary, requestResponse.request().parameters(HttpParameterType.URL));

        summary.append("POST Params\n");
        appendParameterNames(summary, requestResponse.request().parameters(HttpParameterType.BODY));

        summary.append("HEADERS\n");
        appendHeaderNames(summary, requestResponse.request().headers());

        summary.append("Cookie\n");
        appendParameterNames(summary, requestResponse.request().parameters(HttpParameterType.COOKIE));

        summary.append("\n______ RESPONSE ______\n");

        summary.append("HEADERS\n");
        appendHeaderNames(summary, response == null ? List.of() : response.headers());

        summary.append("COOKIES\n");
        appendCookieNames(summary, response == null ? List.of() : response.cookies());

        summary.append("\n______ RAW ______\n");

        return summary.toString();
    }

    private static void appendParameterNames(StringBuilder summary, List<ParsedHttpParameter> params) {
        for (int i = 0; i < params.size(); i++) {
            summary.append(i + 1).append(".").append(params.get(i).name()).append(" | ");
        }
        if (!params.isEmpty()) {
            summary.setLength(summary.length() - 3);
        }
        summary.append("\n");
    }

    private static void appendHeaderNames(StringBuilder summary, List<HttpHeader> headers) {
        for (int i = 0; i < headers.size(); i++) {
            summary.append(i + 1).append(".").append(headers.get(i).name()).append(" | ");
        }
        if (!headers.isEmpty()) {
            summary.setLength(summary.length() - 3);
        }
        summary.append("\n");
    }

    private static void appendCookieNames(StringBuilder summary, List<Cookie> cookies) {
        for (int i = 0; i < cookies.size(); i++) {
            summary.append(i + 1).append(".").append(cookies.get(i).name()).append(" | ");
        }
        if (!cookies.isEmpty()) {
            summary.setLength(summary.length() - 3);
        }
        summary.append("\n");
    }
}
