package com.vezir.docstudio.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.data.ThemeHelper;
import com.vezir.docstudio.engine.BitmapFilterUtils;
import com.vezir.docstudio.engine.PdfRenderEngine;
import com.vezir.docstudio.engine.TiffReader;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.PageSizeSpec;
import com.vezir.docstudio.model.PaperSize;
import com.vezir.docstudio.model.SourceFile;
import com.vezir.docstudio.model.TextLayerKind;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Asama 2: Sayfalar Izgarasi.
 * Sade 6 butonlu arac cubugu (Secim, Dondur, Filtre, Boyut, Metin, Sil) ve
 * boyut/filtre/metin katmani etiketli onizleme kartlari.
 */
public class PagesActivity extends Activity {

    private static final PaperSize[] PRESET_SIZES = new PaperSize[]{
            PaperSize.A5, PaperSize.A4, PaperSize.A3, PaperSize.A2,
            PaperSize.A1, PaperSize.A0, PaperSize.LETTER, PaperSize.LEGAL
    };

    private final ExecutorService thumbExecutor = Executors.newFixedThreadPool(2);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> thumbCache = new LruCache<>(40);

    private TextView headerTitle;
    private TextView statusText;
    private PageAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applyTheme(this);
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        thumbCache.evictAll();
        refresh();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        thumbExecutor.shutdownNow();
        thumbCache.evictAll();
    }

    private void buildUi() {
        int bg = ThemeHelper.resolveColor(this, R.attr.dsBgColor);
        int pad = ThemeHelper.dp(this, 10);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);

        // Ust bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(pad, pad, pad, ThemeHelper.dp(this, 6));

        Button backBtn = UiKit.makeCompactButton(this, getString(R.string.btn_back), false);
        backBtn.setOnClickListener(v -> finish());
        topBar.addView(backBtn);

        headerTitle = UiKit.makeText(this, "", 15.5f, false);
        headerTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        headerTitle.setPadding(ThemeHelper.dp(this, 10), 0, 0, 0);
        headerTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topBar.addView(headerTitle);
        root.addView(topBar);

        // Sade 6 butonlu arac cubugu (2x3 veya tek satir esit paylasim — yatay kaydirmasiz)
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setPadding(pad, ThemeHelper.dp(this, 2), pad, ThemeHelper.dp(this, 4));
        addEqualToolBtn(row1, R.string.btn_selection_menu, false, v -> showSelectionMenu());
        addEqualToolBtn(row1, R.string.btn_rotate, false, v -> rotateSelected());
        addEqualToolBtn(row1, R.string.btn_filter_menu, false, v -> showFilterMenu());
        root.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setPadding(pad, 0, pad, ThemeHelper.dp(this, 6));
        addEqualToolBtn(row2, R.string.btn_size_menu, false, v -> showSizeMenu());
        addEqualToolBtn(row2, R.string.btn_text_menu, false, v -> showTextMenu());
        addEqualToolBtn(row2, R.string.btn_delete, true, v -> deleteSelected());
        root.addView(row2);

        statusText = UiKit.makeText(this, getString(R.string.status_ready), 12f, true);
        statusText.setPadding(pad, 0, pad, ThemeHelper.dp(this, 4));
        root.addView(statusText);

        // Izgara
        GridView grid = new GridView(this);
        grid.setNumColumns(2);
        grid.setHorizontalSpacing(ThemeHelper.dp(this, 10));
        grid.setVerticalSpacing(ThemeHelper.dp(this, 10));
        grid.setPadding(pad, ThemeHelper.dp(this, 4), pad, pad);
        grid.setClipToPadding(false);
        grid.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        adapter = new PageAdapter();
        grid.setAdapter(adapter);
        root.addView(grid);

        // Alt bar: Tek net Tamam butonu
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setPadding(pad, ThemeHelper.dp(this, 8), pad, pad);
        bottom.setBackgroundColor(ThemeHelper.resolveColor(this, R.attr.dsCardBgColor));

        Button doneBtn = UiKit.makeButton(this, getString(R.string.btn_done), true);
        doneBtn.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        doneBtn.setOnClickListener(v -> finish());
        bottom.addView(doneBtn);
        root.addView(bottom);

        setContentView(root);
        UiKit.applySystemBarInsets(root);
    }

    private void addEqualToolBtn(LinearLayout bar, int textRes, boolean danger, View.OnClickListener l) {
        Button b = UiKit.makeCompactButton(this, getString(textRes), false);
        if (danger) {
            b.setTextColor(ThemeHelper.resolveColor(this, R.attr.dsDangerColor));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (bar.getChildCount() > 0) {
            lp.setMarginStart(ThemeHelper.dp(this, 6));
        }
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        bar.addView(b);
    }

    private void refresh() {
        List<PageItem> pages = StudioSession.get().getPages();
        int sel = 0;
        for (PageItem p : pages) if (p.selected) sel++;
        headerTitle.setText(getString(R.string.pages_title, sel, pages.size()));
        adapter.notifyDataSetChanged();
    }

    private boolean requireSelection() {
        if (getSelectedPages().isEmpty()) {
            statusText.setText(getString(R.string.status_no_pages_selected));
            return false;
        }
        statusText.setText(getString(R.string.status_ready));
        return true;
    }

    private void showSelectionMenu() {
        final String[] items = new String[]{
                getString(R.string.btn_select_all),
                getString(R.string.btn_invert_selection),
                getString(R.string.btn_clear_selection)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.btn_selection_menu)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        for (PageItem p : StudioSession.get().getPages()) p.selected = true;
                    } else if (which == 1) {
                        for (PageItem p : StudioSession.get().getPages()) p.selected = !p.selected;
                    } else {
                        for (PageItem p : StudioSession.get().getPages()) p.selected = false;
                    }
                    refresh();
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private void showFilterMenu() {
        if (!requireSelection()) return;
        final String[] items = new String[]{
                getString(R.string.mode_original),
                getString(R.string.mode_magic),
                getString(R.string.mode_bw),
                getString(R.string.mode_fax_300)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.accordion_filters_title)
                .setItems(items, (d, which) -> {
                    FilterMode mode = FilterMode.ORIGINAL;
                    if (which == 1) mode = FilterMode.MAGIC_COLOR;
                    else if (which == 2) mode = FilterMode.BW_ADAPTIVE;
                    else if (which == 3) mode = FilterMode.FAX_300DPI_G4;
                    for (PageItem p : StudioSession.get().getPages()) {
                        if (p.selected) p.filterMode = mode;
                    }
                    thumbCache.evictAll();
                    refresh();
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private void showSizeMenu() {
        if (!requireSelection()) return;
        String[] items = new String[PRESET_SIZES.length + 2];
        items[0] = getString(R.string.size_original_option);
        for (int i = 0; i < PRESET_SIZES.length; i++) {
            PaperSize ps = PRESET_SIZES[i];
            items[i + 1] = String.format(Locale.US, "%s (%.1f × %.1f cm)", ps.label, ps.widthCm, ps.heightCm);
        }
        items[items.length - 1] = getString(R.string.size_custom_option);

        new AlertDialog.Builder(this)
                .setTitle(R.string.accordion_size_title)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        applySizeToSelected(null);
                    } else if (which == items.length - 1) {
                        showCustomSizeDialog();
                    } else {
                        PaperSize ps = PRESET_SIZES[which - 1];
                        applySizeToSelected(PageSizeSpec.ofPreset(ps));
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private void showCustomSizeDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = ThemeHelper.dp(this, 16);
        box.setPadding(p, p, p, p);

        final EditText wInput = new EditText(this);
        wInput.setHint(R.string.size_width_cm);
        wInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        wInput.setText("21.0");
        box.addView(wInput);

        final EditText hInput = new EditText(this);
        hInput.setHint(R.string.size_height_cm);
        hInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        hInput.setText("29.7");
        box.addView(hInput);

        new AlertDialog.Builder(this)
                .setTitle(R.string.size_custom_option)
                .setView(box)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_apply, (d, w) -> {
                    try {
                        float cw = Float.parseFloat(wInput.getText().toString().trim().replace(',', '.'));
                        float ch = Float.parseFloat(hInput.getText().toString().trim().replace(',', '.'));
                        if (cw <= 0f || ch <= 0f || cw > 500f || ch > 500f) {
                            statusText.setText(getString(R.string.size_invalid_cm));
                            return;
                        }
                        applySizeToSelected(PageSizeSpec.ofCustomCm(cw, ch));
                    } catch (Exception e) {
                        statusText.setText(getString(R.string.size_invalid_cm));
                    }
                })
                .show();
    }

    private void applySizeToSelected(PageSizeSpec spec) {
        for (PageItem p : StudioSession.get().getPages()) {
            if (p.selected) p.targetSize = spec;
        }
        refresh();
    }

    private void showTextMenu() {
        if (!requireSelection()) return;
        final String[] items = new String[]{
                getString(R.string.ocr_option_keep),
                getString(R.string.ocr_option_re_ocr),
                getString(R.string.ocr_option_remove)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.accordion_ocr_title)
                .setItems(items, (d, which) -> {
                    OcrAction action = OcrAction.KEEP;
                    if (which == 1) action = OcrAction.RE_OCR;
                    else if (which == 2) action = OcrAction.REMOVE_OCR;

                    boolean anyDigitalIgnored = false;
                    for (PageItem p : StudioSession.get().getPages()) {
                        if (!p.selected) continue;
                        if (action == OcrAction.REMOVE_OCR && p.textLayerKind == TextLayerKind.DIGITAL_TEXT) {
                            anyDigitalIgnored = true;
                            continue;
                        }
                        p.ocrAction = action;
                    }
                    if (anyDigitalIgnored) {
                        statusText.setText(getString(R.string.ocr_digital_note));
                    }
                    refresh();
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private void rotateSelected() {
        if (!requireSelection()) return;
        for (PageItem p : StudioSession.get().getPages()) {
            if (p.selected) p.rotationDegrees = (p.rotationDegrees + 90) % 360;
        }
        thumbCache.evictAll();
        refresh();
    }

    private void deleteSelected() {
        if (!requireSelection()) return;
        List<PageItem> kept = new ArrayList<>();
        for (PageItem p : StudioSession.get().getPages()) {
            if (!p.selected) kept.add(p);
        }
        StudioSession.get().replacePages(kept);
        thumbCache.evictAll();
        refresh();
    }

    private List<PageItem> getSelectedPages() {
        List<PageItem> out = new ArrayList<>();
        for (PageItem p : StudioSession.get().getPages()) {
            if (p.selected) out.add(p);
        }
        return out;
    }

    private static final class PageHolder {
        ImageView thumb;
        CheckBox checkBox;
        TextView tagTv;
        TextView sizeTv;
        TextView ocrTv;
    }

    private class PageAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return StudioSession.get().getPages().size();
        }

        @Override
        public PageItem getItem(int position) {
            return StudioSession.get().getPages().get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(final int position, View convertView, ViewGroup parent) {
            final PageItem page = getItem(position);
            LinearLayout card;
            PageHolder holder;

            if (convertView == null) {
                card = UiKit.makeCard(PagesActivity.this);
                int cp = ThemeHelper.dp(PagesActivity.this, 8);
                card.setPadding(cp, cp, cp, cp);

                holder = new PageHolder();
                holder.thumb = new ImageView(PagesActivity.this);
                holder.thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
                holder.thumb.setBackgroundColor(ThemeHelper.resolveColor(PagesActivity.this, R.attr.dsBgColor));
                holder.thumb.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(PagesActivity.this, 180)));
                card.addView(holder.thumb);

                LinearLayout footer = new LinearLayout(PagesActivity.this);
                footer.setOrientation(LinearLayout.HORIZONTAL);
                footer.setGravity(Gravity.CENTER_VERTICAL);
                footer.setPadding(0, ThemeHelper.dp(PagesActivity.this, 4), 0, 0);

                holder.checkBox = new CheckBox(PagesActivity.this);
                holder.checkBox.setTextColor(ThemeHelper.resolveColor(PagesActivity.this, R.attr.dsTextMainColor));
                holder.checkBox.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                footer.addView(holder.checkBox);

                holder.tagTv = UiKit.makeText(PagesActivity.this, "", 10f, false);
                holder.tagTv.setTextColor(ThemeHelper.resolveColor(PagesActivity.this, R.attr.dsAccentColor));
                footer.addView(holder.tagTv);
                card.addView(footer);

                holder.sizeTv = UiKit.makeText(PagesActivity.this, "", 10.5f, true);
                card.addView(holder.sizeTv);

                holder.ocrTv = UiKit.makeText(PagesActivity.this, "", 10.5f, true);
                card.addView(holder.ocrTv);

                card.setTag(holder);
            } else {
                card = (LinearLayout) convertView;
                holder = (PageHolder) card.getTag();
            }

            final ImageView iv = holder.thumb;
            String cacheKey = page.id + "_" + page.rotationDegrees + "_" + page.filterMode + "_" + page.editedImagePath;
            iv.setTag(cacheKey);
            Bitmap cached = thumbCache.get(cacheKey);
            if (cached != null && !cached.isRecycled()) {
                iv.setImageBitmap(cached);
            } else {
                iv.setImageDrawable(null);
                thumbExecutor.execute(() -> {
                    Bitmap b = loadThumb(page);
                    if (b != null) {
                        thumbCache.put(cacheKey, b);
                        mainHandler.post(() -> {
                            if (cacheKey.equals(iv.getTag())) {
                                iv.setImageBitmap(b);
                            }
                        });
                    }
                });
            }

            holder.checkBox.setOnCheckedChangeListener(null);
            holder.checkBox.setChecked(page.selected);
            holder.checkBox.setText(getString(R.string.page_card_label, position + 1));
            holder.checkBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
                page.selected = isChecked;
                headerTitle.setText(getString(R.string.pages_title, getSelectedPages().size(), getCount()));
            });

            String tag = buildFilterTag(page);
            if (!tag.isEmpty()) {
                holder.tagTv.setText(tag);
                holder.tagTv.setVisibility(View.VISIBLE);
            } else {
                holder.tagTv.setText("");
                holder.tagTv.setVisibility(View.GONE);
            }

            holder.sizeTv.setText(buildSizeLabel(page));

            holder.ocrTv.setText(buildTextLabel(page));
            boolean pendingOcr = page.ocrAction != OcrAction.KEEP
                    || (page.geometryModified && page.textLayerKind != TextLayerKind.NONE);
            holder.ocrTv.setTextColor(ThemeHelper.resolveColor(PagesActivity.this,
                    pendingOcr ? R.attr.dsPrimaryColor : R.attr.dsTextMutedColor));

            iv.setOnClickListener(v -> {
                Intent i = new Intent(PagesActivity.this, EditorActivity.class);
                i.putExtra(EditorActivity.EXTRA_PAGE_INDEX, position);
                startActivity(i);
            });

            return card;
        }
    }

    private String buildFilterTag(PageItem p) {
        if (p.filterMode == FilterMode.FAX_300DPI_G4) return getString(R.string.page_tag_fax);
        if (p.filterMode == FilterMode.BW_ADAPTIVE) return getString(R.string.page_tag_bw);
        if (p.filterMode == FilterMode.MAGIC_COLOR) return getString(R.string.page_tag_magic);
        if (p.isEditedRaster()) return getString(R.string.page_tag_edited);
        return "";
    }

    private String buildSizeLabel(PageItem p) {
        float wPt = p.getEffectiveSourceWidthPt();
        float hPt = p.getEffectiveSourceHeightPt();
        String srcPreset = PaperSize.matchPresetName(wPt, hPt);
        String orient = getString(wPt > hPt ? R.string.page_orient_landscape : R.string.page_orient_portrait);
        float wCm = PaperSize.ptToCm(wPt);
        float hCm = PaperSize.ptToCm(hPt);
        String srcText = (srcPreset != null)
                ? String.format(Locale.US, "%s %s • %.1f×%.1f cm", srcPreset, orient, wCm, hCm)
                : String.format(Locale.US, "%s • %.1f×%.1f cm", getString(R.string.page_size_custom_label), wCm, hCm);
        if (p.targetSize != null) {
            String srcShort = srcPreset != null ? srcPreset : getString(R.string.page_size_custom_label);
            return srcShort + " → " + p.targetSize.getShortLabel();
        }
        return srcText;
    }

    private String buildTextLabel(PageItem p) {
        String base;
        if (p.textLayerKind == TextLayerKind.INVISIBLE_OCR) {
            base = getString(R.string.page_text_ocr);
        } else if (p.textLayerKind == TextLayerKind.DIGITAL_TEXT) {
            base = getString(R.string.page_text_digital);
        } else {
            base = getString(R.string.page_text_none);
        }

        if (p.ocrAction == OcrAction.RE_OCR) {
            return base + " " + getString(R.string.page_ocr_pending_re);
        }
        if (p.ocrAction == OcrAction.REMOVE_OCR && p.textLayerKind != TextLayerKind.DIGITAL_TEXT) {
            return base + " " + getString(R.string.page_ocr_pending_remove);
        }
        if (p.geometryModified && p.textLayerKind != TextLayerKind.NONE) {
            return base + " " + getString(R.string.page_ocr_pending_re_cropped);
        }
        return base;
    }

    private Bitmap loadThumb(PageItem page) {
        try {
            Bitmap raw;
            if (page.isEditedRaster()) {
                raw = BitmapFilterUtils.decodeSampledFile(new File(page.editedImagePath), 400_000L);
                if (raw == null) return null;
                Bitmap rot = BitmapFilterUtils.rotateIfNeeded(raw, page.rotationDegrees);
                if (rot != raw) raw.recycle();
                if (page.filterMode != FilterMode.ORIGINAL) {
                    Bitmap filt = BitmapFilterUtils.applyFilterCopy(rot, page.filterMode);
                    rot.recycle();
                    return filt;
                }
                return rot;
            }
            SourceFile sf = StudioSession.get().findFileById(page.sourceFileId);
            if (sf == null) return null;
            Uri uri = Uri.parse(sf.uriString);
            if (sf.isPdf) {
                raw = PdfRenderEngine.renderThumbnail(this, uri, Math.max(0, page.pageIndex1Based - 1), 320);
            } else if (sf.isTiff) {
                raw = TiffReader.readSinglePage(this, uri, Math.max(0, page.pageIndex1Based - 1));
            } else {
                raw = BitmapFilterUtils.decodeSampledBitmap(this, uri, 400_000L);
            }
            if (raw == null) return null;
            Bitmap rot = BitmapFilterUtils.rotateIfNeeded(raw, page.rotationDegrees);
            if (rot != raw) raw.recycle();
            if (page.filterMode != FilterMode.ORIGINAL) {
                Bitmap filt = BitmapFilterUtils.applyFilterCopy(rot, page.filterMode);
                rot.recycle();
                return filt;
            }
            return rot;
        } catch (Exception e) {
            return null;
        }
    }
}
