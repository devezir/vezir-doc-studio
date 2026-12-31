package com.vezir.docstudio.engine;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LogSanitizerTest {

    @Test
    public void redactsLocalPathsAndUrisWhilePreservingStackFrames() {
        String sample = "java.io.FileNotFoundException: /data/user/0/com.vezir.docstudio/cache/imports/gizli_sozlesme.pdf\n"
                + "uri=content://com.android.providers.downloads/document/msf:42\n"
                + "file:///storage/emulated/0/Download/rapor.pdf\n"
                + "at com.vezir.docstudio.data.export.PdfExporter.exportSingle(PdfExporter.java:42)";

        String clean = LogSanitizer.sanitizePaths(sample);
        assertFalse(clean.contains("gizli_sozlesme.pdf"));
        assertFalse(clean.contains("msf:42"));
        assertFalse(clean.contains("rapor.pdf"));
        assertTrue(clean.contains("<redacted_path>"));
        assertTrue(clean.contains("at com.vezir.docstudio.data.export.PdfExporter.exportSingle(PdfExporter.java:42)"));
    }
}
