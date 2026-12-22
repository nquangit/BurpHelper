package com.burphelper.feature.screenshot;

import burp.api.montoya.core.ToolType;
import burp.api.montoya.http.message.HttpRequestResponse;
import burp.api.montoya.http.message.responses.HttpResponse;
import burp.api.montoya.ui.Selection;
import burp.api.montoya.ui.editor.extension.EditorCreationContext;
import burp.api.montoya.ui.editor.extension.ExtensionProvidedHttpResponseEditor;
import burp.api.montoya.ui.editor.extension.HttpResponseEditorProvider;

import javax.swing.JPanel;
import java.awt.Component;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Knows which message each open response pane shows. Burp gives extensions no message for a menu
 * opened on the Render tab, but it does ask every editor provider about each message it displays;
 * the editor here never adds a tab, it only remembers that message.
 */
final class ShownMessages implements HttpResponseEditorProvider {
    /** Weak: Burp holds the editor as long as its pane exists. */
    private final Set<Tracker> trackers = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    @Override
    public ExtensionProvidedHttpResponseEditor provideHttpResponseEditor(EditorCreationContext context) {
        Tracker tracker = new Tracker();
        // Not the extension's own editors: Studio shows edited copies there.
        if (!context.toolSource().isFromTool(ToolType.EXTENSIONS)) {
            trackers.add(tracker);
        }
        return tracker;
    }

    /** The shown messages whose request is the one in this request editor's text. */
    List<HttpRequestResponse> withRequestText(String shownText) {
        String wanted = comparable(shownText);
        List<HttpRequestResponse> found = new ArrayList<>();
        if (wanted.isEmpty()) {
            return found;
        }
        synchronized (trackers) {
            for (Tracker t : trackers) {
                HttpRequestResponse rr = t.current;
                if (rr != null && rr.request() != null && comparable(rr.request().toString()).equals(wanted)) {
                    found.add(rr);
                }
            }
        }
        return found;
    }

    /** Pretty view only moves whitespace, and non-ASCII depends on the charset: compare without both. */
    static String comparable(String text) {
        return text.replaceAll("[^\\x21-\\x7e]+", "");
    }

    private static final class Tracker implements ExtensionProvidedHttpResponseEditor {
        private final JPanel panel = new JPanel();
        private volatile HttpRequestResponse current;

        @Override
        public boolean isEnabledFor(HttpRequestResponse requestResponse) {
            current = requestResponse;
            return false;
        }

        @Override
        public void setRequestResponse(HttpRequestResponse requestResponse) {
            current = requestResponse;
        }

        @Override
        public HttpResponse getResponse() {
            HttpRequestResponse rr = current;
            return rr == null ? null : rr.response();
        }

        @Override
        public String caption() {
            return "BurpHelper";
        }

        @Override
        public Component uiComponent() {
            return panel;
        }

        @Override
        public Selection selectedData() {
            return null;
        }

        @Override
        public boolean isModified() {
            return false;
        }
    }
}
