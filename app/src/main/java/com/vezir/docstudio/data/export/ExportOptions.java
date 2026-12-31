package com.vezir.docstudio.data.export;

import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.PageSizeSpec;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Disa aktarma secenekleri (filtre/boyut/OCR, DPI, filigran, sayfa numarasi,
 * toplu adlandirma onek/tarih, PDF sifresi, meta veri temizleme ve iptal bayragi).
 */
public final class ExportOptions {
    public final FilterMode overrideFilter;
    public final PageSizeSpec overrideSize;
    public final OcrAction overrideOcr;
    public final boolean skipDigitalTextOnOcr;
    public final String ocrLangSpec;
    public final String pdfPassword;
    public final AtomicBoolean cancelled;
    public final int targetDpi;
    public final String watermarkText;
    public final boolean addPageNumbers;
    public final String fileNamePrefix;
    public final boolean addDatePrefix;
    public final boolean stripMetadata;
    public final boolean pageResizeEnabled;
    public final int nupMode;
    public final int jpegQuality;

    public ExportOptions(FilterMode overrideFilter, PageSizeSpec overrideSize,
                         OcrAction overrideOcr, boolean skipDigitalTextOnOcr,
                         String ocrLangSpec) {
        this(overrideFilter, overrideSize, overrideOcr, skipDigitalTextOnOcr,
                ocrLangSpec, null, null, 300, null, false, null, false, false, true, 1, 90);
    }

    public ExportOptions(FilterMode overrideFilter, PageSizeSpec overrideSize,
                         OcrAction overrideOcr, boolean skipDigitalTextOnOcr,
                         String ocrLangSpec, String pdfPassword, AtomicBoolean cancelled) {
        this(overrideFilter, overrideSize, overrideOcr, skipDigitalTextOnOcr,
                ocrLangSpec, pdfPassword, cancelled, 300, null, false, null, false, false, true, 1, 90);
    }

    public ExportOptions(FilterMode overrideFilter, PageSizeSpec overrideSize,
                         OcrAction overrideOcr, boolean skipDigitalTextOnOcr,
                         String ocrLangSpec, String pdfPassword, AtomicBoolean cancelled,
                         int targetDpi, String watermarkText, boolean addPageNumbers,
                         String fileNamePrefix, boolean addDatePrefix) {
        this(overrideFilter, overrideSize, overrideOcr, skipDigitalTextOnOcr,
                ocrLangSpec, pdfPassword, cancelled, targetDpi, watermarkText,
                addPageNumbers, fileNamePrefix, addDatePrefix, false, true, 1, 90);
    }

    public ExportOptions(FilterMode overrideFilter, PageSizeSpec overrideSize,
                         OcrAction overrideOcr, boolean skipDigitalTextOnOcr,
                         String ocrLangSpec, String pdfPassword, AtomicBoolean cancelled,
                         int targetDpi, String watermarkText, boolean addPageNumbers,
                         String fileNamePrefix, boolean addDatePrefix, boolean stripMetadata) {
        this(overrideFilter, overrideSize, overrideOcr, skipDigitalTextOnOcr,
                ocrLangSpec, pdfPassword, cancelled, targetDpi, watermarkText,
                addPageNumbers, fileNamePrefix, addDatePrefix, stripMetadata, true, 1, 90);
    }

    public ExportOptions(FilterMode overrideFilter, PageSizeSpec overrideSize,
                         OcrAction overrideOcr, boolean skipDigitalTextOnOcr,
                         String ocrLangSpec, String pdfPassword, AtomicBoolean cancelled,
                         int targetDpi, String watermarkText, boolean addPageNumbers,
                         String fileNamePrefix, boolean addDatePrefix, boolean stripMetadata,
                         boolean pageResizeEnabled, int nupMode) {
        this(overrideFilter, overrideSize, overrideOcr, skipDigitalTextOnOcr,
                ocrLangSpec, pdfPassword, cancelled, targetDpi, watermarkText,
                addPageNumbers, fileNamePrefix, addDatePrefix, stripMetadata,
                pageResizeEnabled, nupMode, 90);
    }

