package tv.dumbtv.home.glass;

import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;
import android.util.Log;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * All settings live in one plain {@code key=value} file in the app's external files dir,
 * so {@code adb pull}/{@code adb push} is the whole export/import story and a hand edit is
 * picked up on the next return to the home screen. Where adb cannot reach that folder
 * (Fire OS 8), the same file can be pushed into the app's media folder instead.
 */
final class Config {
    static final String FILE = "home.conf";

    static final class Choice {
        final String key, title;
        final String[] values, names;
        final String fallback;

        Choice(String key, String title, String fallback, String[] values, String[] names) {
            this.key = key;
            this.title = title;
            this.fallback = fallback;
            this.values = values;
            this.names = names;
        }

        String name(String value) {
            int i = Arrays.asList(values).indexOf(value);
            return i < 0 ? value : names[i];
        }
    }

    static final Choice ACCENT = new Choice("accent", "Accent color", "blue",
            new String[] {"white", "blue", "cyan", "green", "amber", "red", "pink", "violet"},
            new String[] {"White", "Blue", "Cyan", "Green", "Amber", "Red", "Pink", "Violet"});
    static final Choice TILES = new Choice("tiles", "Tile size", "medium",
            new String[] {"small", "medium", "large", "xlarge"},
            new String[] {"Compact", "Medium", "Large", "Extra large"});
    static final Choice LAYOUT = new Choice("layout", "Layout", "rows",
            new String[] {"rows", "grid"},
            new String[] {"Rows", "Grid"});
    static final Choice ORDER = new Choice("order", "App order", "custom",
            new String[] {"custom", "recent"},
            new String[] {"Your order", "Recently used"});
    static final Choice LABELS = new Choice("labels", "App names", "focus",
            new String[] {"focus", "always", "never"},
            new String[] {"On focus", "Always", "Never"});
    static final Choice CLOCK = new Choice("clock", "Clock", "auto",
            new String[] {"auto", "24h", "12h"},
            new String[] {"System", "24-hour", "12-hour"});
    /**
     * Weather under the date, from Open-Meteo. Off by default: the coordinates are the
     * household's, set with {@code weather.lat}/{@code weather.lon} in the settings file, so
     * nothing about a location is compiled in. Needs the INTERNET permission.
     */
    static final Choice WEATHER = new Choice("weather", "Weather", "off",
            new String[] {"off", "on"},
            new String[] {"Hidden", "Shown"});
    /** Free memory under the date, for TVs that are short of it. Shows only; frees nothing. */
    static final Choice MEMORY = new Choice("memory", "Memory meter", "off",
            new String[] {"off", "on"},
            new String[] {"Hidden", "Shown"});
    static final Choice INPUTS = new Choice("inputs", "Inputs row", "on",
            new String[] {"on", "off"},
            new String[] {"Shown", "Hidden"});
    static final Choice SWITCH = new Choice("switch", "Open inputs with", "auto",
            new String[] {"auto", "tv", "home"},
            new String[] {"Automatic", "The TV's app", "dumbtv home"});
    static final Choice BACKGROUND = new Choice("background", "Background", "black",
            new String[] {"black", "graphite", "midnight", "image", "adaptive", "adaptive-tint"},
            new String[] {"Black", "Graphite", "Midnight", "Image file", "Adaptive solid", "Adaptive wallpaper tint"});
    static final Choice DIM = new Choice("dim", "Image dim", "40",
            new String[] {"0", "20", "40", "60", "80"},
            new String[] {"0%", "20%", "40%", "60%", "80%"});

    static final Choice ROTATE = new Choice("rotate", "Wallpaper rotation", "off",
            new String[] {"off", "visit", "hourly", "daily", "daytime"},
            new String[] {"Off", "Every return home", "Every hour", "Every day", "By time of day"});

    /**
     * For a TV children use: hides Options and Settings and turns off the tile menu, so the home
     * screen only opens apps and inputs. Holding Menu for {@link Home#UNLOCK_MS} opens Options.
     */
    static final Choice LOCK = new Choice("lock", "Child lock", "off",
            new String[] {"off", "on"},
            new String[] {"Off", "On"});

    /**
     * The Christmas garland over the top edge. On by default: in season it appears, out of
     * season it does not, so nobody has to turn it off in the new year.
     */
    static final Choice GARLAND = new Choice("garland", "Christmas garland", "on",
            new String[] {"on", "off"},
            new String[] {"Shown", "Hidden"});

