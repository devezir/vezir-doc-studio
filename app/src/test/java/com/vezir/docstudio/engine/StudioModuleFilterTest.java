package com.vezir.docstudio.engine;

import com.vezir.docstudio.data.export.ExportOptions;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.PageSizeSpec;
import com.vezir.docstudio.model.PaperSize;
import com.vezir.docstudio.model.StudioModule;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class StudioModuleFilterTest {

    @Test
    public void allModulesDefaultToDisabledForCleanStart() {
        assertEquals(9, StudioModule.values().length);
        for (StudioModule m : StudioModule.values()) {
            assertFalse("Module should default OFF: " + m.name(), m.defaultEnabled);
        }
    }

    @Test
    public void disabledModulesForceNeutralExportOptions() {
        ExportOptions raw = new ExportOptions(
                FilterMode.BW_ADAPTIVE,
                PageSizeSpec.ofPreset(PaperSize.A3),
                OcrAction.RE_OCR,
                true,
                "tur+eng",
                "secret",
                new AtomicBoolean(false),
                150,
                "CONFIDENTIAL",
                true,
                "arsiv",
                true,
                true,
                true,
                4,
                55
        );

        ExportOptions maskedOff = ExportOptions.applyModuleMask(raw, false, false, false, false, false, false);
        assertNull(maskedOff.overrideSize);
        assertFalse(maskedOff.pageResizeEnabled);
        assertEquals(1, maskedOff.nupMode);
        assertEquals(300, maskedOff.targetDpi);
        assertEquals(90, maskedOff.jpegQuality);
        assertNull(maskedOff.watermarkText);
        assertFalse(maskedOff.addPageNumbers);
        assertNull(maskedOff.pdfPassword);
        assertFalse(maskedOff.stripMetadata);
        assertNull(maskedOff.fileNamePrefix);
        assertFalse(maskedOff.addDatePrefix);
        // Cekirdek ayarlar korunur
        assertEquals(FilterMode.BW_ADAPTIVE, maskedOff.overrideFilter);
        assertEquals(OcrAction.RE_OCR, maskedOff.overrideOcr);

        ExportOptions maskedOn = ExportOptions.applyModuleMask(raw, true, true, true, true, true, true);
        assertNotNull(maskedOn.overrideSize);
        assertTrue(maskedOn.pageResizeEnabled);
        assertEquals(4, maskedOn.nupMode);
        assertEquals(150, maskedOn.targetDpi);
        assertEquals(55, maskedOn.jpegQuality);
        assertEquals("CONFIDENTIAL", maskedOn.watermarkText);
        assertTrue(maskedOn.addPageNumbers);
        assertEquals("secret", maskedOn.pdfPassword);
        assertTrue(maskedOn.stripMetadata);
        assertEquals("arsiv", maskedOn.fileNamePrefix);
        assertTrue(maskedOn.addDatePrefix);
    }

    @Test
    public void disabledPageResizeIgnoresPerPageTargetSize() {
        PageItem page = new PageItem("p_1", "f_1", 1);
        page.sourceWidthPt = PaperSize.A4.widthPt();
        page.sourceHeightPt = PaperSize.A4.heightPt();
        page.targetSize = PageSizeSpec.ofPreset(PaperSize.A3);

        float[] ignored = page.resolveTargetSizePt(null, false);
        assertEquals(PaperSize.A4.widthPt(), ignored[0], 0.01f);
        assertEquals(PaperSize.A4.heightPt(), ignored[1], 0.01f);

        float[] applied = page.resolveTargetSizePt(null, true);
        assertEquals(PaperSize.A3.widthPt(), applied[0], 0.01f);
        assertEquals(PaperSize.A3.heightPt(), applied[1], 0.01f);
    }
}
