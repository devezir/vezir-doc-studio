package com.vezir.docstudio.ui.main;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.AppPrefs;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.data.ThemeHelper;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.SourceFile;
import com.vezir.docstudio.model.TextLayerKind;
import com.vezir.docstudio.ui.UiKit;
import java.util.List;

/**
 * Ana ekrandaki Metin Tanima (OCR) akordiyonunun UI ve durum kontrolcusu.
 */
public final class OcrAccordionController {

    public interface Callback {
        void onChanged();
    }

    public static final int OCR_ID_KEEP = 60;
    public static final int OCR_ID_RE_ALL = 61;
    public static final int OCR_ID_REMOVE_ALL = 62;

    private static final String[] OCR_LANG_CODES = new String[]{
            "tur+eng", "tur", "eng", "deu", "spa", "fra", "ara", "rus"
    };
    private static final String[] OCR_LANG_LABELS = new String[]{
            "TR + EN", "Türkçe (tur)", "English (eng)", "Deutsch (deu)",
            "Español (spa)", "Français (fra)", "العربية (ara)", "Русский (rus)"
    };

    private final Context ctx;
    private final Callback callback;
    private final LinearLayout body;
    private final RadioGroup ocrRadioGroup;
    private final Spinner ocrLangSpinner;
    private final CheckBox skipDigitalCheck;
    private TextView headerSummary;
    private boolean restoringPrefs = false;

    public OcrAccordionController(Context ctx, Callback callback) {
        this.ctx = ctx;
        this.callback = callback;

        body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, ThemeHelper.dp(ctx, 8), 0, 0);

        ocrRadioGroup = new RadioGroup(ctx);
        ocrRadioGroup.setOrientation(RadioGroup.VERTICAL);
        addRadio(OCR_ID_KEEP, ctx.getString(R.string.ocr_keep_per_page), true);
        addRadio(OCR_ID_RE_ALL, ctx.getString(R.string.ocr_re_ocr_all), false);
        addRadio(OCR_ID_REMOVE_ALL, ctx.getString(R.string.ocr_remove_all), false);
        body.addView(ocrRadioGroup);

        LinearLayout langRow = new LinearLayout(ctx);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        langRow.setGravity(Gravity.CENTER_VERTICAL);
        langRow.setPadding(ThemeHelper.dp(ctx, 4), ThemeHelper.dp(ctx, 6), 0, 0);
        langRow.addView(UiKit.makeText(ctx, ctx.getString(R.string.ocr_lang_label) + ": ", 13f, true));
        ocrLangSpinner = new Spinner(ctx);
        ocrLangSpinner.setAdapter(new ArrayAdapter<>(ctx,
                android.R.layout.simple_spinner_dropdown_item, OCR_LANG_LABELS));
        langRow.addView(ocrLangSpinner);
        body.addView(langRow);

        skipDigitalCheck = new CheckBox(ctx);
        skipDigitalCheck.setText(R.string.ocr_skip_digital);
        skipDigitalCheck.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor));
        body.addView(skipDigitalCheck);

        TextView digitalNote = UiKit.makeText(ctx, ctx.getString(R.string.ocr_digital_note), 11f, true);
        digitalNote.setPadding(ThemeHelper.dp(ctx, 4), ThemeHelper.dp(ctx, 2), 0, 0);
        body.addView(digitalNote);

        restoringPrefs = true;
        int savedLangIdx = AppPrefs.getOcrLangIndex(ctx);
        if (savedLangIdx >= 0 && savedLangIdx < OCR_LANG_CODES.length) {
            ocrLangSpinner.setSelection(savedLangIdx);
        }
        skipDigitalCheck.setChecked(AppPrefs.getSkipDigitalOcr(ctx));
        restoringPrefs = false;

        ocrLangSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (!restoringPrefs) AppPrefs.setOcrLangIndex(ctx, position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        skipDigitalCheck.setOnCheckedChangeListener((btn, checked) -> {
            if (!restoringPrefs) AppPrefs.setSkipDigitalOcr(ctx, checked);
            updateSummary();
            if (callback != null) callback.onChanged();
        });
        ocrRadioGroup.setOnCheckedChangeListener((group, checkedId) -> {
            updateSummary();
            if (callback != null) callback.onChanged();
        });
    }

    public LinearLayout getBodyView() {
        return body;
    }

    public void attachSummaryView(TextView summary) {
        this.headerSummary = summary;
    }

    public void checkOcrAction(int ocrId) {
        if (ocrRadioGroup.findViewById(ocrId) != null) {
            ocrRadioGroup.check(ocrId);
        }
    }

    public int getCheckedOcrId() {
        return ocrRadioGroup.getCheckedRadioButtonId();
    }

    public OcrAction getSelectedOverrideOcr() {
        int id = ocrRadioGroup.getCheckedRadioButtonId();
        if (id == OCR_ID_RE_ALL) return OcrAction.RE_OCR;
        if (id == OCR_ID_REMOVE_ALL) return OcrAction.REMOVE_OCR;
        return null;
    }

    public String getSelectedOcrLang() {
        int idx = ocrLangSpinner.getSelectedItemPosition();
        if (idx >= 0 && idx < OCR_LANG_CODES.length) return OCR_LANG_CODES[idx];
        return "tur+eng";
    }

    public boolean isSkipDigitalChecked() {
        return skipDigitalCheck.isChecked();
    }

    public boolean hasAnyPendingOcr() {
        if (getSelectedOverrideOcr() == OcrAction.RE_OCR) return true;
        for (PageItem p : StudioSession.get().getPages()) {
            if (p.ocrAction == OcrAction.RE_OCR
                    || (p.geometryModified && p.textLayerKind != TextLayerKind.NONE)) {
                return true;
            }
        }
        return false;
    }

    public void updateSummary() {
        if (headerSummary == null) return;
        OcrAction override = getSelectedOverrideOcr();
        if (override == OcrAction.RE_OCR) {
            headerSummary.setText(ctx.getString(R.string.ocr_summary_re_all));
            return;
        }
        if (override == OcrAction.REMOVE_OCR) {
            headerSummary.setText(ctx.getString(R.string.ocr_summary_remove_all));
            return;
        }
        int withText = 0;
        int pending = 0;
        List<PageItem> pages = StudioSession.get().getPages();
        if (!pages.isEmpty()) {
            for (PageItem p : pages) {
                if (p.textLayerKind != TextLayerKind.NONE) withText++;
                if (p.ocrAction != OcrAction.KEEP
                        || (p.geometryModified && p.textLayerKind != TextLayerKind.NONE)) {
                    pending++;
                }
            }
        } else {
            for (SourceFile sf : StudioSession.get().getFiles()) {
                withText += sf.textLayerPages.size();
            }
        }
        headerSummary.setText(pending > 0
                ? ctx.getString(R.string.ocr_summary_keep_pending, pending)
                : ctx.getString(R.string.ocr_summary_keep, withText));
    }

    private void addRadio(int id, String label, boolean checked) {
        RadioButton rb = new RadioButton(ctx);
        rb.setId(id);
        rb.setText(label);
        rb.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor));
        rb.setMinHeight(ThemeHelper.dp(ctx, 40));
        rb.setChecked(checked);
        ocrRadioGroup.addView(rb);
    }
}
