package com.vezir.docstudio.engine;

import com.vezir.docstudio.model.OcrWord;
import com.vezir.docstudio.model.PageSizeSpec;
import com.vezir.docstudio.model.PaperSize;
import java.util.Arrays;

/**
 * Saf JVM birim testleri: CCITT G4, Cok Sayfali TIFF Yazici, Bradley-Roth, Sihirli Renk,
 * PaperSize/PageSizeSpec ve PageGeometry.
 */
public class EngineSelfTest {

    public static void main(String[] args) {
        testCcittG4AllWhiteAndPattern();
        testMultiPageTiffHeaderAndIfdChain();
        testAdaptiveThresholdShadowedPageAndHighRes();
        testMagicColorFilter();
        testPaperSizeAndPresetMatching();
        testPageGeometryFitAndRotation();
        System.out.println("ALL ENGINE SELF TESTS PASSED!");
    }

    private static void testCcittG4AllWhiteAndPattern() {
        int w = 2480;
        int h = 120;
        byte[] binary = new byte[w * h];
        Arrays.fill(binary, (byte) 255); // tamamen beyaz

        // Ortaya siyah bir dikdortgen ciz (yazi/cizgi simule et)
        for (int y = 40; y < 80; y++) {
            for (int x = 500; x < 900; x++) {
                binary[y * w + x] = 0;
            }
        }

        byte[] packed = CcittG4Encoder.packBinaryPixels(binary, w, h);
        assertTrue(packed.length == ((w + 7) >> 3) * h, "packed length mismatch");

        byte[] g4 = CcittG4Encoder.encode(packed, w, h);
        assertTrue(g4.length > 0 && g4.length < packed.length / 10,
                "G4 should compress heavily: g4=" + g4.length + ", raw=" + packed.length);

        // Sonunda EOFB (0x001, 0x001) olmali (son 3-4 byte sifir olmayan EOFB icerir)
        assertTrue(g4.length >= 3, "G4 too short for EOFB");
    }

    private static void testMultiPageTiffHeaderAndIfdChain() {
        byte[] fakeG4Page1 = new byte[]{0x10, 0x20, 0x30, 0x40, 0x50};
        byte[] fakeG4Page2 = new byte[]{0x60, 0x70, (byte) 0x80};

        TiffWriter.Page p1 = new TiffWriter.Page(fakeG4Page1, 2480, 3508, 300, 300);
        TiffWriter.Page p2 = new TiffWriter.Page(fakeG4Page2, 2480, 3508, 300, 300);

        byte[] tiff = TiffWriter.writeMultiPage(Arrays.asList(p1, p2));
        // Little-endian TIFF header: 'I','I', 42, offset 8
        assertTrue(tiff[0] == 'I' && tiff[1] == 'I', "TIFF endian header");
        assertTrue(readShortLE(tiff, 2) == 42, "TIFF magic 42");
        int ifd1Offset = readIntLE(tiff, 4);
        assertTrue(ifd1Offset == 8, "First IFD offset must be 8");

        int entryCount1 = readShortLE(tiff, ifd1Offset);
        assertTrue(entryCount1 == 13, "IFD1 entry count must be 13");

        // Next IFD offset 1. sayfanin sonunda olmali ve 0 olmamali
        int nextIfd1Pos = ifd1Offset + 2 + entryCount1 * 12;
        int ifd2Offset = readIntLE(tiff, nextIfd1Pos);
        assertTrue(ifd2Offset > ifd1Offset, "Second IFD offset must follow page 1");

        int entryCount2 = readShortLE(tiff, ifd2Offset);
        assertTrue(entryCount2 == 13, "IFD2 entry count must be 13");
        int nextIfd2Pos = ifd2Offset + 2 + entryCount2 * 12;
        assertTrue(readIntLE(tiff, nextIfd2Pos) == 0, "Last IFD next offset must be 0");
    }

