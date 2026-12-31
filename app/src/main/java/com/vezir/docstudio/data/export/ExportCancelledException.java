package com.vezir.docstudio.data.export;

import java.io.IOException;

/**
 * Kullanici dis aktarimi iptal ettiginde firlatilir (hata loguna yazilmaz).
 */
public final class ExportCancelledException extends IOException {
    public ExportCancelledException() {
        super("Export cancelled by user");
    }
}
