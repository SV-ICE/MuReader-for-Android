package com.murreader.android;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class Prefs {
    public static final String[] THEME_NAMES = {"Светлая", "Сепия", "Тёмная", "Чёрная"};
    public static final int[] THEME_BG = {0xFFF4F0E8, 0xFFF3E5C8, 0xFF1E1E21, 0xFF000000};
    public static final int[] THEME_FG = {0xFF1C1C1E, 0xFF3C2D1E, 0xFFE4E6EC, 0xFFC8C8C8};

    public static class Bm {
        public final int off;
        public final String text;

        public Bm(int off, String text) {
            this.off = off;
            this.text = text;
        }
    }

    /** Сохранённый набор оформления. */
    public static class Profile {
        public String name, font;
        public int textColor, bgColor, size, lineSpacing, brightness;
    }

    private final SharedPreferences sp;

    public Prefs(Context c) {
        sp = c.getSharedPreferences("murreader", Context.MODE_PRIVATE);
    }

    private void putI(String k, int v) { sp.edit().putInt(k, v).apply(); }
    private void putB(String k, boolean v) { sp.edit().putBoolean(k, v).apply(); }
    private void putS(String k, String v) { sp.edit().putString(k, v).apply(); }

    private void removePrefix(String prefix) {
        SharedPreferences.Editor e = sp.edit();
        for (String k : sp.getAll().keySet()) {
            if (k.startsWith(prefix)) e.remove(k);
        }
        e.apply();
    }

    public String libPath() { return sp.getString("libPath", "/sdcard/Books"); }
    public void setLibPath(String v) { putS("libPath", v); }
    public String last() { return sp.getString("last", null); }
    public void setLast(String v) { putS("last", v); }

    public String fontId() {
        String[] old = {"literata", "sans", "mono"};
        return sp.getString("fontId", old[Math.max(0, Math.min(2, sp.getInt("font", 0)))]);
    }
    public void setFontId(String v) { putS("fontId", v); }
    public int bgColor() { return sp.getInt("bgColor", THEME_BG[sp.getInt("theme", 0) & 3]); }
    public int textColor() { return sp.getInt("textColor", THEME_FG[sp.getInt("theme", 0) & 3]); }
    public void setBgColor(int v) { putI("bgColor", v); }
    public void setTextColor(int v) { putI("textColor", v); }
    public boolean bgImage() { return sp.getBoolean("bgImage", false); }
    public void setBgImage(boolean v) { putB("bgImage", v); }
    public int bgDim() { return sp.getInt("bgDim", 70); }
    public void setBgDim(int v) { putI("bgDim", v); }
    public int anim() { return sp.getInt("anim", 1); }
    public void setAnim(int v) { putI("anim", v); }

    /** Автоперелистывание: 0 — по страницам, 1 — по строкам. */
    public int autoMode() { return sp.getInt("autoMode", 0); }
    public void setAutoMode(int v) { putI("autoMode", v); }
    public int autoPage() { return sp.getInt("autoPage", 20); }
    public void setAutoPage(int v) { putI("autoPage", v); }
    /** Десятые доли секунды на строку. */
    public int autoLine() { return sp.getInt("autoLine", 25); }
    public void setAutoLine(int v) { putI("autoLine", v); }

    /** Яркость в режиме чтения, 1–100; -1 — как в системе. */
    public int brightness() { return sp.getInt("brightness", -1); }
    public void setBrightness(int v) { putI("brightness", v); }

    /** Недавно открытые книги, свежие первыми. */
    public List<String> recent() {
        List<String> out = new ArrayList<String>();
        String s = sp.getString("recent", null);
        if (s == null) s = last();
        if (s == null) return out;
        for (String path : s.split("\n")) out.add(path);
        return out;
    }

    public void addRecent(String path) {
        List<String> list = recent();
        list.remove(path);
        list.add(0, path);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < list.size() && i < 30; i++) {
            if (i > 0) b.append('\n');
            b.append(list.get(i));
        }
        putS("recent", b.toString());
    }

    /** Снимок текущего оформления. */
    public Profile currentProfile(String name) {
        Profile p = new Profile();
        p.name = name;
        p.font = fontId();
        p.textColor = textColor();
        p.bgColor = bgColor();
        p.size = size();
        p.lineSpacing = lineSpacing();
        p.brightness = brightness();
        return p;
    }

    public void applyProfile(Profile p) {
        setFontId(p.font);
        setTextColor(p.textColor);
        setBgColor(p.bgColor);
        setSize(p.size);
        setLineSpacing(p.lineSpacing);
        setBrightness(p.brightness);
    }

    public List<Profile> profiles() {
        List<Profile> out = new ArrayList<Profile>();
        try {
            JSONArray a = new JSONArray(sp.getString("profiles", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Profile p = new Profile();
                p.name = o.getString("name");
                p.font = o.getString("font");
                p.textColor = o.getInt("text");
                p.bgColor = o.getInt("bg");
                p.size = o.getInt("size");
                p.lineSpacing = o.getInt("line");
                p.brightness = o.getInt("light");
                out.add(p);
            }
        } catch (Exception e) {
            // повреждённые данные просто игнорируем
        }
        return out;
    }

    public void saveProfiles(List<Profile> list) {
        JSONArray a = new JSONArray();
        try {
            for (Profile p : list) {
                JSONObject o = new JSONObject();
                o.put("name", p.name);
                o.put("font", p.font);
                o.put("text", p.textColor);
                o.put("bg", p.bgColor);
                o.put("size", p.size);
                o.put("line", p.lineSpacing);
                o.put("light", p.brightness);
                a.put(o);
            }
        } catch (Exception e) {
            return;
        }
        putS("profiles", a.toString());
    }

    /** Стиль заголовка (t = 1..3): размер %, жирный, курсив, по центру, цвет (0 — как у текста). */
    public int hSize(int t) { return sp.getInt("hs" + t, t == 1 ? 130 : t == 2 ? 112 : 92); }
    public void setHSize(int t, int v) { putI("hs" + t, v); }
    public boolean hBold(int t) { return sp.getBoolean("hb" + t, t != 3); }
    public void setHBold(int t, boolean v) { putB("hb" + t, v); }
    public boolean hItalic(int t) { return sp.getBoolean("hi" + t, t == 3); }
    public void setHItalic(int t, boolean v) { putB("hi" + t, v); }
    public boolean hCenter(int t) { return sp.getBoolean("hc" + t, t != 3); }
    public void setHCenter(int t, boolean v) { putB("hc" + t, v); }
    public int hColor(int t) { return sp.getInt("hcol" + t, 0); }
    public void setHColor(int t, int v) { putI("hcol" + t, v); }

    public int size() { return sp.getInt("size", 18); }
    public void setSize(int v) { putI("size", v); }
    public int lineSpacing() { return sp.getInt("lineSp", 140); }
    public void setLineSpacing(int v) { putI("lineSp", v); }
    public int marginLR() { return sp.getInt("mLR", 20); }
    public void setMarginLR(int v) { putI("mLR", v); }
    public int marginTB() { return sp.getInt("mTB", 14); }
    public void setMarginTB(int v) { putI("mTB", v); }
    public int paraSpacing() { return sp.getInt("paraSp", 6); }
    public void setParaSpacing(int v) { putI("paraSp", v); }
    public int indent() { return sp.getInt("indent", 18); }
    public void setIndent(int v) { putI("indent", v); }
    public boolean netCovers() { return sp.getBoolean("netCovers2", false); }
    public void setNetCovers(boolean v) { putB("netCovers2", v); }

    public int getPos(String path) { return sp.getInt("p:" + path, 0); }
    public void setPos(String path, int off) { putI("p:" + path, off); }
    public int getPct(String path) { return sp.getInt("pc:" + path, -1); }
    public void setPct(String path, int pct) { putI("pc:" + path, pct); }
    public boolean isFav(String path) { return sp.getBoolean("f:" + path, false); }
    public void setFav(String path, boolean v) { putB("f:" + path, v); }
    public boolean isRead(String path) { return sp.getBoolean("r:" + path, false); }
    public void setRead(String path, boolean v) { putB("r:" + path, v); }
    public boolean isHidden(String path) { return sp.getBoolean("h:" + path, false); }
    public void setHidden(String path, boolean v) { putB("h:" + path, v); }
    public List<String> hiddenBooks() {
        List<String> out = new ArrayList<String>();
        for (String k : sp.getAll().keySet()) {
            if (k.startsWith("h:") && sp.getBoolean(k, false)) out.add(k.substring(2));
        }
        return out;
    }
    public void unhideAll() { removePrefix("h:"); }
    public String getMeta(String path) { return sp.getString("m:" + path, null); }
    public void setMeta(String path, String v) { putS("m:" + path, v); }
    public boolean isNoNet(String path) { return sp.getBoolean("nc2:" + path, false); }
    public void setNoNet(String path, boolean v) { putB("nc2:" + path, v); }
    public void clearNoNet() { removePrefix("nc2:"); }

    public List<Bm> getBookmarks(String path) {
        List<Bm> out = new ArrayList<Bm>();
        String s = sp.getString("bm:" + path, null);
        if (s == null) return out;
        try {
            JSONArray a = new JSONArray(s);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Bm(o.getInt("o"), o.getString("t")));
            }
        } catch (Exception e) {
            // повреждённые данные просто игнорируем
        }
        return out;
    }

    public void setBookmarks(String path, List<Bm> list) {
        JSONArray a = new JSONArray();
        try {
            for (Bm b : list) {
                JSONObject o = new JSONObject();
                o.put("o", b.off);
                o.put("t", b.text);
                a.put(o);
            }
        } catch (Exception e) {
            // не должно происходить
        }
        putS("bm:" + path, a.toString());
    }
}
