package com.credithc.sync.util;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class BizDatesTest {

    @Test
    public void parseAndNeighbors() {
        assertEquals("2026-10-11", BizDates.format(BizDates.parse("2026-10-11")));
        assertEquals("2026-10-10", BizDates.format(BizDates.prev(BizDates.parse("2026-10-11"))));
        assertEquals("2026-10-12", BizDates.format(BizDates.next(BizDates.parse("2026-10-11"))));
    }

    @Test
    public void windowStart() {
        java.time.LocalDate d = BizDates.parse("2026-10-26");
        assertEquals("2026-10-26", BizDates.format(BizDates.windowStart(d, 1)));
        assertEquals("2026-10-25", BizDates.format(BizDates.windowStart(d, 2)));
        assertEquals("2026-10-24", BizDates.format(BizDates.windowStart(d, 3)));
    }

    @Test
    public void acceptsTimestampPrefix() {
        assertEquals("2026-10-11", BizDates.format(BizDates.parse("2026-10-11 08:00:00")));
    }

    @Test
    public void dayBounds() {
        assertTrue(BizDates.dayEndExclusiveEpochMs("2026-10-11") - BizDates.dayStartEpochMs("2026-10-11")
                == 24L * 3600 * 1000);
    }

    @Test
    public void backfillRange() {
        List<String> days = BizDates.range("2026-10-01", "2026-10-03");
        assertEquals(3, days.size());
        assertEquals("2026-10-01", days.get(0));
        assertEquals("2026-10-03", days.get(2));
    }

    @Test(expected = IllegalArgumentException.class)
    public void badRange() {
        BizDates.range("2026-10-03", "2026-10-01");
    }
}
