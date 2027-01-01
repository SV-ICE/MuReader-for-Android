package com.murreader.android;

import android.app.Dialog;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Настройки: список разделов и отдельная страница для каждого. */
public class SettingsView extends ScrollView {

    public interface Host {
        void pickFolder();
        void rescan();
        void unhide();
        void pickBackground();
        void pickFont();
        void clearCovers();
        long coverCacheKb();
        void readerChanged();
        void startAuto();
        void exportHidden();
    }

    private static final int MAIN = -1, LIBRARY = 0, TEXT = 1, MARGINS = 2, COLORS = 3,
            HEADINGS = 4, FLIP = 5, COVERS = 6;
    private static final String[] TITLES = {"Библиотека", "Шрифт и текст", "Поля страницы", "Цвета и фон",
            "Заголовки и эпиграфы", "Перелистывание", "Обложки"};
    private static final String[] HINTS = {"Папка с книгами, скрытые книги", "Шрифт, размер, интервалы, красная строка",
            "Отступы от краёв экрана", "Цвет текста и фона, фоновая картинка", "Размер, стиль и цвет",
            "Анимация и автоперелистывание", "Поиск в интернете и кэш"};
    private static final int[] ICONS = {Icons.FOLDER, Icons.FONT, Icons.MARGINS, Icons.PALETTE,
            Icons.HEADING, Icons.FLIP, Icons.IMAGE};

    private static final String TENTHS = "tenths";

    private static String format(int v, String unit) {
        return TENTHS.equals(unit) ? (v / 10) + "," + (v % 10) + " с" : v + unit;
    }

    private final Prefs prefs;
    private final Host host;
    private final LinearLayout body;
    private ReaderView sample;
    private int page = MAIN;

