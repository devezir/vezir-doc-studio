package com.vezir.docstudio.engine;

import org.junit.Test;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;

public class PageRangeParserTest {

    @Test
    public void parsesMixedRangesSinglesReversedAndDuplicates() {
        Set<Integer> res = PageRangeParser.parse0Based("1-3, 2, 7, 10-8, 20", 12);
        Set<Integer> expected = new LinkedHashSet<>(Arrays.asList(0, 1, 2, 6, 7, 8, 9));
        assertEquals(expected, res);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsEmptyExpression() {
        PageRangeParser.parse0Based("   ", 10);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNonNumericToken() {
        PageRangeParser.parse0Based("1-a", 10);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsOutOfBoundsOnlyRange() {
        PageRangeParser.parse0Based("15-20", 10);
    }
}
