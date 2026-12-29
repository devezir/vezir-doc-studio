package com.vezir.docstudio.ui.editor;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EditorSessionStateTest {

    @Test
    public void needsRasterSaveOnlyWhenRasterOrCornersModified() {
        assertFalse(EditorSessionState.needsRasterSave(false, false));
        assertTrue(EditorSessionState.needsRasterSave(true, false));
        assertTrue(EditorSessionState.needsRasterSave(false, true));
    }

    @Test
    public void rotationNormalizationAndAccumulation() {
        assertEquals(270, EditorSessionState.applyNonRasterRotation(180, 90));
        assertEquals(0, EditorSessionState.applyNonRasterRotation(270, 90));
        assertEquals(90, EditorSessionState.applyBakedRotation(180, 90, 180));
        assertEquals(270, EditorSessionState.normalizeDegrees(-90));
    }

    @Test
    public void computeBakedDimensionsSwapsOnQuarterTurnAndUsesCropRatio() {
        float[] swapped = EditorSessionState.computeBakedDimensions(595f, 842f, 90, false, 1000, 1000);
        assertEquals(842f, swapped[0], 0.01f);
        assertEquals(595f, swapped[1], 0.01f);

        float[] cropped = EditorSessionState.computeBakedDimensions(595f, 842f, 0, true, 1000, 500);
        assertEquals(595f, cropped[0], 0.01f);
        assertEquals(297.5f, cropped[1], 0.01f);
    }
}
