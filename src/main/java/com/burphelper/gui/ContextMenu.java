package com.burphelper.gui;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JMenu;
import javax.swing.JMenuItem;

import burp.api.montoya.MontoyaApi;
import burp.api.montoya.core.ToolType;
import burp.api.montoya.http.message.HttpRequestResponse;
import burp.api.montoya.ui.contextmenu.ContextMenuEvent;
import burp.api.montoya.ui.contextmenu.ContextMenuItemsProvider;
import burp.api.montoya.ui.contextmenu.InvocationType;
import burp.api.montoya.ui.contextmenu.MessageEditorHttpRequestResponse;
import burp.api.montoya.ui.hotkey.HotKeyEvent;
import com.burphelper.config.HotkeyAction;
import com.burphelper.feature.excelcopy.ExcelCopyMenuActionHandler;
import com.burphelper.feature.screenshot.legacy.LegacyScreenshotMenuActionHandler;
import com.burphelper.feature.screenshot.ScreenshotUtils;
import com.burphelper.feature.request.ApplyCookieChangeActionMenuHandler;
import com.burphelper.feature.request.AuthenticationCopyPasteActionMenuHandler;

public class ContextMenu implements ContextMenuItemsProvider {

    private final Hotkeys hotkeys;
    private final ExcelCopyMenuActionHandler excelCopyMenuActionHandler;
    private final LegacyScreenshotMenuActionHandler legacyScreenshotMenuActionHandler;
    private final ScreenshotUtils screenshotUtils;
    private final AuthenticationCopyPasteActionMenuHandler authenticationCopyActionMenuHandler;
    private final ApplyCookieChangeActionMenuHandler applyCookieChangeActionMenuHandler;

    public ContextMenu(MontoyaApi api) {
        this.hotkeys = new Hotkeys(api);
        this.excelCopyMenuActionHandler = new ExcelCopyMenuActionHandler(api);
        this.legacyScreenshotMenuActionHandler = new LegacyScreenshotMenuActionHandler(api);
        this.screenshotUtils = new ScreenshotUtils(api);
        this.screenshotUtils.trackShownMessages();
        this.authenticationCopyActionMenuHandler = new AuthenticationCopyPasteActionMenuHandler(api);
        this.applyCookieChangeActionMenuHandler = new ApplyCookieChangeActionMenuHandler(api);
    }

    @Override
    public List<Component> provideMenuItems(ContextMenuEvent event) {
        List<Component> menuItems = new ArrayList<>();

        JMenu screenshotMenu = new JMenu("Screenshot");

        JMenuItem annotateComponent = item("Annotate Component (Normal)", HotkeyAction.CAPTURE_COMPONENT);
        annotateComponent.addActionListener(e -> screenshotUtils.handleNormalScreenshot(event, event.messageEditorRequestResponse()));

        JMenuItem annotateFull = item("Annotate Full Req/Res (Full)", HotkeyAction.CAPTURE_FULL);
        annotateFull.addActionListener(e -> screenshotUtils.handleFullScreenshot(event, event.messageEditorRequestResponse()));

        screenshotMenu.add(annotateComponent);
        screenshotMenu.add(annotateFull);

        menuItems.add(screenshotMenu);

        JMenu legacyScreenshotMenu = new JMenu("Screenshot (Legacy)");

        JMenuItem normalMenuItem = item("Normal", HotkeyAction.LEGACY_NORMAL);
        JMenuItem fullMenuItem = item("Full", HotkeyAction.LEGACY_FULL);
        JMenuItem fullEditedMenuItem = item("Full - Edited Request", HotkeyAction.LEGACY_EDITED);
        JMenuItem fullOriginalMenuItem = item("Full - Original Request", HotkeyAction.LEGACY_ORIGINAL);

        normalMenuItem.addActionListener(e -> legacyScreenshotMenuActionHandler.handleNormalScreenshot());
        fullMenuItem.addActionListener(e -> legacyScreenshotMenuActionHandler.handleFullScreenshot());
        fullEditedMenuItem.addActionListener(e -> legacyScreenshotMenuActionHandler.handleEditedScreenshot());
        fullOriginalMenuItem.addActionListener(e -> legacyScreenshotMenuActionHandler.handleOriginalScreenshot());

        legacyScreenshotMenu.add(normalMenuItem);
        legacyScreenshotMenu.add(fullMenuItem);

        if (event.isFromTool(ToolType.PROXY)) {
            legacyScreenshotMenu.add(fullEditedMenuItem);
            legacyScreenshotMenu.add(fullOriginalMenuItem);
        }

        menuItems.add(legacyScreenshotMenu);

        List<HttpRequestResponse> selectedRequestResponses = new ArrayList<>();
        MessageEditorHttpRequestResponse editorReqRes = event.messageEditorRequestResponse().orElse(null);
        if (editorReqRes != null) {
            selectedRequestResponses.add(editorReqRes.requestResponse());
        } else {
            selectedRequestResponses.addAll(event.selectedRequestResponses());
        }
        HttpRequestResponse requestResponse = selectedRequestResponses.isEmpty()
                ? null
                : selectedRequestResponses.get(0);

        // On the Render tab Burp passes no message; openStudio finds it from what is on screen.
        if (requestResponse != null || event.isFrom(InvocationType.MESSAGE_VIEWER_RESPONSE, InvocationType.MESSAGE_EDITOR_RESPONSE)) {
            JMenuItem studio = item("Studio (hide/mask, then capture)...", HotkeyAction.STUDIO);
            studio.addActionListener(e -> screenshotUtils.openStudio(event, event.messageEditorRequestResponse(), requestResponse));
            screenshotMenu.add(studio);
        }

        // PCopy
        if (!selectedRequestResponses.isEmpty()) {
            JMenu pCopy = new JMenu("PCopy");
            String countLabel = selectedRequestResponses.size() > 1
                    ? " (" + selectedRequestResponses.size() + " items)"
                    : "";
            JMenuItem pCopyhasBody = item("PCopy has body" + countLabel, HotkeyAction.PCOPY_BODY);
            JMenuItem pCopynoBody = item("PCopy no body" + countLabel, HotkeyAction.PCOPY_NO_BODY);

            pCopyhasBody.addActionListener(e -> excelCopyMenuActionHandler.handleCopyToExcel(selectedRequestResponses));
            pCopynoBody.addActionListener(e -> excelCopyMenuActionHandler.handleCopyToExcelNoBody(selectedRequestResponses));

            pCopy.add(pCopyhasBody);
            pCopy.add(pCopynoBody);

            menuItems.add(pCopy);
        }


        // Copy Authentication
        if (requestResponse != null) {
            JMenuItem copyAuthen = item("Copy Authentication", HotkeyAction.COPY_AUTHENTICATION);
            copyAuthen.addActionListener(e -> authenticationCopyActionMenuHandler.handleCopyAuthentication(requestResponse));
            menuItems.add(copyAuthen);
        }

        if (editorReqRes != null) {
            JMenuItem pasteAuthen = item("Paste Authentication", HotkeyAction.PASTE_AUTHENTICATION);
            pasteAuthen.addActionListener(e -> authenticationCopyActionMenuHandler.handlePasteAuthentication(event));
            menuItems.add(pasteAuthen);

            JMenuItem applyCookieChange = item("Apply Cookie Change", HotkeyAction.APPLY_COOKIE_CHANGE);
            applyCookieChange.addActionListener(e -> applyCookieChangeActionMenuHandler.applyCookieChange(event));
            menuItems.add(applyCookieChange);
        }

        return menuItems;
    }

