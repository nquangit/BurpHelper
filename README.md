# BurpHelper Extension

BurpHelper is a Burp Suite extension (Montoya API) that speeds up pentest workflows: annotated screenshots of request/response editors, copying requests to Excel (PCopy), copying/pasting authentication tokens between requests and applying `Set-Cookie` values to a request.

---

## Architecture Overview

Everything lives under `com.burphelper`:

*   **`BurpHelper`**: entry point implementing Montoya's `BurpExtension`. Registers the context menu, hotkeys and the **BurpHelper** suite tab.
*   **`config.ExtensionConfig`**: typed accessors over Montoya persistence: project data for Copy Authentication, user preferences for screenshot settings and hotkeys. `config.HotkeyAction` lists everything that can have a hotkey.
*   **`gui`**: `ContextMenu` (all context-menu items and hotkey handlers), `Hotkeys` / `HotkeysPanel` (registration and settings tab), `UserInterface` (suite tab), `CopyAuthenticationPanel` / `CopyAuthenticationDesign` (settings panel).
*   **`feature`**:
    *   `screenshot`: capture + annotation editor; `screenshot/studio` is Screenshot Studio (hide/mask on a copy, then capture); `screenshot/legacy` keeps the older screenshot flow (incl. original vs. edited request).
    *   `excelcopy`: PCopy formatting for Excel.
    *   `request`: authentication copy/paste, apply cookie change.

---

## Features & Usage

### 1. Screenshot & Annotation
Context menu **Screenshot**:
*   **Annotate Component (Normal)** – `Ctrl+Shift+S`: the request and response editors as Burp shows them (tabs, text, search bar), tall enough to show all the text, with the `Target:` line at the top right. Burp 2026.12 already uses `Ctrl+Shift+S`: pick another one in **Hotkeys** (section 5) or use the menu.
*   **Annotate Full Req/Res (Full)** – `Ctrl+Shift+Space`: the same image as Annotate Component cut down to the text panes (line numbers and text, no tabs or search bar), request and response side by side, with the `Target:` line at the top right.
*   Both rebuild the message in fresh Burp editors inside a hidden, screen-wide window and capture those, so the image does not depend on how wide or tall the panes are on screen. They show the tab selected on screen for each side (Pretty, Raw, Hex, Render). On **Render** the image holds the whole page as Burp has drawn it, so wait until the page shows before capturing (Burp first shows it blank).

*   **Studio (hide/mask, then capture)…**: works on a *copy* of the selected request/response (the original is never changed) and previews it in Burp's own editors, so the image looks exactly like Burp. The window opens full screen; options sit in tabs on the left:
    *   **Quick**: paste exactly what to hide. **Omit text** cuts out every occurrence of the pasted text and leaves `[...]` in its place, so the screenshot never passes for the original message (lines left empty collapse into one `... [N lines omitted] ...` line); **Mask text** replaces every occurrence with the mask text (also in the Target line); **Remove text** deletes every occurrence and leaves **no marker**, lines left empty included (lines with only punctuation, such as `},`, are ignored), so use Omit when the reader must see that something was cut. Each box has tabs **Both**, **Request** and **Response**: text on the last two is hidden on that side only (Studio warns in red when it still shows on the other side; the Target line follows Both and Request). A multi-line paste is matched line by line. A line longer than 2,000 characters is shown as a short `[pasted #1: …]` label, so huge pastes do not freeze Burp; the full text is still used, and the label is deleted as one piece. Typed text is **not saved**, since it usually holds real tokens.
    *   **Headers**: tick headers of this message, or "Noisy browser headers" (`Sec-Fetch-*`, `Sec-Ch-Ua*`, `Accept*`, `Priority`, `Upgrade-Insecure-Requests`, `Connection`).
    *   **Lines**: remove lines by original raw line number (e.g. `5-9, 12`), collapsed into `... [N lines hidden] ...`; **Max body lines** cuts long bodies.
    *   **Rules** (masks use the text in **Replace masked text with**, ASCII, default `[REDACTED]`). Built-in rules: Authorization, Proxy-Authorization, Cookie, Set-Cookie headers; Bearer token, JWT, password, API key/token and session ID fields. Add your own regex rules (with capture group and request/response scope). Each enabled rule shows its match count.
    *   **Every rule and option is off by default.** Settings are remembered per user (across projects), except the typed text and line ranges; **Reset all** turns everything off and clears the boxes.
    *   **Rendered response**: put the response on Burp's **Render** tab, wait for the page, then open Studio from there. **Show the response as the rendered page** switches between the page and the text. The page is captured as it looks on half of a full screen, however narrow the pane is, and only one screenful from where you scrolled to (the same goes for the other captures on the Render tab). The page is a picture: hiding and masking change the request, **not the page** (Studio warns in red when a rule would have changed the response). The Render tab inside Studio itself does not work: Burp does not render in editors made by extensions.
    *   **Capture** captures the edited copy like **Annotate Full Req/Res** (text panes only), adds one `Target: https://host[:port]` line at the top right (like Repeater) and opens the annotation editor; the Studio window then closes (it stays open if the capture fails).

