package com.vezir.docstudio.engine;

import com.vezir.docstudio.model.ExportFormat;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StorageEstimateTest {

    @Test
    public void estimatesScaleWithPagesDpiAndFloorAtFiveMb() {
        long minFloor = 5L * 1024L * 1024L;
        long txtEst = StorageEstimate.estimateRequiredBytes(1, ExportFormat.TXT_SINGLE, 300, 90);
        assertTrue(txtEst >= minFloor);

        long pdf150 = StorageEstimate.estimateRequiredBytes(30, ExportFormat.PDF_SINGLE, 150, 55);
        long pdf300 = StorageEstimate.estimateRequiredBytes(30, ExportFormat.PDF_SINGLE, 300, 90);
        assertTrue(pdf300 > pdf150);

        long tiff10 = StorageEstimate.estimateRequiredBytes(10, ExportFormat.TIFF_MULTIPAGE_G4, 300, 90);
        long tiff50 = StorageEstimate.estimateRequiredBytes(50, ExportFormat.TIFF_MULTIPAGE_G4, 300, 90);
        assertTrue(tiff50 > tiff10);

        assertTrue(StorageEstimate.hasEnoughSpace(pdf300 + 1024, pdf300));
        assertFalse(StorageEstimate.hasEnoughSpace(pdf300 - 1, pdf300));
        assertTrue(StorageEstimate.hasEnoughSpace(-1L, pdf300));
    }
}
