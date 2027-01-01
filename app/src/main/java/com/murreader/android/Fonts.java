package com.murreader.android;

import android.content.Context;
import android.graphics.Typeface;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Встроенные, системные и пользовательские шрифты. */
final class Fonts {
    private static final Map<String, Typeface> CACHE = new HashMap<String, Typeface>();

    static File dir(Context c) {
        File d = new File(c.getFilesDir(), "fonts");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** Пары {id, название}. */
    static List<String[]> list(Context c) {
        List<String[]> out = new ArrayList<String[]>();
        out.add(new String[]{"literata", "Literata"});
        out.add(new String[]{"ptserif", "PT Serif"});
        out.add(new String[]{"ptsans", "PT Sans"});
        out.add(new String[]{"serif", "Системный с засечками"});
        out.add(new String[]{"sans", "Системный без засечек"});
        out.add(new String[]{"mono", "Моноширинный"});
        File[] own = dir(c).listFiles();
        if (own != null) {
            for (File f : own) out.add(new String[]{"file:" + f.getName(), f.getName()});
        }
        return out;
    }

    static Typeface get(Context c, String id) {
        if ("serif".equals(id)) return Typeface.SERIF;
        if ("sans".equals(id)) return Typeface.SANS_SERIF;
        if ("mono".equals(id)) return Typeface.MONOSPACE;
        Typeface t = null;
        try {
            if (id.startsWith("file:")) t = load(id, Typeface.createFromFile(new File(dir(c), id.substring(5))));
            else t = asset(c, id);
        } catch (RuntimeException e) {
            // повреждённый или удалённый шрифт
        }
        return t != null ? t : Typeface.SERIF;
    }

    /** Отдельный файл жирного или курсивного начертания, если он есть. */
    static Typeface styled(Context c, String id, boolean bold, boolean italic) {
        String suffix = italic && !bold ? "_i" : bold && !italic ? "_b" : null;
        if (suffix == null) return null;
        return asset(c, id + suffix);
    }

    private static Typeface asset(Context c, String name) {
        Typeface t = CACHE.get(name);
        if (t != null) return t;
        try {
            return load(name, Typeface.createFromAsset(c.getAssets(), "fonts/" + name + ".ttf"));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Typeface load(String key, Typeface t) {
        if (t != null) CACHE.put(key, t);
        return t;
    }
}
