package com.burphelper.feature.screenshot;

import burp.api.montoya.MontoyaApi;
import burp.api.montoya.http.message.HttpRequestResponse;
import burp.api.montoya.ui.editor.EditorOptions;
import burp.api.montoya.ui.editor.HttpRequestEditor;
import burp.api.montoya.ui.editor.HttpResponseEditor;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Captures a request/response from fresh read-only Burp editors laid out in a hidden, screen-wide
 * window, so the image does not depend on how wide or tall the panes happen to be on screen.
 */
public final class RebuiltCapture {
    /** Height limit for the hidden window, so a huge message cannot freeze Burp. */
    private static final int MAX_HEIGHT = 12_000;
    private static final int MIN_HEIGHT = 200;
    private static final int SETTLE_MS = 150;

    private final MontoyaApi api;
    private final ScreenshotUtils screenshots;

    public RebuiltCapture(MontoyaApi api, ScreenshotUtils screenshots) {
        this.api = api;
        this.screenshots = screenshots;
    }

    /**
     * @param textOnly true: the same image as for false, cut down to each side's text area (line
     *                 numbers and text, no tabs or search bar), side by side (Full, Studio);
     *                 false: the editors with their tabs and search bar, as Burp shows them (Component).
     */
    public void capture(HttpRequestResponse rr, boolean textOnly, Consumer<BufferedImage> done) {
        HttpRequestEditor reqEditor = api.userInterface().createHttpRequestEditor(EditorOptions.READ_ONLY);
        reqEditor.setRequest(rr.request());
        List<Component> editors = new ArrayList<>();
        editors.add(reqEditor.uiComponent());
        if (rr.response() != null) {
            HttpResponseEditor resEditor = api.userInterface().createHttpResponseEditor(EditorOptions.READ_ONLY);
            resEditor.setResponse(rr.response());
            editors.add(resEditor.uiComponent());
        }

        JSplitPane split = null;
        Component content = editors.get(0);
        if (editors.size() == 2) {
            split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, editors.get(0), editors.get(1));
            split.setResizeWeight(0.5);
            content = split;
        }
        JPanel root = new JPanel(new BorderLayout());
        root.add(content, BorderLayout.CENTER);

        Frame owner = api.userInterface().swingUtils().suiteFrame();
        JWindow window = new JWindow(owner);
        window.setContentPane(root);
        api.userInterface().applyThemeToComponent(root);
        Rectangle screen = ScreenshotUtils.usableScreen(owner);
        // Burp lays its editors out only once they are showing, so the window is shown: screen-sized,
        // but far off screen, fully transparent and never focused, so the user does not see it.
        window.setFocusableWindowState(false);
        window.setBounds(-30_000, -30_000, screen.width, screen.height);
        try {
            window.setOpacity(0f);
        } catch (UnsupportedOperationException | IllegalComponentStateException ignored) {
            // Off screen is enough where translucency is not supported.
        }
        window.setVisible(true);
        layout(window, split, screen.width);

        Component shot = content;
        JSplitPane splitPane = split;
        // Burp fills and lays out its editors on the event queue; capture once that work has run.
        Timer settle = new Timer(SETTLE_MS, e -> {
            try {
                BufferedImage image = captureEditors(window, splitPane, shot, editors, screen);
                done.accept(textOnly ? cropToText(image, shot, editors) : image);
            } catch (RuntimeException ex) {
                api.logging().logToError("Screenshot: capture from rebuilt editors failed: " + ex, ex);
                done.accept(null);
            } finally {
                window.dispose();
            }
        });
        settle.setRepeats(false);
        settle.start();
    }

    /** Cuts each editor's scroll pane (line numbers + text) out of the full editors image. */
    private BufferedImage cropToText(BufferedImage image, Component content, List<Component> editors) {
        BufferedImage combined = null;
        for (Component editor : editors) {
            Component area = textArea(editor);
            Component pane = SwingUtilities.getAncestorOfClass(JScrollPane.class, area);
            Component box = pane != null ? pane : area;
            Rectangle r = SwingUtilities.convertRectangle(box.getParent(), box.getBounds(), content)
                    .intersection(new Rectangle(image.getWidth(), image.getHeight()));
            if (r.isEmpty()) {
                return image;
            }
            BufferedImage side = image.getSubimage(r.x, r.y, r.width, r.height);
            combined = combined == null ? side : ScreenshotUtils.combineHorizontally(combined, side);
        }
        return combined;
    }

    /** Grows (or shrinks) the window so every editor shows all of its text, then paints the editors. */
    private BufferedImage captureEditors(JWindow window, JSplitPane split, Component content,
                                         List<Component> editors, Rectangle screen) {
        int extra = Integer.MIN_VALUE;
        for (Component editor : editors) {
            Component area = textArea(editor);
            JViewport viewport = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, area);
            if (viewport != null) {
                extra = Math.max(extra, area.getPreferredSize().height - viewport.getHeight());
            }
        }
        if (extra != Integer.MIN_VALUE) {
            int height = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, window.getHeight() + extra));
            window.setSize(screen.width, height);
            layout(window, split, screen.width);
        }

        BufferedImage image = ScreenshotUtils.paintToImage(content);
        // Paint each text area again without caret, selection and current-line shade, over its spot.
        Graphics2D g = image.createGraphics();
        try {
            for (Component editor : editors) {
                Component area = textArea(editor);
                JViewport viewport = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, area);
                BufferedImage clean = screenshots.captureComponent(area, false);
                if (clean == null || viewport == null) {
                    continue;
                }
                Rectangle visible = SwingUtilities.convertRectangle(viewport, new Rectangle(viewport.getSize()), content);
                Point at = SwingUtilities.convertPoint(area, 0, 0, content);
                Graphics2D clip = (Graphics2D) g.create();
                try {
                    clip.clip(visible);
                    clip.drawImage(clean, at.x, at.y, null);
                } finally {
                    clip.dispose();
                }
            }
        } finally {
            g.dispose();
        }
        return image;
    }

    private static void layout(JWindow window, JSplitPane split, int width) {
        window.validate();
        if (split != null) {
            split.setDividerLocation(width / 2);
            window.validate();
        }
    }

    private Component textArea(Component editor) {
        Component area = ComponentFinder.findByNameRecursively(editor, Constants.SYNTAX_TEXT_AREA);
        if (area == null) {
            // Burp internals may change between versions; the whole editor is the fallback.
            api.logging().logToError("Screenshot: '" + Constants.SYNTAX_TEXT_AREA + "' not found, capturing the whole editor.");
            return editor;
        }
        return area;
    }
}
