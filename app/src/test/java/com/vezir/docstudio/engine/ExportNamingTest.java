package com.vezir.docstudio.engine;

import org.junit.Test;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;

public class ExportNamingTest {

    @Test
    public void stripsExtensionAndSanitizesIllegalChars() {
        Set<String> used = new HashSet<>();
        String name = ExportNaming.buildUniqueBaseName("sözleşme:2026/a*b?.pdf", 1, used);
        assertEquals("sözleşme_2026_a_b_", name);
    }

    @Test
    public void deduplicatesCaseInsensitively() {
        Set<String> used = new HashSet<>();
        assertEquals("Rapor", ExportNaming.buildUniqueBaseName("Rapor.pdf", 1, used));
        assertEquals("rapor_2", ExportNaming.buildUniqueBaseName("rapor.PDF", 2, used));
        assertEquals("Rapor_3", ExportNaming.buildUniqueBaseName("Rapor.tif", 3, used));
    }

    @Test
    public void usesFallbackWhenNameIsBlank() {
        Set<String> used = new HashSet<>();
        assertEquals("document_004", ExportNaming.buildUniqueBaseName("   ", 4, used));
        assertEquals("document_005", ExportNaming.buildUniqueBaseName(null, 5, used));
    }
}
