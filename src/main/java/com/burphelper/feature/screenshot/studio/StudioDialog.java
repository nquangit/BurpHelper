package com.burphelper.feature.screenshot.studio;

import burp.api.montoya.MontoyaApi;
import burp.api.montoya.core.ByteArray;
import burp.api.montoya.http.HttpService;
import burp.api.montoya.http.message.HttpRequestResponse;
import burp.api.montoya.http.message.requests.HttpRequest;
import burp.api.montoya.http.message.responses.HttpResponse;
import burp.api.montoya.ui.editor.EditorOptions;
import burp.api.montoya.ui.editor.HttpRequestEditor;
import burp.api.montoya.ui.editor.HttpResponseEditor;
import com.burphelper.config.ExtensionConfig;
import com.burphelper.feature.screenshot.AnnotationEditor;
import com.burphelper.feature.screenshot.Constants;
import com.burphelper.feature.screenshot.RebuiltCapture;
import com.burphelper.feature.screenshot.ScreenshotUtils;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.AbstractDocument;
import javax.swing.text.DefaultCaret;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Screenshot Studio: hides/masks parts of a COPY of the message, previews it in Burp's own
 * editors and captures those editors, so the image looks exactly like Burp.
 */
public class StudioDialog {
    private static final int GAP = 8;

    private final MontoyaApi api;
    private final ExtensionConfig config;
    private final ScreenshotUtils screenshots;
    private final HttpService service;
    private final String requestText;
    private final String responseText;
    /** The page from the Render tab the Studio was opened on, else null. */
    private final BufferedImage page;
    private final JCheckBox showPage = new JCheckBox("Show the response as the rendered page");

    private Profile profile;
    private HttpRequestEditor requestEditor;
    private HttpResponseEditor responseEditor;
    private JDialog dialog;
    private final JTabbedPane tabs = new JTabbedPane();
    private final JTextField maskText = new JTextField();
    private final LongLines longLines = new LongLines();
    private final TermBoxes omitTerms;
    private final TermBoxes maskTerms;
    private final TermBoxes removeTerms;
    private final JTextField requestLines = new JTextField();
    private final JTextField responseLines = new JTextField();
    private final JLabel summary = new JLabel(" ");
    private final JLabel problems = new JLabel(" ");
    private final List<JLabel> ruleCounts = new ArrayList<>();
    /** What the preview editors hold, to reload only the one that changed. */
    private String shownRequest;
    private String shownResponse;
    private final Timer refresh = new Timer(200, e -> render());

    /**
     * @param page          the rendered page to offer in place of the response text, or null
     * @param responseKnown false when only the page is certain to belong to this request, so the
     *                      response text cannot be shown instead
     */
    public StudioDialog(MontoyaApi api, HttpRequestResponse original, BufferedImage page, boolean responseKnown) {
        this.api = api;
        this.config = new ExtensionConfig(api);
        this.screenshots = new ScreenshotUtils(api);
        this.service = original.request().httpService();
        // ISO-8859-1 maps every byte to one char, so untouched bytes survive the round trip unchanged.
        this.requestText = new String(original.request().toByteArray().getBytes(), StandardCharsets.ISO_8859_1);
        this.responseText = original.response() == null ? null
                : new String(original.response().toByteArray().getBytes(), StandardCharsets.ISO_8859_1);
        this.page = responseText == null ? null : page;
        showPage.setSelected(this.page != null);
        showPage.setEnabled(responseKnown);
        this.profile = Profile.fromJson(config.getStudioProfileJson());
        refresh.setRepeats(false);
        onChange(requestLines, this::schedule);
        onChange(responseLines, this::schedule);
        omitTerms = new TermBoxes();
        maskTerms = new TermBoxes();
        removeTerms = new TermBoxes();
        onChange(maskText, () -> {
            profile.maskText = maskText.getText();
            schedule();
        });
    }

    public void open() {
        SwingUtilities.invokeLater(() -> {
            try {
                build();
                render();
            } catch (Exception ex) {
                api.logging().logToError("Screenshot Studio failed to open: " + ex, ex);
            }
        });
    }

