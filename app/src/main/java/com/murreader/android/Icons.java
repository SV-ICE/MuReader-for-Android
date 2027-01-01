package com.murreader.android;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Векторные иконки, нарисованные кодом (сетка 24x24). */
final class Icons extends Drawable {
    static final int LIBRARY = 0, BOOK = 1, GEAR = 2, BOOKMARK = 3, BOOKMARK_FULL = 4, LIST = 5,
            STAR = 6, STAR_FULL = 7, CHECK = 8, EYE_OFF = 9, IMAGE = 10, TRASH = 11, REFRESH = 12,
            FOLDER = 13, FONT = 14, MARGINS = 15, PALETTE = 16, HEADING = 17, FLIP = 18, BACK = 19,
            CHEVRON = 20, PLUS = 21, PLAY = 22, PAUSE = 23, SEARCH = 24;

    private final int type;
    private final int size;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    private Icons(int type, int color, float dpSize) {
        this.type = type;
        size = Ui.px(dpSize);
        p.setColor(color);
        setBounds(0, 0, size, size);
    }

    static Icons get(int type, int color, float dpSize) {
        return new Icons(type, color, dpSize);
    }

    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }
    @Override public void setAlpha(int a) { p.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    private void line(Canvas c, float... v) {
        path.reset();
        path.moveTo(v[0], v[1]);
        for (int i = 2; i < v.length; i += 2) path.lineTo(v[i], v[i + 1]);
        p.setStyle(Paint.Style.STROKE);
        c.drawPath(path, p);
    }

    private void circle(Canvas c, float x, float y, float r) {
        p.setStyle(Paint.Style.STROKE);
        c.drawCircle(x, y, r, p);
    }

    private void rect(Canvas c, float l, float t, float r, float b) {
        p.setStyle(Paint.Style.STROKE);
        c.drawRoundRect(new RectF(l, t, r, b), 1.5f, 1.5f, p);
    }

    private void star(Canvas c, boolean full) {
        path.reset();
        for (int i = 0; i < 10; i++) {
            double a = -Math.PI / 2 + i * Math.PI / 5;
            float r = i % 2 == 0 ? 9.5f : 4.2f;
            float x = 12 + (float) Math.cos(a) * r, y = 12.5f + (float) Math.sin(a) * r;
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        path.close();
        p.setStyle(full ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
        c.drawPath(path, p);
    }

    @Override
    public void draw(Canvas c) {
        c.save();
        c.translate(getBounds().left, getBounds().top);
        float k = getBounds().width() / 24f;
        c.scale(k, k);
        p.setStrokeWidth(1.8f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        switch (type) {
            case LIBRARY:
                rect(c, 3, 4, 7.5f, 20);
                rect(c, 9.5f, 6, 14, 20);
                line(c, 16, 6.5f, 19.5f, 5.5f, 22, 19, 18.5f, 20, 16, 6.5f);
                break;
            case BOOK:
                line(c, 12, 6, 7, 4, 3, 5, 3, 18, 7, 17, 12, 19, 17, 17, 21, 18, 21, 5, 17, 4, 12, 6, 12, 19);
                break;
            case GEAR:
                circle(c, 12, 12, 3);
                circle(c, 12, 12, 7);
                for (int i = 0; i < 8; i++) {
                    c.save();
                    c.rotate(i * 45, 12, 12);
                    line(c, 12, 2.5f, 12, 5);
                    c.restore();
                }
                break;
            case BOOKMARK:
            case BOOKMARK_FULL:
                path.reset();
                path.moveTo(6, 3);
                path.lineTo(18, 3);
                path.lineTo(18, 21);
                path.lineTo(12, 16.5f);
                path.lineTo(6, 21);
                path.close();
                p.setStyle(type == BOOKMARK_FULL ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
                c.drawPath(path, p);
                break;
            case LIST:
                for (int y = 6; y <= 18; y += 6) {
                    line(c, 4, y, 4.1f, y);
                    line(c, 9, y, 20, y);
                }
                break;
            case STAR:
                star(c, false);
                break;
            case STAR_FULL:
                star(c, true);
                break;
            case CHECK:
                circle(c, 12, 12, 9);
                line(c, 8, 12.5f, 11, 15.5f, 16.5f, 9);
                break;
            case EYE_OFF:
                line(c, 2.5f, 12, 7, 7.5f, 12, 6.5f, 17, 7.5f, 21.5f, 12, 17, 16.5f, 12, 17.5f, 7, 16.5f, 2.5f, 12);
                circle(c, 12, 12, 2.5f);
                line(c, 4, 20, 20, 4);
                break;
            case IMAGE:
                rect(c, 3, 4, 21, 20);
                circle(c, 8.5f, 9, 1.6f);
                line(c, 4, 18, 10, 12.5f, 14, 16, 17, 13.5f, 20, 16);
                break;
            case TRASH:
                line(c, 4, 7, 20, 7);
                line(c, 9, 7, 9.5f, 4, 14.5f, 4, 15, 7);
                line(c, 6, 7, 7, 20, 17, 20, 18, 7);
                line(c, 10, 11, 10, 16);
                line(c, 14, 11, 14, 16);
                break;
            case REFRESH:
                p.setStyle(Paint.Style.STROKE);
                c.drawArc(new RectF(4, 4, 20, 20), 20, 300, false, p);
                line(c, 20.5f, 4.5f, 19.5f, 9.5f, 14.5f, 9);
                break;
            case FOLDER:
                line(c, 3, 19, 3, 5, 9, 5, 11.5f, 7.5f, 21, 7.5f, 21, 19, 3, 19);
                break;
            case FONT:
                line(c, 3, 19, 9, 5, 15, 19);
                line(c, 5.5f, 14, 12.5f, 14);
                circle(c, 18, 16, 3);
                line(c, 21, 12.5f, 21, 19);
                break;
            case MARGINS:
                rect(c, 4, 3, 20, 21);
                for (int y = 8; y <= 16; y += 4) line(c, 8, y, 16, y);
                break;
            case PALETTE:
                circle(c, 12, 12, 9);
                circle(c, 8, 9, 1);
                circle(c, 13, 7.5f, 1);
                circle(c, 16.5f, 11.5f, 1);
                circle(c, 9, 15, 2);
                break;
            case HEADING:
                line(c, 6, 5, 6, 19);
                line(c, 18, 5, 18, 19);
                line(c, 6, 12, 18, 12);
                break;
            case FLIP:
                line(c, 14, 3, 5, 3, 5, 21, 19, 21, 19, 8, 14, 3, 14, 8, 19, 8);
                line(c, 9, 14.5f, 15, 14.5f);
                line(c, 12.5f, 12, 15, 14.5f, 12.5f, 17);
                break;
            case BACK:
                line(c, 14.5f, 5, 7.5f, 12, 14.5f, 19);
                break;
            case CHEVRON:
                line(c, 9.5f, 6, 15.5f, 12, 9.5f, 18);
                break;
            case SEARCH:
                circle(c, 10.5f, 10.5f, 6);
                line(c, 15, 15, 20, 20);
                break;
            case PLAY:
                path.reset();
                path.moveTo(8, 5);
                path.lineTo(19, 12);
                path.lineTo(8, 19);
                path.close();
                p.setStyle(Paint.Style.FILL_AND_STROKE);
                c.drawPath(path, p);
                break;
            case PAUSE:
                p.setStrokeWidth(3.4f);
                line(c, 8.5f, 6, 8.5f, 18);
                line(c, 15.5f, 6, 15.5f, 18);
                break;
            default:
                line(c, 12, 5, 12, 19);
                line(c, 5, 12, 19, 12);
                break;
        }
        c.restore();
    }
}
