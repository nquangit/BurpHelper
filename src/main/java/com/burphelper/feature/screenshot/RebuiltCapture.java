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
    /** Stop waiting for the tabs to be ready after this long. */
    private static final int READY_TIMEOUT_MS = 10_000;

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
     * @param requestTab  title of the tab to show (Pretty, Raw, ...); null for the editor's default
     * @param responseTab same for the response
     * @param page        the rendered page when responseTab is Render, else null
     * @param done        gets null when the capture failed
     */
    public void capture(HttpRequestResponse rr, boolean textOnly, String requestTab, String responseTab,
                        BufferedImage page, Consumer<BufferedImage> done) {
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
        // The page keeps its own width; the request gets the rest of the screen, at least a third of it.
        int width = page == null ? screen.width : Math.max(screen.width, page.getWidth() + screen.width / 3);
        int divider = page == null || split == null ? width / 2 : width - page.getWidth() - split.getDividerSize();
        window.setBounds(-30_000, -30_000, width, screen.height);
        try {
            window.setOpacity(0f);
        } catch (UnsupportedOperationException | IllegalComponentStateException ignored) {
            // Off screen is enough where translucency is not supported.
        }
        window.setVisible(true);
        layout(window, split, divider);

        Component shot = content;
        JSplitPane splitPane = split;
        // Burp fills and lays out its editors on the event queue; capture once that work has run.
        long deadline = System.currentTimeMillis() + READY_TIMEOUT_MS;
        Timer settle = new Timer(SETTLE_MS, null);
        settle.addActionListener(e -> {
            // Burp loads the message on its own time and goes back to its default tab when done, so the
            // tabs are checked on every tick, and count only once they were still selected on the next one.
            boolean ready = tabShown(editors.get(0), requestTab);
            if (editors.size() == 2) {
                ready &= tabShown(editors.get(1), responseTab);
            }
            if (!ready && System.currentTimeMillis() < deadline) {
                return;
            }
            settle.stop();
            try {
                if (!ready) {
                    throw new IllegalStateException("Burp did not show the " + requestTab + " / " + responseTab + " tabs in time");
                }
                if (page != null && editors.size() == 2) {
                    showPage(editors.get(1), page);
                }
                BufferedImage image = captureEditors(window, splitPane, shot, editors, divider);
                done.accept(textOnly ? cropToText(image, shot, editors) : image);
            } catch (RuntimeException ex) {
                api.logging().logToError("Screenshot: capture from rebuilt editors failed: " + ex, ex);
                done.accept(null);
            } finally {
                window.dispose();
            }
        });
        settle.start();
    }

    /** True when the editor already has this tab selected (or has no such tab); otherwise selects it. */
    private static boolean tabShown(Component editor, String title) {
        JTabbedPane tabs = title == null ? null : ComponentFinder.messageTabs(editor);
        int index = tabs == null ? -1 : tabs.indexOfTab(title);
        if (index < 0) {
            return true;
        }
        if (index == tabs.getSelectedIndex()) {
            // Burp swaps the view a moment after the tab; Render never gets one here (see showPage).
            Component view = ComponentFinder.getComponentByName(editor, Constants.TAB_VIEW_PREFIX + title);
            return view == null || view.isVisible() || Constants.RENDER_TAB.equals(title);
        }
        tabs.setSelectedIndex(index);
        return false;
    }

    /**
     * Burp does not draw the Render tab of an editor made by an extension, so the page the user sees
     * takes the place of the text that editor still shows.
     */
    private static void showPage(Component editor, BufferedImage page) {
        Component text = ComponentFinder.findVisible(editor, RebuiltCapture::isTabView);
        if (!(text instanceof Container view)) {
            throw new IllegalStateException("no view for the rendered page in Burp's response editor");
        }
        JLabel label = new JLabel(new ImageIcon(page), SwingConstants.LEFT);
        label.setVerticalAlignment(SwingConstants.TOP);
        JScrollPane pane = new JScrollPane(label);
        pane.setBorder(BorderFactory.createEmptyBorder());
        view.removeAll();
        view.setLayout(new BorderLayout());
        view.add(pane, BorderLayout.CENTER);
        view.validate();
    }

    private static boolean isTabView(Component c) {
        return c instanceof JPanel && c.getName() != null && c.getName().startsWith(Constants.TAB_VIEW_PREFIX);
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
                                         List<Component> editors, int divider) {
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
            window.setSize(window.getWidth(), height);
            layout(window, split, divider);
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

    private static void layout(JWindow window, JSplitPane split, int divider) {
        window.validate();
        if (split != null) {
            split.setDividerLocation(divider);
            window.validate();
        }
    }

    private Component textArea(Component editor) {
        Component area = ComponentFinder.shownContent(editor);
        if (area == null) {
            // Burp internals may change between versions; the whole editor is the fallback.
            api.logging().logToError("Screenshot: no text or scrolled content found in the selected tab, capturing the whole editor.");
            return editor;
        }
        return area;
    }
}
