package com.vezir.docstudio.ui.main;

import android.content.Context;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.AppPrefs;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.data.ThemeHelper;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.PageItem;

/**
 * Ana ekrandaki Filtreler akordiyonunun UI ve durum kontrolcusu.
 */
public final class FilterAccordionController {

    public static final int MODE_ID_KEEP = 10;
    public static final int MODE_ID_ORIGINAL = 11;
    public static final int MODE_ID_MAGIC = 12;
    public static final int MODE_ID_BW = 13;
    public static final int MODE_ID_FAX = 14;

    private final Context ctx;
    private final LinearLayout body;
    private final RadioGroup modeRadioGroup;
    private TextView headerSummary;
    private boolean restoringPrefs = false;

    public FilterAccordionController(Context ctx) {
        this.ctx = ctx;

        body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, ThemeHelper.dp(ctx, 8), 0, 0);

        modeRadioGroup = new RadioGroup(ctx);
        modeRadioGroup.setOrientation(RadioGroup.VERTICAL);
        addRadio(MODE_ID_KEEP, ctx.getString(R.string.mode_keep_per_page), true);
        addRadio(MODE_ID_ORIGINAL, ctx.getString(R.string.mode_original), false);
        addRadio(MODE_ID_MAGIC, ctx.getString(R.string.mode_magic), false);
        addRadio(MODE_ID_BW, ctx.getString(R.string.mode_bw), false);
        addRadio(MODE_ID_FAX, ctx.getString(R.string.mode_fax_300), false);
        body.addView(modeRadioGroup);

        restoringPrefs = true;
        int savedFilter = AppPrefs.getLastFilterId(ctx, MODE_ID_KEEP);
        if (modeRadioGroup.findViewById(savedFilter) != null) {
            modeRadioGroup.check(savedFilter);
        }
        restoringPrefs = false;

        modeRadioGroup.setOnCheckedChangeListener((group, checkedId) -> {
            if (!restoringPrefs) AppPrefs.setLastFilterId(ctx, checkedId);
            updateSummary();
        });
    }

    public LinearLayout getBodyView() {
        return body;
    }

    public void attachSummaryView(TextView summary) {
        this.headerSummary = summary;
    }

    public void checkMode(int modeId) {
        if (modeRadioGroup.findViewById(modeId) != null) {
            modeRadioGroup.check(modeId);
        }
    }

    public int getCheckedModeId() {
        return modeRadioGroup.getCheckedRadioButtonId();
    }

    public FilterMode getSelectedOverrideMode() {
        int id = modeRadioGroup.getCheckedRadioButtonId();
        if (id == MODE_ID_ORIGINAL) return FilterMode.ORIGINAL;
        if (id == MODE_ID_MAGIC) return FilterMode.MAGIC_COLOR;
        if (id == MODE_ID_BW) return FilterMode.BW_ADAPTIVE;
        if (id == MODE_ID_FAX) return FilterMode.FAX_300DPI_G4;
        return null;
    }

    public void updateSummary() {
        if (headerSummary == null) return;
        FilterMode override = getSelectedOverrideMode();
        if (override == null) {
            int customCount = 0;
            for (PageItem p : StudioSession.get().getPages()) {
                if (p.filterMode != FilterMode.ORIGINAL || p.isEditedRaster()) {
                    customCount++;
                }
            }
            headerSummary.setText(customCount > 0
                    ? ctx.getString(R.string.summary_mixed_pages, customCount)
                    : ctx.getString(R.string.summary_keep_per_page));
        } else {
            String label;
            if (override == FilterMode.ORIGINAL) label = ctx.getString(R.string.mode_original);
            else if (override == FilterMode.MAGIC_COLOR) label = ctx.getString(R.string.mode_magic);
            else if (override == FilterMode.BW_ADAPTIVE) label = ctx.getString(R.string.mode_bw);
            else label = ctx.getString(R.string.mode_fax_300);
            headerSummary.setText(ctx.getString(R.string.summary_all_mode, label));
        }
    }

    private void addRadio(int id, String label, boolean checked) {
        RadioButton rb = new RadioButton(ctx);
        rb.setId(id);
        rb.setText(label);
        rb.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor));
        rb.setMinHeight(ThemeHelper.dp(ctx, 40));
        rb.setChecked(checked);
        modeRadioGroup.addView(rb);
    }
}
