package com.burphelper.feature.screenshot;

import burp.api.montoya.MontoyaApi;
import burp.api.montoya.http.HttpService;
import burp.api.montoya.http.message.HttpRequestResponse;
import burp.api.montoya.ui.contextmenu.ComponentEvent;
import burp.api.montoya.ui.contextmenu.ContextMenuEvent;
import burp.api.montoya.ui.contextmenu.MessageEditorHttpRequestResponse;
import com.burphelper.feature.screenshot.studio.StudioDialog;
import java.util.Optional;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.List;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.Caret;
import javax.swing.text.JTextComponent;

public class ScreenshotUtils {
    private final MontoyaApi api;
    private final ShownMessages shownMessages = new ShownMessages();

    public ScreenshotUtils(MontoyaApi api) {
        this.api = api;
    }

    /** Must be called once, before messages are shown, for captures on the Render tab to know their message. */
    public void trackShownMessages() {
        api.userInterface().registerHttpResponseEditorProvider(shownMessages);
    }

    public void handleNormalScreenshot(ComponentEvent event, Optional<MessageEditorHttpRequestResponse> editor) {
        capture(event, editor, false);
    }

    public void handleFullScreenshot(ComponentEvent event, Optional<MessageEditorHttpRequestResponse> editor) {
        capture(event, editor, true);
    }

    /**
     * Captures the message from fresh editors in a hidden screen-wide window (see RebuiltCapture), on
     * the tabs selected on screen and with the Target line. Without a message, or when that fails, it
     * captures the panes on screen instead, with the Target line too.
     */
    private void capture(ComponentEvent event, Optional<MessageEditorHttpRequestResponse> editor, boolean textOnly) {
        Component split = findSplitViewer(event);
        Component reqPane = ComponentFinder.getComponentByName(split, Constants.REQUESTS_PANE);
        Component resPane = ComponentFinder.getComponentByName(split, Constants.RESPONSE_PANE);
        String requestText = requestText(reqPane);
        BufferedImage page = shownPage(resPane);

        HttpRequestResponse rr = editor.map(MessageEditorHttpRequestResponse::requestResponse).orElse(null);
        HttpService service = rr == null || rr.request() == null ? null : rr.request().httpService();
        if (rr == null) {
            // Burp passes no message for the Render tab.
            List<HttpRequestResponse> shown = shownMessages.withRequestText(requestText);
            if (!shown.isEmpty()) {
                HttpRequestResponse match = bestMatch(shown, targetOnScreen(split, requestText));
                service = match.request().httpService();
                // Panes with the same request but another response: which one this is cannot be told,
                // and it does not matter when the page on screen stands in for the response.
                rr = page != null || sameMessages(shown) ? match : null;
            }
        }
        String target = service != null ? StudioDialog.targetOf(service) : targetOnScreen(split, requestText);
        if (target == null) {
            api.logging().logToError("Screenshot: no target found for this message, the Target line is left out.");
        }

        if (rr == null || rr.request() == null) {
            captureShown(split, reqPane, resPane, textOnly, target);
            return;
        }
        String responseTab = ComponentFinder.selectedTab(resPane);
        if (page == null && Constants.RENDER_TAB.equals(responseTab)) {
            responseTab = null; // still rendering: Burp shows the text until the page is ready
        }
        new RebuiltCapture(api, this).capture(rr, textOnly, ComponentFinder.selectedTab(reqPane), responseTab, page,
                image -> {
                    if (image != null) {
                        annotate(image, target);
                    } else {
                        captureShown(split, reqPane, resPane, textOnly, target);
                    }
                });
    }

