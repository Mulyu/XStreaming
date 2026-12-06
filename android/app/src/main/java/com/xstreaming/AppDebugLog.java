package com.xstreaming;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

// Logs app-level foreground/background transitions (App.tsx's AppState
// listener) to one shared file: most users have no adb access to pull a
// logcat capture, so this is the only way they can hand over a trace of
// what actually happened right before a bug.
public final class AppDebugLog {
    private static final String TAG = "AppDebugLog";
    private static final String LOG_FILE_NAME = "app_debug.log";
    private static final SimpleDateFormat TIMESTAMP_FORMAT =
            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US);

    private AppDebugLog() {}

    // This accumulates across however many background/foreground cycles it
    // takes to reproduce an intermittent bug, so it needs its own cap to
    // avoid growing forever over a long install lifetime. Trimmed from the
    // front (oldest lines) and applied to the file itself since this one is
    // never rewritten wholesale on its own.
    private static final long MAX_FILE_BYTES = 1_000_000;

    private static File logFile(Context context) {
        return new File(context.getFilesDir(), LOG_FILE_NAME);
    }

    // Flushed on every call (a new FileWriter/close per line): a capture is
    // only useful if the lines up to the moment of a freeze/crash actually
    // made it to disk.
    public static synchronized void log(Context context, String tag, String message) {
        File file = logFile(context);
        if (file.length() > MAX_FILE_BYTES) {
            // Chars, not bytes: assume up to 3 bytes per char so CJK text also ends up under the cap.
            String current = read(context);
            // A failed read comes back empty: don't overwrite the file with nothing.
            String trimmed = current.isEmpty() ? null : trimFront(current, (int) (MAX_FILE_BYTES / 3));
            if (trimmed != null) {
                try (FileWriter writer = new FileWriter(file, false)) {
                    writer.write(trimmed);
                } catch (IOException e) {
                    Log.e(TAG, "Failed to trim app debug log", e);
                }
            }
        }

        String line = "[" + TIMESTAMP_FORMAT.format(new Date()) + "] [" + tag + "] " + message;
        try (FileWriter writer = new FileWriter(file, true)) {
            writer.write(line);
            writer.write("\n");
        } catch (IOException e) {
            Log.e(TAG, "Failed to write app debug log", e);
        }
    }

    // Keeps the last keepChars of text, starting at a line boundary so the
    // file never begins in the middle of a line. Pure: unit-testable.
    static String trimFront(String text, int keepChars) {
        if (text.length() <= keepChars) {
            return text;
        }
        String tail = text.substring(text.length() - keepChars);
        if (text.charAt(text.length() - keepChars - 1) == '\n') {
            return tail;
        }
        int newline = tail.indexOf('\n');
        // One huge line: keep the unaligned tail rather than wiping the log.
        return (newline < 0 || newline + 1 >= tail.length()) ? tail : tail.substring(newline + 1);
    }

    public static synchronized String read(Context context) {
        File file = logFile(context);
        if (!file.exists()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(file))) {
            char[] buffer = new char[4096];
            int read;
            while ((read = reader.read(buffer)) != -1) {
                sb.append(buffer, 0, read);
            }
        } catch (IOException e) {
            Log.e(TAG, "Failed to read app debug log", e);
        }
        return sb.toString();
    }
}
