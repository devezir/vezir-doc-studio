package com.vezir.docstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.test.InstrumentationTestCase;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.data.export.ExportOptions;
import com.vezir.docstudio.data.export.PdfExporter;
import com.vezir.docstudio.data.export.TiffExporter;
import com.vezir.docstudio.engine.PdfExportEngine;
import com.vezir.docstudio.engine.TiffReader;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.PaperSize;
import com.vezir.docstudio.model.SourceFile;
import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Android cihaz / emulator uzerinde PDF (G4, N-Up, sifreli, meta veri temizleme)
 * ve akisli cok sayfali TIFF disa aktarma hatti duman testleri.
 */
public class ExportPipelineSmokeTest extends InstrumentationTestCase {

    private File workDir;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        Context ctx = getInstrumentation().getTargetContext();
        PdfExportEngine.init(ctx);
        workDir = new File(ctx.getCacheDir(), "smoke_test");
        if (!workDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            workDir.mkdirs();
        }
        StudioSession.get().clearAll();
        for (int i = 1; i <= 2; i++) {
            File png = createSyntheticPage(new File(workDir, "page_" + i + ".png"), "TEST " + i);
            SourceFile sf = StudioSession.get().addFile(
                    Uri.fromFile(png).toString(), png.getName(), png.length(), false, false);
            sf.pageCount = 1;
            sf.pageSizesPt.add(new float[]{PaperSize.A4.widthPt(), PaperSize.A4.heightPt()});
            sf.status = SourceFile.Status.READY;
        }
        StudioSession.get().ensurePagesBuilt();
    }

    @Override
    protected void tearDown() throws Exception {
        StudioSession.get().clearAll();
        if (workDir != null && workDir.exists()) {
            File[] files = workDir.listFiles();
            if (files != null) {
                for (File f : files) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
            //noinspection ResultOfMethodCallIgnored
            workDir.delete();
        }
        super.tearDown();
    }

    public void testPdfExportStandardNupAndEncrypted() throws Exception {
        Context ctx = getInstrumentation().getTargetContext();
        List<PageItem> pages = StudioSession.get().getPages();
        assertEquals(2, pages.size());

        // 1) Standart G4 + filigran + meta veri temizleme
        File stdPdf = new File(workDir, "std.pdf");
        ExportOptions stdOpts = new ExportOptions(
                FilterMode.FAX_300DPI_G4, null, OcrAction.KEEP, true, "tur+eng",
                null, new AtomicBoolean(false), 150, "DRAFT", true, null, false, true, false, 1, 75);
        PdfExporter.exportSingle(ctx, pages, stdOpts, Uri.fromFile(stdPdf), null, null);
        try (PDDocument doc = PDDocument.load(stdPdf)) {
            assertEquals(2, doc.getNumberOfPages());
            assertNull(doc.getDocumentInformation().getAuthor());
        }

        // 2) 2-Up N-Up yerlesim (2 sayfa -> 1 yatay yaprak)
        File nupPdf = new File(workDir, "nup.pdf");
        ExportOptions nupOpts = new ExportOptions(
                FilterMode.ORIGINAL, null, OcrAction.KEEP, true, "tur+eng",
                null, new AtomicBoolean(false), 150, null, false, null, false, false, false, 2, 75);
        PdfExporter.exportSingle(ctx, pages, nupOpts, Uri.fromFile(nupPdf), null, null);
        try (PDDocument doc = PDDocument.load(nupPdf)) {
            assertEquals(1, doc.getNumberOfPages());
            assertTrue(doc.getPage(0).getMediaBox().getWidth() > doc.getPage(0).getMediaBox().getHeight());
        }

        // 3) Parola korumali PDF
        File encPdf = new File(workDir, "enc.pdf");
        ExportOptions encOpts = new ExportOptions(
                FilterMode.ORIGINAL, null, OcrAction.KEEP, true, "tur+eng",
                "test123", new AtomicBoolean(false), 150, null, false, null, false, false, false, 1, 75);
        PdfExporter.exportSingle(ctx, pages, encOpts, Uri.fromFile(encPdf), null, null);
        boolean rejected = false;
        try (PDDocument ignored = PDDocument.load(encPdf, "")) {
            fail("Expected InvalidPasswordException for empty password");
        } catch (InvalidPasswordException expected) {
            rejected = true;
        }
        assertTrue(rejected);
        try (PDDocument doc = PDDocument.load(encPdf, "test123")) {
            assertEquals(2, doc.getNumberOfPages());
        }
    }

    public void testTiffStreamingMultiPageRoundTrip() throws Exception {
        Context ctx = getInstrumentation().getTargetContext();
        List<PageItem> pages = StudioSession.get().getPages();
        File tiffFile = new File(workDir, "multi.tif");
        ExportOptions opts = new ExportOptions(
                FilterMode.FAX_300DPI_G4, null, OcrAction.KEEP, true, "tur+eng",
                null, new AtomicBoolean(false), 150, null, false, null, false, false, false, 1, 90);
        TiffExporter.exportMultiPage(ctx, pages, opts, Uri.fromFile(tiffFile), null);
        assertEquals(2, TiffReader.getPageCount(ctx, Uri.fromFile(tiffFile)));
    }

    private static File createSyntheticPage(File out, String label) throws Exception {
        Bitmap bmp = Bitmap.createBitmap(210, 297, Bitmap.Config.ARGB_8888);
        try {
            Canvas c = new Canvas(bmp);
            c.drawColor(Color.WHITE);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.BLACK);
            p.setTextSize(28f);
            c.drawText(label, 24f, 80f, p);
            try (FileOutputStream fos = new FileOutputStream(out)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
            }
        } finally {
            bmp.recycle();
        }
        return out;
    }
}