    private void build() {
        requestEditor = api.userInterface().createHttpRequestEditor(EditorOptions.READ_ONLY);
        responseEditor = api.userInterface().createHttpResponseEditor(EditorOptions.READ_ONLY);

        JSplitPane preview = null;
        Component previewComponent = requestEditor.uiComponent();
        if (responseText != null) {
            preview = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, requestEditor.uiComponent(), responseEditor.uiComponent());
            preview.setResizeWeight(0.5);
            previewComponent = preview;
        }
        if (page != null) {
            JSplitPane sides = preview;
            JLabel picture = new JLabel(new ImageIcon(page), SwingConstants.LEFT);
            picture.setVerticalAlignment(SwingConstants.TOP);
            JScrollPane pageView = new JScrollPane(picture);
            Runnable showSide = () -> {
                int divider = sides.getDividerLocation();
                sides.setRightComponent(showPage.isSelected() ? pageView : responseEditor.uiComponent());
                sides.setDividerLocation(divider);
            };
            showSide.run();
            showPage.addActionListener(e -> {
                showSide.run();
                schedule();
            });
        }

        maskText.setText(profile.maskText);
        rebuildTabs();

        JPanel maskRow = new JPanel(new BorderLayout(GAP, 0));
        maskRow.add(new JLabel("Replace masked text with"), BorderLayout.WEST);
        maskRow.add(maskText, BorderLayout.CENTER);
        maskText.setToolTipText("ASCII only: Burp shows headers as ISO-8859-1");

        JPanel left = new JPanel(new BorderLayout(0, GAP));
        left.setBorder(BorderFactory.createEmptyBorder(GAP, GAP, GAP, 0));
        JPanel top = new JPanel(new BorderLayout(0, GAP));
        top.add(maskRow, BorderLayout.NORTH);
        if (page != null) {
            showPage.setToolTipText("Hiding and masking change the request and the response text, not this picture");
            top.add(showPage, BorderLayout.SOUTH);
        }
        left.add(top, BorderLayout.NORTH);
        left.add(tabs, BorderLayout.CENTER);
        left.setPreferredSize(new Dimension(440, 600));