    public Hotkeys hotkeys() {
        return hotkeys;
    }

    public void registerHotkeys() {
        hotkeys.inEditor(HotkeyAction.CAPTURE_COMPONENT, evt -> screenshotUtils.handleNormalScreenshot(evt, evt.messageEditorRequestResponse()));
        hotkeys.inEditor(HotkeyAction.CAPTURE_FULL, evt -> screenshotUtils.handleFullScreenshot(evt, evt.messageEditorRequestResponse()));
        hotkeys.anywhere(HotkeyAction.STUDIO, evt -> {
            List<HttpRequestResponse> messages = messages(evt);
            screenshotUtils.openStudio(evt, evt.messageEditorRequestResponse(), messages.isEmpty() ? null : messages.get(0));
        });
        hotkeys.inEditor(HotkeyAction.LEGACY_NORMAL, evt -> legacyScreenshotMenuActionHandler.handleNormalScreenshot());
        hotkeys.inEditor(HotkeyAction.LEGACY_FULL, evt -> legacyScreenshotMenuActionHandler.handleFullScreenshot());
        hotkeys.inEditor(HotkeyAction.LEGACY_EDITED, evt -> legacyScreenshotMenuActionHandler.handleEditedScreenshot());
        hotkeys.inEditor(HotkeyAction.LEGACY_ORIGINAL, evt -> legacyScreenshotMenuActionHandler.handleOriginalScreenshot());
        hotkeys.anywhere(HotkeyAction.PCOPY_BODY, evt -> excelCopyMenuActionHandler.handleCopyToExcel(messages(evt)));
        hotkeys.anywhere(HotkeyAction.PCOPY_NO_BODY, evt -> excelCopyMenuActionHandler.handleCopyToExcelNoBody(messages(evt)));
        hotkeys.inEditor(HotkeyAction.COPY_AUTHENTICATION, authenticationCopyActionMenuHandler::handleGlobalCopyAuthentication);
        hotkeys.inEditor(HotkeyAction.PASTE_AUTHENTICATION, authenticationCopyActionMenuHandler::handleGlobalPasteAuthentication);
        hotkeys.inEditor(HotkeyAction.APPLY_COOKIE_CHANGE, applyCookieChangeActionMenuHandler::applyCookieChangeGlobal);
    }

    /** The message in the editor, else the ones selected in the table. */
    private static List<HttpRequestResponse> messages(HotKeyEvent event) {
        return event.messageEditorRequestResponse().map(editor -> List.of(editor.requestResponse()))
                .orElseGet(event::selectedRequestResponses);
    }

    /** A menu item that shows the configured hotkey. */
    private JMenuItem item(String text, HotkeyAction action) {
        JMenuItem item = new JMenuItem(text);
        item.setAccelerator(hotkeys.key(action));
        return item;
    }
}