    /**
     * Bigger text for a viewer who sits further back. It scales the clock, the date, the weather
     * line, the row titles and the name drawn on a tile; it does not resize the tiles, so the
     * layout is unchanged and nothing has to be re-measured.
     */
    static final Choice TEXT = new Choice("text", "Text size", "normal",
            new String[] {"normal", "large", "xlarge"},
            new String[] {"Normal", "Large", "Extra large"});

    /**
     * A dimmer screen in the evening. Written the way it is said: {@code 22-07} is ten at night
     * until seven. It adds {@link Night#EXTRA_DIM} percent to Image dim and drops it again in
     * the morning, so the picture is what softens, not the remote's settings.
     */
    static final Choice NIGHT = new Choice("night", "Night dim", "off",
            new String[] {"off", "21-06", "22-07", "23-08"},
            new String[] {"Off", "21:00 to 06:00", "22:00 to 07:00", "23:00 to 08:00"});

    /**
     * A few pixels of parallax on the wallpaper as the focus moves. Off by default: it is the
     * one effect that can look cheap on a television GPU, so it is opt-in and can be turned
     * off from the remote without a rebuild.
     */
    static final Choice WOBBLE = new Choice("wobble", "Wallpaper movement", "off",
            new String[] {"off", "on"},
            new String[] {"Still", "Slight"});

    static final Choice[] CHOICES = {ACCENT, TILES, LAYOUT, ORDER, LABELS, TEXT, CLOCK, WEATHER,
            MEMORY, INPUTS, SWITCH, BACKGROUND, DIM, NIGHT, ROTATE, WOBBLE, LOCK, GARLAND};

    /**
     * Where the order comes from. A tile named here is always in this position, whatever
     * {@code apps.order} says, so a reinstall, a restore or another agent rewriting the order
     * cannot move it. Used for the three the household starts from; TCL's live TV app is third.
     */
    static final String PINNED = "apps.pinned";

    /** The weather reading, kept in its own small file so a boot without Wi-Fi still shows one. */
    private static final String WEATHER_CACHE = "weather.txt";

    /** Folder of wallpapers, next to home.conf, that Background › Image file rotates through. */
    static final String WALLPAPERS = "wallpapers";
    private static final String OFFSET = "wallpaper.offset";

    private static final int[] ACCENTS = {
        0xFFFFFFFF, 0xFF3D8BFF, 0xFF2BC4E8, 0xFF34C759, 0xFFFFB340, 0xFFFF5147, 0xFFFF5C9D, 0xFFA07CFF,
    };
    private static final int[] BACKGROUNDS = {0xFF000000, 0xFF141518, 0xFF0B1220, 0xFF000000, 0xFF141518, 0xFF141518};

    private static Config instance;

    final File dir;
    private final File file;
    /** The app's media folder, /sdcard/Android/media/tv.dumbtv.home: adb can write there. */
    private final File shared;
    private final File sharedFile;
    /** What was last applied from the media folder, so the same push is not applied twice. */
    private final File appliedFile;
    /** The last settings that read back cleanly, restored only if home.conf goes missing. */
    private final File goodFile;
    private final File weatherFile;
    private final Map<String, String> values = new LinkedHashMap<>();
    private long signature = Long.MIN_VALUE;
    private int version;
    private long visits;

    static Config get(Context c) {
        if (instance == null) instance = new Config(c.getApplicationContext());
        return instance;
    }

    private Config(Context c) {
        File external = c.getExternalFilesDir(null);
        dir = external != null ? external : c.getFilesDir();
        file = new File(dir, FILE);
        // Fire OS 8 (Android 11) hides /sdcard/Android/data/<pkg> from adb, so nothing can be
        // pushed into the app's own folder. The app's media folder is still writable by adb,
        // so it is used as a second source: wallpapers are read from it, and a settings file
        // pushed there is merged in once.
        File[] media = c.getExternalMediaDirs();
        shared = (media != null && media.length > 0 && media[0] != null) ? media[0] : null;
        sharedFile = shared == null ? null : new File(shared, FILE);
        appliedFile = new File(dir, FILE + ".applied");
        goodFile = new File(dir, FILE + ".good");
        weatherFile = new File(dir, WEATHER_CACHE);
        refresh();
    }

    /** Changes every time a setting changes, from the UI or from the file on disk. */
    int version() {
        return version;
    }

    void refresh() {
        long sig = signature();
        if (sig == signature) return;
        signature = sig;
        values.clear();
        if (file.isFile()) read(file);
        else heal();
        if (mergeShared()) save();
        version++;
    }

    /** Both files count: a settings file pushed into the media folder has to be noticed too. */
    private long signature() {
        long sig = file.lastModified() * 31 + file.length();
        if (sharedFile != null) sig = sig * 31 + hash(sharedFile);
        return sig;
    }

