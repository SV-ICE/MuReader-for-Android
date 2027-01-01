package com.murreader.android;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.AlignmentSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.LineHeightSpan;
import android.text.style.MetricAffectingSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.MotionEvent;
import android.view.View;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Постраничная читалка: вёрстка через StaticLayout, анимация листания, фон-картинка. */
public class ReaderView extends View {
    static final String[] ANIMATIONS = {"Без анимации", "Сдвиг", "Наложение", "Растворение"};

    public interface Listener {
        void onState(int offset, int pct, int page, int pages);
        void onCenterTap();
        void onAuto(boolean running, boolean bookEnd);
        /** Текущая яркость, 1–100. */
        int brightness();
        void onBrightness(int percent);
    }

    private static class GapSpan implements LineHeightSpan {
        private final int gap, end;

        GapSpan(int gap, int end) {
            this.gap = gap;
            this.end = end;
        }

        @Override
        public void chooseHeight(CharSequence text, int start, int stop, int spanstartv, int v, Paint.FontMetricsInt fm) {
            if (stop >= end) {
                fm.descent += gap;
                fm.bottom += gap;
            }
        }
    }

    /** Подставляет отдельный файл жирного/курсивного начертания. */
    private static class FaceSpan extends MetricAffectingSpan {
        private final Typeface face;

        FaceSpan(Typeface face) {
            this.face = face;
        }

        @Override public void updateMeasureState(TextPaint p) { p.setTypeface(face); }
        @Override public void updateDrawState(TextPaint p) { p.setTypeface(face); }
    }

    static File backgroundFile(Context c) {
        return new File(c.getFilesDir(), "background.img");
    }

    /** Свёрстанный кусок книги: всегда от начала абзаца, поэтому переносы строк стабильны. */
    private static class Window {
        StaticLayout layout;
        int start, end;
    }

    private final Prefs prefs;
    private final Paint imagePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private Listener listener;
    private Book book;
    private Window win, fromWin;
    private int anchor, topLine, fromLine, direction;
    private int padL, padT, pageW, pageH;
    private int charsPerPage, pages = 1, page = 1;
    private float downX, downY, progress = 1f, shift;
    private Bitmap background;
    private boolean backgroundDirty = true;
    private ValueAnimator animator;
    private boolean preview, auto;
    private boolean dimming;              // идёт жест яркости
    private int dimStart, dimValue = -1;  // dimValue >= 0 — показывать подсказку
    private final Runnable hideDim = () -> {
        dimValue = -1;
        invalidate();
    };
    private long lastFrame;
    private final Runnable crawl = this::crawlFrame;
    private final Runnable tick = this::autoStep;

    public ReaderView(Context c, Prefs p) {
        super(c);
        prefs = p;
    }

    public void setListener(Listener l) {
        listener = l;
    }

    /** Режим образца в настройках: без касаний. */
    public void setPreview() {
        preview = true;
    }

    public int getOffset() {
        return anchor;
    }

    /** Смещение первой строки, не поместившейся на экране. */
    public int getPageEnd() {
        if (book == null) return 0;
        if (win == null) return book.text.length() + 1;
        int next = lastVisible(topLine) + 1;
        return next < win.layout.getLineCount() ? win.start + win.layout.getLineStart(next) : book.text.length() + 1;
    }

    public int getPage() {
        return page;
    }

    public int getPages() {
        return pages;
    }

    public void setBook(Book b, int offset) {
        stopAuto();
        stopAnimation();
        book = b;
        anchor = offset;
        reset();
    }

    public void relayout() {
        stopAnimation();
        reset();
    }

    private void reset() {
        win = null;
        fromWin = null;
        charsPerPage = 0;
        shift = 0;
        backgroundDirty = true;
        invalidate();
    }

    /** Показать текст, начиная со строки, где находится смещение. */
    public void goTo(int off) {
        stopAnimation();
        anchor = off;
        if (win != null) {
            place(off);
            estimatePage();
            notifyState();
            schedule();
        }
        invalidate();
    }

