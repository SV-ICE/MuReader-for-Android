package com.murreader.android;

import android.util.Base64;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FilterInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Книга: метаданные, текст, абзацы и оглавление. Поддерживает TXT, FB2, EPUB. */
public class Book {
    public static final int T_BODY = 0, T_HEAD = 1, T_SUB = 2, T_EPI = 3;

    private static final Pattern HEAD_RE = Pattern.compile(
            "^(глава|часть|книга|розділ|частина|chapter|part)(\\s|\\.|:|$).{0,60}$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern JUNK_RE = Pattern.compile(
            "(?is)<!--.*?-->|<\\?.*?\\?>|<![^>]*>|<head\\b.*?</head>|<script\\b.*?</script>|<style\\b.*?</style>");
    private static final Pattern TOKEN_RE = Pattern.compile("<(/?)([a-zA-Z][a-zA-Z0-9]*)[^>]*>|([^<]+)");
    private static final Pattern NUM_ENT_RE = Pattern.compile("&#(x?[0-9a-fA-F]+);");
    private static final Set<String> BLOCK = new HashSet<String>(Arrays.asList(
            "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "blockquote", "section", "br", "tr", "hr"));

    private static final Pattern SPACES = Pattern.compile("\\s+");

    public final String path;
    public final String ext;
    public String title;
    public String author = "";
    public String coverPath;
    public final long mtime;
    public final long size;
    /** true — грузим текст (открытие книги), false — только метаданные (сканирование). */
    public boolean keep;

    public String text = "";
    public final List<int[]> paras = new ArrayList<int[]>();      // {start, end, type}
    public final List<Integer> chapOff = new ArrayList<Integer>();
    public final List<String> chapTitle = new ArrayList<String>();
    private StringBuilder sb = new StringBuilder();

    public Book(String path) {
        this.path = path;
        File f = new File(path);
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        boolean zipped = name.toLowerCase(Locale.ROOT).endsWith(".fb2.zip");
        if (zipped) dot = name.length() - 8;
        ext = zipped ? ".fb2.zip" : dot >= 0 ? name.substring(dot).toLowerCase(Locale.ROOT) : "";
        title = dot >= 0 ? name.substring(0, dot) : name;
        mtime = f.lastModified();
        size = f.length();
    }

    public void addPara(int type, String s) {
        if (!keep || sb == null || s == null) return;
        String t = s.trim();
        if (t.length() == 0) return;
        int start = sb.length();
        sb.append(t).append('\n');
        paras.add(new int[]{start, start + t.length(), type});
        if (type == T_HEAD) addChapter(start, t);
    }

    public void addChapter(int off, String name) {
        chapOff.add(off);
        chapTitle.add(name);
    }

    public int pos() {
        return sb == null ? 0 : sb.length();
    }

    // ---------- Кэш разобранной книги: повторное открытие без разбора ----------

    private static final int CACHE_MAGIC = 0x4D524232;

    public boolean readCache(File file) {
        try {
            DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file), 65536));
            try {
                if (in.readInt() != CACHE_MAGIC || in.readLong() != mtime || in.readLong() != size
                        || !in.readUTF().equals(path)) return false;
                title = in.readUTF();
                author = in.readUTF();
                byte[] raw = new byte[in.readInt()];
                in.readFully(raw);
                text = new String(raw, "UTF-8");
                for (int i = in.readInt(); i > 0; i--) {
                    paras.add(new int[]{in.readInt(), in.readInt(), in.readInt()});
                }
                for (int i = in.readInt(); i > 0; i--) addChapter(in.readInt(), in.readUTF());
                sb = null;
                return true;
            } finally {
                in.close();
            }
        } catch (IOException e) {
            paras.clear();
            chapOff.clear();
            chapTitle.clear();
            return false;
        }
    }

    public void writeCache(File file) {
        try {
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file), 65536));
            try {
                out.writeInt(CACHE_MAGIC);
                out.writeLong(mtime);
                out.writeLong(size);
                out.writeUTF(path);
                out.writeUTF(shorten(title));
                out.writeUTF(shorten(author));
                byte[] raw = text.getBytes("UTF-8");
                out.writeInt(raw.length);
                out.write(raw);
                out.writeInt(paras.size());
                for (int[] p : paras) {
                    out.writeInt(p[0]);
                    out.writeInt(p[1]);
                    out.writeInt(p[2]);
                }
                out.writeInt(chapOff.size());
                for (int i = 0; i < chapOff.size(); i++) {
                    out.writeInt(chapOff.get(i));
                    out.writeUTF(shorten(chapTitle.get(i)));
                }
            } finally {
                out.close();
            }
        } catch (IOException e) {
            file.delete();
        }
    }

    private static String shorten(String s) {
        return s.length() > 500 ? s.substring(0, 500) : s;
    }

    /** Образец текста для предпросмотра в настройках. */
    static Book sample() {
        Book b = new Book("");
        b.keep = true;
        b.addPara(T_HEAD, "Глава первая");
        b.addPara(T_EPI, "Эпиграф: всему своё время.");
        b.addPara(T_SUB, "Подзаголовок");
        b.addPara(T_BODY, "Был тихий вечер. За окном медленно падал снег, а на столе лежала открытая книга.");
        b.addPara(T_BODY, "Ґава, їжак і єнот — перевірка українських літер.");
        b.finish();
        return b;
    }

    private void finish() {
        text = sb == null ? "" : sb.toString();
        sb = null;
    }

    /** Загружает книгу. coverDir == null — обложку не сохранять. */
    public static void load(Book b, File coverDir) throws Exception {
        if (".txt".equals(b.ext)) {
            if (b.keep) parseTxt(b);
        } else if (b.ext.startsWith(".fb2")) {
            if (b.keep) {
                InputStream in = openFb2(b);
                try {
                    parseFb2(b, in);
                } finally {
                    in.close();
                }
            } else {
                fb2Meta(b, coverDir);
            }
        } else if (".epub".equals(b.ext)) {
            parseEpub(b, coverDir);
        }
        b.finish();
    }

    public static File coverFile(File dir, String path, String ext) {
        return new File(dir, Integer.toHexString(path.hashCode()) + "_" + path.length() + ext);
    }

    static byte[] readStream(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static byte[] readFile(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            return readStream(in);
        } finally {
            in.close();
        }
    }

    private static String decodeText(byte[] data) {
        String s;
        try {
            s = Charset.forName("UTF-8").newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(data)).toString();
        } catch (CharacterCodingException e) {
            try {
                s = new String(data, "windows-1251");
            } catch (UnsupportedEncodingException ex) {
                s = new String(data);
            }
        }
        if (s.length() > 0 && s.charAt(0) == '\uFEFF') s = s.substring(1);
        return s;
    }

    private static void writeCover(Book b, File coverDir, byte[] data) {
        try {
            File out = coverFile(coverDir, b.path, ".img");
            FileOutputStream os = new FileOutputStream(out);
            try {
                os.write(data);
            } finally {
                os.close();
            }
            b.coverPath = out.getPath();
        } catch (IOException e) {
            // обложка не критична
        }
    }

    // ---------- TXT ----------

    private static void parseTxt(Book b) throws IOException {
        String s = decodeText(readFile(new File(b.path)));
        for (String line : s.split("\r\n|\n|\r")) {
            String t = line.trim();
            if (t.length() == 0) continue;
            int type = (t.length() <= 80 && HEAD_RE.matcher(t).find()) ? T_HEAD : T_BODY;
            b.addPara(type, t);
        }
    }

    // ---------- FB2 ----------

    private static InputStream openFb2(Book b) throws IOException {
        if (!".fb2.zip".equals(b.ext)) return new BufferedInputStream(new FileInputStream(b.path), 65536);
        final ZipFile zip = new ZipFile(b.path);
        java.util.Enumeration<? extends ZipEntry> all = zip.entries();
        while (all.hasMoreElements()) {
            ZipEntry e = all.nextElement();
            if (!e.getName().toLowerCase(Locale.ROOT).endsWith(".fb2")) continue;
            return new FilterInputStream(zip.getInputStream(e)) {
                @Override public void close() throws IOException {
                    super.close();
                    zip.close();
                }
            };
        }
        zip.close();
        throw new IOException("в архиве нет fb2");
    }

    /**
     * Для библиотеки не читаем всю книгу: только начало (описание) и, если есть обложка,
     * конец файла, где лежат картинки. Так меньше нагрузка на карту памяти.
     */
    private static void fb2Meta(Book b, File coverDir) throws Exception {
        if (".fb2.zip".equals(b.ext)) {
            // в архиве нельзя перейти в конец, приходится распаковывать целиком
            InputStream in = openFb2(b);
            try {
                byte[] data = readStream(in);
                int end = descriptionEnd(data, data.length);
                if (end < 0) return;
                String cover = parseHead(b, data, end);
                if (cover != null && coverDir != null) findCover(b, coverDir, data, cover);
            } finally {
                in.close();
            }
            return;
        }
        RandomAccessFile file = new RandomAccessFile(b.path, "r");
        try {
            long length = file.length();
            byte[] head = new byte[0];
            int end = -1;
            while (end < 0 && head.length < length && head.length < 1 << 20) {
                int more = (int) Math.min(16384, length - head.length);
                byte[] next = Arrays.copyOf(head, head.length + more);
                file.readFully(next, head.length, more);
                head = next;
                end = descriptionEnd(head, head.length);
            }
            if (end < 0) return;
            String cover = parseHead(b, head, end);
            if (cover == null || coverDir == null) return;
            // обложка обычно в хвосте; не нашли — берём кусок побольше
            for (long size = 192 * 1024; ; size *= 4) {
                int n = (int) Math.min(size, length);
                byte[] tail = new byte[n];
                file.seek(length - n);
                file.readFully(tail);
                if (findCover(b, coverDir, tail, cover) || n == length || size >= 3 << 20) break;
            }
        } finally {
            file.close();
        }
    }

    private static int descriptionEnd(byte[] data, int length) throws UnsupportedEncodingException {
        int i = new String(data, 0, length, "ISO-8859-1").indexOf("</description>");
        return i < 0 ? -1 : i + "</description>".length();
    }

    private static String parseHead(Book b, byte[] data, int end) throws Exception {
        ByteArrayOutputStream head = new ByteArrayOutputStream(end + 20);
        head.write(data, 0, end);
        head.write("</FictionBook>".getBytes("US-ASCII"));
        return parseFb2(b, new ByteArrayInputStream(head.toByteArray()));
    }

    private static boolean findCover(Book b, File coverDir, byte[] data, String cover)
            throws UnsupportedEncodingException {
        String raw = new String(data, "ISO-8859-1");
        // ищем именно тег <binary>, а не ссылку на картинку
        int tag = raw.indexOf("<binary");
        while (tag >= 0) {
            int close = raw.indexOf('>', tag);
            if (close < 0) return false;
            if (raw.substring(tag, close).contains("id=\"" + cover + "\"")) {
                int to = raw.indexOf('<', close + 1);
                if (to < 0) return false;
                try {
                    writeCover(b, coverDir, Base64.decode(data, close + 1, to - close - 1, Base64.DEFAULT));
                } catch (IllegalArgumentException e) {
                    // битая обложка
                }
                return true;
            }
            tag = raw.indexOf("<binary", close);
        }
        return false;
    }

    /** Разбирает FB2 и возвращает id картинки обложки. */
    private static String parseFb2(Book b, InputStream in) throws Exception {
            XmlPullParser p = Xml.newPullParser();
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            p.setInput(in, null);

            boolean inInfo = false, inBody = false, skipBody = false, inEpi = false;
            boolean inCover = false, gathering = false;
            // имя берём только из <author>: рядом лежит <translator> с такими же полями
            boolean inAuthor = false, authorDone = false;
            String nick = "";
            String gatherName = null, metaTag = null, coverRef = null;
            int gatherType = T_BODY;
            StringBuilder cur = new StringBuilder();
            StringBuilder meta = new StringBuilder();
            String first = "", last = "";

            int ev = p.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String n = p.getName();
                    if ("title-info".equals(n)) {
                        inInfo = true;
                    } else if (inInfo && "author".equals(n)) {
                        inAuthor = !authorDone;
                    } else if (inInfo && ("book-title".equals(n) || inAuthor
                            && ("first-name".equals(n) || "last-name".equals(n) || "nickname".equals(n)))) {
                        metaTag = n;
                        meta.setLength(0);
                    } else if ("coverpage".equals(n)) {
                        inCover = true;
                    } else if ("image".equals(n) && inCover && coverRef == null) {
                        String h = p.getAttributeValue(null, "l:href");
                        if (h == null) h = p.getAttributeValue(null, "href");
                        if (h != null) coverRef = h.startsWith("#") ? h.substring(1) : h;
                    } else if ("body".equals(n)) {
                        inBody = true;
                        skipBody = p.getAttributeValue(null, "name") != null;
                    } else if ("epigraph".equals(n)) {
                        inEpi = true;
                    } else if (!gathering && inBody && !skipBody) {
                        int t = -1;
                        if ("title".equals(n)) t = inEpi ? T_EPI : T_HEAD;
                        else if ("subtitle".equals(n)) t = T_SUB;
                        else if ("p".equals(n) || "v".equals(n)) t = inEpi ? T_EPI : T_BODY;
                        else if ("text-author".equals(n)) t = T_EPI;
                        if (t >= 0) {
                            gathering = true;
                            gatherName = n;
                            gatherType = t;
                            cur.setLength(0);
                        }
                    }
                } else if (ev == XmlPullParser.TEXT) {
                    if (metaTag != null) meta.append(p.getText());
                    else if (gathering) cur.append(p.getText());
                } else if (ev == XmlPullParser.END_TAG) {
                    String n = p.getName();
                    if ("title-info".equals(n)) {
                        inInfo = false;
                    } else if (metaTag != null && metaTag.equals(n)) {
                        String v = meta.toString().replaceAll("\\s+", " ").trim();
                        if ("book-title".equals(n)) {
                            if (v.length() > 0) b.title = v;
                        } else if ("first-name".equals(n)) {
                            first = v;
                        } else if ("last-name".equals(n)) {
                            last = v;
                        } else {
                            nick = v;
                        }
                        metaTag = null;
                    } else if (inAuthor && "author".equals(n)) {
                        inAuthor = false;
                        authorDone = (first + last + nick).length() > 0;
                    } else if ("coverpage".equals(n)) {
                        inCover = false;
                    } else if ("epigraph".equals(n)) {
                        inEpi = false;
                    } else if ("body".equals(n)) {
                        inBody = false;
                        skipBody = false;
                    } else if (gathering && n.equals(gatherName)) {
                        gathering = false;
                        if (b.keep) b.addPara(gatherType, SPACES.matcher(cur).replaceAll(" "));
                    }
                }
                ev = p.next();
            }
            b.author = (first + " " + last).trim();
            if (b.author.length() == 0) b.author = nick;
            return coverRef;
    }

    // ---------- EPUB ----------

    private static void parseEpub(Book b, File coverDir) throws Exception {
        ZipFile zip = new ZipFile(b.path);
        try {
            byte[] cbytes = entry(zip, "META-INF/container.xml");
            String container = new String(cbytes, "UTF-8");
            List<String> rootfiles = tags(container, "rootfile");
            if (rootfiles.isEmpty()) return;
            String opfPath = attr(rootfiles.get(0), "full-path");
            if (opfPath == null) return;
            String opfDir = opfPath.contains("/") ? opfPath.substring(0, opfPath.lastIndexOf('/') + 1) : "";
            String opf = new String(entry(zip, opfPath), "UTF-8");

            String t = firstText(opf, "dc:title");
            if (t != null && t.length() > 0) b.title = t;
            String a = firstText(opf, "dc:creator");
            if (a != null) b.author = a;

            String coverId = null;
            for (String mt : tags(opf, "meta")) {
                if ("cover".equals(attr(mt, "name"))) coverId = attr(mt, "content");
            }
            Map<String, String> href = new HashMap<String, String>();
            String coverHref = null;
            for (String it : tags(opf, "item")) {
                String id = attr(it, "id");
                String h = attr(it, "href");
                if (id == null || h == null) continue;
                href.put(id, h);
                String props = attr(it, "properties");
                if (props != null && props.contains("cover-image")) coverHref = h;
            }
            if (coverHref == null && coverId != null) coverHref = href.get(coverId);
            if (coverDir != null && coverHref != null) {
                byte[] img = entryQuiet(zip, opfDir + coverHref);
                if (img != null) writeCover(b, coverDir, img);
            }

            if (!b.keep) return;

            List<String> spine = new ArrayList<String>();
            for (String ir : tags(opf, "itemref")) {
                String id = attr(ir, "idref");
                if (id != null) spine.add(id);
            }
            int n = 0;
            for (String id : spine) {
                String h = href.get(id);
                if (h == null) continue;
                byte[] data = entryQuiet(zip, opfDir + h);
                if (data == null) continue;
                n++;
                int before = b.paras.size();
                int chBefore = b.chapOff.size();
                int start = b.pos();
                parseHtml(b, new String(data, "UTF-8"));
                if (b.paras.size() > before && b.chapOff.size() == chBefore) {
                    b.addChapter(start, "Раздел " + n);
                }
            }
        } finally {
            zip.close();
        }
    }

    private static byte[] entry(ZipFile zip, String name) throws IOException {
        byte[] d = entryQuiet(zip, name);
        if (d == null) throw new IOException("нет файла " + name);
        return d;
    }

    private static byte[] entryQuiet(ZipFile zip, String name) {
        try {
            ZipEntry e = zip.getEntry(name);
            if (e == null) {
                try {
                    e = zip.getEntry(URLDecoder.decode(name, "UTF-8"));
                } catch (Exception ex) {
                    e = null;
                }
            }
            if (e == null) return null;
            InputStream in = zip.getInputStream(e);
            try {
                return readStream(in);
            } finally {
                in.close();
            }
        } catch (IOException ex) {
            return null;
        }
    }

    private static List<String> tags(String xml, String name) {
        List<String> out = new ArrayList<String>();
        Matcher m = Pattern.compile("<" + name + "\\b[^>]*>").matcher(xml);
        while (m.find()) out.add(m.group());
        return out;
    }

    private static String attr(String tag, String name) {
        Matcher m = Pattern.compile("\\s" + name + "\\s*=\\s*[\"']([^\"']*)[\"']").matcher(tag);
        return m.find() ? m.group(1) : null;
    }

    private static String firstText(String xml, String tag) {
        Matcher m = Pattern.compile("<" + tag + "\\b[^>]*>([^<]*)</" + tag + ">").matcher(xml);
        return m.find() ? decodeEntities(m.group(1)).replaceAll("\\s+", " ").trim() : null;
    }

    /** Упрощённый HTML → абзацы. */
    private static void parseHtml(Book b, String html) {
        html = JUNK_RE.matcher(html).replaceAll("");
        Matcher m = TOKEN_RE.matcher(html);
        StringBuilder cur = new StringBuilder();
        int type = T_BODY;
        while (m.find()) {
            if (m.group(3) != null) {
                cur.append(decodeEntities(m.group(3)).replaceAll("\\s+", " "));
                continue;
            }
            String name = m.group(2).toLowerCase(Locale.ROOT);
            boolean closing = m.group(1).length() > 0;
            if (!BLOCK.contains(name)) continue;
            flushPara(b, cur, type);
            if (closing) {
                type = T_BODY;
            } else if (name.length() == 2 && name.charAt(0) == 'h') {
                int lvl = name.charAt(1) - '0';
                type = lvl <= 3 ? T_HEAD : T_SUB;
            } else {
                type = T_BODY;
            }
        }
        flushPara(b, cur, type);
    }

    private static void flushPara(Book b, StringBuilder cur, int type) {
        String s = cur.toString().trim();
        cur.setLength(0);
        if (s.length() > 0) b.addPara(type, s);
    }

    static String decodeEntities(String s) {
        if (s.indexOf('&') < 0) return s;
        Matcher m = NUM_ENT_RE.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String g = m.group(1);
            int cp;
            try {
                cp = g.startsWith("x") ? Integer.parseInt(g.substring(1), 16) : Integer.parseInt(g);
            } catch (NumberFormatException e) {
                cp = -1;
            }
            String rep = (cp > 0 && cp <= 0x10FFFF) ? new String(Character.toChars(cp)) : "";
            m.appendReplacement(sb, Matcher.quoteReplacement(rep));
        }
        m.appendTail(sb);
        return sb.toString()
                .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&apos;", "'")
                .replace("&lt;", "<").replace("&gt;", ">")
                .replace("&mdash;", "\u2014").replace("&ndash;", "\u2013")
                .replace("&laquo;", "\u00AB").replace("&raquo;", "\u00BB")
                .replace("&hellip;", "\u2026").replace("&amp;", "&");
    }
}
