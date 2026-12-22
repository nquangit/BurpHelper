package com.burphelper.config;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import javax.swing.KeyStroke;
import junit.framework.TestCase;

public class HotkeyActionTest extends TestCase {
    private static final KeyStroke CTRL_ALT_P = KeyStroke.getKeyStroke(KeyEvent.VK_P, InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK);

    public void testStoredFormRoundTripsAndKeepsClearedApartFromUnset() {
        assertEquals(CTRL_ALT_P, HotkeyAction.STUDIO.fromStored(CTRL_ALT_P.toString()));
        assertEquals("never changed", HotkeyAction.CAPTURE_FULL.defaultKey, HotkeyAction.CAPTURE_FULL.fromStored(null));
        assertNull("cleared by the user", HotkeyAction.CAPTURE_FULL.fromStored(""));
        assertEquals("damaged", HotkeyAction.CAPTURE_FULL.defaultKey, HotkeyAction.CAPTURE_FULL.fromStored("??"));
    }

    public void testTextIsInBurpsFormat() {
        assertEquals("Ctrl+Shift+Space", HotkeyAction.text(HotkeyAction.CAPTURE_FULL.defaultKey));
        assertEquals("Ctrl+Alt+P", HotkeyAction.text(CTRL_ALT_P));
        assertEquals("F8", HotkeyAction.text(KeyStroke.getKeyStroke(KeyEvent.VK_F8, 0)));
    }

    public void testKeysBurpNeverFiresAreRefused() {
        assertTrue(HotkeyAction.usable(CTRL_ALT_P));
        assertTrue(HotkeyAction.usable(KeyStroke.getKeyStroke(KeyEvent.VK_F8, InputEvent.CTRL_DOWN_MASK)));
        assertFalse(HotkeyAction.usable(KeyStroke.getKeyStroke(KeyEvent.VK_F8, 0)));
        assertFalse(HotkeyAction.usable(KeyStroke.getKeyStroke(KeyEvent.VK_Q, InputEvent.ALT_DOWN_MASK)));
        assertFalse(HotkeyAction.usable(KeyStroke.getKeyStroke(KeyEvent.VK_P, 0)));
        assertFalse(HotkeyAction.usable(KeyStroke.getKeyStroke(KeyEvent.VK_P, InputEvent.SHIFT_DOWN_MASK)));
        assertFalse(HotkeyAction.usable(KeyStroke.getKeyStroke(KeyEvent.VK_CONTROL, InputEvent.CTRL_DOWN_MASK)));
    }
}
