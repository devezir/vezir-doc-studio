package com.vezir.docstudio.engine;

import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.TextLayerKind;

/**
 * Saf Java OCR karar politikasi (Android bagimsiz, dogrudan JVM'de test edilir).
 */
public final class OcrPolicy {

    private OcrPolicy() {
    }

    /**
     * Bir sayfa icin gercekte uygulanacak OCR islemini belirler:
     * - Dijital metin silinmez.
     * - skipDigitalTextOnOcr aciksa dijital metinde yeniden OCR atlanir.
     * - Kirpilmis/duzenlenmis sayfada eski metin katmani varsa otomatik yeniden OCR yapilir.
     */
    public static OcrAction resolveEffectiveOcr(TextLayerKind textLayerKind,
                                                OcrAction pageOcrAction,
                                                OcrAction overrideOcrAction,
                                                boolean skipDigitalTextOnOcr,
                                                boolean geometryModified) {
        OcrAction action = (overrideOcrAction != null) ? overrideOcrAction : pageOcrAction;
        if (action == null) {
            action = OcrAction.KEEP;
        }
        if (textLayerKind == TextLayerKind.DIGITAL_TEXT) {
            if (action == OcrAction.REMOVE_OCR) {
                return OcrAction.KEEP;
            }
            if (action == OcrAction.RE_OCR && skipDigitalTextOnOcr) {
                return OcrAction.KEEP;
            }
        }
        if (geometryModified && action == OcrAction.KEEP && textLayerKind != TextLayerKind.NONE) {
            return OcrAction.RE_OCR;
        }
        return action;
    }
}
