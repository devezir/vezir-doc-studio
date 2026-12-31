package com.vezir.docstudio.ui.main;

import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.data.ThemeHelper;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.PageSizeSpec;
import com.vezir.docstudio.model.PaperSize;
import com.vezir.docstudio.ui.UiKit;
import java.util.Locale;

/**
 * Ana ekrandaki Boyut akordiyonunun UI ve durum kontrolcusu.
 */
public final class SizeAccordionController {

    public interface Callback {
        void onChanged();
        void onStatus(String message);
    }

    private static final int SIZE_ID_KEEP = 50;
    private static final int SIZE_ID_RESIZE = 51;

    private static final PaperSize[] PRESET_SIZES = new PaperSize[]{
            PaperSize.A5, PaperSize.A4, PaperSize.A3, PaperSize.A2,
            PaperSize.A1, PaperSize.A0, PaperSize.LETTER, PaperSize.LEGAL
    };

    private final Context ctx;
    private final Callback callback;
    private final RadioGroup sizeRadioGroup;
    private final LinearLayout sizeControlsPanel;
    private final EditText customWidthInput;
    private final EditText customHeightInput;
    private final Button[] presetSizeButtons = new Button[PRESET_SIZES.length];
    private final LinearLayout body;

    private TextView headerSummary;
    private PageSizeSpec globalTargetSize = PageSizeSpec.ofPreset(PaperSize.A4);

    public SizeAccordionController(Context ctx, Callback callback) {
        this.ctx = ctx;
        this.callback = callback;

        body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, ThemeHelper.dp(ctx, 8), 0, 0);

        sizeRadioGroup = new RadioGroup(ctx);
        sizeRadioGroup.setOrientation(RadioGroup.VERTICAL);
        addRadio(sizeRadioGroup, SIZE_ID_KEEP, ctx.getString(R.string.size_keep_per_page), true);
        addRadio(sizeRadioGroup, SIZE_ID_RESIZE, ctx.getString(R.string.size_resize_all), false);
        body.addView(sizeRadioGroup);

        sizeControlsPanel = new LinearLayout(ctx);
        sizeControlsPanel.setOrientation(LinearLayout.VERTICAL);
        sizeControlsPanel.setVisibility(View.GONE);
        sizeControlsPanel.setPadding(0, ThemeHelper.dp(ctx, 6), 0, 0);

