package com.burphelper.feature.screenshot.studio;

import junit.framework.TestCase;

import javax.swing.text.PlainDocument;

public class LongLinesTest extends TestCase {
    private final LongLines folds = new LongLines();
    private final PlainDocument doc = new PlainDocument();
    private final String huge = "eyJhbGci\uD83D\uDE00[pasted #1: ".repeat(50_000);

    @Override
    protected void setUp() {
        doc.setDocumentFilter(folds);
    }

    private String shown() throws Exception {
        return doc.getText(0, doc.getLength());
    }

    public void testLongLinesAreShownShortAndExpandToExactlyWhatWasPasted() throws Exception {
        String other = "x".repeat(LongLines.LIMIT + 1);
        String pasted = "short\n" + huge + "\n\n" + other + "\n" + "y".repeat(LongLines.LIMIT);
        doc.replace(0, 0, pasted, null);
        doc.insertString(0, "a [pasted #7: b ", null);

        assertTrue(shown().length() < LongLines.LIMIT + 300);
        assertEquals("a [pasted #7: b " + pasted, folds.expand(shown()));
    }

    public void testALabelIsRemovedWholeAndCannotBeTypedInto() throws Exception {
        doc.insertString(0, "a" + huge.substring(1) + "\nend", null);
        int labelEnd = shown().indexOf('\n');

        doc.insertString(5, "Z", null);
        assertEquals("a" + huge.substring(1) + "Z\nend", folds.expand(shown()));

        doc.remove(labelEnd - 1, 1);
        assertEquals("Z\nend", shown());
    }

    public void testClearedFoldsLeaveNothingToExpand() throws Exception {
        doc.insertString(0, huge, null);
        doc.remove(0, doc.getLength());
        folds.clear();
        doc.insertString(0, "plain", null);
        assertEquals("plain", folds.expand(shown()));
    }
}
