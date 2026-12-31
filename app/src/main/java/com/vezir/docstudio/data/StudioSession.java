package com.vezir.docstudio.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import com.vezir.docstudio.engine.BitmapFilterUtils;
import com.vezir.docstudio.engine.PdfRenderEngine;
import com.vezir.docstudio.engine.TiffReader;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.SourceFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Calisma oturumu boyunca eklenen kaynak dosyalari ve sayfa ogelerini tutar.
 */
public final class StudioSession {

    private static final StudioSession INSTANCE = new StudioSession();

    private final List<SourceFile> files = new ArrayList<>();
    private final List<PageItem> pages = new ArrayList<>();
    private int fileCounter = 0;
    private int pageCounter = 0;

    private StudioSession() {
    }

    public static StudioSession get() {
        return INSTANCE;
    }

    public synchronized List<SourceFile> getFiles() {
        return new ArrayList<>(files);
    }

    public synchronized List<PageItem> getPages() {
        return new ArrayList<>(pages);
    }

    public synchronized SourceFile findFileById(String id) {
        for (SourceFile f : files) {
            if (f.id.equals(id)) return f;
        }
        return null;
    }

    public synchronized SourceFile addFile(String uriStr, String displayName,
                                           long sizeBytes, boolean isPdf, boolean isTiff) {
        String id = "f_" + (++fileCounter);
        SourceFile sf = new SourceFile(id, uriStr, displayName, sizeBytes, isPdf, isTiff);
        if (!isPdf && !isTiff) {
            sf.pageCount = 1;
            sf.status = SourceFile.Status.READY;
        }
        files.add(sf);
        return sf;
    }

    public synchronized void removeFile(String fileId) {
        for (int i = files.size() - 1; i >= 0; i--) {
            SourceFile sf = files.get(i);
            if (sf.id.equals(fileId)) {
                deleteImportedFile(sf);
                files.remove(i);
            }
        }
        for (int i = pages.size() - 1; i >= 0; i--) {
            if (pages.get(i).sourceFileId.equals(fileId)) {
                deleteEditedFile(pages.get(i));
                pages.remove(i);
            }
        }
    }

    public synchronized void moveFile(int index, int delta) {
        int target = index + delta;
        if (index < 0 || index >= files.size() || target < 0 || target >= files.size()) return;
        Collections.swap(files, index, target);
        if (!pages.isEmpty()) {
            reorderPagesByFileOrder();
        }
    }

    private void reorderPagesByFileOrder() {
        Map<String, List<PageItem>> byFile = new HashMap<>();
        for (PageItem p : pages) {
            List<PageItem> list = byFile.get(p.sourceFileId);
            if (list == null) {
                list = new ArrayList<>();
                byFile.put(p.sourceFileId, list);
            }
            list.add(p);
        }
        List<PageItem> reordered = new ArrayList<>(pages.size());
        for (SourceFile sf : files) {
            List<PageItem> list = byFile.remove(sf.id);
            if (list != null) {
                reordered.addAll(list);
            }
        }
        for (List<PageItem> rem : byFile.values()) {
            reordered.addAll(rem);
        }
        pages.clear();
        pages.addAll(reordered);
    }

    public synchronized void clearAll() {
        for (PageItem p : pages) {
            deleteEditedFile(p);
        }
        for (SourceFile sf : files) {
            deleteImportedFile(sf);
        }
        files.clear();
        pages.clear();
    }

    public synchronized void restoreState(List<SourceFile> restoredFiles, List<PageItem> restoredPages) {
        files.clear();
        pages.clear();
        files.addAll(restoredFiles);
        pages.addAll(restoredPages);
        for (SourceFile sf : files) {
            int n = parseNumericSuffix(sf.id);
            if (n > fileCounter) fileCounter = n;
        }
        for (PageItem p : pages) {
            int n = parseNumericSuffix(p.id);
            if (n > pageCounter) pageCounter = n;
        }
    }

