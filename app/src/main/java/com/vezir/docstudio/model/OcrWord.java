package com.vezir.docstudio.model;

/**
 * Sayfa uzerindeki tek bir kelime ve [0..1] normalize gorsel kutusu (sol-ust baslangicli).
 * Saf Java — Android bagimliligi yoktur.
 */
public final class OcrWord {
    public final String text;
    public final float x0;
    public final float y0;
    public final float x1;
    public final float y1;

    public OcrWord(String text, float x0, float y0, float x1, float y1) {
        this.text = text != null ? text : "";
        this.x0 = x0;
        this.y0 = y0;
        this.x1 = x1;
        this.y1 = y1;
    }
}
