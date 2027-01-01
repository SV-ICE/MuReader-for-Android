package com.murreader.android;

import android.graphics.BitmapFactory;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Iterator;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Поиск обложек: те же источники и порядок, что в Windows-версии. */
public class CoverLoader {
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0 Safari/537.36";
    private static SSLSocketFactory tls;

    private final String title, author;
    private boolean loose;
    /** Ответил ли хоть один сервер: без этого «не найдено» не запоминаем. */
    public boolean online;

    public CoverLoader(Book b) {
        title = b.title;
        author = b.author;
    }

    public String find(Book b, File dir) {
        String both = title + " " + author;
        boolean ukr = both.matches(".*[іїєґІЇЄҐ].*");
        boolean cyr = both.matches(".*[\\u0400-\\u04FF].*");
        String[] order = ukr ? new String[]{"apple:ua", "wiki:uk", "google", "fantlab", "openlib"}
                : cyr ? new String[]{"fantlab", "apple:ru", "apple:ua", "wiki:ru", "wiki:uk", "google", "openlib"}
                : new String[]{"openlib", "google", "apple:us"};
        byte[] img = null;
        for (int i = 0; i < order.length && img == null; i++) img = from(order[i]);
        if (img == null) img = from("goodreads");
        loose = true;
        if (img == null && cyr) img = from("fantlab");
        if (img == null) img = from("google");
        if (img == null) img = from("openlib");
        if (img == null) img = from("images");
        if (img == null) return null;
        try {
            File out = Book.coverFile(dir, b.path, ".img");
            FileOutputStream os = new FileOutputStream(out);
            try {
                os.write(img);
            } finally {
                os.close();
            }
            return out.getPath();
        } catch (IOException e) {
            return null;
        }
    }

    private byte[] from(String source) {
        try {
            if (source.startsWith("apple:")) return apple(source.substring(6));
            if (source.startsWith("wiki:")) return wiki(source.substring(5));
            if (source.equals("fantlab")) return fantlab();
            if (source.equals("google")) return google();
            if (source.equals("openlib")) return openLibrary();
            if (source.equals("goodreads")) return goodreads();
            return webImages();
        } catch (Exception e) {
            return null; // недоступный источник просто пропускаем
        }
    }