    private static int parseNumericSuffix(String id) {
        if (id == null) return 0;
        int idx = id.lastIndexOf('_');
        if (idx < 0 || idx + 1 >= id.length()) return 0;
        try {
            return Integer.parseInt(id.substring(idx + 1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public synchronized void syncTextLayersFromSource(SourceFile sf) {
        if (sf == null) return;
        for (PageItem p : pages) {
            if (sf.id.equals(p.sourceFileId)) {
                p.textLayerKind = sf.getPageTextKind(p.pageIndex1Based - 1);
            }
        }
    }

    public synchronized void movePage(int index, int delta) {
        int target = index + delta;
        if (index < 0 || index >= pages.size() || target < 0 || target >= pages.size()) return;
        Collections.swap(pages, index, target);
    }

    public synchronized void movePageTo(int fromIndex, int toIndex) {
        if (fromIndex == toIndex
                || fromIndex < 0 || fromIndex >= pages.size()
                || toIndex < 0 || toIndex >= pages.size()) {
            return;
        }
        PageItem item = pages.remove(fromIndex);
        pages.add(toIndex, item);
    }

    public synchronized int duplicateSelectedPages(Context ctx) {
        if (pages.isEmpty()) return 0;
        List<PageItem> result = new ArrayList<>(pages.size() * 2);
        int duplicated = 0;
        for (PageItem p : pages) {
            result.add(p);
            if (!p.selected) continue;
            PageItem copy = new PageItem("p_" + (++pageCounter), p.sourceFileId, p.pageIndex1Based);
            copy.rotationDegrees = p.rotationDegrees;
            copy.bakedRotationDegrees = p.bakedRotationDegrees;
            copy.filterMode = p.filterMode;
            copy.selected = false;
            copy.sourceWidthPt = p.sourceWidthPt;
            copy.sourceHeightPt = p.sourceHeightPt;
            copy.targetSize = p.targetSize;
            copy.textLayerKind = p.textLayerKind;
            copy.ocrAction = p.ocrAction;
            copy.geometryModified = p.geometryModified;
            if (p.isEditedRaster() && ctx != null) {
                File src = new File(p.editedImagePath);
                if (src.exists()) {
                    File dstDir = new File(ctx.getCacheDir(), "edited_pages");
                    if (!dstDir.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        dstDir.mkdirs();
                    }
                    File dst = new File(dstDir, "dup_" + System.currentTimeMillis() + "_" + pageCounter + ".png");
                    try (java.io.FileInputStream fis = new java.io.FileInputStream(src);
                         FileOutputStream fos = new FileOutputStream(dst)) {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = fis.read(buf)) != -1) {
                            fos.write(buf, 0, n);
                        }
                        copy.editedImagePath = dst.getAbsolutePath();
                    } catch (IOException ignored) {
                    }
                }
            }
            result.add(copy);
            duplicated++;
        }
        pages.clear();
        pages.addAll(result);
        return duplicated;
    }

    public synchronized boolean insertBlankSeparatorPage(Context ctx) {
        if (ctx == null) return false;
        File dir = new File(ctx.getCacheDir(), "imports");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        long ts = System.currentTimeMillis();
        File blankFile = new File(dir, "blank_" + ts + "_" + (fileCounter + 1) + ".png");
        Bitmap bmp = Bitmap.createBitmap(210, 297, Bitmap.Config.ARGB_8888);
        try {
            bmp.eraseColor(Color.WHITE);
            try (FileOutputStream fos = new FileOutputStream(blankFile)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
            }
        } catch (IOException e) {
            return false;
        } finally {
            bmp.recycle();
        }

        String fileId = "f_" + (++fileCounter);
        SourceFile sf = new SourceFile(fileId, Uri.fromFile(blankFile).toString(),
                blankFile.getName(), blankFile.length(), false, false);
        sf.pageCount = 1;
        sf.pageSizesPt.add(new float[]{com.vezir.docstudio.model.PaperSize.A4.widthPt(),
                com.vezir.docstudio.model.PaperSize.A4.heightPt()});
        sf.pageTextKinds.add(com.vezir.docstudio.model.TextLayerKind.NONE);
        sf.status = SourceFile.Status.READY;
        files.add(sf);

        PageItem item = new PageItem("p_" + (++pageCounter), fileId, 1);
        item.sourceWidthPt = com.vezir.docstudio.model.PaperSize.A4.widthPt();
        item.sourceHeightPt = com.vezir.docstudio.model.PaperSize.A4.heightPt();
        item.textLayerKind = com.vezir.docstudio.model.TextLayerKind.NONE;

        int insertAt = pages.size();
        for (int i = pages.size() - 1; i >= 0; i--) {
            if (pages.get(i).selected) {
                insertAt = i + 1;
                break;
            }
        }
        pages.add(insertAt, item);
        return true;
    }

    public synchronized boolean hasAnalyzingFiles() {
        for (SourceFile sf : files) {
            if (sf.status == SourceFile.Status.ANALYZING) {
                return true;
            }
        }
        return false;
    }

    /**
     * Henuz page listesine eklenmemis ve READY durumundaki dosyalardan PageItem ogelerini olusturur.
     * ANALYZING veya ERROR dosyalari atlanir (sahte 1 sayfa olusmasini onler).
     */
    public synchronized void ensurePagesBuilt() {
        for (SourceFile sf : files) {
            if (sf.status != SourceFile.Status.READY) {
                continue;
            }
            boolean exists = false;
            for (PageItem p : pages) {
                if (p.sourceFileId.equals(sf.id)) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                int count = Math.max(1, sf.pageCount);
                for (int i = 1; i <= count; i++) {
                    PageItem item = new PageItem("p_" + (++pageCounter), sf.id, i);
                    float[] sz = sf.getPageSizePt(i - 1);
                    item.sourceWidthPt = sz[0];
                    item.sourceHeightPt = sz[1];
                    item.textLayerKind = sf.getPageTextKind(i - 1);
                    pages.add(item);
                }
            }
        }
    }

    /**
     * En az bir silinmemis sayfasi kalan dosya sayisini dondurur (Batch sayaci icin).
     */
    public synchronized int countNonEmptyFiles() {
        if (files.isEmpty()) return 0;
        if (pages.isEmpty()) return files.size();
        Set<String> present = new HashSet<>();
        for (PageItem p : pages) {
            present.add(p.sourceFileId);
        }
        int count = 0;
        for (SourceFile sf : files) {
            if (present.contains(sf.id)) {
                count++;
            }
        }
        return count;
    }

    public synchronized void removePage(int index) {
        if (index >= 0 && index < pages.size()) {
            deleteEditedFile(pages.remove(index));
        }
    }

    public synchronized void replacePages(List<PageItem> updated) {
        Set<String> keptIds = new HashSet<>();
        Set<String> keptFileIds = new HashSet<>();
        for (PageItem p : updated) {
            keptIds.add(p.id);
            keptFileIds.add(p.sourceFileId);
        }
        for (PageItem old : pages) {
            if (!keptIds.contains(old.id)) {
                deleteEditedFile(old);
            }
        }
        pages.clear();
        pages.addAll(updated);

        // Tum sayfalari silinen dosyalari files listesinden de kaldir
        for (int i = files.size() - 1; i >= 0; i--) {
            SourceFile sf = files.get(i);
            if (!keptFileIds.contains(sf.id)) {
                deleteImportedFile(sf);
                files.remove(i);
            }
        }
    }

    public static Bitmap loadFullBitmap(Context ctx, PageItem page) throws IOException {
        if (page.isEditedRaster()) {
            Bitmap b = BitmapFilterUtils.decodeSampledFile(
                    new File(page.editedImagePath), BitmapFilterUtils.DEFAULT_MAX_PIXELS);
            if (b != null) {
                Bitmap rot = BitmapFilterUtils.rotateIfNeeded(b, page.rotationDegrees);
                if (rot != b) b.recycle();
                return rot;
            }
        }
        SourceFile sf = get().findFileById(page.sourceFileId);
        if (sf == null) return null;
        Uri uri = Uri.parse(sf.uriString);

        if (sf.isPdf) {
            PdfRenderEngine.RenderedPage rp = PdfRenderEngine.renderPageAtDpi(
                    ctx, uri, Math.max(0, page.pageIndex1Based - 1), 300, sf.pdfPassword);
            Bitmap rot = BitmapFilterUtils.rotateIfNeeded(rp.bitmap, page.rotationDegrees);
            if (rot != rp.bitmap) rp.bitmap.recycle();
            return rot;
        }
        if (sf.isTiff) {
            Bitmap b = TiffReader.readSinglePage(ctx, uri, Math.max(0, page.pageIndex1Based - 1));
            Bitmap rot = BitmapFilterUtils.rotateIfNeeded(b, page.rotationDegrees);
            if (rot != b && b != null) b.recycle();
            return rot;
        }
        Bitmap b = BitmapFilterUtils.decodeSampledBitmap(ctx, uri, BitmapFilterUtils.DEFAULT_MAX_PIXELS);
        if (b == null) return null;
        Bitmap rot = BitmapFilterUtils.rotateIfNeeded(b, page.rotationDegrees);
        if (rot != b) b.recycle();
        return rot;
    }

    public static String saveTempEditedBitmap(Context ctx, PageItem page, Bitmap bitmap) throws IOException {
        File dir = new File(ctx.getCacheDir(), "edited_pages");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        File out = new File(dir, page.id + "_" + System.currentTimeMillis() + ".png");
        File tmp = new File(dir, out.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos);
        }
        if (!tmp.renameTo(out)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("Could not rename edited page temp file");
        }
        deleteEditedFile(page);
        page.editedImagePath = out.getAbsolutePath();
        return page.editedImagePath;
    }

    /**
     * content:// baglantisini tek seferde uygulamanin yerel onbellegine (cacheDir/imports) kopyalar.
     * Tek seferlik stream ve suresi dolan URI izinlerinden kaynaklanan 0-bayt EOF hatalarini onler.
     */
    public static File copySourceToLocalCache(Context ctx, SourceFile sf) throws IOException {
        Uri uri = Uri.parse(sf.uriString);
        if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
            File existing = new File(uri.getPath());
            if (existing.exists() && existing.length() > 0) {
                return existing;
            }
        }

        File dir = new File(ctx.getCacheDir(), "imports");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        String ext = sf.isPdf ? ".pdf" : (sf.isTiff ? ".tif" : ".img");
        File out = new File(dir, sf.id + "_" + System.currentTimeMillis() + ext);
        File tmp = new File(dir, out.getName() + ".tmp");

        long total = 0L;
        try (InputStream is = ctx.getContentResolver().openInputStream(uri);
             FileOutputStream fos = new FileOutputStream(tmp)) {
            if (is == null) {
                throw new IOException("Cannot open input stream for imported file");
            }
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) != -1) {
                fos.write(buf, 0, n);
                total += n;
            }
        }
        if (total == 0L) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("Imported file is empty (0 bytes)");
        }
        if (!tmp.renameTo(out)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("Could not finalize imported cache file");
        }
        sf.uriString = Uri.fromFile(out).toString();
        if (sf.sizeBytes <= 0L) {
            sf.sizeBytes = total;
        }
        return out;
    }

    private static void deleteImportedFile(SourceFile sf) {
        if (sf == null || sf.uriString == null) return;
        try {
            Uri uri = Uri.parse(sf.uriString);
            if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
                File f = new File(uri.getPath());
                String path = f.getAbsolutePath().toLowerCase(Locale.US);
                if (path.contains("imports") && f.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void deleteEditedFile(PageItem p) {
        if (p != null && p.editedImagePath != null) {
            File f = new File(p.editedImagePath);
            if (f.exists()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
            p.editedImagePath = null;
        }
    }
}