    private void goToEnd() {
        if (win == null) return;
        stopAnimation();
        place(book.text.length() - 1);
        int s = win.layout.getLineCount() - 1;
        while (s > 0 && win.layout.getLineBottom(win.layout.getLineCount() - 1)
                - win.layout.getLineTop(s - 1) <= pageH) s--;
        showLine(s);
        page = pages;
        notifyState();
        schedule();
        invalidate();
    }

    public void goToPage(int number) {
        if (win == null) return;
        if (number >= pages) {
            goToEnd();
            return;
        }
        int n = Math.max(1, number);
        goTo((n - 1) * charsPerPage);
        page = n;
        notifyState();
    }

    public void goToPercent(int percent) {
        if (book == null) return;
        if (percent >= 100) goToEnd();
        else goTo((int) ((long) book.text.length() * percent / 100));
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        stopAnimation();
        reset();
    }

    /** Индекс абзаца, содержащего смещение. */
    private int paraAt(int off) {
        int lo = 0, hi = book.paras.size() - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (book.paras.get(mid)[0] <= off) lo = mid;
            else hi = mid - 1;
        }
        return lo;
    }

    private Window makeWindow(int from, int to) {
        Window w = new Window();
        String font = prefs.fontId();
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(prefs.size() * Ui.dp);
        tp.setColor(prefs.textColor());
        tp.setSubpixelText(true);
        tp.setTypeface(Fonts.get(getContext(), font));

        int first = 0, last = -1;
        if (!book.paras.isEmpty()) {
            first = paraAt(Math.max(0, from));
            last = paraAt(Math.max(0, to));
            w.start = book.paras.get(first)[0];
            w.end = book.paras.get(last)[1];
        }
        SpannableStringBuilder ssb = new SpannableStringBuilder(book.text.substring(w.start, w.end));
        int len = ssb.length();
        int indent = Ui.px(prefs.indent());
        int gap = Ui.px(prefs.paraSpacing());
        final int flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        for (int i = first; i <= last; i++) {
            int[] pa = book.paras.get(i);
            int s = pa[0] - w.start, e = Math.min(pa[1] - w.start, len), t = pa[2];
            if (e <= s) continue;
            if (t == Book.T_BODY) {
                if (indent > 0) ssb.setSpan(new LeadingMarginSpan.Standard(indent, 0), s, e, flags);
            } else {
                ssb.setSpan(new RelativeSizeSpan(prefs.hSize(t) / 100f), s, e, flags);
                boolean bold = prefs.hBold(t), italic = prefs.hItalic(t);
                Typeface face = Fonts.styled(getContext(), font, bold, italic);
                if (face != null) {
                    ssb.setSpan(new FaceSpan(face), s, e, flags);
                } else if (bold || italic) {
                    int style = bold && italic ? Typeface.BOLD_ITALIC : bold ? Typeface.BOLD : Typeface.ITALIC;
                    ssb.setSpan(new StyleSpan(style), s, e, flags);
                }
                if (prefs.hCenter(t)) {
                    ssb.setSpan(new AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER), s, e, flags);
                }
                if (prefs.hColor(t) != 0) ssb.setSpan(new ForegroundColorSpan(prefs.hColor(t)), s, e, flags);
            }
            if (gap > 0) {
                int end = Math.min(e + 1, len);
                ssb.setSpan(new GapSpan(gap, end), s, end, flags);
            }
        }
        w.layout = new StaticLayout(ssb, tp, pageW, Layout.Alignment.ALIGN_NORMAL,
                prefs.lineSpacing() / 100f, 0f, false);
        return w;
    }

    private int lineIn(Window w, int off) {
        return w.layout.getLineForOffset(Math.max(0, Math.min(off - w.start, w.end - w.start)));
    }

    /** Хватает ли в окне текста выше (для шага назад) и ниже (для шага вперёд). */
    private boolean enough(Window w, int off) {
        if (off < w.start || (off > w.end && w.end < book.text.length() - 1)) return false;
        int y = w.layout.getLineTop(lineIn(w, off));
        boolean above = w.start == 0 || y >= pageH * 1.1f;
        boolean below = w.end >= book.text.length() - 1 || w.layout.getHeight() - y >= pageH * 2.2f;
        return above && below;
    }

    private void place(int off) {
        if (win == null || !enough(win, off)) {
            int size = Math.max(4000, charsPerPage * 5 / 2);
            do {
                win = makeWindow(off - size, off + size * 2);
                size *= 2;
            } while (!enough(win, off) && size < 200000);
        }
        showLine(lineIn(win, off));
    }

    private void showLine(int line) {
        shift = 0;
        topLine = line;
        anchor = win.start + win.layout.getLineStart(line);
    }

    private int lastVisible(int top) {
        return lastVisible(win, top);
    }

    private int lastVisible(Window w, int top) {
        StaticLayout l = w.layout;
        int i = top;
        while (i + 1 < l.getLineCount() && l.getLineBottom(i + 1) - l.getLineTop(top) <= pageH) i++;
        return i;
    }

    private boolean atEnd() {
        return win.end >= book.text.length() - 1 && lastVisible(topLine) == win.layout.getLineCount() - 1;
    }

    /** Номера страниц оценочные: считать точные — значит верстать всю книгу. */
    private void estimatePage() {
        if (charsPerPage <= 0) return;
        page = atEnd() ? pages : Math.min(pages, anchor / charsPerPage + 1);
    }

    private void build() {
        if (book == null || getWidth() == 0 || getHeight() == 0) return;
        padL = Ui.px(prefs.marginLR());
        padT = Ui.px(prefs.marginTB());
        pageW = getWidth() - 2 * padL;
        pageH = getHeight() - 2 * padT;
        if (pageW < 40 || pageH < 40) return;

        place(Math.max(0, Math.min(anchor, book.text.length() - 1)));
        int last = win.layout.getLineCount() - 1;
        int height = Math.max(1, win.layout.getHeight());
        int chars = win.layout.getLineEnd(last);
        charsPerPage = Math.max(1, (int) ((long) chars * pageH / height));
        pages = Math.max(1, (book.text.length() + charsPerPage - 1) / charsPerPage);
        estimatePage();
        post(() -> notifyState());
    }

    private void notifyState() {
        if (listener == null || book == null || win == null) return;
        int len = book.text.length();
        int pct = atEnd() ? 100 : len == 0 ? 0 : (int) (100L * anchor / len);
        listener.onState(anchor, pct, page, pages);
    }

    /** Листает на экран вперёд или назад. false — дальше некуда. */
    private boolean step(int d) {
        if (win == null) return false;
        int target;
        if (d > 0) {
            int after = lastVisible(topLine) + 1;
            if (after >= win.layout.getLineCount()) return false;
            target = win.start + win.layout.getLineStart(after);
        } else {
            if (topLine == 0) return false;
            int line = topLine - 1;
            while (line > 0 && win.layout.getLineBottom(topLine - 1) - win.layout.getLineTop(line - 1) <= pageH) line--;
            target = win.start + win.layout.getLineStart(line);
        }
        stopAnimation();
        fromWin = win;
        fromLine = topLine;
        direction = d;
        place(target);
        page = Math.max(1, Math.min(pages, page + d));
        if (anchor == 0) page = 1;
        if (atEnd()) page = pages;
        notifyState();
        if (prefs.anim() != 0) {
            progress = 0f;
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(240);
            animator.addUpdateListener(a -> {
                progress = (Float) a.getAnimatedValue();
                invalidate();
            });
            animator.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) {
                    progress = 1f;
                    fromWin = null;
                    invalidate();
                }
            });
            animator.start();
        }
        invalidate();
        return true;
    }

    // ---------- Автоперелистывание ----------

    public boolean isAuto() {
        return auto;
    }

    public void startAuto() {
        if (preview || book == null) return;
        auto = true;
        setKeepScreenOn(true);
        schedule();
        if (listener != null) listener.onAuto(true, false);
    }

    public void stopAuto() {
        if (!auto) return;
        finishAuto(false);
    }

    private void finishAuto(boolean bookEnd) {
        auto = false;
        removeCallbacks(tick);
        removeCallbacks(crawl);
        snap(bookEnd);
        setKeepScreenOn(false);
        if (listener != null) listener.onAuto(false, bookEnd);
    }

    /** Отсчитывает время до следующего шага заново. */
    private void schedule() {
        removeCallbacks(tick);
        removeCallbacks(crawl);
        if (!auto) return;
        if (prefs.autoMode() == 1) {
            lastFrame = SystemClock.uptimeMillis();
            postOnAnimation(crawl);
        } else {
            postDelayed(tick, prefs.autoPage() * 1000L);
        }
    }

    private void autoStep() {
        if (!auto) return;
        if (win != null && !step(1)) {
            finishAuto(true);
            return;
        }
        schedule();
    }

    /** Один кадр плавной прокрутки: скорость — одна строка основного текста за заданное время. */
    private void crawlFrame() {
        if (!auto) return;
        long now = SystemClock.uptimeMillis();
        long passed = Math.min(100, now - lastFrame);
        lastFrame = now;
        if (win != null && progress >= 1f) {
            StaticLayout l = win.layout;
            float line = l.getPaint().getFontSpacing() * prefs.lineSpacing() / 100f;
            float from = l.getLineTop(topLine) + shift;
            boolean lastWindow = win.end >= book.text.length() - 1;
            float y = from + passed * line / (prefs.autoLine() * 100f);
            float max = l.getHeight() - pageH;
            if (lastWindow) y = Math.min(y, Math.max(max, from));
            int top = l.getLineForVertical((int) y);
            float rest = y - l.getLineTop(top);
            if (top != topLine) {
                place(win.start + l.getLineStart(top));
                estimatePage();
                notifyState();
            }
            shift = rest;
            invalidate();
            if (lastWindow && y >= max) {
                finishAuto(true);
                return;
            }
        }
        postOnAnimation(crawl);
    }

    /** После остановки ставим текст ровно по строке, чтобы сверху не оставалась обрезанная. */
    private void snap(boolean bookEnd) {
        if (win == null || shift == 0) return;
        StaticLayout l = win.layout;
        int line = topLine;
        boolean next = bookEnd || shift > (l.getLineBottom(line) - l.getLineTop(line)) / 2f;
        if (next && line + 1 < l.getLineCount()) line++;
        showLine(line);
        estimatePage();
        notifyState();
        invalidate();
    }

    /** Пока открыт диалог или приложение свёрнуто, отсчёт стоит. */
    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) schedule();
        else {
            removeCallbacks(tick);
            removeCallbacks(crawl);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        removeCallbacks(crawl);
        super.onDetachedFromWindow();
    }

    private void stopAnimation() {
        if (animator != null) animator.cancel();
        animator = null;
        progress = 1f;
        fromWin = null;
    }

    /** Картинка готовится один раз под размер экрана и сразу приглушается. */
    private void prepareBackground() {
        backgroundDirty = false;
        background = null;
        File f = backgroundFile(getContext());
        int vw = getWidth(), vh = getHeight();
        if (!prefs.bgImage() || !f.exists() || vw == 0 || vh == 0) return;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= vw && o.outHeight / (sample * 2) >= vh) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            Bitmap src = BitmapFactory.decodeFile(f.getPath(), o);
            if (src == null) return;
            Bitmap out = Bitmap.createBitmap(vw, vh, Bitmap.Config.RGB_565);
            Canvas c = new Canvas(out);
            float scale = Math.max((float) vw / src.getWidth(), (float) vh / src.getHeight());
            int w = Math.round(vw / scale), h = Math.round(vh / scale);
            int x = (src.getWidth() - w) / 2, y = (src.getHeight() - h) / 2;
            c.drawBitmap(src, new Rect(x, y, x + w, y + h), new Rect(0, 0, vw, vh), imagePaint);
            c.drawColor((prefs.bgColor() & 0x00FFFFFF) | ((prefs.bgDim() * 255 / 100) << 24));
            src.recycle();
            background = out;
        } catch (OutOfMemoryError e) {
            background = null;
        }
    }

    private void drawBackground(Canvas c) {
        if (background != null) c.drawBitmap(background, 0, 0, null);
        else c.drawColor(prefs.bgColor() | 0xFF000000);
    }

    private void drawText(Canvas c, Window w, int top, float dx) {
        StaticLayout l = w.layout;
        int bottom = l.getLineBottom(lastVisible(w, top)) - l.getLineTop(top);
        c.save();
        c.translate(padL + dx, padT);
        c.clipRect(0, 0, pageW, Math.min(pageH, bottom));
        c.translate(0, -l.getLineTop(top));
        l.draw(c);
        c.restore();
    }

    private void drawSheet(Canvas c, Window w, int top, float dx) {
        c.save();
        c.translate(dx, 0);
        c.clipRect(0, 0, getWidth(), getHeight());
        drawBackground(c);
        drawText(c, w, top, 0);
        c.restore();
    }

    @Override
    protected void onDraw(Canvas c) {
        drawPage(c);
        if (dimValue >= 0) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTextSize(18 * Ui.dp);
            p.setTextAlign(Paint.Align.CENTER);
            float x = getWidth() / 2f, y = getHeight() / 2f;
            p.setColor(0xD018181C);
            c.drawRect(x - 90 * Ui.dp, y - 28 * Ui.dp, x + 90 * Ui.dp, y + 28 * Ui.dp, p);
            p.setColor(Ui.WHITE);
            c.drawText("Яркость " + dimValue + "%", x, y + 6 * Ui.dp, p);
        }
    }

    private void drawPage(Canvas c) {
        if (backgroundDirty) prepareBackground();
        if (book != null && win == null) build();
        if (win == null) {
            drawBackground(c);
            return;
        }
        int width = getWidth();
        float t = progress;
        int type = t >= 1f || fromWin == null ? 0 : prefs.anim();
        if (shift > 0 || (auto && prefs.autoMode() == 1 && type == 0)) {
            drawBackground(c);
            c.save();
            c.translate(padL, padT);
            c.clipRect(0, 0, pageW, pageH);
            c.translate(0, -(win.layout.getLineTop(topLine) + shift));
            win.layout.draw(c);
            c.restore();
        } else if (type == 1) {
            drawBackground(c);
            drawText(c, fromWin, fromLine, -direction * t * width);
            drawText(c, win, topLine, direction * (1 - t) * width);
        } else if (type == 2) {
            if (direction > 0) {
                drawSheet(c, fromWin, fromLine, 0);
                drawSheet(c, win, topLine, (1 - t) * width);
            } else {
                drawSheet(c, win, topLine, 0);
                drawSheet(c, fromWin, fromLine, t * width);
            }
        } else if (type == 3) {
            drawBackground(c);
            if (t < 0.5f) drawText(c, fromWin, fromLine, 0);
            else drawText(c, win, topLine, 0);
            float veil = t < 0.5f ? t * 2 : (1 - t) * 2;
            imagePaint.setColor(prefs.bgColor() | 0xFF000000);
            imagePaint.setAlpha((int) (veil * 255));
            c.drawRect(0, 0, width, getHeight(), imagePaint);
            imagePaint.setAlpha(255);
        } else {
            drawBackground(c);
            drawText(c, win, topLine, 0);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (preview) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                dimming = false;
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (listener == null) return true;
                float mx = e.getX() - downX, my = e.getY() - downY;
                // вертикальное движение у правого края меняет яркость
                if (!dimming && downX > getWidth() * 0.7f && Math.abs(my) > 20 * Ui.dp
                        && Math.abs(my) > Math.abs(mx) * 1.5f) {
                    dimming = true;
                    dimStart = listener.brightness();
                    downY = e.getY();
                    my = 0;
                    removeCallbacks(hideDim);
                }
                if (dimming) {
                    int value = Math.max(1, Math.min(100, dimStart - Math.round(my * 100 / (getHeight() * 0.7f))));
                    if (value != dimValue) {
                        dimValue = value;
                        listener.onBrightness(value);
                        invalidate();
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP:
                if (dimming) {
                    dimming = false;
                    postDelayed(hideDim, 800);
                    return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) return true;
                float dx = e.getX() - downX;
                int d = 0;
                if (Math.abs(dx) > 60 * Ui.dp) {
                    d = dx < 0 ? 1 : -1;
                } else if (Math.abs(e.getY() - downY) < 20 * Ui.dp) {
                    if (e.getX() < getWidth() * 0.33f) d = -1;
                    else if (e.getX() > getWidth() * 0.67f) d = 1;
                    else if (listener != null) listener.onCenterTap();
                }
                if (d != 0 && step(d)) schedule();
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }
}