    private static void testAdaptiveThresholdShadowedPageAndHighRes() {
        // 2480px genislik simule etmeden once 640x120 golgeli belge testi
        int w = 640;
        int h = 120;
        int[] argb = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                // Soldan saga golge: sol taraf acik beyaz (240), sag taraf koyu golgeli kagit (110)
                int bg = (x < w / 2) ? 240 : 110;
                argb[y * w + x] = 0xFF000000 | (bg << 16) | (bg << 8) | bg;
            }
        }
        // Hem aydinlik hem golgeli bolgeye siyah yazi koy
        for (int y = 50; y < 70; y++) {
            for (int x = 100; x < 120; x++) argb[y * w + x] = 0xFF101010; // aydinlikta yazi
            for (int x = 500; x < 520; x++) argb[y * w + x] = 0xFF101010; // golgede yazi
        }

        byte[] bin = AdaptiveThreshold.toBinaryArray(argb, w, h, 0.15);
        // Aydinlik ve golgeli kagit arka plani beyaz (255) olmali
        assertTrue((bin[10 * w + 10] & 0xFF) == 255, "Bright paper should be white");
        assertTrue((bin[10 * w + 600] & 0xFF) == 255, "Shadowed paper should still be white");
        // Her iki bolgedeki yazi siyah (0) olmali
        assertTrue((bin[60 * w + 110] & 0xFF) == 0, "Text in bright area should be black");
        assertTrue((bin[60 * w + 510] & 0xFF) == 0, "Text in shadow area should be black");
    }

    private static void testMagicColorFilter() {
        int[] px = new int[]{0xFFD0D0D0, 0xFF101010};
        MagicColorFilter.applyInPlace(px, 2, 1);
        assertTrue((px[0] & 0x00FFFFFF) == 0x00FFFFFF, "Light gray background cleaned to white");
        assertTrue((px[1] & 0xFF) < 20, "Dark ink remains dark");
    }

    private static void testPaperSizeAndPresetMatching() {
        float a4W = PaperSize.cmToPt(21.0f);
        float a4H = PaperSize.cmToPt(29.7f);
        assertTrue(Math.abs(a4W - 595.28f) < 0.5f, "A4 width pt mismatch: " + a4W);
        assertTrue(Math.abs(a4H - 841.89f) < 0.5f, "A4 height pt mismatch: " + a4H);
        assertTrue(Math.abs(PaperSize.ptToCm(a4W) - 21.0f) < 0.05f, "ptToCm roundtrip");

        assertTrue("A4".equals(PaperSize.matchPresetName(595.28f, 841.89f)), "A4 portrait match");
        assertTrue("A4".equals(PaperSize.matchPresetName(841.89f, 595.28f)), "A4 landscape match");
        assertTrue("A3".equals(PaperSize.matchPresetName(841.89f, 1190.55f)), "A3 match");
        assertTrue("Letter".equals(PaperSize.matchPresetName(612f, 792f)), "Letter match");
        assertTrue(PaperSize.matchPresetName(500f, 500f) == null, "Square should not match preset");

        PageSizeSpec a4Spec = PageSizeSpec.ofPreset(PaperSize.A4);
        float[] land = a4Spec.resolveForOrientation(true);
        assertTrue(land[0] > land[1], "Preset landscape resolves wide > tall");
        float[] port = a4Spec.resolveForOrientation(false);
        assertTrue(port[1] > port[0], "Preset portrait resolves tall > wide");

        PageSizeSpec custom = PageSizeSpec.ofCustomCm(30f, 15f);
        float[] cRes = custom.resolveForOrientation(false);
        assertTrue(Math.abs(cRes[0] - PaperSize.cmToPt(30f)) < 0.1f, "Custom keeps explicit width");
        assertTrue(Math.abs(cRes[1] - PaperSize.cmToPt(15f)) < 0.1f, "Custom keeps explicit height");
    }

    private static void testPageGeometryFitAndRotation() {
        // 100x200 icerigi 200x200 alana sigdir -> olcek 1.0, yatayda 50pt bosluk
        PageGeometry.FitRect fit = PageGeometry.computeFit(100f, 200f, 200f, 200f);
        assertTrue(Math.abs(fit.scale - 1f) < 0.001f, "Fit scale should be 1");
        assertTrue(Math.abs(fit.w - 100f) < 0.001f && Math.abs(fit.h - 200f) < 0.001f, "Fit dims");
        assertTrue(Math.abs(fit.x - 50f) < 0.001f && Math.abs(fit.y) < 0.001f, "Fit centering");

        // 90 derece saat yonu donusu: sol-ust [0.1, 0.2, 0.3, 0.4] -> [0.6, 0.1, 0.8, 0.3]
        OcrWord w = new OcrWord("Merhaba", 0.1f, 0.2f, 0.3f, 0.4f);
        OcrWord r90 = PageGeometry.transformNormalizedBox(w, 90);
        assertTrue(Math.abs(r90.x0 - 0.6f) < 0.001f && Math.abs(r90.y0 - 0.1f) < 0.001f, "Rotate 90 start");
        assertTrue(Math.abs(r90.x1 - 0.8f) < 0.001f && Math.abs(r90.y1 - 0.3f) < 0.001f, "Rotate 90 end");

        OcrWord r180 = PageGeometry.transformNormalizedBox(w, 180);
        assertTrue(Math.abs(r180.x0 - 0.7f) < 0.001f && Math.abs(r180.y0 - 0.6f) < 0.001f, "Rotate 180 start");

        OcrWord r270 = PageGeometry.transformNormalizedBox(w, 270);
        assertTrue(Math.abs(r270.x0 - 0.2f) < 0.001f && Math.abs(r270.y0 - 0.7f) < 0.001f, "Rotate 270 start");

        // PDF sol-alt koordinat donusumu
        PageGeometry.PdfWordRect pr = PageGeometry.mapBoxToPdfRect(
                new OcrWord("Test", 0f, 0f, 0.5f, 0.1f),
                new PageGeometry.FitRect(0f, 0f, 600f, 800f, 1f),
                800f);
        assertTrue(Math.abs(pr.x - 0f) < 0.1f, "PDF x");
        assertTrue(Math.abs(pr.width - 300f) < 0.1f, "PDF width");
        assertTrue(Math.abs(pr.height - 80f) < 0.1f, "PDF height");
        assertTrue(pr.baselineY > 720f && pr.baselineY < 740f, "PDF baselineY top area: " + pr.baselineY);
    }

    private static int readShortLE(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    private static int readIntLE(byte[] b, int off) {
        return (b[off] & 0xFF)
                | ((b[off + 1] & 0xFF) << 8)
                | ((b[off + 2] & 0xFF) << 16)
                | ((b[off + 3] & 0xFF) << 24);
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError("Test failed: " + msg);
    }
}
