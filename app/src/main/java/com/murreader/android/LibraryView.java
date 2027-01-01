package com.murreader.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.Set;

/** Библиотека: вкладки, сетка карточек с обложками, сканирование папки. */
public class LibraryView extends LinearLayout {

    public interface Listener {
        void onOpen(Book b);
        void onMenu(Book b);
    }

    static final String[] TABS = {"Все", "Избранное", "Авторы", "Новое", "Недавнее"};
    private static final int[] PALETTE = {0xFF7C6CFF, 0xFF3FA37A, 0xFFD9825B, 0xFF4A9BD9, 0xFFB0527A, 0xFF8C7A5B};
    private static final String EMPTY_TEXT = "Книг нет. Укажите папку в настройках и нажмите «Пересканировать».";
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final Context ctx;
    private final Prefs prefs;
    private final Listener listener;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Book> all = new ArrayList<Book>();
    private final List<Book> shown = new ArrayList<Book>();
    private final LruCache<String, Bitmap> cache =
            new LruCache<String, Bitmap>((int) (Runtime.getRuntime().maxMemory() / 10)) {
                @Override protected int sizeOf(String key, Bitmap b) {
                    return b.getRowBytes() * b.getHeight();
                }
            };
    /** Пока открывается книга, фоновая работа ждёт. */
    private volatile boolean paused;
    private volatile int generation;
    private final TextView[] tabViews = new TextView[TABS.length];
    private final GridView grid;
    private final TextView empty;
    private final BookAdapter adapter;
    private int tab = 0;
    /** Вкладка «По автору»: null — список авторов, иначе ключ открытого автора. */
    private String openAuthor;
    /** Количество книг у каждой карточки автора; пусто, когда показаны книги. */
    private final List<Integer> counts = new ArrayList<Integer>();
    private final TextView authorHead;
    private int authorsPosition;
    private final EditText search;
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final Runnable applySearch = this::refreshTop;

    public LibraryView(Context c, Prefs p, Listener l) {
        super(c);
        ctx = c;
        prefs = p;
        listener = l;
        setOrientation(VERTICAL);
        setBackgroundColor(Ui.BG);

        setFocusableInTouchMode(true); // чтобы клавиатура не открывалась сама
        LinearLayout find = new LinearLayout(c);
        find.setGravity(Gravity.CENTER_VERTICAL);
        find.setPadding(Ui.px(12), Ui.px(8), Ui.px(8), Ui.px(8));
        search = new EditText(c);
        search.setSingleLine();
        search.setHint("Поиск по названию или автору");
        search.setTextSize(15);
        search.setTextColor(Ui.TEXT);
        search.setHintTextColor(Ui.MUTED);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setBackgroundDrawable(Ui.bordered(Ui.FIELD, 10));
        search.setPadding(Ui.px(12), Ui.px(9), Ui.px(12), Ui.px(9));
        Drawable glass = Icons.get(Icons.SEARCH, Ui.MUTED, 18);
        search.setCompoundDrawables(glass, null, null, null);
        search.setCompoundDrawablePadding(Ui.px(8));
        search.setOnEditorActionListener((v, action, event) -> {
            hideKeyboard();
            return true;
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence t, int a, int b, int n) { }
            @Override public void onTextChanged(CharSequence t, int a, int b, int n) { }
            @Override public void afterTextChanged(Editable e) {
                ui.removeCallbacks(applySearch);
                ui.postDelayed(applySearch, 250);
            }
        });
        find.addView(search, new LinearLayout.LayoutParams(0, WRAP, 1f));
        TextView clear = Popup.label(c, "\u2715", 18, Ui.MUTED);
        clear.setPadding(Ui.px(12), Ui.px(8), Ui.px(8), Ui.px(8));
        clear.setOnClickListener(v -> clearSearch());
        find.addView(clear);
        addView(find, new LinearLayout.LayoutParams(MATCH, WRAP));