        JSplitPane main = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, previewComponent);
        main.setResizeWeight(0);

        JButton capture = new JButton("Capture");
        capture.addActionListener(e -> capture());
        JButton reset = new JButton("Reset all");
        reset.setToolTipText("Turn every rule and option off and clear the typed text");
        reset.addActionListener(e -> resetAll());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, GAP, 0));
        buttons.add(reset);
        buttons.add(capture);

        problems.setForeground(Color.RED);
        JPanel texts = new JPanel(new GridLayout(2, 1));
        texts.add(summary);
        texts.add(problems);
        JPanel bottom = new JPanel(new BorderLayout(GAP, 0));
        bottom.setBorder(BorderFactory.createEmptyBorder(GAP / 2, GAP, GAP, GAP));
        bottom.add(texts, BorderLayout.CENTER);
        bottom.add(buttons, BorderLayout.EAST);

        JPanel root = new JPanel(new BorderLayout());
        root.add(main, BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);

        Frame owner = api.userInterface().swingUtils().suiteFrame();
        dialog = new JDialog(owner, "Screenshot Studio");
        dialog.setContentPane(root);
        api.userInterface().applyThemeToComponent(root);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setBounds(ScreenshotUtils.usableScreen(owner));
        dialog.setVisible(true);
        if (preview != null) {
            preview.setDividerLocation(0.5);
        }
    }

    private void rebuildTabs() {
        int selected = Math.max(0, tabs.getSelectedIndex());
        tabs.removeAll();
        ruleCounts.clear();
        tabs.addTab("Quick", scroll(buildQuickTab()));
        tabs.addTab("Headers", scroll(buildHeadersTab()));
        tabs.addTab("Lines", scroll(buildLinesTab()));
        tabs.addTab("Rules", scroll(buildRulesTab()));
        tabs.setSelectedIndex(Math.min(selected, tabs.getTabCount() - 1));
    }

    private JPanel buildQuickTab() {
        JPanel tab = column();
        tab.add(heading("Omit text", "Paste exactly what to remove; every occurrence is cut and marked [...]. Each line is matched on its own; lines left empty become one '... [N lines omitted] ...' line."));
        tab.add(omitTerms.tabs);
        tab.add(Box.createVerticalStrut(GAP * 2));
        tab.add(heading("Mask text", "Paste exactly what to hide; every occurrence is replaced with the mask text. Each line is matched on its own."));
        tab.add(maskTerms.tabs);
        tab.add(Box.createVerticalStrut(GAP * 2));
        tab.add(heading("Remove text", "Paste exactly what to delete; every occurrence disappears without a marker, and lines left empty disappear too. Each line is matched on its own; lines with only punctuation, such as '},', are ignored."));
        tab.add(removeTerms.tabs);
        tab.add(Box.createVerticalStrut(GAP));
        tab.add(note("Typed text is not saved: it often holds real tokens. A very long line is shown as a short [pasted #N: ...] label; the full text is used."));
        return tab;
    }

    private JPanel buildHeadersTab() {
        JPanel tab = column();
        JCheckBox noisy = new JCheckBox("Hide noisy browser headers", profile.hideNoisyHeaders);
        noisy.setToolTipText(String.join(", ", Profile.NOISY_HEADERS));
        noisy.addActionListener(e -> {
            profile.hideNoisyHeaders = noisy.isSelected();
            schedule();
        });
        tab.add(left(noisy));
        tab.add(note(String.join(", ", Profile.NOISY_HEADERS)));
        tab.add(Box.createVerticalStrut(GAP));
        addHeaderChecks(tab, "Request headers", requestText, profile.hiddenRequestHeaders);
        if (responseText != null) {
            tab.add(Box.createVerticalStrut(GAP));
            addHeaderChecks(tab, "Response headers", responseText, profile.hiddenResponseHeaders);
        }
        return tab;
    }

    private JPanel buildLinesTab() {
        JPanel tab = column();
        tab.add(heading("Remove lines", "Raw line numbers of the original message, e.g. 5-9, 12. Not saved."));
        tab.add(labeled("Request", requestLines));
        if (responseText != null) {
            tab.add(Box.createVerticalStrut(GAP / 2));
            tab.add(labeled("Response", responseLines));
        }
        tab.add(note("A minified body is one raw line even if the Pretty tab shows many."));
        tab.add(Box.createVerticalStrut(GAP * 2));

        tab.add(heading("Cut long bodies", "Keep only the first lines of each body (0 = keep all)."));
        JSpinner bodyLines = new JSpinner(new SpinnerNumberModel(profile.maxBodyLines, 0, 100000, 1));
        bodyLines.addChangeListener(e -> {
            profile.maxBodyLines = (Integer) bodyLines.getValue();
            schedule();
        });
        tab.add(labeled("Max body lines", bodyLines));
        return tab;
    }

    private JPanel buildRulesTab() {
        JPanel tab = column();
        tab.add(heading("Mask rules", "Off by default. The match count shows how many values each rule masked."));
        List<String> presetNames = Profile.presets().stream().map(r -> r.name).toList();
        for (Rule rule : profile.rules) {
            JCheckBox box = new JCheckBox(rule.name, rule.enabled);
            box.setToolTipText(rule.kind + ": " + rule.pattern + " (" + rule.scope + ")");
            box.addActionListener(e -> {
                rule.enabled = box.isSelected();
                schedule();
            });
            JLabel count = new JLabel();
            ruleCounts.add(count);

            JPanel east = new JPanel(new FlowLayout(FlowLayout.RIGHT, GAP, 0));
            east.add(count);
            if (!presetNames.contains(rule.name)) {
                JButton remove = new JButton("Remove");
                remove.addActionListener(e -> {
                    profile.rules.remove(rule);
                    rebuildTabs();
                    schedule();
                });
                east.add(remove);
            }
            JPanel row = new JPanel(new BorderLayout());
            row.add(box, BorderLayout.CENTER);
            row.add(east, BorderLayout.EAST);
            tab.add(left(row));
        }
        tab.add(Box.createVerticalStrut(GAP));
        JButton add = new JButton("Add regex rule...");
        add.addActionListener(e -> addRegexRule());
        tab.add(left(add));
        return tab;
    }

    private void addHeaderChecks(JPanel parent, String title, String text, Set<String> hidden) {
        List<String> names = MessageTransformer.headerNames(text);
        parent.add(heading(title, names.isEmpty() ? "No headers." : "Tick to hide. Choices are remembered by name."));
        for (String name : names) {
            boolean checked = hidden.stream().anyMatch(name::equalsIgnoreCase);
            JCheckBox box = new JCheckBox(name, checked);
            box.addActionListener(e -> {
                hidden.removeIf(name::equalsIgnoreCase);
                if (box.isSelected()) {
                    hidden.add(name);
                }
                schedule();
            });
            parent.add(left(box));
        }
    }

    private void addRegexRule() {
        JTextField name = new JTextField("Custom rule");
        JTextField pattern = new JTextField(30);
        JSpinner group = new JSpinner(new SpinnerNumberModel(0, 0, 20, 1));
        JComboBox<Rule.Scope> scope = new JComboBox<>(Rule.Scope.values());
        scope.setSelectedItem(Rule.Scope.BOTH);
        JPanel form = new JPanel(new GridLayout(0, 2, GAP, GAP));
        form.add(new JLabel("Name"));
        form.add(name);
        form.add(new JLabel("Regex (matched per line)"));
        form.add(pattern);
        form.add(new JLabel("Group to mask (0 = whole match)"));
        form.add(group);
        form.add(new JLabel("Apply to"));
        form.add(scope);

        if (JOptionPane.showConfirmDialog(dialog, form, "Add regex rule", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION || pattern.getText().isBlank()) {
            return;
        }
        try {
            Pattern.compile(pattern.getText());
        } catch (PatternSyntaxException ex) {
            JOptionPane.showMessageDialog(dialog, "Invalid regex:\n" + ex.getMessage(), "Add regex rule", JOptionPane.ERROR_MESSAGE);
            return;
        }
        profile.rules.add(new Rule(name.getText().isBlank() ? "Custom rule" : name.getText().trim(), Rule.Kind.REGEX,
                pattern.getText(), (Integer) group.getValue(), (Rule.Scope) scope.getSelectedItem(), true));
        rebuildTabs();
        schedule();
    }

    private void resetAll() {
        profile = Profile.defaults();
        maskText.setText(profile.maskText);
        omitTerms.clear();
        maskTerms.clear();
        removeTerms.clear();
        longLines.clear();
        requestLines.setText("");
        responseLines.setText("");
        rebuildTabs();
        schedule();
    }

    private void schedule() {
        refresh.restart();
    }

    /** Re-applies the profile to the original text and refreshes the preview editors. */
    private void render() {
        if (requestEditor == null) {
            return;
        }
        omitTerms.read(profile.omitTerms, profile.omitRequestTerms, profile.omitResponseTerms);
        maskTerms.read(profile.maskTerms, profile.maskRequestTerms, profile.maskResponseTerms);
        removeTerms.read(profile.removeTerms, profile.removeRequestTerms, profile.removeResponseTerms);

        List<String> errors = new ArrayList<>();
        MessageTransformer.Result req = MessageTransformer.transform(requestText, profile, Side.REQUEST,
                ranges(requestLines, "Request lines", errors));
        if (!req.text().equals(shownRequest)) {
            requestEditor.setRequest(HttpRequest.httpRequest(service, latin1(req.text())));
            shownRequest = req.text();
        }
        errors.addAll(req.errors());

        MessageTransformer.Result res = null;
        if (responseText != null) {
            res = MessageTransformer.transform(responseText, profile, Side.RESPONSE,
                    ranges(responseLines, "Response lines", errors));
            if (!res.text().equals(shownResponse)) {
                responseEditor.setResponse(HttpResponse.httpResponse(latin1(res.text())));
                shownResponse = res.text();
            }
            errors.addAll(res.errors());
            if (showPage.isSelected() && !res.text().equals(responseText)) {
                errors.add("The rendered page is a picture: hiding and masking do NOT change it");
            }
            if (!showPage.isSelected()) {
                warnStillShown(errors, hidden(profile.omitRequestTerms, profile.removeRequestTerms), profile.maskRequestTerms, "request", res.text(), "response");
            }
            warnStillShown(errors, hidden(profile.omitResponseTerms, profile.removeResponseTerms), profile.maskResponseTerms, "response", req.text(), "request");
        }

        int ruleMatches = 0;
        for (int i = 0; i < ruleCounts.size() && i < profile.rules.size(); i++) {
            int n = req.matchCounts()[i] + (res == null ? 0 : res.matchCounts()[i]);
            ruleMatches += profile.rules.get(i).enabled ? n : 0;
            ruleCounts.get(i).setText(profile.rules.get(i).enabled ? n + (n == 1 ? " match" : " matches") : "");
        }
        int omitted = req.omittedTerms() + (res == null ? 0 : res.omittedTerms());
        int removed = req.removedTerms() + (res == null ? 0 : res.removedTerms());
        int masked = req.maskedTerms() + (res == null ? 0 : res.maskedTerms());
        summary.setText("Omitted " + omitted + " · removed " + removed + " · masked " + masked + " typed text(s) · rule matches: " + ruleMatches);
        problems.setText(errors.isEmpty() ? " " : String.join(" | ", errors));
        config.setStudioProfileJson(profile.toJson().toString());
    }

    private static List<String> hidden(List<String> omitted, List<String> removed) {
        List<String> all = new ArrayList<>(omitted);
        all.addAll(removed);
        return all;
    }

    private static void warnStillShown(List<String> problems, List<String> omitted, List<String> masked, String side,
                                       String otherText, String otherSide) {
        int n = MessageTransformer.stillShown(omitted, masked, otherText);
        if (n > 0) {
            problems.add(n + " text(s) hidden only in the " + side + " still show in the " + otherSide);
        }
    }

    /** Text areas hold Unicode; the message is seen as ISO-8859-1 chars, so convert typed text the same way. */
    private static void setTerms(List<String> target, String typed) {
        target.clear();
        for (String line : typed.split("\n")) {
            target.add(new String(line.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1));
        }
    }

    private static List<int[]> ranges(JTextField field, String label, List<String> problems) {
        try {
            return MessageTransformer.parseRanges(field.getText());
        } catch (IllegalArgumentException ex) {
            problems.add(label + ": " + ex.getMessage());
            return List.of();
        }
    }

    private void capture() {
        if (refresh.isRunning()) {
            refresh.stop();
            render();
        }
        // Let the editors lay out the latest text before painting them.
        SwingUtilities.invokeLater(this::captureNow);
    }

    /** Captures the edited copy the same way as Full Req/Res: rebuilt editors in a hidden screen-wide window. */
    private void captureNow() {
        HttpRequestResponse edited = HttpRequestResponse.httpRequestResponse(requestEditor.getRequest(),
                responseText == null ? null : responseEditor.getResponse());
        String target = MessageTransformer.transformTarget(targetOf(service), profile);
        new RebuiltCapture(api, screenshots).capture(edited, true, null, showPage.isSelected() ? Constants.RENDER_TAB : null, showPage.isSelected() ? page : null, image -> {
            if (image == null) {
                JOptionPane.showMessageDialog(dialog, "Capture failed, see the extension's Errors tab.", "Screenshot Studio",
                        JOptionPane.ERROR_MESSAGE);
                return;
            }
            new AnnotationEditor(api, screenshots.addTargetBar(image, target)).launch();
            // Done with the Studio once the image is in the annotation editor; on failure it stays open.
            refresh.stop();
            dialog.dispose();
        });
    }

    public static String targetOf(HttpService s) {
        boolean defaultPort = (s.secure() && s.port() == 443) || (!s.secure() && s.port() == 80);
        return (s.secure() ? "https" : "http") + "://" + s.host() + (defaultPort ? "" : ":" + s.port());
    }

    private static ByteArray latin1(String text) {
        return ByteArray.byteArray(text.getBytes(StandardCharsets.ISO_8859_1));
    }

    /** The boxes of one Quick option: text for both sides, for the request only and for the response only. */
    private final class TermBoxes {
        private final JTextArea both = new JTextArea(10, 20);
        private final JTextArea request = new JTextArea(10, 20);
        private final JTextArea response = new JTextArea(10, 20);
        final JTabbedPane tabs = new JTabbedPane();

        TermBoxes() {
            for (JTextArea area : List.of(both, request, response)) {
                ((AbstractDocument) area.getDocument()).setDocumentFilter(longLines);
                onChange(area, StudioDialog.this::schedule);
            }
            tabs.addTab("Both", areaScroll(both));
            tabs.addTab("Request", areaScroll(request));
            if (responseText != null) {
                tabs.addTab("Response", areaScroll(response));
            }
            left(tabs);
        }

        void read(List<String> bothTerms, List<String> requestTerms, List<String> responseTerms) {
            read(0, "Both", both, bothTerms);
            read(1, "Request", request, requestTerms);
            if (responseText != null) {
                read(2, "Response", response, responseTerms);
            }
        }

        /** The title counts the texts, so one on a tab out of sight is not forgotten. */
        private void read(int tab, String title, JTextArea area, List<String> terms) {
            setTerms(terms, longLines.expand(area.getText()));
            long n = terms.stream().filter(t -> !t.isEmpty()).count();
            tabs.setTitleAt(tab, n == 0 ? title : title + " (" + n + ")");
        }

        void clear() {
            both.setText("");
            request.setText("");
            response.setText("");
        }
    }

    // --- small layout helpers -------------------------------------------------------------

    private static JPanel column() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(GAP, GAP, GAP, GAP));
        return p;
    }

    private static JScrollPane scroll(JPanel content) {
        // Keep content at the top and as wide as the tab, so hint text wraps instead of overflowing.
        JPanel holder = new WidthTrackingPanel();
        holder.add(content, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(holder, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.getVerticalScrollBar().setUnitIncrement(16);
        return sp;
    }

    private static JComponent heading(String title, String hint) {
        JPanel p = column();
        p.setBorder(BorderFactory.createEmptyBorder(0, 0, GAP / 2, 0));
        JLabel t = new JLabel(title);
        t.setFont(t.getFont().deriveFont(Font.BOLD));
        p.add(left(t));
        if (hint != null) {
            p.add(note(hint));
        }
        // No height cap: a wrapped hint needs more than one line.
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    /** Wrapped hint text. Burp disables HTML in labels, so a read-only text area does the wrapping. */
    private static JComponent note(String text) {
        JTextArea t = new JTextArea();
        // Else the caret at the end of the last hint scrolls the tab down when it opens.
        ((DefaultCaret) t.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        t.setText(text);
        t.setEditable(false);
        t.setFocusable(false);
        t.setLineWrap(true);
        t.setWrapStyleWord(true);
        t.setOpaque(false);
        t.setBorder(BorderFactory.createEmptyBorder());
        t.setFont(UIManager.getFont("Label.font"));
        t.setForeground(UIManager.getColor("Label.disabledForeground"));
        t.setAlignmentX(Component.LEFT_ALIGNMENT);
        return t;
    }

    private static JComponent areaScroll(JTextArea area) {
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, area.getFont().getSize()));
        JScrollPane sp = new JScrollPane(area);
        sp.setPreferredSize(new Dimension(380, area.getPreferredSize().height + 8));
        return left(sp);
    }

    private static JComponent labeled(String label, JComponent field) {
        JPanel row = new JPanel(new BorderLayout(GAP, 0));
        JLabel l = new JLabel(label);
        l.setPreferredSize(new Dimension(110, l.getPreferredSize().height));
        row.add(l, BorderLayout.WEST);
        row.add(field, BorderLayout.CENTER);
        return left(row);
    }

    /** Left-aligns a component in a BoxLayout column and lets it grow only horizontally. */
    private static JComponent left(JComponent c) {
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
        return c;
    }

    private static final class WidthTrackingPanel extends JPanel implements Scrollable {
        WidthTrackingPanel() {
            super(new BorderLayout());
        }

        public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 16; }
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height; }
        public boolean getScrollableTracksViewportWidth() { return true; }
        public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private static void onChange(JTextComponent field, Runnable action) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { action.run(); }
            public void removeUpdate(DocumentEvent e) { action.run(); }
            public void changedUpdate(DocumentEvent e) { action.run(); }
        });
    }
}
