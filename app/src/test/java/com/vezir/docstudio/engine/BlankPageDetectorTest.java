package com.vezir.docstudio.engine;

import org.junit.Test;
import java.util.Arrays;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BlankPageDetectorTest {

    @Test
    public void detectsCompletelyWhitePageAsBlank() {
        int w = 200;
        int h = 200;
        int[] argb = new int[w * h];
        Arrays.fill(argb, 0xFFFFFFFF);
        assertTrue(BlankPageDetector.isBlankPixels(argb, w, h, BlankPageDetector.DEFAULT_MAX_DARK_RATIO));
    }

    @Test
    public void toleratesTinyDustSpeckOnBlankPage() {
        int w = 200;
        int h = 200;
        int[] argb = new int[w * h];
        Arrays.fill(argb, 0xFFFAFAFA);
        argb[10 * w + 10] = 0xFF000000;
        argb[10 * w + 11] = 0xFF000000;
        assertTrue(BlankPageDetector.isBlankPixels(argb, w, h, BlankPageDetector.DEFAULT_MAX_DARK_RATIO));
    }

    @Test
    public void rejectsPageWithTextBlock() {
        int w = 200;
        int h = 200;
        int[] argb = new int[w * h];
        Arrays.fill(argb, 0xFFFFFFFF);
        for (int y = 40; y < 60; y++) {
            for (int x = 40; x < 100; x++) {
                argb[y * w + x] = 0xFF202020;
            }
        }
        assertFalse(BlankPageDetector.isBlankPixels(argb, w, h, BlankPageDetector.DEFAULT_MAX_DARK_RATIO));
    }
}