    public ExportOptions(FilterMode overrideFilter, PageSizeSpec overrideSize,
                         OcrAction overrideOcr, boolean skipDigitalTextOnOcr,
                         String ocrLangSpec, String pdfPassword, AtomicBoolean cancelled,
                         int targetDpi, String watermarkText, boolean addPageNumbers,
                         String fileNamePrefix, boolean addDatePrefix, boolean stripMetadata,
                         boolean pageResizeEnabled, int nupMode, int jpegQuality) {
        this.overrideFilter = overrideFilter;
        this.overrideSize = overrideSize;
        this.overrideOcr = overrideOcr;
        this.skipDigitalTextOnOcr = skipDigitalTextOnOcr;
        this.ocrLangSpec = (ocrLangSpec == null || ocrLangSpec.trim().isEmpty())
                ? "tur+eng" : ocrLangSpec.trim();
        this.pdfPassword = (pdfPassword != null && !pdfPassword.isEmpty()) ? pdfPassword : null;
        this.cancelled = (cancelled != null) ? cancelled : new AtomicBoolean(false);
        this.targetDpi = normalizeDpi(targetDpi);
        String wm = watermarkText != null ? watermarkText.trim() : "";
        this.watermarkText = wm.isEmpty() ? null : wm;
        this.addPageNumbers = addPageNumbers;
        String px = fileNamePrefix != null ? fileNamePrefix.trim() : "";
        this.fileNamePrefix = px.isEmpty() ? null : px;
        this.addDatePrefix = addDatePrefix;
        this.stripMetadata = stripMetadata;
        this.pageResizeEnabled = pageResizeEnabled;
        this.nupMode = normalizeNup(nupMode);
        this.jpegQuality = normalizeQuality(jpegQuality);
    }

    /**
     * Kapali modullerin parametrelerini zorunlu olarak notr/varsayilan degerlere ceker.
     * Boylece kullanici bir modulu kapatip cikti aldiginda eski ayar sessizce uygulanmaz.
     */
    public static ExportOptions applyModuleMask(ExportOptions raw,
                                                boolean pageResize,
                                                boolean dpiControl,
                                                boolean watermarkPageNum,
                                                boolean pdfPrivacy,
                                                boolean batchNaming) {
        return applyModuleMask(raw, pageResize, dpiControl, watermarkPageNum, pdfPrivacy, batchNaming, false);
    }

    public static ExportOptions applyModuleMask(ExportOptions raw,
                                                boolean pageResize,
                                                boolean dpiControl,
                                                boolean watermarkPageNum,
                                                boolean pdfPrivacy,
                                                boolean batchNaming,
                                                boolean nupLayout) {
        return new ExportOptions(
                raw.overrideFilter,
                pageResize ? raw.overrideSize : null,
                raw.overrideOcr,
                raw.skipDigitalTextOnOcr,
                raw.ocrLangSpec,
                pdfPrivacy ? raw.pdfPassword : null,
                raw.cancelled,
                dpiControl ? raw.targetDpi : 300,
                watermarkPageNum ? raw.watermarkText : null,
                watermarkPageNum && raw.addPageNumbers,
                batchNaming ? raw.fileNamePrefix : null,
                batchNaming && raw.addDatePrefix,
                pdfPrivacy && raw.stripMetadata,
                pageResize,
                nupLayout ? normalizeNup(raw.nupMode) : 1,
                dpiControl ? normalizeQuality(raw.jpegQuality) : 90
        );
    }

    public static int normalizeDpi(int dpi) {
        if (dpi == 150 || dpi == 200 || dpi == 300) {
            return dpi;
        }
        return 300;
    }

    public static int normalizeNup(int nup) {
        if (nup == 2 || nup == 4) {
            return nup;
        }
        return 1;
    }

    public static int normalizeQuality(int quality) {
        if (quality <= 55) return 55;
        if (quality <= 75) return 75;
        return 90;
    }

    public boolean isCancelled() {
        return cancelled.get();
    }
}
