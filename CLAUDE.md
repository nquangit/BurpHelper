# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

BurpHelper is a Burp Suite extension (Java 21, Montoya API) for pentest workflow helpers: annotated screenshots of request/response editors, "PCopy" (copy requests to Excel-friendly tab-separated text), copy/paste of authentication headers / JSON body tokens between requests, cookie-change apply, and UUID generation.

## Build

```powershell
.\build.ps1
```

`build.ps1` hardcodes `JAVA_HOME=C:\Program Files\Java\jdk-21` and the NetBeans-bundled Maven (`D:\Downloads\Program\netbeans\java\maven\bin\mvn.cmd`), then runs `clean install`. With Maven on PATH, `mvn clean package` is equivalent.

- Output to load into Burp (Extensions → Add → Java): `target/BurpHelper-<version>-jar-with-dependencies.jar` (built by `maven-assembly-plugin`). The README's `1.0-SNAPSHOT` filename is stale; the version comes from `pom.xml`.
- Single test: `mvn -Dtest=AppTest test`. The only test (`src/test/java/com/screenshot/AppTest.java`, JUnit 3) is a placeholder; real verification means loading the JAR in Burp.
- The `mainClass` in the assembly manifest (`com.burphelper.MainClass`) does not exist and is unused — Burp loads the extension through `BurpExtension`, not a main class.

## Architecture

- Entry point: `com.burphelper.BurpHelper` (`BurpExtension.initialize`). It registers one `ContextMenu` (context-menu provider + global hotkeys) and one suite tab (`gui.UserInterface`).
- `gui.ContextMenu` is the wiring hub: it instantiates every feature handler and is where menu items and `registerHotKeyHandler` hotkeys (`Ctrl+Shift+S/Space/C/V/X`) are added. A new feature normally means a handler class under `feature/<area>/` plus registration here.
- `feature/` packages hold the logic, one per area: `screenshot` (current capture + `AnnotationEditor`; `legacy/` keeps the old original-vs-edited request screenshot flow), `excelcopy` (PCopy formatting, binary/multipart sanitizing, multi-selection), `request` (auth copy/paste, cookie apply, generators).
- `config.ExtensionConfig` is the only place that reads/writes Montoya `persistence().extensionData()` — typed getters/setters for the auth copy/paste settings edited in the "Copy Authentication" suite tab (`gui.CopyAuthenticationPanel`).
- `gui/CopyAuthenticationDesign.java` is NetBeans GUI-builder output paired with its `.form`; edit it through the form designer or keep both in sync.

## Upstream

This repo (`origin` = github.com/nquangit/BurpHelper) is a fork of `toannguyen3107/ScreenShort` (add as remote `upstream`). The fork restructured packages (`com.screenshort.utils.*` → `com.burphelper.feature.*`), so upstream changes cannot be merged with git — they are ported by hand (last manual sync: commit `3fb6855`, covering upstream up to 2026‑02‑04). To review new upstream work:

```powershell
git fetch upstream
git log --no-merges --format='%h %ad %s' --date=short 8594d31..upstream/main
```

Sync policy (owner's decision): only port upstream changes that fix or genuinely improve a feature this fork already has — do not adopt new upstream features by default. Never port `GenDataToJson` (JSON export of requests to file) or its hotkeys. The upstream PCopy hotkeys (`Ctrl+Alt+Space` / `Ctrl+Alt+X`) are also left out; PCopy is reachable from the context menu.

The README's "Integrate" feature and `http` package were removed in `3fb6855`; the README is out of date on that.
