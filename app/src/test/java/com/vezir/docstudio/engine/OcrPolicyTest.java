package com.vezir.docstudio.engine;

import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.TextLayerKind;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class OcrPolicyTest {

    @Test
    public void digitalTextIsNeverRemoved() {
        assertEquals(
                OcrAction.KEEP,
                OcrPolicy.resolveEffectiveOcr(TextLayerKind.DIGITAL_TEXT, OcrAction.REMOVE_OCR, null, true, false));
        assertEquals(
                OcrAction.KEEP,
                OcrPolicy.resolveEffectiveOcr(TextLayerKind.DIGITAL_TEXT, OcrAction.KEEP, OcrAction.REMOVE_OCR, false, false));
    }

    @Test
    public void digitalTextReOcrRespectsSkipFlag() {
        assertEquals(
                OcrAction.KEEP,
                OcrPolicy.resolveEffectiveOcr(TextLayerKind.DIGITAL_TEXT, OcrAction.RE_OCR, null, true, false));
        assertEquals(
                OcrAction.RE_OCR,
                OcrPolicy.resolveEffectiveOcr(TextLayerKind.DIGITAL_TEXT, OcrAction.RE_OCR, null, false, false));
    }

    @Test
    public void croppedPageWithExistingTextAutoReOcrs() {
        assertEquals(
                OcrAction.RE_OCR,
                OcrPolicy.resolveEffectiveOcr(TextLayerKind.INVISIBLE_OCR, OcrAction.KEEP, null, true, true));
        assertEquals(
                OcrAction.KEEP,
                OcrPolicy.resolveEffectiveOcr(TextLayerKind.NONE, OcrAction.KEEP, null, true, true));
    }

    @Test
    public void globalOverrideTakesPrecedenceForInvisibleOcr() {
        assertEquals(
                OcrAction.REMOVE_OCR,
                OcrPolicy.resolveEffectiveOcr(TextLayerKind.INVISIBLE_OCR, OcrAction.KEEP, OcrAction.REMOVE_OCR, true, false));
        assertEquals(
                OcrAction.RE_OCR,
                OcrPolicy.resolveEffectiveOcr(TextLayerKind.INVISIBLE_OCR, OcrAction.REMOVE_OCR, OcrAction.RE_OCR, true, false));
    }
}
