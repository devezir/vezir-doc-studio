package com.vezir.docstudio.data.export;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.engine.BitmapFilterUtils;
import com.vezir.docstudio.engine.TiffWriter;
import com.vezir.docstudio.model.PageItem;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

/**
 * Akisli (O(1) RAM) cok sayfali 300 DPI CCITT Group 4 TIFF disa aktarma motoru.
 */
public final class TiffExporter {

    private TiffExporter() {
    }

    public static void exportMultiPage(Context ctx, List<PageItem> pages,
                                       ExportOptions opts, Uri targetUri,
                                       ProgressListener listener) throws IOException {
        File tmpFile = File.createTempFile("vezir_tiff_", ".tif", ctx.getCacheDir());
        int writtenPages = 0;
        try {
            try (TiffWriter.StreamingWriter writer = new TiffWriter.StreamingWriter(tmpFile)) {
                int total = pages.size();
                for (int i = 0; i < total; i++) {
                    if (opts.isCancelled()) {
                        throw new ExportCancelledException();
                    }
                    if (listener != null) listener.onProgress(i + 1, total, false);
                    PageItem page = pages.get(i);
                    Bitmap raw = StudioSession.loadFullBitmap(ctx, page);
                    if (raw == null) continue;
                    Bitmap targetBmp = raw;
                    int effDpi = 300;
                    try {
                        float[] dstPt = page.resolveTargetSizePt(opts.overrideSize, opts.pageResizeEnabled);
                        BitmapFilterUtils.FittedBitmap fitted = BitmapFilterUtils.fitBitmapToTarget(
                                raw, dstPt[0], dstPt[1], opts.targetDpi, BitmapFilterUtils.DEFAULT_MAX_PIXELS);
                        targetBmp = fitted.bitmap;
                        effDpi = fitted.effectiveDpi;

                        byte[] g4 = BitmapFilterUtils.encodeBitmapToCcittG4(targetBmp);
                        writer.addPage(new TiffWriter.Page(g4, targetBmp.getWidth(), targetBmp.getHeight(), effDpi, effDpi));
                        writtenPages++;
                    } finally {
                        if (targetBmp != raw) targetBmp.recycle();
                        raw.recycle();
                    }
                }
            }
            if (writtenPages == 0) {
                throw new IOException("No pages to export");
            }
            if (opts.isCancelled()) {
                throw new ExportCancelledException();
            }
            try (FileInputStream fis = new FileInputStream(tmpFile);
                 OutputStream os = ctx.getContentResolver().openOutputStream(targetUri)) {
                if (os == null) throw new IOException("Cannot open TIFF output stream");
                byte[] buf = new byte[16384];
                int n;
                while ((n = fis.read(buf)) != -1) {
                    if (opts.isCancelled()) {
                        throw new ExportCancelledException();
                    }
                    os.write(buf, 0, n);
                }
            }
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmpFile.delete();
        }
    }
}
