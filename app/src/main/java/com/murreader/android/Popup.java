package com.murreader.android;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Диалоги и контекстные меню в стиле приложения. */
final class Popup {
    static final class Item {
        final int icon;
        final String label;
        final boolean danger;
        final Runnable run;

        Item(int icon, String label, Runnable run) {
            this(icon, label, false, run);
        }

        Item(int icon, String label, boolean danger, Runnable run) {
            this.icon = icon;
            this.label = label;
            this.danger = danger;
            this.run = run;
        }
    }

    static TextView label(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    static TextView button(Context c, String s, boolean primary, View.OnClickListener l) {
        TextView t = label(c, s, 14, primary ? Ui.WHITE : Ui.TEXT);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.px(14), Ui.px(11), Ui.px(14), Ui.px(11));
        t.setBackgroundDrawable(Ui.press(Ui.rounded(primary ? Ui.ACCENT : Ui.FIELD, 8)));
        t.setOnClickListener(l);
        return t;
    }

    static View row(Context c, int icon, String text, int color, View.OnClickListener l) {
        TextView t = label(c, text, 15, color);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setCompoundDrawables(Icons.get(icon, color == Ui.DANGER ? Ui.DANGER : Ui.ICON, 20), null, null, null);
        t.setCompoundDrawablePadding(Ui.px(14));
        t.setPadding(Ui.px(14), Ui.px(12), Ui.px(14), Ui.px(12));
        t.setBackgroundDrawable(Ui.press(null));
        t.setOnClickListener(l);
        return t;
    }

    /** Окно с заголовком; scroll = false, если содержимое прокручивается само. */
    static Dialog show(Context c, String title, View body, boolean scroll) {
        Dialog d = new Dialog(c);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundDrawable(Ui.bordered(Ui.PANEL, 14));
        box.setPadding(Ui.px(8), Ui.px(8), Ui.px(8), Ui.px(8));
        TextView head = label(c, title, 16, Ui.TEXT);
        head.setMaxLines(2);
        head.setPadding(Ui.px(12), Ui.px(8), Ui.px(12), Ui.px(10));
        box.addView(head);
        View content = body;
        if (scroll) {
            ScrollView sv = new ScrollView(c);
            sv.addView(body);
            content = sv;
        }
        box.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        d.setContentView(box);
        d.getWindow().setBackgroundDrawable(new ColorDrawable(0));
        d.show();
        int width = Math.min(c.getResources().getDisplayMetrics().widthPixels - Ui.px(32), Ui.px(440));
        d.getWindow().setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        return d;
    }

    static void menu(Context c, String title, List<Item> items) {
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        final List<View> rows = new ArrayList<View>();
        for (final Item it : items) {
            View v = row(c, it.icon, it.label, it.danger ? Ui.DANGER : Ui.TEXT, null);
            list.addView(v);
            rows.add(v);
        }
        final Dialog d = show(c, title, list, true);
        for (int i = 0; i < rows.size(); i++) {
            final Item it = items.get(i);
            rows.get(i).setOnClickListener(v -> {
                d.dismiss();
                it.run.run();
            });
        }
    }

    interface TextSet {
        void set(String s);
    }

    /** Ввод строки; пустой ввод заменяется на значение по умолчанию. */
    static void text(Context c, String title, final String fallback, String button, final TextSet ok) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.px(10), 0, Ui.px(10), Ui.px(6));
        final EditText e = new EditText(c);
        e.setSingleLine();
        e.setHint(fallback);
        e.setTextColor(Ui.TEXT);
        e.setHintTextColor(Ui.MUTED);
        box.addView(e);
        final Dialog[] d = new Dialog[1];
        box.addView(button(c, button, true, v -> {
            String s = e.getText().toString().trim();
            d[0].dismiss();
            ok.set(s.length() == 0 ? fallback : s);
        }));
        d[0] = show(c, title, box, true);
    }

    static void number(Context c, String title, int value, final int min, final int max, final Ui.IntSet ok) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.px(10), 0, Ui.px(10), Ui.px(6));
        final EditText e = new EditText(c);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf(value));
        e.setTextColor(Ui.TEXT);
        e.selectAll();
        box.addView(e);
        final Dialog[] d = new Dialog[1];
        box.addView(button(c, "Перейти", true, v -> {
            try {
                int n = Integer.parseInt(e.getText().toString().trim());
                ok.set(Math.max(min, Math.min(max, n)));
            } catch (NumberFormatException ex) {
                return;
            }
            d[0].dismiss();
        }));
        d[0] = show(c, title, box, true);
    }
}
