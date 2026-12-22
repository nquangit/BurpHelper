package com.burphelper.feature.screenshot;

import java.awt.Component;
import java.awt.Container;
import java.awt.MouseInfo;
import java.awt.Point;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import javax.swing.JRootPane;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

public class ComponentFinder {
    public static Component findComponentUnderMouse(String name, Component parent) {
        if (parent == null) {
            return null;
        }
        try {
            Point location = MouseInfo.getPointerInfo().getLocation();
            SwingUtilities.convertPointFromScreen(location, parent);
            Component deepest = SwingUtilities.getDeepestComponentAt(parent, location.x, location.y);
            if (deepest != null) {
                Component current = deepest;
                while (current != null) {
                    if (Objects.equals(name, current.getName())) {
                        return current;
                    }
                    if (current == parent) {
                        break;
                    }
                    current = current.getParent();
                }
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /** The component itself or its nearest ancestor with this name. */
    public static Component findAncestorNamed(Component component, String name) {
        for (Component c = component; c != null; c = c.getParent()) {
            if (Objects.equals(name, c.getName())) {
                return c;
            }
        }
        return null;
    }

    public static Component getComponentByName(Component component, String name) {
        if (component == null) {
            return null;
        }
        if (Objects.equals(name, component.getName())) {
            return component;
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                Component result = getComponentByName(child, name);
                if (result != null) {
                    return result;
                }
            }
        }
        return null;
    }

    /** First match that is not in a hidden part of the tree (Burp keeps the views of unselected tabs as hidden cards). */
    static Component findVisible(Component parent, Predicate<Component> wanted) {
        if (parent == null || !parent.isVisible()) {
            return null;
        }
        if (wanted.test(parent)) {
            return parent;
        }
        if (parent instanceof Container container) {
            for (Component child : container.getComponents()) {
                Component found = findVisible(child, wanted);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** What the editor's selected tab shows: the text area, else the scrolled content (Render, Hex); null when neither. */
    static Component shownContent(Component editor) {
        Component text = findVisible(editor, c -> Constants.SYNTAX_TEXT_AREA.equals(c.getName()));
        if (text != null) {
            return text;
        }
        return findVisible(editor, c -> c instanceof JScrollPane) instanceof JScrollPane pane ? pane.getViewport().getView() : null;
    }

    /** The Pretty/Raw/Hex/Render tabs of a message editor, or null. */
    static JTabbedPane messageTabs(Component editor) {
        return getComponentByName(editor, Constants.MESSAGE_TABS) instanceof JTabbedPane tabs ? tabs : null;
    }

    /** Title of the editor's selected tab, or null. */
    static String selectedTab(Component editor) {
        JTabbedPane tabs = messageTabs(editor);
        return tabs == null || tabs.getSelectedIndex() < 0 ? null : tabs.getTitleAt(tabs.getSelectedIndex());
    }

    public static List<Component> findAllComponentsByName(Component parent, String name) {
        List<Component> matchingComponents = new ArrayList<>();
        if (parent == null) {
            return matchingComponents;
        }
        if (Objects.equals(name, parent.getName())) {
            matchingComponents.add(parent);
        }
        if (parent instanceof Container) {
            for (Component child : ((Container) parent).getComponents()) {
                matchingComponents.addAll(findAllComponentsByName(child, name));
            }
        }
        return matchingComponents;
    }

    public static JRootPane findJRootPane(Container container) {
        if (container == null) {
            return null;
        }
        for (Component component : container.getComponents()) {
            if (component instanceof JRootPane) {
                return (JRootPane) component;
            } else if (component instanceof Container) {
                JRootPane found = findJRootPane((Container) component);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    public static Component findByNameRecursively(Component parent, String name) {
        if (parent == null || name == null) {
            return null;
        }
        if (name.equals(parent.getName())) {
            return parent;
        }
        if (parent instanceof Container) {
            for (Component child : ((Container) parent).getComponents()) {
                Component found = findByNameRecursively(child, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
