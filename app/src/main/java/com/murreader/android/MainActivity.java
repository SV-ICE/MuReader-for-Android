package com.murreader.android;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class MainActivity extends Activity implements SettingsView.Host {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int BAR_HEIGHT = 46;
    private static final int MODE_LIB = 0, MODE_READ = 1, MODE_SET = 2;
    private static final int PICK_BACKGROUND = 10, PICK_FONT = 11, SAVE_LIST = 2;
    private static final String[] NAV = {"Библиотека", "Читалка", "Настройки"};
    private static final int[] NAV_ICONS = {Icons.LIBRARY, Icons.BOOK, Icons.GEAR};

    private Prefs prefs;
    private LibraryView lib;
    private ReaderView reader;
    private LinearLayout readerPanel;
    private SettingsView settings;
    private ImageView bookmarkButton, autoButton;
    private TextView pageLabel, percentLabel;
    private View navBar, readerBar;
    private ProgressStrip strip;
    private boolean fullscreen;
    private final ImageView[] nav = new ImageView[NAV.length];
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Book current;
    private int percent;
    private int mode = MODE_LIB;
    private boolean openedOnStart;
    private int openRequest;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Ui.dp = getResources().getDisplayMetrics().density;
        prefs = new Prefs(this);
        catchCrashes();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        navBar = buildNavBar();
        root.addView(navBar, new LinearLayout.LayoutParams(MATCH, Ui.px(BAR_HEIGHT)));

        FrameLayout content = new FrameLayout(this);
        lib = new LibraryView(this, prefs, new LibraryView.Listener() {
            @Override public void onOpen(Book b) { openBook(b.path); }
            @Override public void onMenu(Book b) { bookMenu(b); }
        });
        readerPanel = buildReaderPanel();
        settings = new SettingsView(this, prefs, this);
        content.addView(lib, new FrameLayout.LayoutParams(MATCH, MATCH));
        content.addView(readerPanel, new FrameLayout.LayoutParams(MATCH, MATCH));
        content.addView(settings, new FrameLayout.LayoutParams(MATCH, MATCH));
        root.addView(content, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        setContentView(root);

        setMode(MODE_LIB);
        requestStorage();
        showLastCrash();
    }

    // ---------- Навигация ----------

    private View buildNavBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundDrawable(Ui.gradient());
        bar.setPadding(Ui.px(8), 0, Ui.px(8), 0);
        for (int i = 0; i < NAV.length; i++) {
            final int m = i;
            ImageView t = new ImageView(this);
            t.setScaleType(ImageView.ScaleType.CENTER);
            t.setContentDescription(NAV[i]);
                        t.setOnClickListener(v -> {
                if (m == MODE_READ && current == null) toast("Сначала откройте книгу");
                else setMode(m);
            });
            bar.addView(t, new LinearLayout.LayoutParams(0, MATCH, 1f));
            nav[i] = t;
        }
        return bar;
    }

    private void setMode(int m) {
        if (m != MODE_READ) {
            reader.stopAuto();
            setFullscreen(false);
        }
        mode = m;
        applyBrightness(m == MODE_READ ? prefs.brightness() : -1);
        lib.setVisibility(m == MODE_LIB ? View.VISIBLE : View.GONE);
        readerPanel.setVisibility(m == MODE_READ ? View.VISIBLE : View.GONE);
        settings.setVisibility(m == MODE_SET ? View.VISIBLE : View.GONE);
        for (int i = 0; i < nav.length; i++) {
            nav[i].setImageDrawable(Icons.get(NAV_ICONS[i], i == m ? Ui.ICON : Ui.MUTED, 24));
            nav[i].setBackgroundDrawable(i == m ? Ui.rounded(0x22FFFFFF, 10) : null);
        }
        if (m == MODE_LIB) lib.refresh();
        if (m == MODE_SET) settings.refresh();
    }

    @Override
    public void onBackPressed() {
        if (fullscreen) {
            setFullscreen(false);
            return;
        }
        if (mode == MODE_SET && settings.back()) return;
        if (mode == MODE_LIB && lib.back()) return;
        if (mode != MODE_LIB) setMode(MODE_LIB);
        else super.onBackPressed();
    }

    // ---------- Читалка ----------

    private LinearLayout buildReaderPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        reader = new ReaderView(this, prefs);
        reader.setListener(new ReaderView.Listener() {
            @Override public void onState(int offset, int pct, int page, int pages) {
                onReaderState(offset, pct, page, pages);
            }
            @Override public void onCenterTap() {
                setFullscreen(!fullscreen);
            }
            @Override public int brightness() {
                return currentBrightness();
            }
            @Override public void onBrightness(int percent) {
                prefs.setBrightness(percent);
                applyBrightness(percent);
            }
            @Override public void onAuto(boolean running, boolean bookEnd) {
                autoButton.setImageDrawable(Icons.get(running ? Icons.PAUSE : Icons.PLAY, Ui.ICON, 24));
                if (running) toast("Автоперелистывание включено");
                else toast(bookEnd ? "Конец книги" : "Автоперелистывание остановлено");
            }
        });
        panel.addView(reader, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundDrawable(Ui.gradient());
        bar.setPadding(Ui.px(6), 0, Ui.px(8), 0);

        bookmarkButton = barIcon();
        bookmarkButton.setImageDrawable(Icons.get(Icons.BOOKMARK, Ui.ICON, 24));
        bookmarkButton.setContentDescription("Закладки");
        bookmarkButton.setOnClickListener(v -> showBookmarks(false));
        bar.addView(bookmarkButton);
        ImageView tocButton = barIcon();
        tocButton.setImageDrawable(Icons.get(Icons.LIST, Ui.ICON, 24));
        tocButton.setContentDescription("Главы");
        tocButton.setOnClickListener(v -> showBookmarks(true));
        bar.addView(tocButton);
        autoButton = barIcon();
        autoButton.setImageDrawable(Icons.get(Icons.PLAY, Ui.ICON, 24));
        autoButton.setContentDescription("Автоперелистывание");
        autoButton.setOnClickListener(v -> {
            if (reader.isAuto()) reader.stopAuto();
            else reader.startAuto();
        });
        bar.addView(autoButton);
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        pageLabel = barLabel(v -> Popup.number(this, "Страница (1–" + reader.getPages() + ")",
                reader.getPage(), 1, reader.getPages(), reader::goToPage));
        percentLabel = barLabel(v -> Popup.number(this, "Процент (0–100)", percent, 0, 100, reader::goToPercent));
        bar.addView(pageLabel);
        bar.addView(percentLabel);
        panel.addView(bar, new LinearLayout.LayoutParams(MATCH, Ui.px(BAR_HEIGHT)));
        readerBar = bar;
        strip = new ProgressStrip(this);
        strip.setVisibility(View.GONE);
        panel.addView(strip, new LinearLayout.LayoutParams(MATCH, Ui.px(4)));
        return panel;
    }

    private ImageView barIcon() {
        ImageView i = new ImageView(this);
        i.setPadding(Ui.px(12), Ui.px(11), Ui.px(12), Ui.px(11));
        i.setBackgroundDrawable(Ui.press(null));
        return i;
    }

    /** Тонкая полоска прогресса для полноэкранного режима. */
    private class ProgressStrip extends View {
        private final Paint paint = new Paint();
        private float part;

        ProgressStrip(Context c) {
            super(c);
        }

        void set(float value) {
            part = value;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawColor(prefs.bgColor() | 0xFF000000);
            paint.setColor((prefs.textColor() & 0x00FFFFFF) | 0x30000000);
            c.drawRect(0, 0, getWidth(), getHeight(), paint);
            paint.setColor(Ui.ACCENT);
            c.drawRect(0, 0, getWidth() * part, getHeight(), paint);
        }
    }

    // ---------- Яркость ----------

    /** -1 — системная яркость. */
    private void applyBrightness(int percent) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = percent < 0 ? -1f : Math.max(1, percent) / 100f;
        getWindow().setAttributes(lp);
    }

    private int currentBrightness() {
        if (prefs.brightness() > 0) return prefs.brightness();
        int system = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
        return Math.max(1, Math.min(100, system * 100 / 255));
    }

    // ---------- Полный экран ----------

    private void setFullscreen(boolean on) {
        if (fullscreen == on) return;
        fullscreen = on;
        navBar.setVisibility(on ? View.GONE : View.VISIBLE);
        readerBar.setVisibility(on ? View.GONE : View.VISIBLE);
        strip.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        applySystemUi();
    }

    /** Кнопки навигации прячем только с Android 4.4: раньше они всплывали от любого касания. */
    private void applySystemUi() {
        if (Build.VERSION.SDK_INT < 19) return;
        getWindow().getDecorView().setSystemUiVisibility(fullscreen
                ? View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN : 0);
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && fullscreen) applySystemUi();
    }

    @Override
    public void startAuto() {
        if (current == null) {
            toast("Сначала откройте книгу");
            return;
        }
        setMode(MODE_READ);
        reader.startAuto();
    }

    private TextView barLabel(View.OnClickListener l) {
        TextView t = Popup.label(this, "", 13, Ui.TEXT);
        t.setPadding(Ui.px(10), Ui.px(13), Ui.px(10), Ui.px(13));
        t.setBackgroundDrawable(Ui.press(null));
        t.setOnClickListener(l);
        return t;
    }

    private void onReaderState(int offset, int pct, int page, int pages) {
        if (current == null) return;
        percent = pct;
        prefs.setPos(current.path, offset);
        prefs.setPct(current.path, pct);
        if (pct >= 95) prefs.setRead(current.path, true);
        pageLabel.setText("стр. " + page + " / " + pages);
        percentLabel.setText(pct + "%");
        int len = current.text.length();
        strip.set(pct >= 100 || len == 0 ? pct / 100f : (float) offset / len);
        updateBookmarkIcon();
    }

    private void updateBookmarkIcon() {
        boolean marked = false;
        for (Prefs.Bm b : prefs.getBookmarks(current.path)) {
            marked |= b.off >= reader.getOffset() && b.off < reader.getPageEnd();
        }
        bookmarkButton.setImageDrawable(Icons.get(marked ? Icons.BOOKMARK_FULL : Icons.BOOKMARK, Ui.ICON, 24));
    }

    /** Панель с вкладками «Закладки» и «Главы». */
    private void showBookmarks(final boolean chapters) {
        if (current == null) return;
        final Dialog[] dialog = new Dialog[1];
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        LinearLayout tabs = new LinearLayout(this);
        for (int i = 0; i < 2; i++) {
            final boolean toc = i == 1;
            TextView t = Popup.button(this, toc ? "Главы" : "Закладки", toc == chapters, v -> {
                dialog[0].dismiss();
                showBookmarks(toc);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP, 1f);
            lp.setMargins(Ui.px(3), 0, Ui.px(3), Ui.px(6));
            tabs.addView(t, lp);
        }
        box.addView(tabs);

        final List<String> titles = new ArrayList<String>();
        final List<Integer> offsets = new ArrayList<Integer>();
        int selected = 0;
        if (chapters) {
            titles.addAll(current.chapTitle);
            offsets.addAll(current.chapOff);
            for (int i = 0; i < offsets.size(); i++) {
                if (offsets.get(i) < reader.getPageEnd()) selected = i;
            }
        } else {
            box.addView(Popup.button(this, "+ Добавить закладку здесь", false, v -> {
                addBookmark();
                dialog[0].dismiss();
            }));
            for (Prefs.Bm b : prefs.getBookmarks(current.path)) {
                titles.add(b.text.isEmpty() ? "Закладка" : b.text + "…");
                offsets.add(b.off);
            }
        }

        if (titles.isEmpty()) {
            TextView none = Popup.label(this, chapters ? "Оглавление не найдено" : "Закладок пока нет", 14, Ui.MUTED);
            none.setGravity(Gravity.CENTER);
            none.setPadding(0, Ui.px(24), 0, Ui.px(24));
            box.addView(none);
        } else {
            final ListView list = new ListView(this);
            final int active = selected;
            list.setAdapter(new BaseAdapter() {
                @Override public int getCount() { return titles.size(); }
                @Override public Object getItem(int i) { return titles.get(i); }
                @Override public long getItemId(int i) { return i; }

                @Override public View getView(final int i, View old, ViewGroup parent) {
                    LinearLayout row = new LinearLayout(MainActivity.this);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    TextView t = (TextView) Popup.row(MainActivity.this,
                            chapters ? Icons.LIST : Icons.BOOKMARK, titles.get(i),
                            chapters && i == active ? Ui.ICON : Ui.TEXT, v -> {
                                reader.goTo(offsets.get(i));
                                dialog[0].dismiss();
                            });
                    row.addView(t, new LinearLayout.LayoutParams(0, WRAP, 1f));
                    if (!chapters) {
                        ImageView del = new ImageView(MainActivity.this);
                        del.setImageDrawable(Icons.get(Icons.TRASH, Ui.DANGER, 20));
                        del.setPadding(Ui.px(12), Ui.px(12), Ui.px(12), Ui.px(12));
                        del.setBackgroundDrawable(Ui.press(null));
                        del.setOnClickListener(v -> {
                            List<Prefs.Bm> all = prefs.getBookmarks(current.path);
                            if (i < all.size()) all.remove(i);
                            prefs.setBookmarks(current.path, all);
                            updateBookmarkIcon();
                            dialog[0].dismiss();
                            showBookmarks(false);
                        });
                        row.addView(del);
                    }
                    return row;
                }
            });
            list.setSelection(selected);
            int height = (int) (getResources().getDisplayMetrics().heightPixels * 0.5f);
            box.addView(list, new LinearLayout.LayoutParams(MATCH, height));
        }
        dialog[0] = Popup.show(this, current.title, box, false);
    }

    private void addBookmark() {
        int off = reader.getOffset();
        String text = current.text;
        int from = Math.min(off, text.length());
        String snippet = text.substring(from, Math.min(text.length(), from + 60)).replace('\n', ' ').trim();
        List<Prefs.Bm> list = prefs.getBookmarks(current.path);
        for (Prefs.Bm b : list) {
            if (b.off == off) return;
        }
        list.add(new Prefs.Bm(off, snippet));
        prefs.setBookmarks(current.path, list);
        updateBookmarkIcon();
        toast("Закладка добавлена");
    }

    // ---------- Запуск и книги ----------

    private void requestStorage() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        } else {
            startUp();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        if (requestCode == SAVE_LIST) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) exportHidden();
            else toast("Без разрешения на запись список сохранить нельзя");
            return;
        }
        startUp();
    }

    private void startUp() {
        lib.scan(prefs.libPath());
        String last = prefs.last();
        if (!openedOnStart && last != null && new File(last).exists()) {
            openedOnStart = true;
            openBook(last);
        }
    }

    private void openBook(final String path) {
        final int request = ++openRequest;
        lib.setPaused(true);
        toast("Открываю…");
        new Thread(() -> {
            final Book b = new Book(path);
            File dir = new File(getCacheDir(), "books");
            if (!dir.exists()) dir.mkdirs();
            File cached = Book.coverFile(dir, path, ".book");
            boolean fresh = false;
            try {
                if (!b.readCache(cached)) {
                    b.keep = true;
                    Book.load(b, null);
                    fresh = true;
                }
            } catch (Exception e) {
                ui.post(() -> openFailed("Не удалось открыть книгу"));
                return;
            } catch (OutOfMemoryError e) {
                ui.post(() -> openFailed("Книга слишком большая для этого устройства"));
                return;
            }
            ui.post(() -> {
                if (request != openRequest) return;
                current = b;
                prefs.addRecent(path);
                prefs.setLast(path);
                pageLabel.setText("");
                percentLabel.setText("");
                reader.setBook(b, prefs.getPos(path));
                setMode(MODE_READ);
                lib.setPaused(false);
            });
            if (fresh) b.writeCache(cached);
        }).start();
    }

    private void openFailed(String message) {
        lib.setPaused(false);
        toast(message);
    }

    private void bookMenu(final Book b) {
        final boolean fav = prefs.isFav(b.path);
        final boolean read = prefs.isRead(b.path);
        List<Popup.Item> items = new ArrayList<Popup.Item>();
        items.add(new Popup.Item(Icons.BOOK, "Открыть", () -> openBook(b.path)));
        items.add(new Popup.Item(fav ? Icons.STAR_FULL : Icons.STAR,
                fav ? "Убрать из избранного" : "В избранное", () -> {
            prefs.setFav(b.path, !fav);
            lib.refresh();
        }));
        items.add(new Popup.Item(Icons.CHECK, read ? "Снять отметку «Прочитано»" : "Отметить прочитанной", () -> {
            prefs.setRead(b.path, !read);
            lib.refresh();
        }));
        items.add(new Popup.Item(Icons.REFRESH, "Найти обложку в интернете", () -> {
            toast("Ищу обложку…");
            lib.findCover(b, () -> toast("Обложка не найдена"));
        }));
        items.add(new Popup.Item(Icons.IMAGE, "Удалить обложку", () -> {
            if (b.coverPath != null) new File(b.coverPath).delete();
            b.coverPath = null;
            prefs.setNoNet(b.path, true);
            lib.updateBook(b);
        }));
        items.add(new Popup.Item(Icons.EYE_OFF, "Скрыть книгу", () -> {
            prefs.setHidden(b.path, true);
            lib.drop(b);
        }));
        items.add(new Popup.Item(Icons.TRASH, "Удалить файл с устройства", true, () -> confirmDelete(b)));
        Popup.menu(this, b.title, items);
    }

    private void confirmDelete(final Book b) {
        List<Popup.Item> items = new ArrayList<Popup.Item>();
        items.add(new Popup.Item(Icons.TRASH, "Да, удалить файл", true, () -> {
            if (deleteFile(new File(b.path))) lib.drop(b);
            else deleteFailed(b);
        }));
        items.add(new Popup.Item(Icons.BACK, "Отмена", () -> { }));
        Popup.menu(this, "Удалить «" + b.title + "»?", items);
    }

    /** Обычное удаление, а если система не даёт (карта памяти) — через системную медиатеку. */
    private boolean deleteFile(File f) {
        if (f.delete() || !f.exists()) return true;
        try {
            // убираем старую запись о файле, иначе новая не добавится
            getContentResolver().delete(MediaStore.Files.getContentUri("external"),
                    MediaStore.MediaColumns.DATA + "=?", new String[]{f.getAbsolutePath()});
            if (!f.exists()) return true;
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DATA, f.getAbsolutePath());
            Uri item = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            if (item != null) getContentResolver().delete(item, null, null);
        } catch (RuntimeException e) {
            // медиатека тоже не может
        }
        return !f.exists();
    }

    private void deleteFailed(final Book b) {
        List<Popup.Item> items = new ArrayList<Popup.Item>();
        items.add(new Popup.Item(Icons.EYE_OFF, "Скрыть из библиотеки", () -> {
            prefs.setHidden(b.path, true);
            lib.drop(b);
        }));
        items.add(new Popup.Item(Icons.BACK, "Отмена", () -> { }));
        Popup.menu(this, "Android не разрешает удалить этот файл: карта памяти доступна приложению "
                + "только для чтения", items);
    }

    // ---------- Отчёт о падении ----------

    private File crashFile() {
        return new File(getFilesDir(), "crash.txt");
    }

    private void catchCrashes() {
        final Thread.UncaughtExceptionHandler system = Thread.getDefaultUncaughtExceptionHandler();
        final File out = crashFile();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                PrintStream p = new PrintStream(new FileOutputStream(out), false, "UTF-8");
                p.println("MuRreader 1.14, Android " + Build.VERSION.RELEASE + ", " + Build.MODEL);
                error.printStackTrace(p);
                p.close();
            } catch (Throwable ignored) {
                // памяти может не хватить даже на отчёт
            }
            if (system != null) system.uncaughtException(thread, error);
        });
    }

    private void showLastCrash() {
        File f = crashFile();
        if (!f.exists()) return;
        try {
            InputStream in = new FileInputStream(f);
            final String report;
            try {
                byte[] data = Book.readStream(in);
                report = new String(data, 0, Math.min(data.length, 2500), "UTF-8");
            } finally {
                in.close();
            }
            f.delete();
            TextView t = Popup.label(this, report, 11, Ui.TEXT);
            t.setPadding(Ui.px(10), 0, Ui.px(10), Ui.px(8));
            Popup.show(this, "Прошлый раз приложение упало. Сделайте снимок экрана", t, true);
        } catch (IOException e) {
            f.delete();
        }
    }

    // ---------- Настройки ----------

    @Override
    public void pickFolder() {
        File start = new File(prefs.libPath());
        chooseFolder(start.isDirectory() ? start : Environment.getExternalStorageDirectory());
    }

    private void chooseFolder(final File dir) {
        final Dialog[] dialog = new Dialog[1];
        List<File> dirs = new ArrayList<File>();
        File[] kids = dir.listFiles();
        if (kids != null) {
            for (File f : kids) {
                if (f.isDirectory() && !f.getName().startsWith(".")) dirs.add(f);
            }
        }
        Collections.sort(dirs, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.addView(Popup.button(this, "Выбрать эту папку", true, v -> {
            prefs.setLibPath(dir.getPath());
            dialog[0].dismiss();
            settings.refresh();
            lib.scan(dir.getPath());
        }));
        if (dir.getParentFile() != null) dirs.add(0, dir.getParentFile());
        for (final File f : dirs) {
            boolean up = f.equals(dir.getParentFile());
            list.addView(Popup.row(this, up ? Icons.BACK : Icons.FOLDER, up ? "Вверх" : f.getName(), Ui.TEXT, v -> {
                dialog[0].dismiss();
                chooseFolder(f);
            }));
        }
        dialog[0] = Popup.show(this, dir.getPath(), list, true);
    }

    @Override
    public void rescan() {
        lib.scan(prefs.libPath());
        toast("Сканирую библиотеку…");
    }

    @Override
    public void unhide() {
        prefs.unhideAll();
        lib.scan(prefs.libPath());
        toast("Скрытые книги возвращены");
    }

    /** Список скрытых книг в папку Download — удобно, чтобы потом удалить их на компьютере. */
    @Override
    public void exportHidden() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, SAVE_LIST);
            return;
        }
        final List<String> paths = prefs.hiddenBooks();
        if (paths.isEmpty()) {
            toast("Скрытых книг нет");
            return;
        }
        toast("Составляю список…");
        new Thread(() -> {
            // {автор, название, путь, пометка}
            List<String[]> rows = new ArrayList<String[]>();
            for (String path : paths) {
                Book b = new Book(path);
                boolean exists = new File(path).exists();
                try {
                    if (exists) Book.load(b, null);
                } catch (Exception e) {
                    // берём то, что запомнено при сканировании
                } catch (OutOfMemoryError e) {
                    // слишком большой файл
                }
                String[] cached = (prefs.getMeta(path) == null ? "" : prefs.getMeta(path)).split("\u0001", -1);
                if (!exists && cached.length > 1) {
                    if (cached[0].length() > 0) b.title = cached[0];
                    b.author = cached[1];
                }
                rows.add(new String[]{b.author.length() == 0 ? "Без автора" : b.author, b.title, path,
                        exists ? "" : " (файла уже нет)"});
            }
            Collections.sort(rows, (x, y) -> {
                int r = x[0].compareToIgnoreCase(y[0]);
                return r != 0 ? r : x[1].compareToIgnoreCase(y[1]);
            });
            // BOM и \r\n — чтобы файл правильно открывался в Блокноте Windows
            StringBuilder text = new StringBuilder("\uFEFFСкрытые книги: " + rows.size() + "\r\n\r\n");
            for (int i = 0; i < rows.size(); i++) {
                String[] r = rows.get(i);
                text.append(i + 1).append(". ").append(r[0]).append(" — ").append(r[1]).append(r[3])
                        .append("\r\n    ").append(r[2]).append("\r\n\r\n");
            }
            File folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            final File out = new File(folder, "MuRreader_hidden_books.txt");
            try {
                folder.mkdirs();
                OutputStream os = new FileOutputStream(out);
                try {
                    os.write(text.toString().getBytes("UTF-8"));
                } finally {
                    os.close();
                }
            } catch (IOException e) {
                ui.post(() -> toast("Не удалось сохранить файл"));
                return;
            }
            // чтобы файл сразу был виден на компьютере по USB
            MediaScannerConnection.scanFile(getApplicationContext(), new String[]{out.getPath()}, null, null);
            ui.post(() -> {
                TextView t = Popup.label(this, out.getPath(), 14, Ui.TEXT);
                t.setPadding(Ui.px(12), 0, Ui.px(12), Ui.px(12));
                Popup.show(this, "Список сохранён (книг: " + rows.size() + ")", t, true);
            });
        }).start();
    }

    @Override
    public void pickBackground() {
        pick("image/*", PICK_BACKGROUND);
    }

    @Override
    public void pickFont() {
        pick("*/*", PICK_FONT);
    }

    private void pick(String type, int code) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType(type);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, "Выберите файл"), code);
        } catch (ActivityNotFoundException e) {
            toast("На устройстве нет программы для выбора файлов");
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        try {
            if (code == PICK_BACKGROUND) {
                File tmp = new File(getCacheDir(), "bg.tmp");
                copy(data.getData(), tmp);
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(tmp.getPath(), o);
                if (o.outWidth <= 0 || !tmp.renameTo(ReaderView.backgroundFile(this))) {
                    toast("Это не картинка");
                    return;
                }
                prefs.setBgImage(true);
            } else if (code == PICK_FONT) {
                File tmp = new File(getCacheDir(), "font.tmp");
                copy(data.getData(), tmp);
                String name = fileName(data.getData()).replaceAll("[\\\\/]", "_");
                if (!isFont(tmp)) {
                    toast("Это не шрифт TTF/OTF");
                    return;
                }
                if (!name.toLowerCase().endsWith(".otf") && !name.toLowerCase().endsWith(".ttf")) name += ".ttf";
                if (!tmp.renameTo(new File(Fonts.dir(this), name))) return;
                prefs.setFontId("file:" + name);
            }
            settings.refresh();
            readerChanged();
        } catch (IOException e) {
            toast("Не удалось прочитать файл");
        }
    }

    private void copy(Uri from, File to) throws IOException {
        InputStream in = getContentResolver().openInputStream(from);
        if (in == null) throw new IOException();
        try {
            OutputStream out = new FileOutputStream(to);
            try {
                byte[] buf = new byte[16384];
                int n;
                long total = 0;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > 30000000) throw new IOException("слишком большой файл");
                    out.write(buf, 0, n);
                }
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }

    private static boolean isFont(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            byte[] h = new byte[4];
            if (in.read(h) != 4) return false;
            String tag = new String(h, "ISO-8859-1");
            return tag.equals("OTTO") || tag.equals("true") || (h[0] == 0 && h[1] == 1 && h[2] == 0 && h[3] == 0);
        } finally {
            in.close();
        }
    }

    private String fileName(Uri uri) {
        try {
            Cursor c = getContentResolver().query(uri, new String[]{"_display_name"}, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst() && c.getString(0) != null) return c.getString(0);
                } finally {
                    c.close();
                }
            }
        } catch (RuntimeException e) {
            // обычный file:// адрес
        }
        String s = uri.getLastPathSegment();
        return s == null ? "font.ttf" : s.substring(s.lastIndexOf('/') + 1);
    }

    @Override
    public void clearCovers() {
        File[] files = lib.coverDir().listFiles();
        if (files != null) {
            for (File f : files) f.delete();
        }
        prefs.clearNoNet();
        lib.dropCovers();
        // заново загружаем только если это разрешено галочкой
        if (prefs.netCovers()) lib.scan(prefs.libPath());
        settings.refresh();
        toast("Кэш обложек очищен");
    }

    @Override
    public long coverCacheKb() {
        long total = 0;
        File[] files = lib.coverDir().listFiles();
        if (files != null) {
            for (File f : files) total += f.length();
        }
        return total / 1024;
    }

    @Override
    public void readerChanged() {
        reader.relayout();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
