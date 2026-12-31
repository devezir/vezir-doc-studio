package com.vezir.docstudio.model;

/**
 * Ayarlar -> Moduller altindan acilip kapatilabilen bagimsiz "Lego" ozellik bloklari.
 * Tum moduller ilk kurulumda kapalidir (tam sade baslangic).
 */
public enum StudioModule {
    PAGE_RESIZE("mod_page_resize", false),
    DPI_CONTROL("mod_dpi_control", false),
    WATERMARK_PAGENUM("mod_watermark_pagenum", false),
    PDF_PRIVACY("mod_pdf_privacy", false),
    BATCH_NAMING("mod_batch_naming", false),
    QUICK_PRESETS("mod_quick_presets", false),
    ADVANCED_TOOLS("mod_advanced_tools", false),
    NUP_LAYOUT("mod_nup_layout", false),
    SIGNATURE_DRAW("mod_signature_draw", false);

    public final String prefKey;
    public final boolean defaultEnabled;

    StudioModule(String prefKey, boolean defaultEnabled) {
        this.prefKey = prefKey;
        this.defaultEnabled = defaultEnabled;
    }
}
