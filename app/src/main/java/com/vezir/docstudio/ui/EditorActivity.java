package com.vezir.docstudio.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.ErrorLogStore;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.data.ThemeHelper;
import com.vezir.docstudio.engine.BitmapFilterUtils;
import com.vezir.docstudio.engine.CornerDetector;
import com.vezir.docstudio.engine.PerspectiveWarper;
import com.vezir.docstudio.model.CornerPoint;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.ui.editor.EditorSessionState;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Asama 3: Tam ekran editor.
 * Buyutecli 4-kose + 4-kenar ortasi secimi, OpenCV otomatik kose bulma, perspektif duzeltme,
 * leke silici firca + geri al, yikici olmayan filtre onizlemesi ve onceki/sonraki sayfa gecisi.
 */
public class EditorActivity extends Activity {

    public static final String EXTRA_PAGE_INDEX = "page_index";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private int pageIndex;
    private Bitmap originalLoadedBitmap;
    private Bitmap cleanWorkingBitmap;
    private boolean previewFilterShowing = false;
    private boolean rasterDirty = false;
    private boolean geometryDirty = false;
    private int editorRotatedDeg = 0;
    private FilterMode pendingFilterMode = FilterMode.ORIGINAL;

    private CornerCropView cropView;
    private TextView titleText;
    private TextView statusText;
    private Button eraserBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applyTheme(this);
        super.onCreate(savedInstanceState);
        pageIndex = getIntent().getIntExtra(EXTRA_PAGE_INDEX, 0);
        buildUi();
        loadCurrentPage();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
        if (cropView != null) {
            cropView.release();
        }
        recycleSafe(cleanWorkingBitmap);
        cleanWorkingBitmap = null;
        recycleSafe(originalLoadedBitmap);
        originalLoadedBitmap = null;
    }

    private static void recycleSafe(Bitmap b) {
        if (b != null && !b.isRecycled()) {
            b.recycle();
        }
    }

    private void buildUi() {
        int bg = ThemeHelper.resolveColor(this, R.attr.dsBgColor);
        int pad = ThemeHelper.dp(this, 8);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);

        // Ust bar: Sadece Kapat (sol) ve Kaydet (sag)
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(pad, pad, pad, pad);

        Button backBtn = UiKit.makeCompactButton(this, "✕", false);
        backBtn.setMinWidth(ThemeHelper.dp(this, 44));
        backBtn.setMinimumWidth(ThemeHelper.dp(this, 44));
        backBtn.setOnClickListener(v -> finish());
        top.addView(backBtn);

        View topSpacer = new View(this);
        topSpacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        top.addView(topSpacer);

        Button saveBtn = UiKit.makeCompactButton(this, getString(R.string.btn_save), true);
        saveBtn.setOnClickListener(v -> savePage());
        top.addView(saveBtn);
        root.addView(top);

        statusText = UiKit.makeText(this, "", 11.5f, true);
        statusText.setPadding(pad, 0, pad, ThemeHelper.dp(this, 4));
        root.addView(statusText);

        // Ana canvas
        cropView = new CornerCropView(this);
        cropView.setOnEraseListener(() -> rasterDirty = true);
        cropView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(cropView);

        // Alt panel: 1) Sayfa X / Y -> 2) Onceki / Sonraki -> 3) Arac cubugu
        LinearLayout bottomPanel = new LinearLayout(this);
        bottomPanel.setOrientation(LinearLayout.VERTICAL);
        bottomPanel.setBackgroundColor(ThemeHelper.resolveColor(this, R.attr.dsCardBgColor));
        bottomPanel.setPadding(0, ThemeHelper.dp(this, 6), 0, 0);

        titleText = UiKit.makeText(this, "", 13.5f, false);
        titleText.setGravity(Gravity.CENTER);
        titleText.setTypeface(null, android.graphics.Typeface.BOLD);
        titleText.setPadding(pad, 0, pad, ThemeHelper.dp(this, 4));
        bottomPanel.addView(titleText);

        LinearLayout navRow = new LinearLayout(this);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        navRow.setGravity(Gravity.CENTER);
        navRow.setPadding(pad, 0, pad, ThemeHelper.dp(this, 4));

        Button prevBtn = UiKit.makeCompactButton(this, "◀", false);
        prevBtn.setMinWidth(ThemeHelper.dp(this, 56));
        prevBtn.setMinimumWidth(ThemeHelper.dp(this, 56));
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.setMarginEnd(ThemeHelper.dp(this, 12));
        prevBtn.setLayoutParams(pLp);
        prevBtn.setOnClickListener(v -> navigate(-1));
        navRow.addView(prevBtn);

        Button nextBtn = UiKit.makeCompactButton(this, "▶", false);
        nextBtn.setMinWidth(ThemeHelper.dp(this, 56));
        nextBtn.setMinimumWidth(ThemeHelper.dp(this, 56));
        nextBtn.setOnClickListener(v -> navigate(1));
        navRow.addView(nextBtn);
        bottomPanel.addView(navRow);

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setPadding(pad, ThemeHelper.dp(this, 4), pad, pad);

        addTool(tools, getString(R.string.btn_auto_corners), v -> autoDetect());
        addTool(tools, getString(R.string.btn_warp_crop), v -> applyWarp());
        addTool(tools, getString(R.string.btn_reset_corners), v -> cropView.resetCorners());
        addTool(tools, getString(R.string.btn_rotate), v -> rotateCurrent());

        eraserBtn = UiKit.makeCompactButton(this, getString(R.string.btn_eraser), false);
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eLp.setMarginEnd(ThemeHelper.dp(this, 6));
        eraserBtn.setLayoutParams(eLp);
        eraserBtn.setOnClickListener(v -> toggleEraser());
        tools.addView(eraserBtn);

        addTool(tools, getString(R.string.btn_undo), v -> {
            if (cropView.undo()) {
                previewFilterShowing = false;
                snapshotCleanIfShowing();
                if (pendingFilterMode != FilterMode.ORIGINAL) {
                    showFilterPreviewAsync(pendingFilterMode, null);
                }
            }
        });
        addTool(tools, getString(R.string.btn_apply_magic), v -> applyFilterPreview(FilterMode.MAGIC_COLOR));
        addTool(tools, getString(R.string.btn_apply_bw), v -> applyFilterPreview(FilterMode.BW_ADAPTIVE));
        addTool(tools, getString(R.string.btn_apply_orig), v -> applyFilterPreview(FilterMode.ORIGINAL));

        scroll.addView(tools);
        bottomPanel.addView(scroll);
        root.addView(bottomPanel);
        setContentView(root);
        UiKit.applySystemBarInsets(root);
    }

    private void addTool(LinearLayout bar, String text, View.OnClickListener l) {
        Button b = UiKit.makeCompactButton(this, text, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(ThemeHelper.dp(this, 6));
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        bar.addView(b);
    }

    private void navigate(int delta) {
        int total = StudioSession.get().getPages().size();
        int next = pageIndex + delta;
        if (next >= 0 && next < total) {
            pageIndex = next;
            loadCurrentPage();
        }
    }

    private void loadCurrentPage() {
        List<PageItem> pages = StudioSession.get().getPages();
        if (pageIndex < 0 || pageIndex >= pages.size()) {
            finish();
            return;
        }
        final PageItem page = pages.get(pageIndex);
        pendingFilterMode = page.filterMode;
        previewFilterShowing = false;
        rasterDirty = false;
        geometryDirty = false;
        editorRotatedDeg = 0;
        cropView.setEraserMode(false);
        eraserBtn.setTextColor(ThemeHelper.resolveColor(this, R.attr.dsTextMainColor));

        titleText.setText(getString(R.string.editor_title, pageIndex + 1, pages.size()));
        statusText.setText(getString(R.string.status_analyzing));

        executor.execute(() -> {
            try {
                Bitmap full = StudioSession.loadFullBitmap(EditorActivity.this, page);
                mainHandler.post(() -> {
                    recycleSafe(cleanWorkingBitmap);
                    cleanWorkingBitmap = null;
                    recycleSafe(originalLoadedBitmap);
                    originalLoadedBitmap = full;
                    cropView.setBitmap(full, page.corners);
                    if (pendingFilterMode != FilterMode.ORIGINAL && full != null) {
                        showFilterPreviewAsync(pendingFilterMode);
                    } else {
                        statusText.setText(getString(R.string.status_ready));
                    }
                });
            } catch (Exception e) {
                ErrorLogStore.record(EditorActivity.this, "EDITOR_LOAD", e);
                mainHandler.post(() -> statusText.setText(getString(R.string.status_error, ErrorLogStore.formatShortError(e))));
            }
        });
    }

    private void snapshotCleanIfShowing() {
        if (!previewFilterShowing && cropView.getBitmap() != null) {
            Bitmap snap = cropView.getBitmap().copy(Bitmap.Config.ARGB_8888, true);
            recycleSafe(cleanWorkingBitmap);
            cleanWorkingBitmap = snap;
        }
    }

    private Bitmap getCleanSource() {
        if (!previewFilterShowing && cropView.getBitmap() != null) {
            return cropView.getBitmap();
        }
        if (cleanWorkingBitmap != null && !cleanWorkingBitmap.isRecycled()) {
            return cleanWorkingBitmap;
        }
        return originalLoadedBitmap;
    }

    private void autoDetect() {
        Bitmap bmp = getCleanSource();
        if (bmp == null) return;
        statusText.setText(getString(R.string.status_analyzing));
        executor.execute(() -> {
            CornerPoint[] detected = CornerDetector.detectDocumentCorners(bmp);
            mainHandler.post(() -> {
                if (detected != null) {
                    cropView.setCorners(detected);
                    statusText.setText(getString(R.string.status_corners_detected));
                }
            });
        });
    }

    private void applyWarp() {
        snapshotCleanIfShowing();
        Bitmap src = getCleanSource();
        CornerPoint[] pts = cropView.getCorners();
        if (src == null || pts == null) return;
        statusText.setText(getString(R.string.status_analyzing));
        final Bitmap srcCopy = src.copy(Bitmap.Config.ARGB_8888, false);
        executor.execute(() -> {
            Bitmap warped = PerspectiveWarper.warp(srcCopy, pts);
            if (warped != srcCopy) {
                srcCopy.recycle();
            }
            mainHandler.post(() -> {
                recycleSafe(cleanWorkingBitmap);
                cleanWorkingBitmap = warped;
                previewFilterShowing = false;
                rasterDirty = true;
                geometryDirty = true;
                cropView.setBitmap(warped, null);
                if (pendingFilterMode != FilterMode.ORIGINAL) {
                    showFilterPreviewAsync(pendingFilterMode);
                } else {
                    statusText.setText(getString(R.string.status_ready));
                }
            });
        });
    }

    private void rotateCurrent() {
        snapshotCleanIfShowing();
        Bitmap src = getCleanSource();
        if (src == null) return;
        Bitmap rot = BitmapFilterUtils.rotateIfNeeded(src, 90);
        if (rot != src) {
            recycleSafe(cleanWorkingBitmap);
            cleanWorkingBitmap = rot;
        }
        previewFilterShowing = false;
        editorRotatedDeg = (editorRotatedDeg + 90) % 360;
        cropView.setBitmap(cleanWorkingBitmap, null);
        if (pendingFilterMode != FilterMode.ORIGINAL) {
            showFilterPreviewAsync(pendingFilterMode);
        }
    }

    private void toggleEraser() {
        boolean next = !cropView.isEraserMode();
        if (next && previewFilterShowing) {
            // Silici temiz (filtresiz) pikseller uzerinde calisir
            Bitmap clean = getCleanSource();
            previewFilterShowing = false;
            cropView.setBitmap(clean, cropView.getCorners());
        }
        cropView.setEraserMode(next);
        eraserBtn.setTextColor(ThemeHelper.resolveColor(this,
                next ? R.attr.dsPrimaryColor : R.attr.dsTextMainColor));
    }

    private void applyFilterPreview(FilterMode mode) {
        snapshotCleanIfShowing();
        pendingFilterMode = mode;
        cropView.setEraserMode(false);
        eraserBtn.setTextColor(ThemeHelper.resolveColor(this, R.attr.dsTextMainColor));

        if (mode == FilterMode.ORIGINAL) {
            Bitmap clean = getCleanSource();
            previewFilterShowing = false;
            if (clean != null) {
                cropView.replacePreviewBitmapPreserveState(clean);
            }
            statusText.setText(getString(R.string.status_ready));
            return;
        }
        showFilterPreviewAsync(mode);
    }

    private void showFilterPreviewAsync(FilterMode mode) {
        showFilterPreviewAsync(mode, null);
    }

    private void showFilterPreviewAsync(FilterMode mode, final String doneStatusOverride) {
        Bitmap clean = getCleanSource();
        if (clean == null) return;
        statusText.setText(getString(R.string.status_analyzing));
        final Bitmap copy = clean.copy(Bitmap.Config.ARGB_8888, false);
        executor.execute(() -> {
            Bitmap filtered = BitmapFilterUtils.applyFilterCopy(copy, mode);
            copy.recycle();
            mainHandler.post(() -> {
                previewFilterShowing = true;
                cropView.replacePreviewBitmapPreserveState(filtered);
                recycleSafe(filtered);
                statusText.setText(doneStatusOverride != null
                        ? doneStatusOverride
                        : getString(R.string.status_ready));
            });
        });
    }

    private void savePage() {
        List<PageItem> pages = StudioSession.get().getPages();
        if (pageIndex < 0 || pageIndex >= pages.size()) return;
        final PageItem page = pages.get(pageIndex);
        page.filterMode = pendingFilterMode;

        final boolean cornersModified = cropView.hasModifiedCorners();
        final CornerPoint[] pts = cornersModified ? cropView.getCorners() : null;
        final boolean needRasterSave = EditorSessionState.needsRasterSave(rasterDirty, cornersModified);

        if (!needRasterSave) {
            // Yalnizca filtre ve/veya dondurme degistiyse vektor PDF (veya mevcut PNG) yeniden yazilmadan korunur
            if (editorRotatedDeg != 0) {
                page.rotationDegrees = EditorSessionState.applyNonRasterRotation(page.rotationDegrees, editorRotatedDeg);
                editorRotatedDeg = 0;
            }
            page.corners = null;
            statusText.setText(getString(R.string.status_saved));
            return;
        }

        snapshotCleanIfShowing();
        Bitmap clean = getCleanSource();
        if (clean == null) return;
        final Bitmap toProcess = clean.copy(Bitmap.Config.ARGB_8888, false);
        statusText.setText(getString(R.string.status_analyzing));

        executor.execute(() -> {
            Bitmap finalBmp = toProcess;
            try {
                if (cornersModified && pts != null) {
                    Bitmap warped = PerspectiveWarper.warp(toProcess, pts);
                    if (warped != toProcess) {
                        toProcess.recycle();
                    }
                    finalBmp = warped;
                    page.geometryModified = true;
                } else if (geometryDirty) {
                    page.geometryModified = true;
                }

                // Fiziksel boyutu koru (90/270 dondurmede en/boy takasi; kirpmada yeni oran)
                float[] nextDims = EditorSessionState.computeBakedDimensions(
                        page.getEffectiveSourceWidthPt(),
                        page.getEffectiveSourceHeightPt(),
                        editorRotatedDeg,
                        cornersModified || geometryDirty,
                        finalBmp.getWidth(),
                        finalBmp.getHeight());
                page.sourceWidthPt = nextDims[0];
                page.sourceHeightPt = nextDims[1];
                page.bakedRotationDegrees = EditorSessionState.applyBakedRotation(
                        page.bakedRotationDegrees, page.rotationDegrees, editorRotatedDeg);
                page.rotationDegrees = 0; // Kaydedilen PNG zaten dondurulmus durumda
                page.corners = null;

                StudioSession.saveTempEditedBitmap(EditorActivity.this, page, finalBmp);
                final Bitmap savedSnap = finalBmp.copy(Bitmap.Config.ARGB_8888, true);
                finalBmp.recycle();

                mainHandler.post(() -> {
                    recycleSafe(cleanWorkingBitmap);
                    cleanWorkingBitmap = savedSnap;
                    rasterDirty = false;
                    geometryDirty = false;
                    editorRotatedDeg = 0;
                    previewFilterShowing = false;
                    cropView.setBitmap(savedSnap, null);
                    if (pendingFilterMode != FilterMode.ORIGINAL) {
                        showFilterPreviewAsync(pendingFilterMode, getString(R.string.status_saved));
                    } else {
                        statusText.setText(getString(R.string.status_saved));
                    }
                });
            } catch (Exception e) {
                recycleSafe(finalBmp);
                ErrorLogStore.record(EditorActivity.this, "EDITOR_SAVE", e);
                mainHandler.post(() -> statusText.setText(getString(R.string.status_error, ErrorLogStore.formatShortError(e))));
            }
        });
    }
}
