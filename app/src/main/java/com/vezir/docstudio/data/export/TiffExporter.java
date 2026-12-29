package com.vezir.docstudio.data.export;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import com.vezir.docstudio.data.ExportOrchestrator;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.engine.BitmapFilterUtils;
import com.vezir.docstudio.engine.TiffWriter;
import com.vezir.docstudio.model.PageItem;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Cok sayfali 300 DPI CCITT Group 4 TIFF disa aktarma yardimcisi.
 */
public final class TiffExporter {

    private TiffExporter() {
    }

    public static void exportMultiPage(Context ctx, List<PageItem> pages,
                                       ExportOrchestrator.ExportOptions opts, Uri targetUri,
                                       ExportOrchestrator.ProgressListener listener) throws IOException {
        List<TiffWriter.Page> tiffPages = new ArrayList<>();
        int total = pages.size();
        for (int i = 0; i < total; i++) {
            if (listener != null) listener.onProgress(i + 1, total, false);
            PageItem page = pages.get(i);
            Bitmap raw = StudioSession.loadFullBitmap(ctx, page);
            if (raw == null) continue;
            Bitmap targetBmp = raw;
            int effDpi = 300;
            try {
                float[] dstPt = page.resolveTargetSizePt(opts.overrideSize);
                BitmapFilterUtils.FittedBitmap fitted = BitmapFilterUtils.fitBitmapToTarget(
                        raw, dstPt[0], dstPt[1], 300, BitmapFilterUtils.DEFAULT_MAX_PIXELS);
                targetBmp = fitted.bitmap;
                effDpi = fitted.effectiveDpi;

                byte[] g4 = BitmapFilterUtils.encodeBitmapToCcittG4(targetBmp);
                tiffPages.add(new TiffWriter.Page(g4, targetBmp.getWidth(), targetBmp.getHeight(), effDpi, effDpi));
            } finally {
                if (targetBmp != raw) targetBmp.recycle();
                raw.recycle();
            }
        }
        if (tiffPages.isEmpty()) {
            throw new IOException("No pages to export");
        }
        try (OutputStream os = ctx.getContentResolver().openOutputStream(targetUri)) {
            if (os == null) throw new IOException("Cannot open TIFF output stream");
            TiffWriter.writeMultiPage(tiffPages, os);
        }
    }
}
