package com.vezir.docstudio.data.export;

import java.io.IOException;

/**
 * Surec olumunden sonra parola bellekten dustugunde veya yanlis/eksik oldugunda
 * disa aktarma sirasinda kullanicidan tekrar parola istemek icin firlatilir.
 */
public final class SourcePasswordRequiredException extends IOException {
    public final String sourceFileId;
    public final String displayName;

    public SourcePasswordRequiredException(String sourceFileId, String displayName, Throwable cause) {
        super("Password required for " + displayName, cause);
        this.sourceFileId = sourceFileId;
        this.displayName = displayName;
    }
}
