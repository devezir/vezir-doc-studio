package com.vezir.docstudio.data;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import com.vezir.docstudio.engine.BitmapFilterUtils;
import com.vezir.docstudio.engine.PdfRenderEngine;
import com.vezir.docstudio.engine.TiffReader;
import com.vezir.docstudio.model.PageSizeSpec;
import com.vezir.docstudio.model.PaperSize;
import com.vezir.docstudio.model.SourceFile;
import com.vezir.docstudio.model.TextLayerKind;
import java.util.List;

/**
 * Ice aktarilan URI'lerin izin, boyut/ad sorgulama, yerel onbellege kopyalama ve
 * metadata (PDF/TIFF/gorsel) analiz islemlerini yurutur.
 */
public final class ImportService {

    private ImportService() {
    }

    public static void tryPersistPermission(Context ctx, Uri uri) {
        try {
            ctx.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
        }
    }

    public static String queryDisplayName(Context ctx, Uri uri) {
        try (Cursor c = ctx.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (Exception ignored) {
        }
        String last = uri.getLastPathSegment();
        return last != null ? last : "document";
    }

    public static long querySize(Context ctx, Uri uri) {
        try (Cursor c = ctx.getContentResolver().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getLong(0);
        } catch (Exception ignored) {
        }
        return 0L;
    }

    public static void probeImageSourceSize(Context ctx, SourceFile sf, Uri uri) {
        sf.pageSizesPt.clear();
        sf.pageTextKinds.clear();
        int[] dims = BitmapFilterUtils.probeImageDimensions(ctx, uri);
        boolean landscape = dims[0] > dims[1];
        float[] a4 = PageSizeSpec.ofPreset(PaperSize.A4).resolveForOrientation(landscape);
        sf.pageSizesPt.add(a4);
        sf.pageTextKinds.add(TextLayerKind.NONE);
        sf.pageCount = 1;
        sf.status = SourceFile.Status.READY;
    }

    public static void analyzeImportedFile(Context ctx, SourceFile sf, boolean isPdf, boolean isTiff) throws Exception {
        StudioSession.copySourceToLocalCache(ctx, sf);
        Uri localUri = Uri.parse(sf.uriString);
        if (isPdf) {
            PdfRenderEngine.analyzePdfMetadata(ctx, sf);
        } else if (isTiff) {
            List<TiffReader.TiffPageInfo> infos = TiffReader.readPageInfos(ctx, localUri);
            sf.pageSizesPt.clear();
            sf.pageTextKinds.clear();
            if (!infos.isEmpty()) {
                for (TiffReader.TiffPageInfo info : infos) {
                    sf.pageSizesPt.add(new float[]{info.widthPt(), info.heightPt()});
                    sf.pageTextKinds.add(TextLayerKind.NONE);
                }
                sf.pageCount = infos.size();
            } else {
                try {
                    sf.pageCount = Math.max(1, TiffReader.getPageCount(ctx, localUri));
                } catch (Exception e) {
                    sf.pageCount = 1;
                }
                for (int k = 0; k < sf.pageCount; k++) {
                    sf.pageSizesPt.add(new float[]{PaperSize.A4.widthPt(), PaperSize.A4.heightPt()});
                    sf.pageTextKinds.add(TextLayerKind.NONE);
                }
            }
            sf.status = SourceFile.Status.READY;
        } else {
            probeImageSourceSize(ctx, sf, localUri);
        }
    }
}
