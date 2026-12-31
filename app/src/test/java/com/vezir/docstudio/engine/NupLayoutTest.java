package com.vezir.docstudio.engine;

import com.vezir.docstudio.model.PaperSize;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class NupLayoutTest {

    @Test
    public void sheetOrientationFollowsNupMode() {
        float w = PaperSize.A4.widthPt();
        float h = PaperSize.A4.heightPt();

        float[] s1 = PageGeometry.resolveNupSheetSizePt(1, w, h);
        assertEquals(w, s1[0], 0.01f);
        assertEquals(h, s1[1], 0.01f);

        float[] s2 = PageGeometry.resolveNupSheetSizePt(2, w, h);
        assertTrue("2-up should be landscape", s2[0] > s2[1]);
        assertEquals(h, s2[0], 0.01f);
        assertEquals(w, s2[1], 0.01f);

        float[] s4 = PageGeometry.resolveNupSheetSizePt(4, h, w);
        assertTrue("4-up should be portrait", s4[1] > s4[0]);
        assertEquals(w, s4[0], 0.01f);
        assertEquals(h, s4[1], 0.01f);
    }

    @Test
    public void slotsAreValidNonOverlappingAndInsideMargins() {
        float margin = 18f;
        float gap = 12f;

        float[] s2 = PageGeometry.resolveNupSheetSizePt(2, PaperSize.A4.widthPt(), PaperSize.A4.heightPt());
        List<PageGeometry.FitRect> twoSlots = PageGeometry.computeNupSlots(2, s2[0], s2[1], margin, gap);
        assertEquals(2, twoSlots.size());
        assertSlotsValid(twoSlots, s2[0], s2[1], margin);

        float[] s4 = PageGeometry.resolveNupSheetSizePt(4, PaperSize.A4.widthPt(), PaperSize.A4.heightPt());
        List<PageGeometry.FitRect> fourSlots = PageGeometry.computeNupSlots(4, s4[0], s4[1], margin, gap);
        assertEquals(4, fourSlots.size());
        assertSlotsValid(fourSlots, s4[0], s4[1], margin);

        List<PageGeometry.FitRect> oneSlot = PageGeometry.computeNupSlots(1, s4[0], s4[1], margin, gap);
        assertEquals(1, oneSlot.size());
        assertSlotsValid(oneSlot, s4[0], s4[1], margin);
    }

    private static void assertSlotsValid(List<PageGeometry.FitRect> slots, float sheetW, float sheetH, float margin) {
        for (int i = 0; i < slots.size(); i++) {
            PageGeometry.FitRect a = slots.get(i);
            assertTrue(a.w > 0f && a.h > 0f);
            assertTrue(a.x >= margin - 0.01f);
            assertTrue(a.y >= margin - 0.01f);
            assertTrue(a.x + a.w <= sheetW - margin + 0.01f);
            assertTrue(a.y + a.h <= sheetH - margin + 0.01f);
            for (int j = i + 1; j < slots.size(); j++) {
                PageGeometry.FitRect b = slots.get(j);
                boolean separated = (a.x + a.w <= b.x + 0.01f)
                        || (b.x + b.w <= a.x + 0.01f)
                        || (a.y + a.h <= b.y + 0.01f)
                        || (b.y + b.h <= a.y + 0.01f);
                assertTrue("Slots " + i + " and " + j + " overlap", separated);
            }
        }
    }
}