All of them open the annotation editor: **Rect (R)**, **Line (L)**, **Highlight (H)**, **Colour (X)**, **Undo (Ctrl+Z)**, **Border** (black frame around the whole image, 1–10 px; off by default, the last used on/off and size are remembered), then **Copy (Ctrl+C)** to clipboard or **Save (Ctrl+S)** as PNG. The editor closes after Copy/Save. The caret, selection and current-line shade are left out of every capture. Full Req/Res and Studio captures follow the content, not the pane on screen: each side is as wide as its longest line and as tall as its text, and a line longer than 120 characters wraps there (or at the pane width, if wider) when line wrapping is on.

Context menu **Screenshot (Legacy)**: **Normal**, **Full**, and in the Proxy tool also **Full - Edited Request** / **Full - Original Request**.

### 2. PCopy (Excel Copy)
*   Right-click one or more requests (HTTP history, other tables, or a message editor) → **PCopy** → **PCopy has body** / **PCopy no body**.
*   Each request becomes one tab-separated row (path, request, response, request body, response body, …) ready to paste into Excel. Multiple selected requests produce multiple rows. With more than one selected, a popup asks for the row order: **As listed by Burp**, **Oldest first** or **Newest first** (by the time the request was sent; offered only when Burp has that time for every selected request).
*   Binary bodies are replaced with `[BINARY DATA]` (multipart structure is kept), cells are cut at 29,000 characters (Excel's limit is 32,767), and "no body" writes `REDACTED` in place of bodies.
*   Cells show the message as it is, HTML included. When a cell holds `<` or starts like a formula or number, Excel gets typed text cells, which replace the formatting of the cells you paste into; to keep a template's look, paste into an empty sheet first, then copy from there and paste values only.

### 3. Copy / Paste Authentication
*   Configure in the **BurpHelper** suite tab → **Copy Authentication**:
    *   **Cookie/Authorization header**: copy the `Cookie` and `Authorization` headers, plus any extra headers listed (comma-separated) in the custom header field.
    *   **Body Authentication handle**: enable, choose body type and a dotted key path (e.g. `data.token`). Only `json` is currently implemented.
    *   Click **Save**.
*   **Copy Authentication** – `Ctrl+Shift+C`: copy the configured values from the selected request.
*   **Paste Authentication** – `Ctrl+Shift+V` (taken by Burp 2026.12's *Paste from history*; pick another one in **Hotkeys**): replace those headers / JSON fields in the request in the current editor. Only the configured headers are taken from the clipboard (other lines are ignored), and the JSON field only when Body Authentication is enabled. Copy leaves the clipboard untouched when the request has none of them.

### 4. Apply Cookie Change
*   **Apply Cookie Change** – `Ctrl+Shift+X` (in a message editor): merges the response's `Set-Cookie` values into the request's `Cookie` header.

### 5. Hotkeys
**BurpHelper** suite tab → **Hotkeys**: every capture (Component, Full, Studio, Legacy), both PCopy actions, Copy/Paste Authentication and Apply Cookie Change can have its own hotkey. Click a box and press the combination; **Clear** removes it, **Restore defaults** brings back the ones named above (the others have none). Changes apply at once, show in the context menu and are kept per user, for all projects.
*   A hotkey must include `Ctrl`: Burp accepts others such as `F8` or `Alt+Q` but never fires them.
*   The status next to each box turns red when Burp or another extension already uses the combination, so it does not work.
*   Hotkeys work inside HTTP message editors; Studio and PCopy also on the rows selected in a table (Proxy history, Organizer, …). On the **Render** tab, click in the request pane first: the rendered page takes no keyboard focus, so Burp fires no hotkey from it.

---

## Build & Installation

### Prerequisites
*   JDK 21 or higher
*   Maven 3.x

### Building
```bash
mvn -B -ntp package
```
The maintainer builds in WSL (`wsl -d kali-linux -e bash -lc 'cd <repo> && mvn -B -ntp package'`). `build.ps1` is a legacy Windows script (hardcoded JDK and NetBeans Maven paths).

### Download
Every release on the GitHub **Releases** page carries the ready-to-load `BurpHelper.jar` (the version is in the release tag) and its checksum in `SHA256SUMS.txt`.

### CI and releases
*   **CI** (`.github/workflows/ci.yml`): every push to `main` and every pull request builds and runs the tests with JDK 21; the JAR is kept as a workflow artifact.
*   **Release** (`.github/workflows/release.yml`): pushing a tag `vMAJOR.MINOR.PATCH` on `main` builds with that version (the tag overrides `pom.xml`), runs the tests and publishes a GitHub release with `BurpHelper.jar`, `SHA256SUMS.txt` and generated notes:
    ```bash
    git tag -a v1.11.0 -m "BurpHelper v1.11.0" && git push origin v1.11.0
    ```
*   **Release notes** come from the merged pull requests (title, author, new contributors), so every change goes through a pull request: work on a branch `<type>/<short-name>` (`feat`, `fix`, `docs`, `refactor`, `test`, `chore`), one topic per pull request, and give it a title users can read.

### Loading into Burp Suite
1.  **Extensions** → **Installed** → **Add**.
2.  Extension type: **Java**.
3.  Select `target/BurpHelper-<version>-jar-with-dependencies.jar` (version from `pom.xml` for local builds, from the tag for releases).

---

## License & Credits
Copyright @nquangit. Originally forked from ScreenShort by @toancse; now developed independently.
