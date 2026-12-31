package com.vezir.docstudio.engine;

import java.nio.charset.StandardCharsets;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TessdataIntegrityTest {

    @Test
    public void sha256MatchesStandardVector() {
        String hash = TessdataIntegrity.computeSha256Hex("abc".getBytes(StandardCharsets.UTF_8));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hash);
    }

    @Test
    public void validatesTrainedDataHeaderProperly() {
        byte[] valid = new byte[16];
        valid[0] = 24; // typical tessdata_fast component count (LE int 24)
        for (int i = 4; i < 16; i++) valid[i] = (byte) 0xFF;
        assertTrue(TessdataIntegrity.isValidTrainedDataHeader(valid));

        assertFalse(TessdataIntegrity.isValidTrainedDataHeader("<html>404 Not Found</html>".getBytes(StandardCharsets.UTF_8)));
        assertFalse(TessdataIntegrity.isValidTrainedDataHeader("{\"error\":\"missing\"}".getBytes(StandardCharsets.UTF_8)));
        assertFalse(TessdataIntegrity.isValidTrainedDataHeader(new byte[]{1, 2, 3}));
        assertFalse(TessdataIntegrity.isValidTrainedDataHeader(new byte[16])); // 0 components
    }
}
