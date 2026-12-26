package io.github.dwvwvvwvwb.bandcmd;

import android.content.Context;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedList;
import java.util.Locale;

/** 简单内存 + 文件日志，供主界面显示。 */
public final class BridgeLog {
    private static final int MAX_LINES = 240;
    private static final LinkedList<String> LINES = new LinkedList<String>();
    private static final SimpleDateFormat FMT =
            new SimpleDateFormat("HH:mm:ss", Locale.US);

    private BridgeLog() {}

    public static synchronized void add(Context ctx, String msg) {
        String line = FMT.format(new Date()) + " " + msg;
        LINES.addLast(line);
        while (LINES.size() > MAX_LINES) LINES.removeFirst();
        if (ctx == null) return;
        try {
            File f = new File(ctx.getFilesDir(), "bridge.log");
            if (f.length() > 200000L) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
            FileWriter w = new FileWriter(f, true);
            try {
                w.write(line + "\n");
            } finally {
                w.close();
            }
        } catch (Exception ignored) {}
    }

    public static synchronized String dump() {
        StringBuilder sb = new StringBuilder();
        for (String l : LINES) sb.append(l).append('\n');
        return sb.toString();
    }

    public static synchronized void clear(Context ctx) {
        LINES.clear();
        try {
            File f = new File(ctx.getFilesDir(), "bridge.log");
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        } catch (Exception ignored) {}
    }
}
