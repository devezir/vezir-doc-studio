package com.vezir.docstudio.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.ThemeHelper;

/**
 * Sabit buton yuksekligi kullanmadan (wrap_content + minHeight + padding)
 * tema uyumlu kart, buton ve rozet ureten yardimci sinif.
 */
public final class UiKit {

    private UiKit() {
    }

    /**
     * Android 15/16 (targetSdk 35+) zorunlu edge-to-edge modunda kok gorunumun
     * durum cubugu, gezinme cubugu ve ekran kesigi altina tasmamasini saglar.
     */
    @SuppressWarnings("deprecation")
    public static void applySystemBarInsets(final View root) {
        if (root == null) return;
        final int baseLeft = root.getPaddingLeft();
        final int baseTop = root.getPaddingTop();
        final int baseRight = root.getPaddingRight();
        final int baseBottom = root.getPaddingBottom();

        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int left, top, right, bottom;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Insets bars = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    left = bars.left;
                    top = bars.top;
                    right = bars.right;
                    bottom = bars.bottom;
                } else {
                    left = insets.getSystemWindowInsetLeft();
                    top = insets.getSystemWindowInsetTop();
                    right = insets.getSystemWindowInsetRight();
                    bottom = insets.getSystemWindowInsetBottom();
                }
                v.setPadding(baseLeft + left, baseTop + top, baseRight + right, baseBottom + bottom);
                return insets;
            }
        });
        root.requestApplyInsets();
    }

    public static GradientDrawable roundedBg(int fillColor, int strokeColor, int radiusPx, int strokePx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(radiusPx);
        if (strokePx > 0) {
            gd.setStroke(strokePx, strokeColor);
        }
        return gd;
    }

    public static Button makeButton(Context ctx, String text, boolean primary) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setMinHeight(ThemeHelper.dp(ctx, 44));
        b.setMinimumHeight(ThemeHelper.dp(ctx, 44));
        int px = ThemeHelper.dp(ctx, 14);
        int py = ThemeHelper.dp(ctx, 10);
        b.setPadding(px, py, px, py);
        b.setGravity(Gravity.CENTER);
        b.setTextSize(14f);

        int bg = ThemeHelper.resolveColor(ctx, primary ? R.attr.dsPrimaryColor : R.attr.dsCardBgColor);
        int stroke = ThemeHelper.resolveColor(ctx, primary ? R.attr.dsPrimaryColor : R.attr.dsCardBorderColor);
        int fg = primary ? Color.parseColor("#0F172A") : ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor);
        b.setTextColor(fg);
        b.setBackground(roundedBg(bg, stroke, ThemeHelper.dp(ctx, 10), ThemeHelper.dp(ctx, 1)));
        b.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }

    public static Button makeCompactButton(Context ctx, String text, boolean accent) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setMinHeight(ThemeHelper.dp(ctx, 38));
        b.setMinimumHeight(ThemeHelper.dp(ctx, 38));
        int px = ThemeHelper.dp(ctx, 10);
        int py = ThemeHelper.dp(ctx, 6);
        b.setPadding(px, py, px, py);
        b.setGravity(Gravity.CENTER);
        b.setTextSize(12.5f);

        int bg = ThemeHelper.resolveColor(ctx, accent ? R.attr.dsAccentColor : R.attr.dsCardBgColor);
        int stroke = ThemeHelper.resolveColor(ctx, accent ? R.attr.dsAccentColor : R.attr.dsCardBorderColor);
        int fg = accent ? Color.parseColor("#0F172A") : ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor);
        b.setTextColor(fg);
        b.setBackground(roundedBg(bg, stroke, ThemeHelper.dp(ctx, 8), ThemeHelper.dp(ctx, 1)));
        return b;
    }

    public static LinearLayout makeCard(Context ctx) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = ThemeHelper.dp(ctx, 12);
        card.setPadding(p, p, p, p);
        int bg = ThemeHelper.resolveColor(ctx, R.attr.dsCardBgColor);
        int border = ThemeHelper.resolveColor(ctx, R.attr.dsCardBorderColor);
        card.setBackground(roundedBg(bg, border, ThemeHelper.dp(ctx, 12), ThemeHelper.dp(ctx, 1)));
        return card;
    }

    public static TextView makeText(Context ctx, String text, float sizeSp, boolean muted) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(sizeSp);
        tv.setTextColor(ThemeHelper.resolveColor(ctx, muted ? R.attr.dsTextMutedColor : R.attr.dsTextMainColor));
        return tv;
    }

    public static String formatSize(long bytes) {
        if (bytes >= 1024L * 1024L) {
            return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
        }
        return String.format("%.0f KB", Math.max(1.0, bytes / 1024.0));
    }
}
