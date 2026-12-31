package com.vezir.docstudio.engine;

import com.vezir.docstudio.model.UserPreset;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class UserPresetCodecTest {

    @Test
    public void roundTripHandlesSpecialCharactersAndIgnoresCorruptLines() {
        UserPreset p1 = new UserPreset("Arşiv | 2026\\A4 \"Hızlı\"", "A4", 14, 61, 21, 31, 200, 75, 2);
        UserPreset p2 = new UserPreset("Sade", null, 10, 60, 22, 32, 300, 90, 1);

        String encoded = UserPresetCodec.encode(Arrays.asList(p1, p2));
        List<UserPreset> decoded = UserPresetCodec.decode(encoded + "\ncorrupt|line\n1|2|3|4|5|6|notnum|8|9");

        assertEquals(2, decoded.size());
        assertEquals("Arşiv | 2026\\A4 \"Hızlı\"", decoded.get(0).name);
        assertEquals("A4", decoded.get(0).paperPresetName);
        assertEquals(14, decoded.get(0).filterId);
        assertEquals(200, decoded.get(0).dpi);
        assertEquals(75, decoded.get(0).jpegQuality);
        assertEquals(2, decoded.get(0).nupMode);

        assertEquals("Sade", decoded.get(1).name);
        assertNull(decoded.get(1).paperPresetName);
        assertEquals(300, decoded.get(1).dpi);
    }
}
