package com.burphelper.feature.screenshot;

import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.IllegalComponentStateException;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;

/**
 * The page on Burp's Render tab, as it looks when the response takes half of a full screen. Burp draws
 * the page once, when the tab is selected, at the width the pane has then; a later resize does not draw
 * it again. So the response pane is moved to a hidden window of that size, the tab is selected again,
 * and the pane goes back, where Burp draws the page for its own size again.
 */
final class RenderedPage {
    private static final int TICK_MS = 100;
    /**
     * Burp now and then never gets past its blank placeholder; selecting the tab again helps. The wait
     * doubles each time, so a page that is just slow still gets drawn.
     */
    private static final int RETRY_MS = 800;
    private static final int TIMEOUT_MS = 8_000;
    /** Size of the blank image Burp shows until the page is drawn. */
    private static final int BLANK_WIDTH = 800;
    private static final int BLANK_HEIGHT = 600;

    private RenderedPage() {
    }

    /** done gets null when the pane is not on the Render tab or Burp does not draw the page. */
    static void capture(Component resPane, Consumer<BufferedImage> done) {
        Component view = ComponentFinder.getComponentByName(resPane, Constants.TAB_VIEW_PREFIX + Constants.RENDER_TAB);
        if (view == null || !Constants.RENDER_TAB.equals(ComponentFinder.selectedTab(resPane))) {
            done.accept(null);
            return;
        }
        JLabel shown = pageLabel(view);
        Icon shownPage = shown == null ? null : shown.getIcon(); // null: Burp shows a blank page
        double scrolled = shown == null ? 0
                : (double) scrollPane(view).getViewport().getViewPosition().y / shownPage.getIconHeight();
        if (!(resPane.getParent() instanceof JSplitPane split)) {
            done.accept(visiblePart(shownPage, view.getHeight(), scrolled));
            return;
        }

        JTabbedPane tabs = ComponentFinder.messageTabs(resPane);
        int divider = split.getDividerLocation();
        boolean first = split.getLeftComponent() == resPane;
        Rectangle screen = ScreenshotUtils.usableScreen(split);
        JWindow window = new JWindow(SwingUtilities.getWindowAncestor(split));
        window.setFocusableWindowState(false);
        window.setBounds(-30_000, -30_000, screen.width / 2, screen.height);
        try {
            window.setOpacity(0f);
        } catch (UnsupportedOperationException | IllegalComponentStateException ignored) {
            // Off screen is enough where translucency is not supported.
        }
        put(split, first, new JPanel(), divider);
        window.getContentPane().add(resPane);
        window.setVisible(true);
        window.validate();
        awaitPage(tabs, view, shownPage, page -> {
            BufferedImage image;
            try {
                image = visiblePart(page != null ? page : shownPage, view.getHeight(), scrolled);
            } finally {
                window.getContentPane().remove(resPane);
                put(split, first, resPane, divider);
                window.dispose();
            }
            // Back on screen Burp draws once more; do not leave the user with its blank placeholder.
            awaitPage(tabs, view, page, ignored -> { });
            done.accept(image);
        });
    }

    /**
     * Waits for Burp to draw a page other than old, which it does by itself when the pane moves, and
     * selects the Render tab again when it does not. done gets null after TIMEOUT_MS or when the user
     * went to another tab.
     */
    private static void awaitPage(JTabbedPane tabs, Component view, Icon old, Consumer<Icon> done) {
        int render = tabs.getSelectedIndex();
        int other = render == 0 ? 1 : 0;
        long start = System.currentTimeMillis();
        long[] selected = {start};
        long[] retry = {RETRY_MS};
        boolean[] away = {false};
        Icon[] last = {null};
        Timer timer = new Timer(TICK_MS, null);
        timer.addActionListener(e -> {
            long now = System.currentTimeMillis();
            if (away[0]) {
                away[0] = false;
                selected[0] = now;
                tabs.setSelectedIndex(render);
                return;
            }
            JLabel label = tabs.getSelectedIndex() == render ? pageLabel(view) : null;
            Icon page = label == null || label.getIcon() == old ? null : label.getIcon();
            boolean ready = page != null && page == last[0];
            last[0] = page;
            if (ready || tabs.getSelectedIndex() != render || now - start > TIMEOUT_MS) {
                timer.stop();
                done.accept(ready ? page : null);
            } else if (page == null && now - selected[0] > retry[0]) {
                retry[0] *= 2;
                away[0] = true;
                tabs.setSelectedIndex(other);
            }
        });
        timer.start();
    }

    private static void put(JSplitPane split, boolean first, Component side, int divider) {
        if (first) {
            split.setLeftComponent(side);
        } else {
            split.setRightComponent(side);
        }
        split.setDividerLocation(divider);
        split.validate();
        split.repaint();
    }

    private static JScrollPane scrollPane(Component view) {
        return ComponentFinder.findVisible(view, c -> c instanceof JScrollPane) instanceof JScrollPane pane ? pane : null;
    }

    /** The label whose icon is the page, or null while Burp has not drawn it. */
    private static JLabel pageLabel(Component view) {
        JScrollPane pane = scrollPane(view);
        return pane != null && ComponentFinder.findVisible(pane.getViewport().getView(),
                c -> c instanceof JLabel l && isPage(l.getIcon())) instanceof JLabel label ? label : null;
    }

    private static boolean isPage(Icon icon) {
        return icon != null && icon.getIconWidth() > 0 && icon.getIconHeight() > 0
                && !(icon.getIconWidth() == BLANK_WIDTH && icon.getIconHeight() == BLANK_HEIGHT);
    }

    /** What fits in this height without scrolling, from the place the user had scrolled to. */
    private static BufferedImage visiblePart(Icon page, int viewHeight, double scrolled) {
        if (page == null) {
            return null;
        }
        int height = Math.min(page.getIconHeight(), viewHeight);
        BufferedImage image = new BufferedImage(page.getIconWidth(), height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, image.getWidth(), height);
            page.paintIcon(null, g, 0, -top(scrolled, page.getIconHeight(), height));
        } finally {
            g.dispose();
        }
        return image;
    }

    /** First page row to show: the same share of the page as before, and never past its last screenful. */
    static int top(double scrolled, int pageHeight, int shownHeight) {
        return (int) Math.max(0, Math.min(Math.round(scrolled * pageHeight), pageHeight - shownHeight));
    }
}
