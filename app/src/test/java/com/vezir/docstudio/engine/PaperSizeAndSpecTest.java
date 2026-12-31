package com.vezir.docstudio.engine;

import com.vezir.docstudio.model.PageSizeSpec;
import com.vezir.docstudio.model.PaperSize;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class PaperSizeAndSpecTest {

    @Test
    public void cmAndPtRoundTrip() {
        float pt = PaperSize.cmToPt(21.0f);
        assertEquals(21.0f, PaperSize.ptToCm(pt), 0.01f);
    }

    @Test
    public void matchesKnownPresetsAndRejectsCustomSizes() {
        assertEquals(PaperSize.A4, PaperSize.matchPreset(PaperSize.A4.widthPt(), PaperSize.A4.heightPt()));
        assertEquals(PaperSize.A4, PaperSize.matchPreset(PaperSize.A4.heightPt(), PaperSize.A4.widthPt()));
        assertNull(PaperSize.matchPreset(PaperSize.cmToPt(17.3f), PaperSize.cmToPt(24.9f)));
    }

    @Test
    public void pageSizeSpecResolvesForOrientation() {
        PageSizeSpec a4 = PageSizeSpec.ofPreset(PaperSize.A4);
        float[] portrait = a4.resolveForOrientation(false);
        float[] landscape = a4.resolveForOrientation(true);
        assertEquals(PaperSize.A4.widthPt(), portrait[0], 0.1f);
        assertEquals(PaperSize.A4.heightPt(), portrait[1], 0.1f);
        assertEquals(PaperSize.A4.heightPt(), landscape[0], 0.1f);
        assertEquals(PaperSize.A4.widthPt(), landscape[1], 0.1f);
    }
}