    private static String key(String s) {
        return s.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    private boolean matches(String found, String foundAuthors) {
        String a = key(title), f = key(found);
        if (a.isEmpty() || f.isEmpty()) return false;
        if (loose) return a.length() >= 3 && (" " + f + " ").contains(" " + a + " ");
        if (!(a.equals(f) || f.startsWith(a + " ") || a.startsWith(f + " "))) return false;
        if (author.isEmpty()) return true;
        String fa = key(foundAuthors);
        for (String w : key(author).split(" ")) {
            if (w.length() >= 3 && fa.contains(w)) return true;
        }
        return false;
    }

    private static String enc(String s) throws IOException {
        return URLEncoder.encode(s, "UTF-8");
    }

    private byte[] fantlab() throws Exception {
        String text = (title + " " + author).trim();
        JSONArray r = new JSONArray(text("https://api.fantlab.ru/search-works?onlymatches=1&page=1&q=" + enc(text)));
        for (int i = 0; i < r.length() && i < 8; i++) {
            JSONObject d = r.getJSONObject(i);
            String id = d.optString("pic_edition_id_auto");
            if (id.isEmpty() || id.equals("0") || id.equals("null")) id = d.optString("pic_edition_id");
            if (id.isEmpty() || id.equals("0") || id.equals("null")) continue;
            String authors = d.optString("all_autor_rusname") + " " + d.optString("all_autor_name");
            if (!matches(d.optString("rusname"), authors) && !matches(d.optString("name"), authors)) continue;
            byte[] img = image("https://fantlab.ru/images/editions/big/" + id);
            if (img != null) return img;
        }
        return null;
    }

    private byte[] apple(String country) throws Exception {
        JSONArray r = new JSONObject(text("https://itunes.apple.com/search?media=ebook&limit=8&country="
                + country + "&term=" + enc((title + " " + author).trim()))).getJSONArray("results");
        for (int i = 0; i < r.length(); i++) {
            JSONObject d = r.getJSONObject(i);
            if (!matches(d.optString("trackName"), d.optString("artistName"))) continue;
            byte[] img = image(d.optString("artworkUrl100").replace("100x100", "600x600"));
            if (img != null) return img;
        }
        return null;
    }

    private byte[] wiki(String lang) throws Exception {
        if (author.isEmpty()) return null;
        JSONObject root = new JSONObject(text("https://" + lang + ".wikipedia.org/w/api.php?action=query&format=json"
                + "&generator=search&gsrlimit=5&prop=pageimages%7Cdescription&piprop=thumbnail&pithumbsize=600"
                + "&pilicense=any&gsrsearch=" + enc(title + " " + author)));
        JSONObject pages = root.getJSONObject("query").getJSONObject("pages");
        String[] bookWords = {"роман", "повість", "повесть", "книг", "збірка", "сборник", "пьеса", "драм",
                "поема", "поэма", "оповідан", "рассказ", "твір", "произведен", "казка", "сказка", "novel", "book"};
        for (Iterator<String> it = pages.keys(); it.hasNext(); ) {
            JSONObject d = pages.getJSONObject(it.next());
            String t = d.optString("title");
            int paren = t.indexOf(" (");
            if (paren > 0) t = t.substring(0, paren);
            if (!key(t).equals(key(title))) continue;
            String desc = key(d.optString("description"));
            boolean isBook = false, byAuthor = false;
            for (String w : bookWords) isBook |= desc.contains(w);
            for (String w : key(author).split(" ")) {
                if (w.length() >= 4) byAuthor |= desc.contains(w.substring(0, w.length() - 2));
            }
            JSONObject thumb = d.optJSONObject("thumbnail");
            if (!isBook || !byAuthor || thumb == null) continue;
            byte[] img = image(thumb.optString("source"));
            if (img != null) return img;
        }
        return null;
    }

    private byte[] google() throws Exception {
        String q = enc("intitle:\"" + title + "\"");
        if (!author.isEmpty()) q += "+" + enc("inauthor:\"" + author + "\"");
        JSONArray items = new JSONObject(text("https://www.googleapis.com/books/v1/volumes?maxResults=8&q=" + q))
                .getJSONArray("items");
        for (int i = 0; i < items.length(); i++) {
            JSONObject v = items.getJSONObject(i).getJSONObject("volumeInfo");
            JSONObject links = v.optJSONObject("imageLinks");
            if (links == null || !matches(v.optString("title"), v.optString("authors"))) continue;
            byte[] img = image(links.optString("thumbnail").replaceFirst("^http:", "https:"));
            if (img != null) return img;
        }
        return null;
    }

    private byte[] openLibrary() throws Exception {
        String url = "https://openlibrary.org/search.json?fields=title,author_name,cover_i&limit=8&title=" + enc(title);
        if (!author.isEmpty()) url += "&author=" + enc(author);
        JSONArray docs = new JSONObject(text(url)).getJSONArray("docs");
        for (int i = 0; i < docs.length(); i++) {
            JSONObject d = docs.getJSONObject(i);
            if (!d.has("cover_i") || !matches(d.optString("title"), d.optString("author_name"))) continue;
            byte[] img = image("https://covers.openlibrary.org/b/id/" + d.getLong("cover_i") + "-L.jpg?default=false");
            if (img != null) return img;
        }
        return null;
    }

    private byte[] goodreads() throws Exception {
        JSONArray r = new JSONArray(text("https://www.goodreads.com/book/auto_complete?format=json&q="
                + enc((title + " " + author).trim())));
        for (int i = 0; i < r.length(); i++) {
            JSONObject d = r.getJSONObject(i);
            String url = d.optString("imageUrl");
            if (url.isEmpty() || url.contains("nophoto")) continue;
            String found = d.optString("bookTitleBare");
            if (found.isEmpty()) found = d.optString("title");
            JSONObject a = d.optJSONObject("author");
            if (!matches(found, a == null ? "" : a.optString("name"))) continue;
            byte[] img = image(url.replaceAll("\\._[^./]*_(?=\\.)", ""));
            if (img != null) return img;
        }
        return null;
    }

    /** Крайний случай: поиск картинок, берём первую вытянутую по вертикали. */
    private byte[] webImages() throws Exception {
        String both = title + " " + author;
        String suffix = both.matches(".*[іїєґІЇЄҐ].*") ? " книга обкладинка"
                : both.matches(".*[\\u0400-\\u04FF].*") ? " книга обложка" : " book cover";
        String body = text("https://www.bing.com/images/async?first=0&count=20&adlt=strict&q=" + enc(both + suffix));
        Matcher m = Pattern.compile("turl&quot;:&quot;(.*?)&quot;").matcher(body);
        for (int tried = 0; tried < 8 && m.find(); tried++) {
            byte[] img = image(Book.decodeEntities(m.group(1)));
            if (img == null) continue;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(img, 0, img.length, o);
            float ratio = (float) o.outHeight / o.outWidth;
            if (ratio > 1.2f && ratio < 1.9f) return img;
        }
        return null;
    }

    private String text(String url) throws IOException {
        byte[] d = get(url);
        if (d == null) throw new IOException("нет ответа");
        online = true;
        return new String(d, "UTF-8");
    }

    private byte[] image(String url) {
        try {
            byte[] d = get(url);
            if (d == null || d.length < 2000) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(d, 0, d.length, o);
            return o.outWidth > 60 && o.outHeight > 80 ? d : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        if (c instanceof HttpsURLConnection && Build.VERSION.SDK_INT < 20 && tls() != null) {
            ((HttpsURLConnection) c).setSSLSocketFactory(tls());
        }
        c.setConnectTimeout(7000);
        c.setReadTimeout(9000);
        c.setRequestProperty("User-Agent", UA);
        try {
            if (c.getResponseCode() != 200) return null;
            InputStream in = c.getInputStream();
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1 && out.size() < 5000000) out.write(buf, 0, n);
                return out.toByteArray();
            } finally {
                in.close();
            }
        } finally {
            c.disconnect();
        }
    }

