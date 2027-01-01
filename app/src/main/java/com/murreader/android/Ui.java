package com.murreader.android;

import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;

final class Ui {
    static final int BG = 0xFF1E1E21;
    static final int PANEL = 0xFF28292E;
    static final int FIELD = 0xFF2E2F35;
    static final int BORDER = 0xFF404249;
    static final int TEXT = 0xFFE4E6EC;
    static final int MUTED = 0xFF8C91A0;
    static final int ACCENT = 0xFF7C6CFF;
    static final int ICON = 0xFFAA9EFF;
    static final int DANGER = 0xFFF58C82;
    static final int WHITE = 0xFFFFFFFF;
    static float dp = 1f;

    interface IntSet {
        void set(int v);
    }

    static int px(float v) {
        return Math.round(v * dp);
    }

    static GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusDp * dp);
        return g;
    }

    static GradientDrawable bordered(int color, float radiusDp) {
        GradientDrawable g = rounded(color, radiusDp);
        g.setStroke(Math.max(1, px(1)), BORDER);
        return g;
    }

    /** Серый градиент панелей. */
    static GradientDrawable gradient() {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF3A3B40, 0xFF232427});
    }

    /** Подсветка при нажатии. */
    static Drawable press(Drawable normal) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, rounded(0x30FFFFFF, 8));
        s.addState(new int[]{}, normal != null ? normal : new ColorDrawable(0));
        return s;
    }
}
