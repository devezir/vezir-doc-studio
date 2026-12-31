package com.vezir.docstudio.engine;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ToneAdjusterTest {

    @Test
    public void zeroDeltaIsNoOp() {
        int[] pixels = new int[]{0xFF808080, 0x80204060};
        ToneAdjuster.applyBrightnessContrastInPlace(pixels, 2, 1, 0);
        assertEquals(0xFF808080, pixels[0]);
        assertEquals(0x80204060, pixels[1]);
    }

    @Test
    public void positiveBrightensNegativeDarkensAndPreservesAlpha() {
        int[] bright = new int[]{0x7F808080, 0xFFF0F0F0};
        ToneAdjuster.applyBrightnessContrastInPlace(bright, 2, 1, 25);
        assertEquals(0x7F, (bright[0] >>> 24) & 0xFF);
        assertTrue(((bright[0] >> 16) & 0xFF) > 128);
        assertEquals(255, (bright[1] >> 16) & 0xFF);

        int[] dark = new int[]{0xAB808080, 0xFF101010};
        ToneAdjuster.applyBrightnessContrastInPlace(dark, 2, 1, -25);
        assertEquals(0xAB, (dark[0] >>> 24) & 0xFF);
        assertTrue(((dark[0] >> 16) & 0xFF) < 128);
        assertEquals(0, (dark[1] >> 16) & 0xFF);
    }
}