        customWidthInput = new EditText(ctx);
        customWidthInput.setHint(R.string.size_width_cm);
        customWidthInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        customWidthInput.setText("21.0");
        customWidthInput.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor));
        customWidthInput.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        customHeightInput = new EditText(ctx);
        customHeightInput.setHint(R.string.size_height_cm);
        customHeightInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        customHeightInput.setText("29.7");
        customHeightInput.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor));
        customHeightInput.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        for (int row = 0; row < 2; row++) {
            LinearLayout presetRow = new LinearLayout(ctx);
            presetRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            prLp.bottomMargin = ThemeHelper.dp(ctx, 6);
            presetRow.setLayoutParams(prLp);

            for (int col = 0; col < 4; col++) {
                final int btnIdx = row * 4 + col;
                final PaperSize ps = PRESET_SIZES[btnIdx];
                Button b = UiKit.makeCompactButton(ctx, ps.label, false);
                presetSizeButtons[btnIdx] = b;
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (col > 0) bLp.setMarginStart(ThemeHelper.dp(ctx, 4));
                b.setLayoutParams(bLp);
                b.setOnClickListener(v -> {
                    globalTargetSize = PageSizeSpec.ofPreset(ps);
                    customWidthInput.setText(String.format(Locale.US, "%.1f", ps.widthCm));
                    customHeightInput.setText(String.format(Locale.US, "%.1f", ps.heightCm));
                    updatePresetButtonStyles();
                    updateSummary();
                    callback.onChanged();
                });
                presetRow.addView(b);
            }
            sizeControlsPanel.addView(presetRow);
        }

        LinearLayout customRow = new LinearLayout(ctx);
        customRow.setOrientation(LinearLayout.HORIZONTAL);
        customRow.setGravity(Gravity.CENTER_VERTICAL);
        customRow.addView(customWidthInput);
        customRow.addView(UiKit.makeText(ctx, " × ", 14f, true));
        customRow.addView(customHeightInput);

        Button applyCustomBtn = UiKit.makeCompactButton(ctx, ctx.getString(R.string.btn_apply), true);
        LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        acLp.setMarginStart(ThemeHelper.dp(ctx, 6));
        applyCustomBtn.setLayoutParams(acLp);
        applyCustomBtn.setOnClickListener(v -> applyCustomGlobalSize());
        customRow.addView(applyCustomBtn);

        sizeControlsPanel.addView(customRow);
        body.addView(sizeControlsPanel);

        sizeRadioGroup.setOnCheckedChangeListener((group, checkedId) -> {
            sizeControlsPanel.setVisibility(checkedId == SIZE_ID_RESIZE ? View.VISIBLE : View.GONE);
            updatePresetButtonStyles();
            updateSummary();
            callback.onChanged();
        });
        updatePresetButtonStyles();
    }

    public LinearLayout getBodyView() {
        return body;
    }

    public void attachSummaryView(TextView summary) {
        this.headerSummary = summary;
    }

    public void setKeepOriginal() {
        sizeRadioGroup.check(SIZE_ID_KEEP);
    }

    public void applyPreset(PaperSize ps) {
        globalTargetSize = PageSizeSpec.ofPreset(ps);
        customWidthInput.setText(String.format(Locale.US, "%.1f", ps.widthCm));
        customHeightInput.setText(String.format(Locale.US, "%.1f", ps.heightCm));
        sizeRadioGroup.check(SIZE_ID_RESIZE);
        updatePresetButtonStyles();
        updateSummary();
    }

    public PageSizeSpec getSelectedOverrideSize() {
        if (sizeRadioGroup.getCheckedRadioButtonId() != SIZE_ID_RESIZE) {
            return null;
        }
        syncCustomSizeInputsSilently();
        return globalTargetSize;
    }

    public void updateSummary() {
        if (headerSummary == null) return;
        PageSizeSpec override = getSelectedOverrideSize();
        if (override != null) {
            headerSummary.setText(ctx.getString(R.string.size_summary_all, override.getShortLabel()));
            return;
        }
        int resized = 0;
        for (PageItem p : StudioSession.get().getPages()) {
            if (p.targetSize != null) resized++;
        }
        if (resized > 0) {
            headerSummary.setText(ctx.getString(R.string.size_summary_keep_custom, resized));
        } else {
            headerSummary.setText(ctx.getString(R.string.size_summary_keep));
        }
    }

    private void updatePresetButtonStyles() {
        int primary = ThemeHelper.resolveColor(ctx, R.attr.dsPrimaryColor);
        int cardBg = ThemeHelper.resolveColor(ctx, R.attr.dsCardBgColor);
        int border = ThemeHelper.resolveColor(ctx, R.attr.dsCardBorderColor);
        int textMain = ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor);
        int darkFg = android.graphics.Color.parseColor("#0F172A");
        int radius = ThemeHelper.dp(ctx, 8);
        int stroke = ThemeHelper.dp(ctx, 1);

        for (int i = 0; i < PRESET_SIZES.length; i++) {
            Button b = presetSizeButtons[i];
            if (b == null) continue;
            boolean active = (globalTargetSize != null && globalTargetSize.preset == PRESET_SIZES[i]);
            b.setTextColor(active ? darkFg : textMain);
            b.setBackground(UiKit.roundedBg(active ? primary : cardBg, active ? primary : border, radius, stroke));
        }
    }

    private void syncCustomSizeInputsSilently() {
        try {
            float cw = Float.parseFloat(customWidthInput.getText().toString().trim().replace(',', '.'));
            float ch = Float.parseFloat(customHeightInput.getText().toString().trim().replace(',', '.'));
            if (cw > 0f && ch > 0f && cw <= 500f && ch <= 500f) {
                PaperSize match = PaperSize.matchPreset(PaperSize.cmToPt(cw), PaperSize.cmToPt(ch));
                globalTargetSize = (match != null && Math.abs(match.widthCm - cw) < 0.05f && Math.abs(match.heightCm - ch) < 0.05f)
                        ? PageSizeSpec.ofPreset(match)
                        : PageSizeSpec.ofCustomCm(cw, ch);
                updatePresetButtonStyles();
            }
        } catch (Exception ignored) {
        }
    }

    private void applyCustomGlobalSize() {
        try {
            float cw = Float.parseFloat(customWidthInput.getText().toString().trim().replace(',', '.'));
            float ch = Float.parseFloat(customHeightInput.getText().toString().trim().replace(',', '.'));
            if (cw <= 0f || ch <= 0f || cw > 500f || ch > 500f) {
                callback.onStatus(ctx.getString(R.string.size_invalid_cm));
                return;
            }
            PaperSize match = PaperSize.matchPreset(PaperSize.cmToPt(cw), PaperSize.cmToPt(ch));
            globalTargetSize = (match != null && Math.abs(match.widthCm - cw) < 0.05f && Math.abs(match.heightCm - ch) < 0.05f)
                    ? PageSizeSpec.ofPreset(match)
                    : PageSizeSpec.ofCustomCm(cw, ch);
            updatePresetButtonStyles();
            updateSummary();
            callback.onStatus(ctx.getString(R.string.status_ready));
        } catch (Exception e) {
            callback.onStatus(ctx.getString(R.string.size_invalid_cm));
        }
    }

    private void addRadio(RadioGroup group, int id, String label, boolean checked) {
        RadioButton rb = new RadioButton(ctx);
        rb.setId(id);
        rb.setText(label);
        rb.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor));
        rb.setMinHeight(ThemeHelper.dp(ctx, 40));
        rb.setChecked(checked);
        group.addView(rb);
    }
}
