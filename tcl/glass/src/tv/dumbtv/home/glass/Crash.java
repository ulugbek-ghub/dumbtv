package tv.dumbtv.home.glass;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Writes down why the home screen died, onto the TV, before the process goes away.
 *
 * The failure this exists for is the one nobody can describe: "it went black and I turned it off
 * and on". Logcat is gone by the time anyone looks, and the app that would explain itself is the
 * one that stopped. So the last uncaught exception is appended to a small text file in the app's
 * media folder, where `adb pull` and `tcl/check.sh` can both read it.
 *
 * Three entries are kept, newest first, each capped, so the file stays a few kilobytes however
 * often a crash repeats. It is written on the crashing thread inside the handler: the write has to
 * finish before the process is killed, so it is one small synchronous append and nothing else.
 */
final class Crash {
    static final String FILE = "crash.txt";
    /** How many crashes the file keeps. Enough to see a loop, small enough to read out loud. */
    private static final int KEEP = 3;
    /** Characters kept per entry; a stack trace longer than this is cut. */
    private static final int MAX_ENTRY = 6000;

    private Crash() {}

    /** Installs the handler. Called once, from the Application. */
    static void install(final Context app) {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable error) {
                try {
                    write(app, thread, error);
                } catch (Throwable ignored) {
                    // A crash handler that throws would hide the crash it was writing down.
                }
                if (previous != null) previous.uncaughtException(thread, error);
                else android.os.Process.killProcess(android.os.Process.myPid());
            }
        });
    }

    /**
     * The folder the file lives in. The app's media folder is the one adb can read on every
     * Android version this build supports; the private folder is only a fallback.
     */
    private static File folder(Context c) {
        File[] media = c.getExternalMediaDirs();
        if (media != null && media.length > 0 && media[0] != null) return media[0];
        return c.getFilesDir();
    }

    static File file(Context c) {
        return new File(folder(c), FILE);
    }

    private static void write(Context c, Thread thread, Throwable error) {
        File file = file(c);
        File parent = file.getParentFile();
        if (parent != null) parent.mkdirs();

        StringBuilder entry = new StringBuilder();
        String when = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
        entry.append("=== ").append(when).append("  ").append(version(c))
                .append("  thread=").append(thread.getName()).append('\n');
        entry.append(error.toString()).append('\n');
        for (StackTraceElement line : error.getStackTrace()) {
            entry.append("    at ").append(line).append('\n');
        }
        Throwable cause = error.getCause();
        if (cause != null) entry.append("caused by ").append(cause).append('\n');
        if (entry.length() > MAX_ENTRY) entry.setLength(MAX_ENTRY);

        String out = merge(entry.toString(), read(file));

        File tmp = new File(parent, FILE + ".tmp");
        try (FileOutputStream os = new FileOutputStream(tmp)) {
            os.write(out.getBytes(StandardCharsets.UTF_8));
            os.getFD().sync();
        } catch (IOException e) {
            Log.w("dumbtv", "could not write the crash note", e);
            return;
        }
        if (!tmp.renameTo(file)) Log.w("dumbtv", "could not replace the crash note");
    }

    /**
     * The entry just written, then the newest of what was already there, in all at most
     * {@link #KEEP} entries.
     *
     * The first version counted the new entry as 1 and then let three old ones through — one
     * more than the file is meant to hold, which the TV showed as four entries. The count
     * belongs to what is kept, not to what is read, so it starts at 1 and the old ones fill
     * the remaining {@code KEEP - 1}.
     */
    static String merge(String entry, String old) {
        StringBuilder out = new StringBuilder(entry);
        int kept = 1;
        for (String part : old.split("(?m)^=== ")) {
            if (part.trim().isEmpty()) continue;
            if (kept++ >= KEEP) break;
            out.append("=== ").append(part);
            if (!part.endsWith("\n")) out.append('\n');
        }
        return out.toString();
    }

    static String read(File file) {
        if (!file.isFile()) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) sb.append(line).append('\n');
        } catch (IOException e) {
            return "";
        }
        return sb.toString();
    }

    private static String version(Context c) {
        try {
            return "v" + c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "v?";
        }
    }
}
