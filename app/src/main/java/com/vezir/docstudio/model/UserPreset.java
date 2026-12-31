package com.vezir.docstudio.model;

/**
 * Kullanicinin kaydettigi ozel tek-tik studyo profili.
 */
public final class UserPreset {
    public final String name;
    public final String paperPresetName; // null = kaynak boyutunu koru
    public final int filterId;
    public final int ocrId;
    public final int scopeId;
    public final int formatId;
    public final int dpi;
    public final int jpegQuality;
    public final int nupMode;

    public UserPreset(String name, String paperPresetName, int filterId, int ocrId,
                      int scopeId, int formatId, int dpi, int jpegQuality, int nupMode) {
        this.name = name != null ? name.trim() : "";
        this.paperPresetName = (paperPresetName != null && !paperPresetName.trim().isEmpty())
                ? paperPresetName.trim() : null;
        this.filterId = filterId;
        this.ocrId = ocrId;
        this.scopeId = scopeId;
        this.formatId = formatId;
        this.dpi = dpi;
        this.jpegQuality = jpegQuality;
        this.nupMode = nupMode;
    }
}