    /** Content hash, so a push is noticed even when it carries an old timestamp. */
    private static long hash(File f) {
        if (!f.isFile()) return 0;
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return Arrays.hashCode(out.toByteArray());
        } catch (IOException e) {
            return 0;
        }
    }

    /**
     * Takes the settings from a file pushed into the media folder, the one folder adb can still
     * write on Fire OS 8. The push is applied once: what was applied is remembered, so the same
     * file is not applied again and a later change on the TV is not overwritten by it.
     */
    private boolean mergeShared() {
        if (sharedFile == null || !sharedFile.isFile()) return false;
        Map<String, String> incoming = parse(sharedFile);
        if (incoming.isEmpty()) return false;
        if (incoming.equals(parse(appliedFile))) return false;
        values.putAll(incoming);
        writeSettings(appliedFile, incoming);
        return true;
    }

    private void read(File from) {
        values.putAll(parse(from));
    }

    /**
     * home.conf went missing: a wiped data folder, a failed push, a factory-fresh install of the
     * same package. If the last copy that read back cleanly is still there, put it back instead
     * of starting from defaults — that is the difference between a TV that comes back the way it
     * was and one that has to be set up again from a computer.
     *
     * Only a missing file is repaired. An empty or short file is what the owner chose, and is
     * left alone.
     */
    private void heal() {
        if (!goodFile.isFile()) return;
        Map<String, String> saved = parse(goodFile);
        if (saved.isEmpty()) return;
        values.putAll(saved);
        Log.i("dumbtv", "home.conf was missing; restored the last good copy");
        save();
    }

    private static Map<String, String> parse(File f) {
        Map<String, String> out = new LinkedHashMap<>();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                line = line.trim();
                int eq = line.indexOf('=');
                if (line.startsWith("#") || eq <= 0) continue;
                out.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        } catch (IOException e) {
            Log.w("dumbtv", "could not read " + f, e);
        }
        return out;
    }

    private void save() {
        writeSettings(file, values);
        // Kept beside the real file, not instead of it: read only when home.conf disappears.
        writeSettings(goodFile, values);
        signature = signature();
    }

    private static void writeSettings(File target, Map<String, String> settings) {
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            Writer w = new OutputStreamWriter(out, StandardCharsets.UTF_8);
            w.write("# dumbtv home. Edit on the TV (Options) or here; unknown keys are kept.\n");
            for (Map.Entry<String, String> e : settings.entrySet()) {
                w.write(e.getKey() + "=" + e.getValue() + "\n");
            }
            w.flush();
            // A TV is switched off at the wall, not shut down. Without this the rename below can
            // reach the disk while the bytes it points at are still in the page cache, and the
            // settings come back as they were before the change. Sync, then swap the file in.
            out.getFD().sync();
        } catch (IOException e) {
            Log.w("dumbtv", "could not write " + tmp, e);
            return;
        }
        if (!tmp.renameTo(target)) Log.w("dumbtv", "could not replace " + target);
    }

    /** The last weather reading, or "" when there has never been one. */
    String weatherCache() {
        if (!weatherFile.isFile()) return "";
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(weatherFile), StandardCharsets.UTF_8))) {
            String line = r.readLine();
            return line == null ? "" : line.trim();
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * Remembers a reading so a TV that boots before its Wi-Fi does still shows yesterday's
     * weather instead of an empty line. Written only when the line changed, so it is a few
     * bytes on flash per hour at most, not per tick.
     */
    void setWeatherCache(String line) {
        if (line == null || line.isEmpty() || line.equals(weatherCache())) return;
        File tmp = new File(dir, WEATHER_CACHE + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(line.getBytes(StandardCharsets.UTF_8));
            out.write('\n');
            out.getFD().sync();
        } catch (IOException e) {
            Log.w("dumbtv", "could not write the weather cache", e);
            return;
        }
        if (!tmp.renameTo(weatherFile)) Log.w("dumbtv", "could not replace the weather cache");
    }

    String get(String key, String fallback) {
        String v = values.get(key);
        return v == null || v.isEmpty() ? fallback : v;
    }

    String get(Choice c) {
        String v = values.get(c.key);
        return v != null && Arrays.asList(c.values).contains(v) ? v : c.fallback;
    }

    void set(String key, String value) {
        // Pick up a file changed underneath (a push, an edit over adb) before writing, so the
        // saved map never carries values that are older than what is on disk.
        refresh();
        if (value == null || value.isEmpty()) values.remove(key);
        else values.put(key, value);
        version++;
        save();
    }

    List<String> list(String key) {
        List<String> out = new ArrayList<>();
        for (String s : get(key, "").split(",")) {
            if (!s.trim().isEmpty()) out.add(s.trim());
        }
        return out;
    }

    void setList(String key, List<String> items) {
        // String.join is Android 8+; TextUtils.join keeps Fire OS 6 (Android 7.1) working.
        set(key, TextUtils.join(",", items));
    }

    void removePrefix(String... prefixes) {
        for (Iterator<String> it = values.keySet().iterator(); it.hasNext(); ) {
            String k = it.next();
            for (String p : prefixes) {
                if (k.startsWith(p)) {
                    it.remove();
                    break;
                }
            }
        }
        version++;
        save();
    }

    int accent() {
        String v = values.get(ACCENT.key);
        if (v != null && v.startsWith("#")) {
            try {
                return Color.parseColor(v) | 0xFF000000;
            } catch (IllegalArgumentException ignored) {
                // falls through to the named palette
            }
        }
        return ACCENTS[Arrays.asList(ACCENT.values).indexOf(get(ACCENT))];
    }

    int background() {
        return BACKGROUNDS[Arrays.asList(BACKGROUND.values).indexOf(get(BACKGROUND))];
    }

    /** Counts returns to the home screen, for the "visit" rotation. */
    void visited() {
        visits++;
    }

    /** Steps the rotation forward by one, so the next wallpaper shows now. */
    void nextWallpaper() {
        set(OFFSET, String.valueOf(offset() + 1));
    }

    private int offset() {
        try {
            return Integer.parseInt(get(OFFSET, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 0 morning (6-13 h), 1 afternoon (13-20 h), 2 night. */
    static int period() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return h >= 6 && h < 13 ? 0 : h >= 13 && h < 20 ? 1 : 2;
    }

    private static final String[][] PERIOD_WORDS = {
        {"morning", "day"},
        {"afternoon", "evening"},
        {"night", "midnight"},
    };

    /**
     * Files whose name carries a word for {@code period}; empty when others are tagged but not
     * this one, null when no file is tagged at all (then the period just indexes the pool).
     */
    private static List<File> forPeriod(List<File> pool, int period) {
        List<File> fit = new ArrayList<>();
        boolean tagged = false;
        for (File f : pool) {
            // Whole words only, so "sunday.jpg" or "holiday.jpg" is not a morning picture.
            List<String> words = Arrays.asList(f.getName().toLowerCase(Locale.ROOT).split("[^a-z]+"));
            for (int p = 0; p < PERIOD_WORDS.length; p++) {
                for (String w : PERIOD_WORDS[p]) {
                    if (words.contains(w)) {
                        tagged = true;
                        if (p == period && !fit.contains(f)) fit.add(f);
                    }
                }
            }
        }
        return tagged ? fit : null;
    }

    List<File> wallpapers() {
        List<File> out = new ArrayList<>();
        addPictures(new File(dir, WALLPAPERS), out);
        if (shared != null) addPictures(new File(shared, WALLPAPERS), out);
        Collections.sort(out, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                int byName = a.getName().compareToIgnoreCase(b.getName());
                return byName != 0 ? byName : a.getPath().compareTo(b.getPath());
            }
        });
        return out;
    }

    private static void addPictures(File folder, List<File> out) {
        File[] files = folder.listFiles();
        if (files == null) return;
        for (File f : files) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (f.isFile() && (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png")
                    || n.endsWith(".webp"))) {
                out.add(f);
            }
        }
    }

    File wallpaper() {
        List<File> pool = wallpapers();
        if (!pool.isEmpty()) {
            long now = System.currentTimeMillis();
            long step;
            String mode = get(ROTATE);
            if ("daytime".equals(mode)) {
                int period = period();
                List<File> fit = forPeriod(pool, period);
                if (fit == null) {
                    // Keep Options › Next wallpaper working here too.
                    int n = pool.size();
                    return pool.get(((period + offset()) % n + n) % n);
                }
                if (!fit.isEmpty()) pool = fit;
                mode = "visit";
            }
            switch (mode) {
                case "visit": step = visits; break;
                case "hourly": step = now / 3_600_000L; break;
                case "daily": step = (now + TimeZone.getDefault().getOffset(now)) / 86_400_000L; break;
                default: step = 0;
            }
            int n = pool.size();
            return pool.get((int) (((step + offset()) % n + n) % n));
        }
        for (String name : new String[] {"wallpaper.jpg", "wallpaper.jpeg", "wallpaper.png", "wallpaper.webp"}) {
            File f = new File(dir, name);
            if (f.isFile()) return f;
            if (shared != null) {
                File s = new File(shared, name);
                if (s.isFile()) return s;
            }
        }
        return null;
    }
}
