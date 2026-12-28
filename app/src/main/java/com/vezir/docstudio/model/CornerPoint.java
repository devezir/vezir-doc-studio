package com.vezir.docstudio.model;

/**
 * Belge kose noktasi (piksel koordinati).
 */
public final class CornerPoint {
    public float x;
    public float y;

    public CornerPoint(float x, float y) {
        this.x = x;
        this.y = y;
    }

    public CornerPoint copy() {
        return new CornerPoint(x, y);
    }
}
