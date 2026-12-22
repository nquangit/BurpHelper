package com.burphelper.gui;

import com.burphelper.config.HotkeyAction;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.EnumMap;
import java.util.Map;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.UIManager;

/** The "Hotkeys" settings tab: one row per action; a change applies and is saved at once. */
class HotkeysPanel {
    private static final Color PROBLEM = new Color(0xC62828);

    private final Hotkeys hotkeys;
    private final Map<HotkeyAction, JTextField> fields = new EnumMap<>(HotkeyAction.class);
    private final Map<HotkeyAction, JLabel> states = new EnumMap<>(HotkeyAction.class);

    HotkeysPanel(Hotkeys hotkeys) {
        this.hotkeys = hotkeys;
    }

    JScrollPane build() {
        JPanel rows = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 8, 4, 8);
        c.anchor = GridBagConstraints.WEST;
        c.gridy = 0;
        c.gridwidth = GridBagConstraints.REMAINDER;
        rows.add(new JLabel("Click a box and press the new hotkey (it must include Ctrl). Changes apply at once and are kept for all projects."), c);
        c.gridwidth = 1;

        for (HotkeyAction action : HotkeyAction.values()) {
            JTextField field = new JTextField(18);
            field.setEditable(false);
            field.addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    pressed(action, e);
                }
            });
            JButton clear = new JButton("Clear");
            clear.addActionListener(e -> {
                hotkeys.change(action, null);
                refresh();
            });
            JLabel name = new JLabel(action.label);
            name.setLabelFor(field);
            clear.getAccessibleContext().setAccessibleName("Clear hotkey for " + action.label);
            JLabel state = new JLabel();
            fields.put(action, field);
            states.put(action, state);

            c.gridy++;
            c.weightx = 0;
            rows.add(name, c);
            rows.add(field, c);
            rows.add(clear, c);
            c.weightx = 1;
            rows.add(state, c);
        }

        JButton reset = new JButton("Restore defaults");
        reset.addActionListener(e -> {
            hotkeys.resetAll();
            refresh();
        });
        c.gridy++;
        c.weightx = 0;
        rows.add(reset, c);

        refresh();
        JPanel top = new JPanel(new BorderLayout());
        top.add(rows, BorderLayout.NORTH);
        return new JScrollPane(top);
    }

    private void pressed(HotkeyAction action, KeyEvent e) {
        KeyStroke key = KeyStroke.getKeyStroke(e.getKeyCode(), e.getModifiersEx());
        if (HotkeyAction.modifierOnly(key)) {
            return; // the rest of the combination is still to come
        }
        e.consume();
        if (!HotkeyAction.usable(key)) {
            refresh();
            show(action, HotkeyAction.text(key) + " would not work: Burp needs Ctrl in every hotkey", true);
            return;
        }
        HotkeyAction other = hotkeys.usedBy(key, action);
        if (other != null) {
            refresh();
            show(action, HotkeyAction.text(key) + " is already used by " + other.label, true);
            return;
        }
        hotkeys.change(action, key);
        refresh();
    }

    private void refresh() {
        for (HotkeyAction action : HotkeyAction.values()) {
            KeyStroke key = hotkeys.key(action);
            fields.get(action).setText(key == null ? "" : HotkeyAction.text(key));
            boolean refused = key != null && !hotkeys.active(action);
            show(action, key == null ? "No hotkey" : refused
                    ? "Not working: Burp or another extension already uses it" : "Active", refused);
        }
    }

    private void show(HotkeyAction action, String text, boolean problem) {
        states.get(action).setText(text);
        states.get(action).setForeground(problem ? PROBLEM : UIManager.getColor("Label.foreground"));
    }
}
