package com.burphelper.config;

import burp.api.montoya.MontoyaApi;
import javax.swing.KeyStroke;

/**
 * Service to manage configuration persistence for the BurpHelper extension.
 */
public class ExtensionConfig {
    private final MontoyaApi api;

    // Keys
    public static final String KEY_HEADER_AUTHENTICATION = "headerAuthentication";
    public static final String KEY_BODY_AUTHENTICATION = "bodyAuthentication";
    public static final String KEY_BODY_TYPE = "bodyType";
    public static final String KEY_BODY_FIELD = "bodyField";
    public static final String KEY_CUSTOM_HEADER_AUTHENTICATION = "customHeaderAuthentication";

    public ExtensionConfig(MontoyaApi api) {
        this.api = api;
    }

    public boolean isHeaderAuthenticationEnabled() {
        Boolean value = api.persistence().extensionData().getBoolean(KEY_HEADER_AUTHENTICATION);
        return value != null ? value : true; // Default to true
    }

    public void setHeaderAuthenticationEnabled(boolean enabled) {
        api.persistence().extensionData().setBoolean(KEY_HEADER_AUTHENTICATION, enabled);
    }

    public boolean isBodyAuthenticationEnabled() {
        Boolean value = api.persistence().extensionData().getBoolean(KEY_BODY_AUTHENTICATION);
        return value != null ? value : false; // Default to false
    }

    public void setBodyAuthenticationEnabled(boolean enabled) {
        api.persistence().extensionData().setBoolean(KEY_BODY_AUTHENTICATION, enabled);
    }

    public String getBodyType() {
        String value = api.persistence().extensionData().getString(KEY_BODY_TYPE);
        return value != null ? value : "json"; // Default to json
    }

    public void setBodyType(String bodyType) {
        api.persistence().extensionData().setString(KEY_BODY_TYPE, bodyType);
    }

    public String getBodyField() {
        String value = api.persistence().extensionData().getString(KEY_BODY_FIELD);
        return value != null ? value : "";
    }

    public void setBodyField(String bodyField) {
        api.persistence().extensionData().setString(KEY_BODY_FIELD, bodyField);
    }

    public String getCustomHeaderAuthentication() {
        String value = api.persistence().extensionData().getString(KEY_CUSTOM_HEADER_AUTHENTICATION);
        return value != null ? value : "Custom-Header1, Custom-Header2";
    }

    public void setCustomHeaderAuthentication(String customHeader) {
        api.persistence().extensionData().setString(KEY_CUSTOM_HEADER_AUTHENTICATION, customHeader);
    }

    // Screenshot settings are per user (preferences), so the last used values survive project changes.
    public static final String PREF_BORDER_ENABLED = "burphelper.screenshot.border.enabled";
    public static final String PREF_BORDER_SIZE = "burphelper.screenshot.border.size";
    public static final String PREF_STUDIO_PROFILE = "burphelper.screenshot.studio.profile";

    public boolean isScreenshotBorderEnabled() {
        Boolean value = api.persistence().preferences().getBoolean(PREF_BORDER_ENABLED);
        return value != null && value;
    }

    public void setScreenshotBorderEnabled(boolean enabled) {
        api.persistence().preferences().setBoolean(PREF_BORDER_ENABLED, enabled);
    }

    public int getScreenshotBorderSize() {
        Integer value = api.persistence().preferences().getInteger(PREF_BORDER_SIZE);
        return value != null && value >= 1 && value <= 10 ? value : 1;
    }

    public void setScreenshotBorderSize(int size) {
        api.persistence().preferences().setInteger(PREF_BORDER_SIZE, size);
    }

    private static final String PREF_HOTKEY = "burphelper.hotkey.";

    /** null: no hotkey. */
    public KeyStroke getHotkey(HotkeyAction action) {
        return action.fromStored(api.persistence().preferences().getString(PREF_HOTKEY + action.name()));
    }

    public void setHotkey(HotkeyAction action, KeyStroke key) {
        api.persistence().preferences().setString(PREF_HOTKEY + action.name(), key == null ? "" : key.toString());
    }

    public String getStudioProfileJson() {
        return api.persistence().preferences().getString(PREF_STUDIO_PROFILE);
    }

    public void setStudioProfileJson(String json) {
        api.persistence().preferences().setString(PREF_STUDIO_PROFILE, json);
    }
}
