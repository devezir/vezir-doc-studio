package com.vezir.docstudio.data.export;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.engine.BitmapFilterUtils;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.PageSizeSpec;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Tekil sayfalari JPG veya PNG olarak SAF klasorune disa aktarir.
 */
public final class ImageFolderExporter {

    private ImageFolderExporter() {
    }

    public static void exportPage(Context ctx, PageItem page,
                                  ExportOptions opts,
                                  Uri fileUri, boolean isPng) throws IOException {
        if (opts.isCancelled()) {
            throw new ExportCancelledException();
        }
        Bitmap raw = StudioSession.loadFullBitmap(ctx, page);
        if (raw == null) return;
        Bitmap work = raw;
        try {
            PageSizeSpec sizeSpec = opts.pageResizeEnabled
                    ? (opts.overrideSize != null ? opts.overrideSize : page.targetSize)
                    : null;
            if (sizeSpec != null || opts.targetDpi != 300) {
                float[] dst = page.resolveTargetSizePt(opts.overrideSize, opts.pageResizeEnabled);
                BitmapFilterUtils.FittedBitmap fitted = BitmapFilterUtils.fitBitmapToTarget(
                        work, dst[0], dst[1], opts.targetDpi, BitmapFilterUtils.DEFAULT_MAX_PIXELS);
                work = fitted.bitmap;
            }
            FilterMode mode = opts.overrideFilter != null ? opts.overrideFilter : page.filterMode;
            Bitmap out = (mode == FilterMode.ORIGINAL)
                    ? work : BitmapFilterUtils.applyFilterCopy(work, mode);
            try (OutputStream os = ctx.getContentResolver().openOutputStream(fileUri)) {
                if (os == null) throw new IOException("Cannot open image output");
                int q = isPng ? 100 : Math.max(45, Math.min(95, opts.jpegQuality));
                out.compress(isPng ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, q, os);
            } finally {
                if (out != work) out.recycle();
            }
        } finally {
            if (work != raw) work.recycle();
            raw.recycle();
        }
    }
}
