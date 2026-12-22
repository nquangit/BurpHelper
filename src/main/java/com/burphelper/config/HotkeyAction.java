package com.burphelper.config;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.StringJoiner;
import javax.swing.KeyStroke;

/** Everything that can have a hotkey, with its default (null: none). */
public enum HotkeyAction {
    CAPTURE_COMPONENT("Screenshot: Annotate Component (Normal)", KeyEvent.VK_S),
    CAPTURE_FULL("Screenshot: Annotate Full Req/Res (Full)", KeyEvent.VK_SPACE),
    STUDIO("Screenshot: Studio", 0),
    LEGACY_NORMAL("Screenshot (Legacy): Normal", 0),
    LEGACY_FULL("Screenshot (Legacy): Full", 0),
    LEGACY_EDITED("Screenshot (Legacy): Full - Edited Request (Proxy)", 0),
    LEGACY_ORIGINAL("Screenshot (Legacy): Full - Original Request (Proxy)", 0),
    PCOPY_BODY("PCopy has body", 0),
    PCOPY_NO_BODY("PCopy no body", 0),
    COPY_AUTHENTICATION("Copy Authentication", KeyEvent.VK_C),
    PASTE_AUTHENTICATION("Paste Authentication", KeyEvent.VK_V),
    APPLY_COOKIE_CHANGE("Apply Cookie Change", KeyEvent.VK_X);

    public final String label;
    public final KeyStroke defaultKey;

    HotkeyAction(String label, int ctrlShiftKey) {
        this.label = label;
        this.defaultKey = ctrlShiftKey == 0 ? null
                : KeyStroke.getKeyStroke(ctrlShiftKey, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
    }

    /** Stored form: null = never changed, empty = no hotkey, else KeyStroke.toString(). */
    KeyStroke fromStored(String stored) {
        if (stored != null && stored.isEmpty()) {
            return null;
        }
        KeyStroke key = stored == null ? null : KeyStroke.getKeyStroke(stored);
        return key != null ? key : defaultKey;
    }

    public static boolean modifierOnly(KeyStroke key) {
        int code = key.getKeyCode();
        return code == KeyEvent.VK_CONTROL || code == KeyEvent.VK_SHIFT || code == KeyEvent.VK_ALT
                || code == KeyEvent.VK_META || code == KeyEvent.VK_ALT_GRAPH || code == KeyEvent.VK_UNDEFINED;
    }

    /** Burp accepts F8 or Alt+Q without an error but never fires them: only hotkeys with Ctrl (Cmd on a Mac) work. */
    public static boolean usable(KeyStroke key) {
        return !modifierOnly(key) && (key.getModifiers() & (InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK)) != 0;
    }

    /** The way Burp writes hotkeys, e.g. Ctrl+Shift+Space. */
    public static String text(KeyStroke key) {
        StringJoiner text = new StringJoiner("+");
        int modifiers = key.getModifiers();
        if ((modifiers & InputEvent.CTRL_DOWN_MASK) != 0) {
            text.add("Ctrl");
        }
        if ((modifiers & InputEvent.META_DOWN_MASK) != 0) {
            text.add("Meta");
        }
        if ((modifiers & InputEvent.ALT_DOWN_MASK) != 0) {
            text.add("Alt");
        }
        if ((modifiers & InputEvent.SHIFT_DOWN_MASK) != 0) {
            text.add("Shift");
        }
        return text.add(KeyEvent.getKeyText(key.getKeyCode())).toString();
    }
}
