package com.vezir.docstudio.model;

/**
 * Sayfa isleme / cikti goruntu filtresi turleri.
 * OCR artik bir filtre degil, bagimsiz metin katmani islemidir (OcrAction).
 */
public enum FilterMode {
    ORIGINAL,
    MAGIC_COLOR,
    BW_ADAPTIVE,
    FAX_300DPI_G4
}
