package com.ayubase6.app;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import org.junit.Test;

public class OccasionRulesTest {
    private final LocalDate d = LocalDate.of(2026, 12, 20);
    @Test public void dates() {
        assertTrue(OccasionRules.active("12-Dec-2026", "31-Dec-2026", d));
        assertTrue(OccasionRules.active("12-DEC-2026", "20-dec-2026", d));      // both ends included
        assertFalse(OccasionRules.active("21-Dec-2026", "31-Dec-2026", d));
        assertFalse(OccasionRules.active("12-Dec-2026", "19-Dec-2026", d));
        assertFalse(OccasionRules.active("2026-12-12", "31-Dec-2026", d));     // only DD-MMM-YYYY
        assertTrue(OccasionRules.notEnded("20-Dec-2026", d));
        assertFalse(OccasionRules.notEnded("19-Dec-2026", d));
    }
    @Test public void names() {
        assertTrue(OccasionRules.folderOk("christmas"));
        assertFalse(OccasionRules.folderOk("../x"));
        assertTrue(OccasionRules.imageName("christmas-1.png"));
        assertFalse(OccasionRules.imageName("a/b.png"));
    }
}
