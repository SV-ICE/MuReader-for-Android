package com.murreader.android;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Выбор любого цвета: ползунки тона, насыщенности и яркости, код #RRGGBB и готовые образцы. */
final class ColorPicker {
    private static final int[] SWATCHES = {
            0xFFF4F0E8, 0xFFFFFFFF, 0xFFF3E5C8, 0xFFDCE8D4, 0xFFD8E4F0, 0xFFC8C8C8,
            0xFF000000, 0xFF1E1E21, 0xFF3C2D1E, 0xFF1F3A5F, 0xFF8B2E2E, 0xFF7C6CFF};

    private final float[] hsv = new float[3];
    private final SeekBar[] bars = new SeekBar[3];
    private TextView preview;
    private EditText hex;
    private boolean updating;

    /** reset != null добавляет кнопку «Как у текста». */
    static void show(Context c, String title, int color, Ui.IntSet ok, Runnable reset) {
        new ColorPicker().open(c, title, color, ok, reset);
    }

    private void open(Context c, String title, int color, Ui.IntSet ok, Runnable reset) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.px(10), 0, Ui.px(10), Ui.px(6));

        preview = Popup.label(c, "Пример текста Aa Її Ёё", 15, Ui.WHITE);
        preview.setGravity(Gravity.CENTER);
        preview.setPadding(0, Ui.px(14), 0, Ui.px(14));
        box.addView(preview);

        String[] names = {"Тон", "Насыщенность", "Яркость"};
        for (int i = 0; i < 3; i++) {
            box.addView(Popup.label(c, names[i], 12, Ui.MUTED));
            SeekBar bar = new SeekBar(c);
            bar.setMax(i == 0 ? 359 : 100);
            bar.setPadding(Ui.px(14), Ui.px(8), Ui.px(14), Ui.px(8));
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                    if (!user) return;
                    hsv[0] = bars[0].getProgress();
                    hsv[1] = bars[1].getProgress() / 100f;
                    hsv[2] = bars[2].getProgress() / 100f;
                    update(false, true);
                }
                @Override public void onStartTrackingTouch(SeekBar s) { }
                @Override public void onStopTrackingTouch(SeekBar s) { }
            });
            bars[i] = bar;
            box.addView(bar);
        }

        hex = new EditText(c);
        hex.setSingleLine();
        hex.setTextColor(Ui.TEXT);
        hex.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) { }
            @Override public void afterTextChanged(Editable e) {
                String v = e.toString().trim().replace("#", "");
                if (updating || !v.matches("[0-9a-fA-F]{6}")) return;
                Color.colorToHSV(0xFF000000 | Integer.parseInt(v, 16), hsv);
                update(true, false);
            }
        });
        box.addView(hex);

        LinearLayout row = null;
        for (int i = 0; i < SWATCHES.length; i++) {
            if (i % 6 == 0) {
                row = new LinearLayout(c);
                box.addView(row);
            }
            final int sw = SWATCHES[i];
            View v = new View(c);
            v.setBackgroundDrawable(Ui.bordered(sw, 6));
            v.setOnClickListener(x -> {
                Color.colorToHSV(sw, hsv);
                update(true, true);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.px(34), 1f);
            lp.setMargins(Ui.px(3), Ui.px(3), Ui.px(3), Ui.px(3));
            row.addView(v, lp);
        }

        final Dialog[] d = new Dialog[1];
        box.addView(Popup.button(c, "Готово", true, v -> {
            ok.set(Color.HSVToColor(hsv));
            d[0].dismiss();
        }));
        if (reset != null) {
            box.addView(Popup.button(c, "Как у основного текста", false, v -> {
                reset.run();
                d[0].dismiss();
            }));
        }
        Color.colorToHSV(color, hsv);
        update(true, true);
        d[0] = Popup.show(c, title, box, true);
    }

    private void update(boolean moveBars, boolean writeHex) {
        updating = true;
        int color = Color.HSVToColor(hsv);
        if (moveBars) {
            bars[0].setProgress((int) hsv[0]);
            bars[1].setProgress(Math.round(hsv[1] * 100));
            bars[2].setProgress(Math.round(hsv[2] * 100));
        }
        if (writeHex) hex.setText(String.format("#%06X", color & 0xFFFFFF));
        preview.setBackgroundDrawable(Ui.bordered(color, 8));
        preview.setTextColor(hsv[2] > 0.6f && hsv[1] < 0.6f ? 0xFF1C1C1E : Ui.WHITE);
        int[] hues = new int[7];
        for (int i = 0; i < 7; i++) hues[i] = Color.HSVToColor(new float[]{i * 60 % 360, 1f, 1f});
        track(bars[0], hues);
        track(bars[1], new int[]{Color.HSVToColor(new float[]{hsv[0], 0f, hsv[2]}),
                Color.HSVToColor(new float[]{hsv[0], 1f, hsv[2]})});
        track(bars[2], new int[]{0xFF000000, Color.HSVToColor(new float[]{hsv[0], hsv[1], 1f})});
        updating = false;
    }

    private static void track(SeekBar bar, int[] colors) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors);
        g.setCornerRadius(4 * Ui.dp);
        g.setSize(Ui.px(100), Ui.px(8));
        Rect old = bar.getProgressDrawable().copyBounds();
        bar.setProgressDrawable(g);
        g.setBounds(old);
    }
}