    public SettingsView(Context c, Prefs p, Host h) {
        super(c);
        prefs = p;
        host = h;
        setBackgroundColor(Ui.BG);
        body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.px(16), Ui.px(12), Ui.px(16), Ui.px(28));
        addView(body);
        render();
    }

    /** true — вернулись из раздела в список. */
    public boolean back() {
        if (page == MAIN) return false;
        open(MAIN);
        return true;
    }

    private void open(int p) {
        page = p;
        render();
        scrollTo(0, 0);
    }

    public void refresh() {
        render();
    }

    private void changed() {
        if (sample != null) sample.relayout();
        host.readerChanged();
    }

    private void render() {
        final Context c = getContext();
        body.removeAllViews();
        sample = null;
        if (page == MAIN) {
            for (int i = 0; i < TITLES.length; i++) section(i);
            copyright();
            return;
        }
        TextView head = Popup.label(c, TITLES[page], 18, Ui.TEXT);
        head.setCompoundDrawables(Icons.get(Icons.BACK, Ui.ICON, 22), null, null, null);
        head.setCompoundDrawablePadding(Ui.px(10));
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, Ui.px(6), 0, Ui.px(12));
        head.setOnClickListener(v -> open(MAIN));
        body.addView(head);
        if (page >= TEXT && page <= HEADINGS) addSample();

        switch (page) {
            case LIBRARY:
                note("Папка: " + prefs.libPath());
                action("Выбрать папку…", v -> host.pickFolder());
                action("Пересканировать", v -> host.rescan());
                action("Показать скрытые книги", v -> host.unhide());
                action("Сохранить список скрытых книг в TXT", v -> host.exportHidden());
                note("Скрытых книг: " + prefs.hiddenBooks().size());
                break;
            case TEXT:
                fonts();
                slider("Размер шрифта", 12, 36, prefs.size(), " dp", v -> prefs.setSize(v));
                slider("Межстрочный интервал", 100, 220, prefs.lineSpacing(), "%", v -> prefs.setLineSpacing(v));
                slider("Расстояние между абзацами", 0, 30, prefs.paraSpacing(), " dp", v -> prefs.setParaSpacing(v));
                slider("Красная строка", 0, 60, prefs.indent(), " dp", v -> prefs.setIndent(v));
                break;
            case MARGINS:
                slider("Слева и справа", 0, 80, prefs.marginLR(), " dp", v -> prefs.setMarginLR(v));
                slider("Сверху и снизу", 0, 60, prefs.marginTB(), " dp", v -> prefs.setMarginTB(v));
                break;
            case COLORS:
                colors();
                break;
            case HEADINGS:
                heading("Заголовок главы", Book.T_HEAD);
                heading("Подзаголовок", Book.T_SUB);
                heading("Эпиграф", Book.T_EPI);
                break;
            case FLIP:
                title("Автоперелистывание");
                choice("Постранично", prefs.autoMode() == 0, v -> {
                    prefs.setAutoMode(0);
                    render();
                });
                choice("Построчно", prefs.autoMode() == 1, v -> {
                    prefs.setAutoMode(1);
                    render();
                });
                slider("Время на страницу", 3, 120, prefs.autoPage(), " с", v -> prefs.setAutoPage(v));
                slider("Время на строку", 5, 100, prefs.autoLine(), TENTHS, v -> prefs.setAutoLine(v));
                action("Запустить в открытой книге", v -> host.startAuto());
                note("В книге запуск и остановка — кнопкой ▶ на нижней панели.");
                title("Анимация страниц");
                for (int i = 0; i < ReaderView.ANIMATIONS.length; i++) {
                    final int idx = i;
                    choice(ReaderView.ANIMATIONS[i], prefs.anim() == i, v -> {
                        prefs.setAnim(idx);
                        render();
                    });
                }
                break;
            default:
                check("Искать обложки в интернете", prefs.netCovers(), on -> prefs.setNetCovers(on == 1));
                note("Источники: FantLab, Apple Books (Украина, Россия, США), Википедия (укр. и рус.), "
                        + "Google Books, Open Library, Goodreads, поиск картинок. Порядок зависит от языка книги.");
                note("Кэш обложек: " + host.coverCacheKb() + " КБ");
                action("Очистить кэш обложек", v -> host.clearCovers());
                break;
        }
    }

    private void copyright() {
        String version = "";
        try {
            version = getContext().getPackageManager()
                    .getPackageInfo(getContext().getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            // своего пакета не найти не может
        }
        TextView t = Popup.label(getContext(), "\u00A9 2026 MuRreader \u00B7 версия " + version, 12, Ui.MUTED);
        t.setGravity(Gravity.CENTER);
        add(t, 28);
    }

    private void section(final int i) {
        Context c = getContext();
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.px(14), Ui.px(12), Ui.px(10), Ui.px(12));
        row.setBackgroundDrawable(Ui.press(Ui.bordered(Ui.PANEL, 12)));
        ImageView icon = new ImageView(c);
        icon.setImageDrawable(Icons.get(ICONS[i], Ui.ICON, 26));
        row.addView(icon);
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(Ui.px(14), 0, Ui.px(6), 0);
        texts.addView(Popup.label(c, TITLES[i], 16, Ui.TEXT));
        texts.addView(Popup.label(c, HINTS[i], 12, Ui.MUTED));
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView go = new ImageView(c);
        go.setImageDrawable(Icons.get(Icons.CHEVRON, Ui.MUTED, 20));
        row.addView(go);
        row.setOnClickListener(v -> open(i));
        add(row, 8);
    }

    private void addSample() {
        FrameLayout frame = new FrameLayout(getContext());
        frame.setBackgroundDrawable(Ui.bordered(Ui.PANEL, 6));
        frame.setPadding(Ui.px(2), Ui.px(2), Ui.px(2), Ui.px(2));
        sample = new ReaderView(getContext(), prefs);
        sample.setPreview();
        sample.setBook(Book.sample(), 0);
        frame.addView(sample);
        body.addView(frame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(220)));
    }

    private void add(View v, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.px(top);
        body.addView(v, lp);
    }

    private void note(String s) {
        add(Popup.label(getContext(), s, 13, Ui.MUTED), 10);
    }

    private void title(String s) {
        add(Popup.label(getContext(), s, 15, Ui.ICON), 18);
    }

    private void action(String s, OnClickListener l) {
        add(Popup.button(getContext(), s, false, l), 8);
    }

    private void choice(String s, boolean selected, OnClickListener l) {
        add(Popup.button(getContext(), s, selected, l), 8);
    }

    private void check(String s, boolean on, final Ui.IntSet set) {
        CheckBox b = new CheckBox(getContext());
        b.setText(s);
        b.setTextColor(Ui.TEXT);
        b.setChecked(on);
        b.setOnCheckedChangeListener((v, checked) -> {
            set.set(checked ? 1 : 0);
            changed();
        });
        add(b, 6);
    }

    private void slider(final String label, final int min, int max, int value, final String unit, final Ui.IntSet save) {
        final TextView t = Popup.label(getContext(), label + ": " + format(value, unit), 14, Ui.TEXT);
        add(t, 14);
        SeekBar bar = new SeekBar(getContext());
        bar.setMax(max - min);
        bar.setProgress(value - min);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                t.setText(label + ": " + format(min + p, unit));
                if (user) {
                    save.set(min + p);
                    changed();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        add(bar, 4);
    }

    private void colorRow(String label, final int color, final Ui.IntSet set, final Runnable reset) {
        Context c = getContext();
        TextView t = Popup.label(c, label, 15, Ui.TEXT);
        t.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable dot = Ui.bordered(color, 6);
        dot.setSize(Ui.px(30), Ui.px(30));
        dot.setBounds(0, 0, Ui.px(30), Ui.px(30));
        t.setCompoundDrawables(null, null, dot, null);
        t.setPadding(Ui.px(14), Ui.px(8), Ui.px(10), Ui.px(8));
        t.setBackgroundDrawable(Ui.press(Ui.rounded(Ui.FIELD, 8)));
        t.setOnClickListener(v -> ColorPicker.show(c, label, color, n -> {
            set.set(n);
            host.readerChanged();
            render();
        }, reset));
        add(t, 8);
    }

    private void colors() {
        title("Готовые темы");
        LinearLayout row = new LinearLayout(getContext());
        for (int i = 0; i < Prefs.THEME_NAMES.length; i++) {
            final int idx = i;
            TextView t = Popup.button(getContext(), Prefs.THEME_NAMES[i], false, v -> {
                prefs.setBgColor(Prefs.THEME_BG[idx]);
                prefs.setTextColor(Prefs.THEME_FG[idx]);
                host.readerChanged();
                render();
            });
            t.setTextSize(12);
            t.setTextColor(Prefs.THEME_FG[i]);
            t.setBackgroundDrawable(Ui.bordered(Prefs.THEME_BG[i], 8));
            t.setPadding(0, Ui.px(12), 0, Ui.px(12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(Ui.px(2), 0, Ui.px(2), 0);
            row.addView(t, lp);
        }
        add(row, 8);
        profiles();
        title("Свои цвета");
        colorRow("Цвет текста", prefs.textColor(), v -> prefs.setTextColor(v), null);
        colorRow("Цвет фона", prefs.bgColor(), v -> prefs.setBgColor(v), null);
        title("Фоновая картинка");
        action("Выбрать картинку…", v -> host.pickBackground());
        if (prefs.bgImage()) {
            action("Убрать картинку", v -> {
                prefs.setBgImage(false);
                ReaderView.backgroundFile(getContext()).delete();
                host.readerChanged();
                render();
            });
            slider("Приглушить картинку цветом фона", 0, 95, prefs.bgDim(), "%", v -> prefs.setBgDim(v));
        }
    }

    private static boolean same(Prefs.Profile a, Prefs.Profile b) {
        return a.font.equals(b.font) && a.textColor == b.textColor && a.bgColor == b.bgColor
                && a.size == b.size && a.lineSpacing == b.lineSpacing && a.brightness == b.brightness;
    }

    private void profiles() {
        title("Мои профили");
        final Context c = getContext();
        final List<Prefs.Profile> list = prefs.profiles();
        Prefs.Profile now = prefs.currentProfile("");
        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            final Prefs.Profile p = list.get(i);
            String info = p.name + (same(p, now) ? "  \u2713" : "") + "\n" + p.size + " dp · интервал "
                    + p.lineSpacing + "% · яркость " + (p.brightness < 0 ? "системная" : p.brightness + "%");
            TextView t = Popup.button(c, info, false, v -> {
                prefs.applyProfile(p);
                host.readerChanged();
                render();
            });
            t.setTextSize(13);
            t.setTextColor(p.textColor);
            t.setTypeface(Fonts.get(c, p.font));
            t.setBackgroundDrawable(Ui.press(Ui.bordered(p.bgColor, 8)));
            t.setOnLongClickListener(v -> {
                profileMenu(idx);
                return true;
            });
            add(t, 8);
        }
        action("+ Сохранить текущее как профиль", v ->
                Popup.text(c, "Название профиля", "Профиль " + (list.size() + 1), "Сохранить", name -> {
                    List<Prefs.Profile> all = prefs.profiles();
                    all.add(prefs.currentProfile(name));
                    prefs.saveProfiles(all);
                    render();
                }));
        note("В профиле: цвет текста и фона, шрифт, размер, межстрочный интервал и яркость. "
                + "Долгое нажатие на профиль — обновить или удалить.");
        slider("Яркость в режиме чтения (0 — системная)", 0, 100, Math.max(0, prefs.brightness()), "%",
                v -> prefs.setBrightness(v == 0 ? -1 : v));
    }

    private void profileMenu(final int index) {
        final List<Prefs.Profile> all = prefs.profiles();
        if (index >= all.size()) return;
        final String name = all.get(index).name;
        List<Popup.Item> items = new ArrayList<Popup.Item>();
        items.add(new Popup.Item(Icons.REFRESH, "Записать в него текущие настройки", () -> {
            all.set(index, prefs.currentProfile(name));
            prefs.saveProfiles(all);
            render();
        }));
        items.add(new Popup.Item(Icons.TRASH, "Удалить профиль", true, () -> {
            all.remove(index);
            prefs.saveProfiles(all);
            render();
        }));
        Popup.menu(getContext(), name, items);
    }

    private void heading(String name, final int t) {
        title(name);
        slider("Размер", 70, 220, prefs.hSize(t), "%", v -> prefs.setHSize(t, v));
        check("Жирный", prefs.hBold(t), on -> prefs.setHBold(t, on == 1));
        check("Курсив", prefs.hItalic(t), on -> prefs.setHItalic(t, on == 1));
        check("По центру", prefs.hCenter(t), on -> prefs.setHCenter(t, on == 1));
        int color = prefs.hColor(t) != 0 ? prefs.hColor(t) : prefs.textColor();
        colorRow("Цвет", color, v -> prefs.setHColor(t, v), () -> {
            prefs.setHColor(t, 0);
            host.readerChanged();
            render();
        });
    }

    private void fonts() {
        title("Шрифт");
        final Context c = getContext();
        for (final String[] f : Fonts.list(c)) {
            TextView t = Popup.button(c, f[1], f[0].equals(prefs.fontId()), v -> {
                prefs.setFontId(f[0]);
                host.readerChanged();
                render();
            });
            t.setTypeface(Fonts.get(c, f[0]));
            if (f[0].startsWith("file:")) {
                t.setOnLongClickListener(v -> {
                    deleteFont(f[0]);
                    return true;
                });
            }
            add(t, 6);
        }
        action("Добавить свой шрифт (TTF/OTF)…", v -> host.pickFont());
        note("Свой шрифт удаляется долгим нажатием.");
    }

    private void deleteFont(final String id) {
        List<Popup.Item> items = new ArrayList<Popup.Item>();
        items.add(new Popup.Item(Icons.TRASH, "Удалить шрифт", true, () -> {
            new File(Fonts.dir(getContext()), id.substring(5)).delete();
            if (id.equals(prefs.fontId())) prefs.setFontId("literata");
            host.readerChanged();
            render();
        }));
        Popup.menu(getContext(), id.substring(5), items);
    }
}
