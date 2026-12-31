package com.vezir.docstudio.engine;

import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.PageSizeSpec;
import com.vezir.docstudio.model.PaperSize;
import com.vezir.docstudio.model.SourceFile;
import com.vezir.docstudio.model.TextLayerKind;
import java.util.Arrays;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SessionCodecTest {

    @Test
    public void roundTripPreservesFieldsAndNeverPersistsPassword() {
        SourceFile sf = new SourceFile("f_1", "file:///cache/doc_1.pdf", "Rapor \"2026\".pdf", 4096L, true, false);
        sf.pageCount = 2;
        sf.textAnalysisComplete = false;
        sf.pdfPassword = "top-secret-password-99";
        sf.status = SourceFile.Status.READY;
        sf.textLayerPages.add(1);
        sf.pageSizesPt.add(new float[]{PaperSize.A4.widthPt(), PaperSize.A4.heightPt()});
        sf.pageSizesPt.add(new float[]{PaperSize.A3.widthPt(), PaperSize.A3.heightPt()});
        sf.pageTextKinds.add(TextLayerKind.INVISIBLE_OCR);
        sf.pageTextKinds.add(TextLayerKind.NONE);

        SourceFile missing = new SourceFile("f_2", "file:///cache/deleted.pdf", "Silinen.pdf", 100L, true, false);
        missing.status = SourceFile.Status.READY;

        PageItem p = new PageItem("p_1", "f_1", 1);
        p.rotationDegrees = 90;
        p.bakedRotationDegrees = 180;
        p.filterMode = FilterMode.FAX_300DPI_G4;
        p.sourceWidthPt = PaperSize.A4.widthPt();
        p.sourceHeightPt = PaperSize.A4.heightPt();
        p.targetSize = PageSizeSpec.ofCustomCm(18.5f, 26.0f);
        p.textLayerKind = TextLayerKind.INVISIBLE_OCR;
        p.ocrAction = OcrAction.RE_OCR;
        p.geometryModified = true;
        p.editedImagePath = "/cache/edited_1.png";

        PageItem orphan = new PageItem("p_2", "f_2", 1);

        String json = SessionCodec.encode(Arrays.asList(sf, missing), Arrays.asList(p, orphan));
        assertFalse("Password must never be written to JSON", json.contains("top-secret-password-99"));
        assertFalse("Password key must never be written to JSON", json.contains("pdfPassword"));

        SessionCodec.SessionSnapshot snap = SessionCodec.decode(json,
                path -> path.contains("doc_1.pdf") || path.contains("edited_1.png"));

        assertEquals(1, snap.files.size());
        SourceFile rf = snap.files.get(0);
        assertEquals("f_1", rf.id);
        assertEquals("Rapor \"2026\".pdf", rf.displayName);
        assertEquals(4096L, rf.sizeBytes);
        assertEquals(2, rf.pageCount);
        assertFalse(rf.textAnalysisComplete);
        assertNull(rf.pdfPassword);
        assertEquals(2, rf.pageSizesPt.size());
        assertEquals(TextLayerKind.INVISIBLE_OCR, rf.getPageTextKind(0));

        assertEquals(1, snap.pages.size());
        PageItem rp = snap.pages.get(0);
        assertEquals("p_1", rp.id);
        assertEquals(90, rp.rotationDegrees);
        assertEquals(180, rp.bakedRotationDegrees);
        assertEquals(FilterMode.FAX_300DPI_G4, rp.filterMode);
        assertNotNull(rp.targetSize);
        assertEquals(PaperSize.CUSTOM, rp.targetSize.preset);
        assertEquals(18.5f, rp.targetSize.widthCm, 0.01f);
        assertEquals(26.0f, rp.targetSize.heightCm, 0.01f);
        assertEquals(OcrAction.RE_OCR, rp.ocrAction);
        assertTrue(rp.geometryModified);
        assertEquals("/cache/edited_1.png", rp.editedImagePath);
    }
}
