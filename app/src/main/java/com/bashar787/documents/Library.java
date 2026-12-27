package com.bashar787.documents;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** مكتبة الملفات الأخيرة/المفضلة + آخر صفحة PDF لكل ملف، محفوظة محلياً فقط. */
public final class Library {
    private Library() {}

    private static final String PREFS = "library";
    private static final String KEY_ENTRIES = "entries";
    private static final int MAX_ENTRIES = 200;

    public static final class Entry {
        public String uri;
        public String name;
        public String type; // امتداد صغير مثل pdf/pptx أو mime
        public long lastOpened;
        public boolean favorite;

        public Entry(String uri, String name, String type, long lastOpened, boolean favorite) {
            this.uri = uri; this.name = name; this.type = type;
            this.lastOpened = lastOpened; this.favorite = favorite;
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized List<Entry> load(Context c) {
        List<Entry> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs(c).getString(KEY_ENTRIES, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new Entry(o.optString("uri"), o.optString("name"),
                        o.optString("type"), o.optLong("last"), o.optBoolean("fav")));
            }
        } catch (Exception ignored) { }
        out.sort((x, y) -> {
            if (x.favorite != y.favorite) return x.favorite ? -1 : 1;
            return Long.compare(y.lastOpened, x.lastOpened);
        });
        return out;
    }

    private static synchronized void save(Context c, List<Entry> entries) {
        try {
            JSONArray arr = new JSONArray();
            for (Entry e : entries) {
                JSONObject o = new JSONObject();
                o.put("uri", e.uri); o.put("name", e.name); o.put("type", e.type);
                o.put("last", e.lastOpened); o.put("fav", e.favorite);
                arr.put(o);
            }
            prefs(c).edit().putString(KEY_ENTRIES, arr.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** يضيف ملفاً أو يحدّث وقت فتحه، مع الحفاظ على المفضلة. */
    public static synchronized void touch(Context c, String uri, String name, String type) {
        List<Entry> entries = load(c);
        for (Entry e : entries) {
            if (e.uri.equals(uri)) {
                e.lastOpened = System.currentTimeMillis();
                if (name != null && !name.isEmpty()) e.name = name;
                if (type != null && !type.isEmpty()) e.type = type;
                save(c, entries);
                return;
            }
        }
        entries.add(0, new Entry(uri, name == null ? uri : name,
                type == null ? "" : type, System.currentTimeMillis(), false));
        while (entries.size() > MAX_ENTRIES) entries.remove(entries.size() - 1);
        save(c, entries);
    }

    public static synchronized void toggleFavorite(Context c, String uri) {
        List<Entry> entries = load(c);
        for (Entry e : entries) if (e.uri.equals(uri)) e.favorite = !e.favorite;
        save(c, entries);
    }

    public static synchronized void remove(Context c, String uri) {
        List<Entry> entries = load(c);
        entries.removeIf(e -> e.uri.equals(uri));
        save(c, entries);
    }

    // آخر صفحة PDF لكل ملف (استئناف القراءة)
    public static int lastPage(Context c, String uri) {
        return prefs(c).getInt("page:" + uri.hashCode(), 0);
    }

    public static void saveLastPage(Context c, String uri, int page) {
        prefs(c).edit().putInt("page:" + uri.hashCode(), page).apply();
    }
}
