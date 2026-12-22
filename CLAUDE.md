# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

BurpHelper is a Burp Suite extension (Java 21, Montoya API) for pentest workflow helpers: annotated screenshots of request/response editors, "PCopy" (copy requests to Excel-friendly tab-separated text), copy/paste of authentication headers / JSON body tokens between requests and cookie-change apply.

## Build

Build and test in WSL (owner's rule: keep Windows clean, do not run `build.ps1` or Windows Maven):

```powershell
wsl -d kali-linux -e bash -lc 'cd /mnt/d/Me/PEN/Web/BurpsuiteHelp/Extensions/dev/BurpHelper && mvn -B -ntp package'
```

`kali-linux` has JDK 21 and Maven 3.9. `build.ps1` (hardcoded Windows JDK + NetBeans Maven, runs `clean install`) is the owner's legacy script; leave it in place but do not use it.

- CI: `.github/workflows/ci.yml` builds and tests on push to `main` and on PRs. Release: pushing a tag `v*` runs `.github/workflows/release.yml`, which sets the Maven version from the tag (`versions:set`), builds, tests and publishes a GitHub release with the JAR renamed to `BurpHelper.jar`. The `pom.xml` version only matters for local builds.
- Output to load into Burp (Extensions → Add → Java): `target/BurpHelper-<version>-jar-with-dependencies.jar` (built by `maven-assembly-plugin`). The version comes from `pom.xml`.
- Single test (in WSL): `mvn -Dtest=MessageTransformerTest test`. Tests are JUnit 3 and cover only pure logic: Montoya factories (`ByteArray.byteArray`, `HttpRequest.httpRequest`, …) need a running Burp, so keep testable logic on plain `String`s. UI behaviour is verified by loading the JAR in Burp.
- The `mainClass` in the assembly manifest (`com.burphelper.MainClass`) does not exist and is unused — Burp loads the extension through `BurpExtension`, not a main class.

## Architecture

- Entry point: `com.burphelper.BurpHelper` (`BurpExtension.initialize`). It registers one `ContextMenu` (context-menu provider + global hotkeys) and one suite tab (`gui.UserInterface`).
- `gui.ContextMenu` is the wiring hub: it instantiates every feature handler and is where menu items and hotkey handlers (`registerHotkeys`) are added. Hotkeys are user-configurable: `config.HotkeyAction` lists the actions with their defaults, `gui.Hotkeys` registers them and re-registers on change, `gui.HotkeysPanel` is the settings tab. Burp does not throw for a combination in use (check `Registration.isRegistered()`), and accepts combinations without Ctrl but never fires them. A new feature normally means a handler class under `feature/<area>/` plus registration here.
- `feature/` packages hold the logic, one per area: `screenshot` (current capture + `AnnotationEditor`; `legacy/` keeps the old original-vs-edited request screenshot flow), `excelcopy` (PCopy formatting, binary/multipart sanitizing, multi-selection), `request` (auth copy/paste, cookie apply).
- `config.ExtensionConfig` is the only place that reads/writes Montoya persistence: `extensionData()` (per project) for the auth copy/paste settings of the "Copy Authentication" tab, `preferences()` (per user, survives project changes) for screenshot settings (border, Studio profile JSON) and hotkeys.
- Screenshots paint Burp's own `syntaxTextArea` (found by component name via `ComponentFinder`; internal, may change between Burp versions). `ScreenshotUtils.captureComponent` hides caret/selection and removes Burp's current-line shade (no API for it: it repaints with the caret on another line and copies those rows back), then restores the caret. For a text component it first resizes it off-screen to the content (`fitForCapture`: longest line, wrapped text capped at `CAPTURE_COLUMNS` or the shown width; height from `getPreferredSize` at that width) and restores the size afterwards, so a narrow pane does not give a tall, thin image (skipped above `MAX_FIT_PIXELS`). The Normal/Full captures rebuild the message in Montoya read-only editors inside a hidden screen-wide `JWindow` (`RebuiltCapture`: shown off screen at opacity 0, because Burp lays editors out only when showing; captured after a short settle timer; Full and Studio crop that image to each editor's scroll pane). `ScreenshotUtils.capture` mirrors each side's selected tab, re-checked on every timer tick because Burp resets the tab when its async load ends. **Render tab**: Burp passes no message to extensions there (no editor, no selection), so `ShownMessages` (a response editor provider that never enables its tab) remembers the message of every open pane and is matched by the request text; and Burp never draws Render in an extension's editor, so the page (icon of the live label) is put into the rebuilt editor. Burp draws that page only when the tab gets shown, at the width the pane has then (a later resize does not redraw it), so `RenderedPage` moves the live response pane into a hidden half-screen window, waits for the redraw (selecting the tab again when Burp stays on its blank 800x600 placeholder), crops it to one screenful from the scrolled place (owner's rule: no full-scroll page) and puts the pane back. Burp replaces the Render scroll pane on every redraw: look it up again, never keep a reference. Studio gets the same page through `ScreenshotUtils.openStudio`; masks cannot change it, so it must keep warning about that. When open panes hold the same request with different responses, only the page is certain, so the response text is not offered. Every capture path must add the Target line (owner's rule): message service, else Repeater's label, else the Host header. Only without a message, or when the rebuild fails, they fall back to the live panes, finding the `rrvSplitViewerSplitPane` from the Montoya event's `inputEvent().getComponent()` (mouse position only as fallback, never a bigger container: a mouse lookup under the context-menu popup used to capture all of Burp).
- `feature/screenshot/studio`: `MessageTransformer` (pure, unit-tested) applies a `Profile` of `Rule`s to the message text decoded as ISO-8859-1; `StudioDialog` feeds the result into Montoya `createHttpRequestEditor/ResponseEditor(READ_ONLY)` and captures those. Burp shows headers as ISO-8859-1, so inserted masks/markers must be ASCII. Owner's rule: every Studio rule/option and the border are **off by default** and remember their last used state. Exception: the Quick tab's typed omit/mask terms (`Profile.omitTerms/maskTerms`) are never written to `toJson()`, because they hold real secrets.
- `gui/CopyAuthenticationDesign.java` is NetBeans GUI-builder output paired with its `.form`; edit it through the form designer or keep both in sync.

## Origin

Originally forked from `toannguyen3107/ScreenShort`; the last code taken from it was the manual sync in `3fb6855`. Since 2026‑12 this is an independent project (owner's decision): do not add an upstream remote, pull, port or suggest changes from that repo, and do not open PRs to it. `origin` (github.com/nquangit/BurpHelper) is the only remote. Keep the "Forked from" credit in `BurpHelper.java` and the README.
