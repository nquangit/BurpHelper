package com.burphelper.feature.request;

import burp.api.montoya.MontoyaApi;
import burp.api.montoya.http.message.HttpRequestResponse;
import burp.api.montoya.http.message.requests.HttpRequest;
import burp.api.montoya.ui.contextmenu.ContextMenuEvent;
import burp.api.montoya.ui.contextmenu.MessageEditorHttpRequestResponse;
import burp.api.montoya.ui.hotkey.HotKeyEvent;
import com.burphelper.config.ExtensionConfig;
import java.awt.Toolkit;
import java.util.List;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.Optional;
import org.json.JSONObject;

public class AuthenticationCopyPasteActionMenuHandler {

    MontoyaApi api;

    public AuthenticationCopyPasteActionMenuHandler(MontoyaApi api) {
        this.api = api;
    }

    /** Authorization, Cookie and the custom headers from the settings, without case-insensitive duplicates. */
    static List<String> authHeaderNames(String customHeader) {
        List<String> names = new ArrayList<>();
        List<String> all = new ArrayList<>();
        if (customHeader != null) {
            all.addAll(List.of(customHeader.split(",")));
        }
        all.add("Authorization");
        all.add("Cookie");
        for (String h : all) {
            String trimmed = h.trim();
            if (!trimmed.isEmpty() && names.stream().noneMatch(trimmed::equalsIgnoreCase)) {
                names.add(trimmed);
            }
        }
        return names;
    }

    /** What a paste applies: allowed headers as {name, value}, and the body value (last line without ": "), or null. */
    record Pasted(List<String[]> headers, String bodyValue) {
    }

    static Pasted parseClipboard(String text, List<String> allowedHeaders) {
        List<String[]> headers = new ArrayList<>();
        String bodyValue = null;
        for (String line : text.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            String[] header = line.split(": ", 2);
            if (header.length < 2) {
                bodyValue = line;
            } else if (allowedHeaders.stream().anyMatch(header[0].trim()::equalsIgnoreCase)) {
                headers.add(new String[]{header[0].trim(), header[1]});
            }
        }
        return new Pasted(headers, bodyValue);
    }

    public void handleCopyAuthentication(HttpRequestResponse requestResponse) {
        ExtensionConfig config = new ExtensionConfig(api);
        String data = "";
        if (config.isHeaderAuthenticationEnabled()) {
            for (String header : authHeaderNames(config.getCustomHeaderAuthentication())) {
                if (requestResponse.request().hasHeader(header)) {
                    data += requestResponse.request().header(header).toString() + "\n";
                }
            }
        }

        String bodyField = config.getBodyField();
        if (config.isBodyAuthenticationEnabled() && "json".equalsIgnoreCase(config.getBodyType()) && !bodyField.isBlank()) {
            try {
                Object value = new JSONObject(requestResponse.request().bodyToString());
                for (String key : bodyField.split("\\.")) {
                    if (value instanceof JSONObject) {
                        value = ((JSONObject) value).opt(key);
                        if (value == null) {
                            api.logging().logToError("bodyField cannot find key: " + key);
                            break;
                        }
                    } else {
                        api.logging().logToError("bodyField isn't json at key: " + key);
                        value = null;
                        break;
                    }
                }
                if (value != null) {
                    data += value.toString();
                }
            } catch (Exception ex) {
                api.logging().logToError(ex.toString());
            }
        }

        if (data.isEmpty()) {
            // Keep the clipboard as it was rather than wiping it.
            api.logging().logToError("Copy Authentication: nothing to copy from this request");
            return;
        }
        Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
        clipboard.setContents(new StringSelection(data), null);
    }

    public void handleGlobalCopyAuthentication(HotKeyEvent event) {
        HttpRequestResponse requestResponse = event.messageEditorRequestResponse().isPresent()
                ? event.messageEditorRequestResponse().get().requestResponse()
                : null;
        if (requestResponse == null) {
            api.logging().logToError("Null request");
            return;
        }
        this.handleCopyAuthentication(requestResponse);
    }

    private void handlePaste(Optional<MessageEditorHttpRequestResponse> maybeEditor) {
        if (maybeEditor.isEmpty()) {
            api.logging().logToError("Paste Authentication: no message editor");
            return;
        }
        MessageEditorHttpRequestResponse editor = maybeEditor.get();
        Transferable clipboard = Toolkit.getDefaultToolkit().getSystemClipboard().getContents(null);
        String content = null;
        if (clipboard != null && clipboard.isDataFlavorSupported(DataFlavor.stringFlavor)) {
            try {
                content = (String) clipboard.getTransferData(DataFlavor.stringFlavor);
            } catch (Exception ex) {
                api.logging().logToError(ex.toString());
                return;
            }
        }
        if (content == null) {
            api.logging().logToError("cannot read clipboard");
            return;
        }

        ExtensionConfig config = new ExtensionConfig(api);
        List<String> allowed = config.isHeaderAuthenticationEnabled()
                ? authHeaderNames(config.getCustomHeaderAuthentication())
                : List.of();
        Pasted pasted = parseClipboard(content, allowed);

        HttpRequest request = editor.requestResponse().request();
        boolean changed = false;
        for (String[] header : pasted.headers()) {
            request = request.hasHeader(header[0])
                    ? request.withUpdatedHeader(header[0], header[1])
                    : request.withAddedHeader(header[0], header[1]);
            changed = true;
        }

        String bodyField = config.getBodyField();
        if (pasted.bodyValue() != null && config.isBodyAuthenticationEnabled()
                && "json".equalsIgnoreCase(config.getBodyType()) && !bodyField.isBlank()) {
            try {
                String[] keys = bodyField.split("\\.");
                JSONObject jo = new JSONObject(request.bodyToString());
                Object parent = jo;
                for (int idx = 0; idx < keys.length - 1 && parent != null; idx++) {
                    parent = parent instanceof JSONObject ? ((JSONObject) parent).opt(keys[idx]) : null;
                }
                if (parent instanceof JSONObject) {
                    ((JSONObject) parent).put(keys[keys.length - 1], pasted.bodyValue());
                    request = request.withBody(jo.toString());
                    changed = true;
                } else {
                    api.logging().logToError("Paste Authentication: body has no JSON object at " + bodyField);
                }
            } catch (Exception ex) {
                api.logging().logToError("Error updating JSON body: " + ex.toString());
            }
        }

        if (!changed) {
            api.logging().logToError("Paste Authentication: clipboard holds no configured header or body value");
            return;
        }
        editor.setRequest(request);
    }

    public void handlePasteAuthentication(ContextMenuEvent event) {
        this.handlePaste(event.messageEditorRequestResponse());
    }

    public void handleGlobalPasteAuthentication(HotKeyEvent event) {
        this.handlePaste(event.messageEditorRequestResponse());
    }

}
