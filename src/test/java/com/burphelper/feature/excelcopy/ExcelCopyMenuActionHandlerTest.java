package com.burphelper.feature.excelcopy;

import java.time.ZonedDateTime;
import java.util.List;
import junit.framework.TestCase;

public class ExcelCopyMenuActionHandlerTest extends TestCase {
    public void testByTimeComparesInstantsAndKeepsTies() {
        // 10:00+07:00 is 03:00Z, the earliest although its clock reads latest.
        List<String> items = List.of("a 2026-01-01T05:00Z", "b 2026-01-01T10:00+07:00", "c 2026-01-01T05:00Z");

        assertEquals("bac", order(items, false));
        assertEquals("acb", order(items, true));
    }

    private static String order(List<String> items, boolean newestFirst) {
        StringBuilder order = new StringBuilder();
        ExcelCopyMenuActionHandler.byTime(items, item -> ZonedDateTime.parse(item.substring(2)), newestFirst)
                .forEach(item -> order.append(item.charAt(0)));
        return order.toString();
    }
}
