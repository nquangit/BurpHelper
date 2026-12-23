package com.burphelper.feature.screenshot.studio;

import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shows each very long inserted line as a short label and keeps the text here. Swing measures a whole line on
 * every repaint (caret blink included), so a line of some 100 KB in a text area freezes all of Burp.
 * Labels are edited as one unit, so what is typed can never leave half a label that matches nothing.
 * shortcut: only inserted text is checked, so a line built from many shorter pastes is not folded.
 */
final class LongLines extends DocumentFilter {
    static final int LIMIT = 2000;
    private static final Pattern LABEL = Pattern.compile("\\[pasted #(\\d+): ");

    private record Fold(String label, String text) {
    }

    private final List<Fold> folds = new ArrayList<>();

    String fold(String text) {
        if (text == null || text.length() <= LIMIT) {
            return text;
        }
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.length() > LIMIT) {
                String label = String.format("[pasted #%d: %s...%s, %,d chars]", folds.size() + 1,
                        line.substring(0, 12), line.substring(line.length() - 6), line.length());
                folds.add(new Fold(label, line));
                lines[i] = label;
            }
        }
        return String.join("\n", lines);
    }

    /** The text with every label replaced by what was pasted. */
    String expand(String shown) {
        StringBuilder result = new StringBuilder();
        int from = 0;
        for (int[] at : labels(shown)) {
            result.append(shown, from, at[0]).append(folds.get(at[2]).text);
            from = at[1];
        }
        return result.append(shown, from, shown.length()).toString();
    }

    void clear() {
        folds.clear();
    }

    /** {start, end, index in folds} of each label. */
    private List<int[]> labels(String shown) {
        List<int[]> result = new ArrayList<>();
        if (folds.isEmpty()) {
            return result;
        }
        Matcher m = LABEL.matcher(shown);
        for (int from = 0; m.find(from); ) {
            from = m.end();
            // Longer numbers are not ours, and would not fit an int.
            int index = m.group(1).length() > 9 ? -1 : Integer.parseInt(m.group(1)) - 1;
            if (index >= 0 && index < folds.size() && shown.startsWith(folds.get(index).label, m.start())) {
                from = m.start() + folds.get(index).label.length();
                result.add(new int[]{m.start(), from, index});
            }
        }
        return result;
    }

    @Override
    public void insertString(FilterBypass fb, int offset, String text, AttributeSet attrs) throws BadLocationException {
        replace(fb, offset, 0, text, attrs);
    }

    @Override
    public void remove(FilterBypass fb, int offset, int length) throws BadLocationException {
        replace(fb, offset, length, null, null);
    }

    @Override
    public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attrs) throws BadLocationException {
        int start = offset;
        int end = offset + length;
        for (int[] label : labels(fb.getDocument().getText(0, fb.getDocument().getLength()))) {
            if (length == 0 && offset > label[0] && offset < label[1]) {
                start = end = label[1];
            } else if (length > 0 && offset < label[1] && offset + length > label[0]) {
                start = Math.min(start, label[0]);
                end = Math.max(end, label[1]);
            }
        }
        fb.replace(start, end - start, fold(text), attrs);
    }
}
