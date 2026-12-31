package com.vezir.docstudio.ui.pages;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.AppPrefs;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.data.ThemeHelper;
import com.vezir.docstudio.engine.PageRangeParser;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.PageSizeSpec;
import com.vezir.docstudio.model.PaperSize;
import com.vezir.docstudio.model.StudioModule;
import com.vezir.docstudio.model.TextLayerKind;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * PagesActivity tarafindan kullanilan secim, filtre, boyut, ozel cm ve metin/OCR diyaloglari.
 */
public final class PageDialogs {

    public interface Callback {
        void onChanged(boolean clearThumbCache);
        void onStatus(String message);
        void onSelectBlankPages();
        void onDuplicateSelected();
        void onInsertBlankPage();
    }

    private static final PaperSize[] PRESET_SIZES = new PaperSize[]{
            PaperSize.A5, PaperSize.A4, PaperSize.A3, PaperSize.A2,
            PaperSize.A1, PaperSize.A0, PaperSize.LETTER, PaperSize.LEGAL
    };

    private PageDialogs() {
    }

    public static void showSelectionMenu(Activity activity, Callback cb) {
        final boolean adv = AppPrefs.isModuleEnabled(activity, StudioModule.ADVANCED_TOOLS);
        List<String> list = new ArrayList<>();
        list.add(activity.getString(R.string.btn_select_all));
        list.add(activity.getString(R.string.btn_invert_selection));
        list.add(activity.getString(R.string.btn_clear_selection));
        if (adv) {
            list.add(activity.getString(R.string.btn_select_blank_pages));
            list.add(activity.getString(R.string.btn_select_range));
            list.add(activity.getString(R.string.btn_duplicate_selected));
            list.add(activity.getString(R.string.btn_insert_blank_page));
        }
        final String[] items = list.toArray(new String[0]);
        new AlertDialog.Builder(activity)
                .setTitle(R.string.btn_selection_menu)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        for (PageItem p : StudioSession.get().getPages()) p.selected = true;
                        cb.onChanged(false);
                    } else if (which == 1) {
                        for (PageItem p : StudioSession.get().getPages()) p.selected = !p.selected;
                        cb.onChanged(false);
                    } else if (which == 2) {
                        for (PageItem p : StudioSession.get().getPages()) p.selected = false;
                        cb.onChanged(false);
                    } else if (which == 3 && adv) {
                        cb.onSelectBlankPages();
                    } else if (which == 4 && adv) {
                        showRangeSelectionDialog(activity, cb);
                    } else if (which == 5 && adv) {
                        cb.onDuplicateSelected();
                    } else if (which == 6 && adv) {
                        cb.onInsertBlankPage();
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private static void showRangeSelectionDialog(Activity activity, Callback cb) {
        final EditText input = new EditText(activity);
        input.setHint(R.string.page_range_hint);
        input.setSingleLine(true);
        int p = ThemeHelper.dp(activity, 16);
        LinearLayout box = new LinearLayout(activity);
        box.setPadding(p, p / 2, p, 0);
        box.addView(input);

        new AlertDialog.Builder(activity)
                .setTitle(R.string.btn_select_range)
                .setView(box)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_apply, (d, w) -> {
                    List<PageItem> pages = StudioSession.get().getPages();
                    try {
                        Set<Integer> indices = PageRangeParser.parse0Based(
                                input.getText().toString(), pages.size());
                        for (int i = 0; i < pages.size(); i++) {
                            pages.get(i).selected = indices.contains(i);
                        }
                        cb.onChanged(false);
                    } catch (IllegalArgumentException e) {
                        cb.onStatus(activity.getString(R.string.status_invalid_page_range));
                    }
                })
                .show();
    }

    public static void showFilterMenu(Activity activity, Callback cb) {
        final String[] items = new String[]{
                activity.getString(R.string.mode_original),
                activity.getString(R.string.mode_magic),
                activity.getString(R.string.mode_bw),
                activity.getString(R.string.mode_fax_300)
        };
        new AlertDialog.Builder(activity)
                .setTitle(R.string.accordion_filters_title)
                .setItems(items, (d, which) -> {
                    FilterMode mode = FilterMode.ORIGINAL;
                    if (which == 1) mode = FilterMode.MAGIC_COLOR;
                    else if (which == 2) mode = FilterMode.BW_ADAPTIVE;
                    else if (which == 3) mode = FilterMode.FAX_300DPI_G4;
                    for (PageItem p : StudioSession.get().getPages()) {
                        if (p.selected) p.filterMode = mode;
                    }
                    cb.onChanged(true);
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    public static void showSizeMenu(Activity activity, Callback cb) {
        String[] items = new String[PRESET_SIZES.length + 2];
        items[0] = activity.getString(R.string.size_original_option);
        for (int i = 0; i < PRESET_SIZES.length; i++) {
            PaperSize ps = PRESET_SIZES[i];
            items[i + 1] = String.format(Locale.US, "%s (%.1f × %.1f cm)", ps.label, ps.widthCm, ps.heightCm);
        }
        items[items.length - 1] = activity.getString(R.string.size_custom_option);

        new AlertDialog.Builder(activity)
                .setTitle(R.string.accordion_size_title)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        applySizeToSelected(null, cb);
                    } else if (which == items.length - 1) {
                        showCustomSizeDialog(activity, cb);
                    } else {
                        PaperSize ps = PRESET_SIZES[which - 1];
                        applySizeToSelected(PageSizeSpec.ofPreset(ps), cb);
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private static void showCustomSizeDialog(Activity activity, Callback cb) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = ThemeHelper.dp(activity, 16);
        box.setPadding(p, p, p, p);

        final EditText wInput = new EditText(activity);
        wInput.setHint(R.string.size_width_cm);
        wInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        wInput.setText("21.0");
        box.addView(wInput);

        final EditText hInput = new EditText(activity);
        hInput.setHint(R.string.size_height_cm);
        hInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        hInput.setText("29.7");
        box.addView(hInput);

        new AlertDialog.Builder(activity)
                .setTitle(R.string.size_custom_option)
                .setView(box)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_apply, (d, w) -> {
                    try {
                        float cw = Float.parseFloat(wInput.getText().toString().trim().replace(',', '.'));
                        float ch = Float.parseFloat(hInput.getText().toString().trim().replace(',', '.'));
                        if (cw <= 0f || ch <= 0f || cw > 500f || ch > 500f) {
                            cb.onStatus(activity.getString(R.string.size_invalid_cm));
                            return;
                        }
                        applySizeToSelected(PageSizeSpec.ofCustomCm(cw, ch), cb);
                    } catch (Exception e) {
                        cb.onStatus(activity.getString(R.string.size_invalid_cm));
                    }
                })
                .show();
    }

    private static void applySizeToSelected(PageSizeSpec spec, Callback cb) {
        for (PageItem p : StudioSession.get().getPages()) {
            if (p.selected) p.targetSize = spec;
        }
        cb.onChanged(false);
    }

    public static void showTextMenu(Activity activity, Callback cb) {
        final String[] items = new String[]{
                activity.getString(R.string.ocr_option_keep),
                activity.getString(R.string.ocr_option_re_ocr),
                activity.getString(R.string.ocr_option_remove)
        };
        new AlertDialog.Builder(activity)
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
                        cb.onStatus(activity.getString(R.string.ocr_digital_note));
                    }
                    cb.onChanged(false);
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }
}
