package com.burphelper.gui;

import burp.api.montoya.MontoyaApi;
import burp.api.montoya.core.Registration;
import burp.api.montoya.ui.hotkey.HotKey;
import burp.api.montoya.ui.hotkey.HotKeyContext;
import burp.api.montoya.ui.hotkey.HotKeyHandler;
import com.burphelper.config.ExtensionConfig;
import com.burphelper.config.HotkeyAction;
import java.util.EnumMap;
import java.util.Map;
import javax.swing.KeyStroke;

/** Registers the configured hotkeys with Burp and swaps them when the user changes one. */
public class Hotkeys {
    private final MontoyaApi api;
    private final ExtensionConfig config;
    private final Map<HotkeyAction, HotKeyHandler> editorOnly = new EnumMap<>(HotkeyAction.class);
    private final Map<HotkeyAction, HotKeyHandler> anywhere = new EnumMap<>(HotkeyAction.class);
    private final Map<HotkeyAction, Registration> registrations = new EnumMap<>(HotkeyAction.class);

    Hotkeys(MontoyaApi api) {
        this.api = api;
        this.config = new ExtensionConfig(api);
    }

    /** For actions that need the message editor the user is in. */
    void inEditor(HotkeyAction action, HotKeyHandler handler) {
        editorOnly.put(action, handler);
        register(action);
    }

    /** For actions that also work on the messages selected in a table (Proxy history, Organizer, ...). */
    void anywhere(HotkeyAction action, HotKeyHandler handler) {
        anywhere.put(action, handler);
        register(action);
    }

    KeyStroke key(HotkeyAction action) {
        return config.getHotkey(action);
    }

    /** False when Burp refused the hotkey, e.g. because Burp or another extension already uses it. */
    boolean active(HotkeyAction action) {
        Registration registration = registrations.get(action);
        return registration != null && registration.isRegistered();
    }

    /** The other action that has this hotkey, or null. */
    HotkeyAction usedBy(KeyStroke key, HotkeyAction except) {
        for (HotkeyAction action : HotkeyAction.values()) {
            if (action != except && key.equals(key(action))) {
                return action;
            }
        }
        return null;
    }

    /** key: null for no hotkey. */
    void change(HotkeyAction action, KeyStroke key) {
        config.setHotkey(action, key);
        register(action);
    }

    void resetAll() {
        // Free every key first: a default may be in use by another action.
        for (HotkeyAction action : HotkeyAction.values()) {
            deregister(action);
            config.setHotkey(action, action.defaultKey);
        }
        for (HotkeyAction action : HotkeyAction.values()) {
            register(action);
        }
    }

    private void register(HotkeyAction action) {
        deregister(action);
        KeyStroke key = key(action);
        if (key == null) {
            return;
        }
        HotKey hotKey = HotKey.hotKey("BurpHelper - " + action.label, HotkeyAction.text(key));
        try {
            registrations.put(action, anywhere.containsKey(action)
                    ? api.userInterface().registerHotKeyHandler(hotKey, anywhere.get(action))
                    : api.userInterface().registerHotKeyHandler(HotKeyContext.HTTP_MESSAGE_EDITOR, hotKey, editorOnly.get(action)));
        } catch (RuntimeException ex) {
            api.logging().logToError("Hotkey " + hotKey.hotkey() + " for " + action.label + " refused: " + ex);
        }
    }

    private void deregister(HotkeyAction action) {
        Registration old = registrations.remove(action);
        if (old != null && old.isRegistered()) {
            old.deregister();
        }
    }
}