    /**
     * Opens the Studio on this message, with the rendered page when the event came from an editor whose
     * response is on the Render tab.
     *
     * @param rr null when Burp passed no message (menu opened on the Render tab)
     */
    public void openStudio(ContextMenuEvent event, HttpRequestResponse rr) {
        boolean fromEditor = rr == null || event.messageEditorRequestResponse().isPresent();
        Component split = fromEditor ? findSplitViewer(event) : null;
        BufferedImage page = shownPage(ComponentFinder.getComponentByName(split, Constants.RESPONSE_PANE));
        boolean responseKnown = true;
        if (rr == null) {
            String requestText = requestText(ComponentFinder.getComponentByName(split, Constants.REQUESTS_PANE));
            List<HttpRequestResponse> shown = shownMessages.withRequestText(requestText);
            responseKnown = !shown.isEmpty() && sameMessages(shown);
            if (!responseKnown && (shown.isEmpty() || page == null)) {
                JOptionPane.showMessageDialog(api.userInterface().swingUtils().suiteFrame(),
                        "Burp does not say which message the Render tab shows.\nOpen Studio from the request or the Pretty/Raw tab.",
                        "Screenshot Studio", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            rr = bestMatch(shown, targetOnScreen(split, requestText));
        }
        new StudioDialog(api, rr, page, responseKnown).open();
    }

    /** Of messages with the same request, the one sent to the target on screen, else the first. */
    private static HttpRequestResponse bestMatch(List<HttpRequestResponse> shown, String target) {
        return shown.stream().filter(m -> StudioDialog.targetOf(m.request().httpService()).equals(target))
                .findFirst().orElse(shown.get(0));
    }

    /** The rendered page when the response pane is on the Render tab, else null. */
    private static BufferedImage shownPage(Component resPane) {
        return Constants.RENDER_TAB.equals(ComponentFinder.selectedTab(resPane)) ? renderedPage(resPane) : null;
    }

    /** The whole page on the Render tab (Burp shows it as the icon of a label), or null while it is not there yet. */
    private static BufferedImage renderedPage(Component resPane) {
        Component view = ComponentFinder.getComponentByName(resPane, Constants.TAB_VIEW_PREFIX + Constants.RENDER_TAB);
        if (!(ComponentFinder.shownContent(view) instanceof Component content)
                || !(ComponentFinder.findVisible(content, c -> c instanceof JLabel l && l.getIcon() != null) instanceof JLabel label)) {
            return null;
        }
        Icon icon = label.getIcon();
        if (icon.getIconWidth() <= 0 || icon.getIconHeight() <= 0) {
            return null;
        }
        BufferedImage image = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            icon.paintIcon(label, g, 0, 0);
        } finally {
            g.dispose();
        }
        return image;
    }

    /** Captures the panes as they are on screen. */
    private void captureShown(Component split, Component reqPane, Component resPane, boolean textOnly, String target) {
        try {
            if (split == null) {
                return; // findSplitViewer logged it
            }
            BufferedImage image;
            if (textOnly) {
                BufferedImage left = captureComponent(ComponentFinder.shownContent(reqPane));
                BufferedImage right = captureComponent(ComponentFinder.shownContent(resPane));
                image = left == null ? right : right == null ? left : combineHorizontally(left, right);
            } else {
                image = captureComponent(split);
            }
            if (image == null) {
                api.logging().logToError("Screenshot: nothing to capture in the request/response panes.");
                return;
            }
            annotate(image, target);
        } catch (RuntimeException ex) {
            api.logging().logToError("Screenshot failed: " + ex, ex);
        }
    }

    private void annotate(BufferedImage image, String target) {
        new AnnotationEditor(api, target == null ? image : addTargetBar(image, target)).launch();
    }

    private static boolean sameMessages(List<HttpRequestResponse> messages) {
        return messages.stream().map(ScreenshotUtils::bytesOf).distinct().count() == 1;
    }

    /** Request and response as one comparable string. */
    private static String bytesOf(HttpRequestResponse rr) {
        return rr.request() + "\0" + rr.response();
    }

    private static String requestText(Component reqPane) {
        return ComponentFinder.shownContent(reqPane) instanceof JTextComponent text ? text.getText() : "";
    }

    /** Repeater's own "Target: ..." label, else the Host header (no scheme: it is not known then). */
    private static String targetOnScreen(Component split, String requestText) {
        Component label = ComponentFinder.findVisible(ComponentFinder.findAncestorNamed(split, Constants.REPEATER_TAB),
                c -> c instanceof JLabel l && l.getText() != null && l.getText().startsWith("Target: ") && l.getText().contains("://"));
        return label instanceof JLabel l ? l.getText().substring("Target: ".length()).trim() : hostHeader(requestText);
    }

    static String hostHeader(String request) {
        for (String line : request.split("\\R")) {
            if (line.isBlank()) {
                return null;
            }
            if (line.regionMatches(true, 0, "Host:", 0, 5)) {
                String host = line.substring(5).trim();
                return host.isEmpty() ? null : host;
            }
        }
        return null;
    }

    /** Full screen of the monitor the component is on, minus the taskbar. */
    public static java.awt.Rectangle usableScreen(Component owner) {
        java.awt.GraphicsConfiguration gc = owner != null ? owner.getGraphicsConfiguration()
                : java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
        java.awt.Rectangle bounds = gc.getBounds();
        Insets insets = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(gc);
        return new java.awt.Rectangle(bounds.x + insets.left, bounds.y + insets.top,
                bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom);
    }

    /**
     * The request/response split pane the user acted on: the component the menu or hotkey event came
     * from, else the one under the mouse. Never falls back to a bigger container (that captured all of Burp).
     */
    private Component findSplitViewer(ComponentEvent event) {
        Component origin = event != null && event.inputEvent() != null ? event.inputEvent().getComponent() : null;
        Component found = origin == null ? null
                : ComponentFinder.findAncestorNamed(origin, Constants.SPLIT_VIEWER_PANE);
        if (found == null) {
            Frame suiteFrame = api.userInterface().swingUtils().suiteFrame();
            found = ComponentFinder.findComponentUnderMouse(Constants.SPLIT_VIEWER_PANE, suiteFrame);
        }
        if (found == null) {
            api.logging().logToError("Screenshot: no request/response editor found (event from "
                    + (origin == null ? "nothing" : origin.getClass().getName() + " '" + origin.getName() + "'") + ").");
        }
        return found;
    }

    public BufferedImage captureComponent(Component component) {
        return captureComponent(component, true);
    }

    /** fit: lay a text component out at its content size first (see fitForCapture). */
    BufferedImage captureComponent(Component component, boolean fit) {
        if (component == null) {
            return null;
        }

        int w = component.getWidth();
        int h = component.getHeight();
        if (w <= 0 || h <= 0) {
            api.logging().logToError(String.format("Target component size is invalid (width: %d, height: %d). Cannot capture.", w, h));
            return null;
        }

        JTextComponent text = component instanceof JTextComponent tc ? tc : null;
        if (text == null) {
            return paintToImage(component);
        }

        // Hide caret and selection while painting so they do not end up in the image; restored afterwards.
        Caret caret = text.getCaret();
        boolean caretVisible = caret.isVisible();
        boolean selectionVisible = caret.isSelectionVisible();
        caret.setVisible(false);
        caret.setSelectionVisible(false);
        Dimension shownSize = text.getSize();
        boolean resized = fit && fitForCapture(text);
        try {
            BufferedImage image = paintToImage(text);
            removeCurrentLineBand(text, image);
            return image;
        } finally {
            if (resized) {
                text.setSize(shownSize);
                text.revalidate();
                text.repaint();
            }
            caret.setSelectionVisible(selectionVisible);
            caret.setVisible(caretVisible);
        }
    }

    /** Wrapped text is laid out at most this many characters wide, unless the editor on screen is wider. */
    static final int CAPTURE_COLUMNS = 120;
    private static final long MAX_FIT_PIXELS = 30_000_000L;

    /**
     * The image should follow the content, not how wide the editor happens to be on screen (a narrow
     * pane with wrapping turns into a tall strip). Temporarily lays the text out at the width of its
     * longest line (wrapped text: capped at CAPTURE_COLUMNS or the shown width) and at the height that
     * width needs; the caller restores the size.
     */
    private boolean fitForCapture(JTextComponent text) {
        try {
            FontMetrics fm = text.getFontMetrics(text.getFont());
            Insets in = text.getInsets();
            int tabSize = text instanceof JTextArea ta ? ta.getTabSize() : 8;
            boolean wrap = text instanceof JTextArea ta && ta.getLineWrap();
            int charWidth = fm.charWidth('m');
            javax.swing.text.Document doc = text.getDocument();
            javax.swing.text.Element root = doc.getDefaultRootElement();
            int longest = 0;
            for (int i = 0; i < root.getElementCount(); i++) {
                javax.swing.text.Element line = root.getElement(i);
                String content = doc.getText(line.getStartOffset(), line.getEndOffset() - line.getStartOffset());
                longest = Math.max(longest, fm.stringWidth(expandTabs(content.replace("\n", "").replace("\r", ""), tabSize)));
            }
            int width = captureWidth(longest + charWidth, charWidth * CAPTURE_COLUMNS, text.getWidth() - in.left - in.right, wrap)
                    + in.left + in.right;
            Dimension shown = text.getSize();
            text.setSize(width, text.getHeight());
            int height = text.getPreferredSize().height;
            if ((long) width * height > MAX_FIT_PIXELS) {
                // A huge message (long unwrapped lines, many MB) would freeze Burp; keep the shown size.
                text.setSize(shown);
                api.logging().logToOutput("Capture: message too large to fit (" + width + "x" + height + "), using the shown size.");
                return false;
            }
            text.setSize(width, height);
            // Mark the resized text valid, so the caret move in removeCurrentLineBand does not make the
            // viewport lay it out again at the on-screen size halfway through the capture.
            text.validate();
            return true;
        } catch (javax.swing.text.BadLocationException | RuntimeException ex) {
            api.logging().logToError("Could not fit the editor for capture, using its shown size: " + ex);
            return false;
        }
    }

    /** Content width for the capture: unwrapped text keeps every line whole; wrapped text wraps at max(cap, shown). */
    static int captureWidth(int longestLine, int cap, int shown, boolean wrap) {
        return wrap ? Math.min(longestLine, Math.max(cap, shown)) : longestLine;
    }

    static String expandTabs(String line, int tabSize) {
        if (line.indexOf('\t') < 0 || tabSize <= 0) {
            return line;
        }
        StringBuilder out = new StringBuilder();
        for (char c : line.toCharArray()) {
            if (c == '\t') {
                do {
                    out.append(' ');
                } while (out.length() % tabSize != 0);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    static BufferedImage paintToImage(Component component) {
        BufferedImage image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            if (!component.isOpaque() && component.getBackground() != null) {
                g.setColor(component.getBackground());
                g.fillRect(0, 0, image.getWidth(), image.getHeight());
            }
            component.paint(g);
        } finally {
            g.dispose();
        }
        return image;
    }

    /**
     * Burp shades the line holding the caret and offers no API to turn that off. The shade follows
     * the caret, so paint once more with the caret on another line and copy the clean rows back.
     */
    private void removeCurrentLineBand(JTextComponent text, BufferedImage image) {
        javax.swing.text.Element root = text.getDocument().getDefaultRootElement();
        int dot = text.getCaret().getDot();
        int mark = text.getCaret().getMark();
        int caretLine = root.getElementIndex(dot);
        if (root.getElementCount() < 2) {
            return;
        }
        int otherLine = caretLine == 0 ? 1 : 0;
        javax.swing.JViewport viewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, text);
        java.awt.Point viewPosition = viewport != null ? viewport.getViewPosition() : null;
        try {
            javax.swing.text.Element line = root.getElement(caretLine);
            java.awt.geom.Rectangle2D top = text.modelToView2D(line.getStartOffset());
            java.awt.geom.Rectangle2D bottom = text.modelToView2D(Math.max(line.getStartOffset(), line.getEndOffset() - 1));
            if (top == null || bottom == null) {
                return;
            }
            text.setCaretPosition(root.getElement(otherLine).getStartOffset());
            BufferedImage clean = paintToImage(text);
            if (clean.getWidth() != image.getWidth() || clean.getHeight() != image.getHeight()) {
                api.logging().logToError("Current-line shade left in: the editor was re-laid out during capture.");
                return;
            }
            int y0 = Math.max(0, (int) Math.floor(top.getY()));
            int y1 = Math.min(image.getHeight(), (int) Math.ceil(bottom.getMaxY()));
            if (y1 > y0) {
                Graphics2D g = image.createGraphics();
                try {
                    g.drawImage(clean.getSubimage(0, y0, image.getWidth(), y1 - y0), 0, y0, null);
                } finally {
                    g.dispose();
                }
            }
        } catch (javax.swing.text.BadLocationException | RuntimeException ex) {
            api.logging().logToError("Could not remove the current-line shade: " + ex);
        } finally {
            int length = text.getDocument().getLength();
            text.getCaret().setDot(Math.min(mark, length));
            text.getCaret().moveDot(Math.min(dot, length));
            if (viewPosition != null) {
                viewport.setViewPosition(viewPosition);
            }
        }
    }

    /** Places two images side by side with the black separator used by the Full screenshot. */
    public static BufferedImage combineHorizontally(BufferedImage left, BufferedImage right) {
        int totalWidth = left.getWidth() + right.getWidth() + Constants.BORDER_THICKNESS;
        int maxHeight = Math.max(left.getHeight(), right.getHeight());
        BufferedImage combined = new BufferedImage(totalWidth, maxHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = combined.createGraphics();
        try {
            g.setColor(Constants.BACKGROUND_COLOR);
            g.fillRect(0, 0, totalWidth, maxHeight);
            g.drawImage(left, 0, 0, null);
            g.setColor(Constants.BORDER_COLOR);
            g.fillRect(left.getWidth(), 0, Constants.BORDER_THICKNESS, maxHeight);
            g.drawImage(right, left.getWidth() + Constants.BORDER_THICKNESS, 0, null);
        } finally {
            g.dispose();
        }
        return combined;
    }

    /** Adds one "Target: ..." line on top, right-aligned, in Burp's display font (bold) and theme colours, like Repeater. */
    public BufferedImage addTargetBar(BufferedImage body, String target) {
        Font font = api.userInterface().currentDisplayFont().deriveFont(Font.BOLD);
        Color bg = UIManager.getColor("Panel.background");
        Color fg = UIManager.getColor("Label.foreground");
        int pad = 6;

        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        Graphics2D pg = probe.createGraphics();
        FontMetrics fm = pg.getFontMetrics(font);
        pg.dispose();
        int barHeight = fm.getHeight() + pad * 2;

        String label = "Target: " + target;
        int labelWidth = fm.stringWidth(label);
        BufferedImage out = new BufferedImage(Math.max(body.getWidth(), labelWidth + pad * 2), body.getHeight() + barHeight,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(bg != null ? bg : Color.WHITE);
            g.fillRect(0, 0, out.getWidth(), out.getHeight());
            g.setColor(fg != null ? fg : Color.BLACK);
            g.setFont(font);
            // Top right, where Repeater shows it.
            g.drawString(label, out.getWidth() - pad - labelWidth, pad + fm.getAscent());
            g.drawImage(body, 0, barHeight, null);
        } finally {
            g.dispose();
        }
        return out;
    }
}
