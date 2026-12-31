package com.vezir.docstudio.engine;

import com.vezir.docstudio.model.OcrWord;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PageGeometryTest {

    @Test
    public void computeFitCentersPortraitInsideSquare() {
        PageGeometry.FitRect fit = PageGeometry.computeFit(500f, 1000f, 1000f, 1000f);
        assertEquals(1.0f, fit.scale, 0.001f);
        assertEquals(250f, fit.x, 0.5f);
        assertEquals(0f, fit.y, 0.5f);
        assertEquals(500f, fit.w, 0.5f);
        assertEquals(1000f, fit.h, 0.5f);
    }

    @Test
    public void transformNormalizedBoxHandlesFullCircleAnd90Degrees() {
        OcrWord w = new OcrWord("TEST", 0.1f, 0.2f, 0.3f, 0.4f);
        OcrWord same = PageGeometry.transformNormalizedBox(w, 360);
        assertEquals(0.1f, same.x0, 0.001f);
        assertEquals(0.2f, same.y0, 0.001f);

        OcrWord rot90 = PageGeometry.transformNormalizedBox(w, 90);
        assertTrue(rot90.x0 >= 0f && rot90.x1 <= 1f && rot90.y0 >= 0f && rot90.y1 <= 1f);
        assertEquals(0.6f, rot90.x0, 0.01f);
        assertEquals(0.1f, rot90.y0, 0.01f);
    }

    @Test
    public void mapBoxToPdfRectConvertsTopLeftToBottomLeft() {
        OcrWord w = new OcrWord("HI", 0.0f, 0.0f, 0.5f, 0.25f);
        PageGeometry.FitRect fit = new PageGeometry.FitRect(10f, 20f, 200f, 400f, 1f);
        PageGeometry.PdfWordRect r = PageGeometry.mapBoxToPdfRect(w, fit, 440f);
        assertEquals(10f, r.x, 0.5f);
        assertEquals(100f, r.width, 0.5f);
        assertEquals(100f, r.height, 0.5f);
        assertTrue(r.baselineY > 0f && r.baselineY < 440f);
    }
}