    /** На Android 4.2 TLS 1.2 есть, но выключен — включаем его явно. */
    private static synchronized SSLSocketFactory tls() {
        if (tls != null) return tls;
        try {
            SSLContext ctx = SSLContext.getInstance("TLSv1.2");
            ctx.init(null, null, null);
            final SSLSocketFactory f = ctx.getSocketFactory();
            tls = new SSLSocketFactory() {
                private Socket on(Socket s) {
                    if (s instanceof SSLSocket) {
                        ((SSLSocket) s).setEnabledProtocols(new String[]{"TLSv1.1", "TLSv1.2"});
                    }
                    return s;
                }
                @Override public String[] getDefaultCipherSuites() { return f.getDefaultCipherSuites(); }
                @Override public String[] getSupportedCipherSuites() { return f.getSupportedCipherSuites(); }
                @Override public Socket createSocket(Socket s, String h, int p, boolean close) throws IOException {
                    return on(f.createSocket(s, h, p, close));
                }
                @Override public Socket createSocket(String h, int p) throws IOException {
                    return on(f.createSocket(h, p));
                }
                @Override public Socket createSocket(String h, int p, InetAddress l, int lp) throws IOException {
                    return on(f.createSocket(h, p, l, lp));
                }
                @Override public Socket createSocket(InetAddress h, int p) throws IOException {
                    return on(f.createSocket(h, p));
                }
                @Override public Socket createSocket(InetAddress h, int p, InetAddress l, int lp) throws IOException {
                    return on(f.createSocket(h, p, l, lp));
                }
            };
        } catch (Exception e) {
            tls = null;
        }
        return tls;
    }
}
