package com.burphelper.feature.excelcopy;

import burp.api.montoya.MontoyaApi;
import burp.api.montoya.http.message.HttpRequestResponse;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

public class ExcelCopyMenuActionHandler {

    private final MontoyaApi api;

    public ExcelCopyMenuActionHandler(MontoyaApi api) {
        this.api = api;
    }

    public void handleCopyToExcel(HttpRequestResponse requestResponse) {
        if (requestResponse == null) {
            api.logging().logToOutput("PCopy: RequestResponse is null.");
            return;
        }
        handleCopyToExcel(List.of(requestResponse));
    }

    public void handleCopyToExcelNoBody(HttpRequestResponse requestResponse) {
        if (requestResponse == null) {
            api.logging().logToOutput("PCopy: RequestResponse is null.");
            return;
        }
        handleCopyToExcelNoBody(List.of(requestResponse));
    }

    public void handleCopyToExcel(List<HttpRequestResponse> requestResponses) {
        copy(requestResponses, true);
    }

    public void handleCopyToExcelNoBody(List<HttpRequestResponse> requestResponses) {
        copy(requestResponses, false);
    }

    private void copy(List<HttpRequestResponse> requestResponses, boolean includeBody) {
        if (requestResponses == null || requestResponses.isEmpty()) {
            api.logging().logToOutput("PCopy: No RequestResponse selected.");
            return;
        }
        if (requestResponses.size() == 1) {
            write(requestResponses, includeBody);
            return;
        }
        // Later: a modal dialog must not hold up Burp's hotkey or menu event.
        SwingUtilities.invokeLater(() -> {
            List<HttpRequestResponse> ordered = askOrder(requestResponses);
            if (ordered != null) {
                write(ordered, includeBody);
            }
        });
    }

    private void write(List<HttpRequestResponse> requestResponses, boolean includeBody) {
        ExcelFormatterUtils.copyToClipboard(ExcelFormatterUtils.rows(requestResponses, includeBody));
        api.logging().logToOutput("PCopy: Copied " + requestResponses.size() + " row(s) to clipboard"
                + (includeBody ? "." : " (no body)."));
    }

    /** The rows in the order the user picks, or null when cancelled. Burp gives no row ID here, only the time sent. */
    private List<HttpRequestResponse> askOrder(List<HttpRequestResponse> requestResponses) {
        Function<HttpRequestResponse, Optional<ZonedDateTime>> timeSent =
                message -> message.timingData().map(timing -> timing.timeRequestSent());
        boolean timed = requestResponses.stream().allMatch(message -> timeSent.apply(message).isPresent());
        String[] options = timed
                ? new String[]{"As listed by Burp", "Oldest first", "Newest first", "Cancel"}
                : new String[]{"As listed by Burp", "Cancel"};
        String message = "Copy " + requestResponses.size() + " requests in which order?"
                + (timed ? "" : "\nSorting by time is not possible: Burp has no send time for some of them.");
        int choice = JOptionPane.showOptionDialog(api.userInterface().swingUtils().suiteFrame(), message, "PCopy",
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
        if (choice < 0 || choice == options.length - 1) {
            return null;
        }
        return choice == 0 ? requestResponses
                : byTime(requestResponses, item -> timeSent.apply(item).orElseThrow(), choice == 2);
    }

    /** Messages sent at the same time keep their order. */
    static <T> List<T> byTime(List<T> items, Function<T, ZonedDateTime> time, boolean newestFirst) {
        Comparator<T> oldestFirst = Comparator.comparing(item -> time.apply(item).toInstant());
        return items.stream().sorted(newestFirst ? oldestFirst.reversed() : oldestFirst).toList();
    }
}
