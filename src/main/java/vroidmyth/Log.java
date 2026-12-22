package vroidmyth;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.util.HashSet;
import java.util.Set;

/** VRoidAvatars/log.txt. The game's own log is left alone, since the game can upload it to its developers. */
final class Log {
    private static PrintStream out;
    private static final Set<String> seen = new HashSet<>();

    static synchronized void open(File folder) {
        try {
            folder.mkdirs();
            out = new PrintStream(new FileOutputStream(new File(folder, "log.txt")), true, "UTF-8");
        } catch (Exception e) {
            out = null;
        }
    }

    static synchronized void line(String s) {
        if (out != null) out.println(s);
    }

    static synchronized void once(String s) {
        if (seen.size() < 500 && seen.add(s)) line(s);
    }

    static synchronized void error(String what, Throwable t) {
        line(what + ": " + t);
        if (out != null) t.printStackTrace(out);
    }
}