        HorizontalScrollView scroll = new HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(HORIZONTAL);
        row.setPadding(Ui.px(10), Ui.px(8), Ui.px(10), Ui.px(8));
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            TextView tv = new TextView(c);
            tv.setText(TABS[i]);
            tv.setTextSize(14);
            tv.setPadding(Ui.px(12), Ui.px(6), Ui.px(12), Ui.px(6));
            tv.setOnClickListener(v -> setTab(idx));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
            lp.setMargins(Ui.px(2), 0, Ui.px(2), 0);
            row.addView(tv, lp);
            tabViews[i] = tv;
        }
        scroll.addView(row);
        scroll.setBackgroundDrawable(Ui.gradient());
        scroll.setFillViewport(true);
        addView(scroll, new LinearLayout.LayoutParams(MATCH, WRAP));

        authorHead = Popup.label(c, "", 16, Ui.TEXT);
        authorHead.setGravity(Gravity.CENTER_VERTICAL);
        authorHead.setCompoundDrawables(Icons.get(Icons.BACK, Ui.ICON, 20), null, null, null);
        authorHead.setCompoundDrawablePadding(Ui.px(8));
        authorHead.setPadding(Ui.px(12), Ui.px(10), Ui.px(12), Ui.px(4));
        authorHead.setBackgroundDrawable(Ui.press(null));
        authorHead.setOnClickListener(v -> closeAuthor());
        authorHead.setVisibility(GONE);
        addView(authorHead, new LinearLayout.LayoutParams(MATCH, WRAP));

        FrameLayout box = new FrameLayout(c);
        grid = new GridView(c);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(Ui.px(150));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(Ui.px(14));
        grid.setVerticalSpacing(Ui.px(18));
        grid.setPadding(Ui.px(14), Ui.px(6), Ui.px(14), Ui.px(14));
        grid.setClipToPadding(false);
        grid.setSelector(android.R.color.transparent);
        adapter = new BookAdapter();
        grid.setAdapter(adapter);
        grid.setFastScrollEnabled(true);
        grid.setOnItemClickListener((parent, view, pos, id) -> {
            if (counts.isEmpty()) {
                listener.onOpen(shown.get(pos));
            } else {
                authorsPosition = grid.getFirstVisiblePosition();
                openAuthor = norm(authorName(shown.get(pos).author));
                refreshTop();
            }
        });
        grid.setOnItemLongClickListener((parent, view, pos, id) -> {
            if (counts.isEmpty()) listener.onMenu(shown.get(pos));
            return true;
        });
        box.addView(grid, new FrameLayout.LayoutParams(MATCH, MATCH));

        empty = new TextView(c);
        empty.setText(EMPTY_TEXT);
        empty.setTextColor(Ui.MUTED);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(Ui.px(30), Ui.px(30), Ui.px(30), Ui.px(30));
        box.addView(empty, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER));

        addView(box, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        setTab(0);
    }

    private void setTab(int t) {
        tab = t;
        openAuthor = null;
        for (int i = 0; i < tabViews.length; i++) {
            boolean on = i == t;
            tabViews[i].setTextColor(on ? Ui.WHITE : Ui.MUTED);
            tabViews[i].setBackgroundDrawable(on ? Ui.rounded(0xFF3A3B44, 8) : null);
        }
        refresh();
    }

    private void closeAuthor() {
        openAuthor = null;
        refresh();
        grid.setSelection(authorsPosition);
    }

    /** «Назад»: сначала очищает поиск, потом выходит из списка книг автора. */
    public boolean back() {
        if (clearSearch()) return true;
        if (openAuthor == null) return false;
        closeAuthor();
        return true;
    }

    private static String authorName(String author) {
        String a = author.trim();
        return a.isEmpty() ? "Без автора" : a;
    }

    /** Ключ сортировки авторов: сначала фамилия (последнее слово). */
    private static String surnameKey(String name) {
        String n = norm(name);
        int space = n.lastIndexOf(' ');
        return space < 0 ? n : n.substring(space + 1) + " " + n.substring(0, space);
    }

    private static String booksWord(int n) {
        int a = n % 10, b = n % 100;
        if (a == 1 && b != 11) return n + " книга";
        if (a >= 2 && a <= 4 && (b < 12 || b > 14)) return n + " книги";
        return n + " книг";
    }

    /** true — был поисковый запрос и он очищен. */
    public boolean clearSearch() {
        hideKeyboard();
        if (search.getText().length() == 0) return false;
        search.setText("");
        return true;
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
        search.clearFocus();
    }

    private void refreshTop() {
        refresh();
        grid.setSelection(0);
    }

    private static String norm(String s) {
        return s.toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    /** Копия полей для сортировки: фоновое сканирование меняет названия прямо во время неё. */
    private static class Row {
        final Book book;
        final String title, author;

        Row(Book b) {
            book = b;
            title = b.title;
            author = b.author;
        }
    }

    /** Пересобрать список карточек по текущей вкладке и строке поиска. */
    public void refresh() {
        String query = norm(search.getText().toString().trim());
        List<Row> rows = new ArrayList<Row>();
        final List<String> recent = prefs.recent();
        for (Book b : all) {
            if (tab == 1 && !prefs.isFav(b.path)) continue;
            if (tab == 4 && !recent.contains(b.path)) continue;
            if (query.length() > 0 && !norm(b.title + " " + b.author + " "
                    + b.path.substring(b.path.lastIndexOf('/') + 1)).contains(query)) continue;
            rows.add(new Row(b));
        }
        Comparator<Row> cmp;
        if (tab == 2) {
            cmp = (x, y) -> {
                int r = x.author.compareToIgnoreCase(y.author);
                return r != 0 ? r : x.title.compareToIgnoreCase(y.title);
            };
        } else if (tab == 3) {
            cmp = (x, y) -> y.book.mtime > x.book.mtime ? 1 : (y.book.mtime < x.book.mtime ? -1 : 0);
        } else {
            cmp = (x, y) -> x.title.compareToIgnoreCase(y.title);
        }
        if (tab == 4) cmp = (x, y) -> recent.indexOf(x.book.path) - recent.indexOf(y.book.path);
        Collections.sort(rows, cmp);
        shown.clear();
        counts.clear();
        if (tab == 2 && openAuthor == null) {
            // по одной карточке на автора
            Map<String, List<Book>> byAuthor = new HashMap<String, List<Book>>();
            for (Row r : rows) {
                String key = norm(authorName(r.author));
                List<Book> list = byAuthor.get(key);
                if (list == null) byAuthor.put(key, list = new ArrayList<Book>());
                list.add(r.book);
            }
            List<String> keys = new ArrayList<String>(byAuthor.keySet());
            Collections.sort(keys, (x, y) -> surnameKey(x).compareTo(surnameKey(y)));
            for (String key : keys) {
                List<Book> list = byAuthor.get(key);
                Book face = list.get(0);
                for (Book b : list) {
                    if (b.coverPath != null) {
                        face = b;
                        break;
                    }
                }
                shown.add(face);
                counts.add(list.size());
            }
        } else {
            String name = null;
            for (Row r : rows) {
                if (openAuthor != null) {
                    if (!norm(authorName(r.author)).equals(openAuthor)) continue;
                    name = authorName(r.author);
                }
                shown.add(r.book);
            }
            if (openAuthor != null && name != null) {
                authorHead.setText(name + " · " + booksWord(shown.size()));
            }
            // у автора не осталось книг (скрыли или удалили)
            if (openAuthor != null && name == null && query.length() == 0) {
                openAuthor = null;
                refresh();
                return;
            }
        }
        authorHead.setVisibility(openAuthor != null ? VISIBLE : GONE);
        adapter.notifyDataSetChanged();
        empty.setText(query.length() > 0 ? "Ничего не найдено" : EMPTY_TEXT);
        empty.setVisibility(shown.isEmpty() ? VISIBLE : GONE);
    }

    public void drop(Book b) {
        all.remove(b);
        refresh();
    }

    public void updateBook(Book b) {
        saveMeta(b);
        cache.evictAll();
        refresh();
    }

    /** Забыть обложки и остановить фоновую работу (после очистки кэша). */
    public void dropCovers() {
        generation++;
        for (Book b : all) b.coverPath = null;
        cache.evictAll();
        refresh();
    }

    public File coverDir() {
        File d = new File(ctx.getCacheDir(), "covers");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public void setPaused(boolean value) {
        paused = value;
    }

    /** true — можно продолжать; false — начато новое сканирование. */
    private boolean proceed(int gen) {
        while (paused && gen == generation) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                return false;
            }
        }
        return gen == generation;
    }

    /**
     * Сначала показывает все книги из всех вложенных папок (по именам файлов или из кэша),
     * потом в фоне дочитывает названия и обложки. Новый вызов отменяет прежний.
     */
    public void scan(final String root) {
        final int gen = ++generation;
        final File dir = coverDir();
        if (all.isEmpty()) empty.setText("Сканирую библиотеку…");
        new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            final List<Book> found = new ArrayList<Book>();
            final List<Book> unread = new ArrayList<Book>();
            walk(new File(root), found, unread, new HashSet<String>(), 0, gen);
            publish(found, gen);
            long shownAt = System.currentTimeMillis();
            for (Book b : unread) {
                if (!proceed(gen)) return;
                // передышка между файлами, чтобы не нагружать карту памяти подряд
                SystemClock.sleep(150);
                try {
                    Book.load(b, dir);
                } catch (Exception e) {
                    // карту извлекли: прекращаем и не запоминаем пустые данные
                    if (!new File(b.path).exists()) return;
                } catch (OutOfMemoryError e) {
                    // слишком большой файл — остаётся имя
                }
                // скачанную раньше обложку не теряем
                File saved = Book.coverFile(dir, b.path, ".img");
                if (b.coverPath == null && saved.exists()) b.coverPath = saved.getPath();
                saveMeta(b);
                if (System.currentTimeMillis() - shownAt > 3000) {
                    shownAt = System.currentTimeMillis();
                    publish(found, gen);
                }
            }
            if (!unread.isEmpty()) publish(found, gen);
            fetchCovers(found, dir, gen);
        }).start();
    }

    private void publish(List<Book> books, final int gen) {
        final List<Book> copy = new ArrayList<Book>(books);
        ui.post(() -> {
            if (gen != generation) return;
            all.clear();
            all.addAll(copy);
            refresh();
        });
    }

    private void walk(File folder, List<Book> out, List<Book> unread, Set<String> seen, int depth, int gen) {
        if (depth > 40 || !proceed(gen)) return;
        try {
            if (!seen.add(folder.getCanonicalPath())) return; // защита от петель из ссылок
        } catch (IOException e) {
            return;
        }
        File[] files = folder.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                if (!f.getName().startsWith(".")) walk(f, out, unread, seen, depth + 1, gen);
                continue;
            }
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (!(n.endsWith(".fb2") || n.endsWith(".fb2.zip") || n.endsWith(".epub") || n.endsWith(".txt"))) continue;
            if (prefs.isHidden(f.getPath())) continue;
            Book b = new Book(f.getPath());
            if (!fromCache(b)) unread.add(b);
            out.add(b);
        }
    }

    private boolean fromCache(Book b) {
        String cached = prefs.getMeta(b.path);
        if (cached == null) return false;
        String[] p = cached.split("\u0001", -1);
        if (p.length < 5 || !p[3].equals(String.valueOf(b.mtime)) || !p[4].equals(String.valueOf(b.size))) {
            return false;
        }
        if (p[0].length() > 0) b.title = p[0];
        b.author = p[1];
        boolean current = !b.ext.startsWith(".fb2") || p.length >= 6;
        if (p[2].isEmpty()) return current;
        if (!new File(p[2]).exists()) return false;
        b.coverPath = p[2];
        return current;
    }

    private void saveMeta(Book b) {
        prefs.setMeta(b.path, b.title + "\u0001" + b.author + "\u0001"
                + (b.coverPath == null ? "" : b.coverPath) + "\u0001" + b.mtime + "\u0001" + b.size + "\u00012");
    }

    private void fetchCovers(List<Book> books, File dir, int gen) {
        for (Book b : books) {
            if (!proceed(gen) || !prefs.netCovers()) return;
            if (b.coverPath != null || prefs.isNoNet(b.path)) continue;
            search(b, dir);
        }
    }

    private boolean search(Book b, File dir) {
        CoverLoader loader = new CoverLoader(b);
        String f = loader.find(b, dir);
        if (f != null) {
            b.coverPath = f;
            saveMeta(b);
        } else if (loader.online) {
            prefs.setNoNet(b.path, true);
        }
        if (f != null) {
            ui.post(() -> {
                cache.remove(f);
                refresh();
            });
        }
        return f != null;
    }

    /** Ручной повторный поиск обложки из меню книги. */
    public void findCover(final Book b, final Runnable notFound) {
        final File dir = coverDir();
        prefs.setNoNet(b.path, false);
        new Thread(() -> {
            if (!search(b, dir)) ui.post(notFound);
        }).start();
    }

    private Bitmap decode(String path) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            int s = 1;
            while (o.outWidth / s > 240 || o.outHeight / s > 360) s *= 2;
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            o.inJustDecodeBounds = false;
            o.inSampleSize = s;
            return BitmapFactory.decodeFile(path, o);
        } catch (OutOfMemoryError e) {
            cache.evictAll();
            return null;
        }
    }

    private void loadCover(final ImageView view, final String path) {
        view.setTag(path);
        Bitmap ready = cache.get(path);
        view.setImageBitmap(ready);
        if (ready != null) return;
        decoder.execute(() -> {
            if (!path.equals(view.getTag())) return; // карточку уже пролистали
            final Bitmap bm = decode(path);
            if (bm == null) return;
            cache.put(path, bm);
            ui.post(() -> {
                if (path.equals(view.getTag())) view.setImageBitmap(bm);
            });
        });
    }

    private class Card extends LinearLayout {
        private final ImageView cover, star;
        private final TextView letter, title, author, state;
        private String letterKey = "";

        Card(Context c) {
            super(c);
            setOrientation(VERTICAL);
            FrameLayout box = new FrameLayout(c);
            letter = new TextView(c);
            letter.setTextSize(44);
            letter.setTypeface(Typeface.DEFAULT_BOLD);
            letter.setTextColor(Ui.WHITE);
            letter.setGravity(Gravity.CENTER);
            box.addView(letter, new FrameLayout.LayoutParams(MATCH, MATCH));
            cover = new ImageView(c);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            box.addView(cover, new FrameLayout.LayoutParams(MATCH, MATCH));
            star = new ImageView(c);
            star.setImageDrawable(Icons.get(Icons.STAR_FULL, 0xFFFFC83C, 18));
            star.setBackgroundDrawable(Ui.rounded(0xD718181C, 8));
            star.setPadding(Ui.px(5), Ui.px(5), Ui.px(5), Ui.px(5));
            box.addView(star, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.RIGHT));
            addView(box, new LinearLayout.LayoutParams(MATCH, Ui.px(215)));

            title = Popup.label(c, "", 13, Ui.TEXT);
            title.setLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setPadding(0, Ui.px(8), 0, 0);
            addView(title);
            author = Popup.label(c, "", 11, Ui.MUTED);
            author.setSingleLine();
            author.setEllipsize(TextUtils.TruncateAt.END);
            addView(author);
            state = Popup.label(c, "", 11, Ui.ACCENT);
            state.setSingleLine();
            addView(state);
        }

        void bind(Book b, int count) {
            boolean group = count > 0;
            String name = group ? authorName(b.author) : b.title;
            String t = name.trim();
            String first = t.isEmpty() ? "?" : t.substring(0, 1).toUpperCase(Locale.ROOT);
            int color = PALETTE[(t.hashCode() & 0x7FFFFFFF) % PALETTE.length];
            String key = first + color;
            if (!key.equals(letterKey)) {
                letterKey = key;
                letter.setText(first);
                letter.setBackgroundDrawable(Ui.rounded(color, 8));
            }
            if (b.coverPath != null) {
                loadCover(cover, b.coverPath);
            } else {
                cover.setTag(null);
                cover.setImageBitmap(null);
            }
            star.setVisibility(!group && prefs.isFav(b.path) ? VISIBLE : GONE);
            title.setText(name);
            author.setText(group ? booksWord(count) : b.author);
            if (group) {
                state.setText("");
                return;
            }
            boolean read = prefs.isRead(b.path);
            int pct = prefs.getPct(b.path);
            state.setText(read ? "Прочитано" : pct >= 0 ? pct + "%" : "");
            state.setTextColor(read ? 0xFF5FD08A : Ui.ACCENT);
        }
    }

    private class BookAdapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            Card card = convert instanceof Card ? (Card) convert : new Card(ctx);
            card.bind(shown.get(pos), counts.isEmpty() ? 0 : counts.get(pos));
            return card;
        }
    }
}
