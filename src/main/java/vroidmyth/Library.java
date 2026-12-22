package vroidmyth;

import vroidmyth.engine.Clip;
import vroidmyth.engine.MixamoFbx;
import vroidmyth.engine.VrmModel;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The player's avatars and animations. Files load on a background thread, the first time they are needed. */
final class Library {
    private final File avatars, animations;
    private final Map<String, Object> models = new ConcurrentHashMap<>();
    private final Map<File, Object> clips = new ConcurrentHashMap<>();
    private volatile Map<String, File> clipFiles = new ConcurrentHashMap<>();
    private static final Object LOADING = new Object();
    private final ExecutorService worker = thread("vroid-avatars"), pictures = thread("vroid-items");

    private static ExecutorService thread(String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
    }

    volatile List<String> names = new ArrayList<>();
    int clipCount;

    Library(File folder) {
        avatars = new File(folder, "avatars");
        animations = new File(folder, "animations");
        avatars.mkdirs();
        animations.mkdirs();
        scan();
    }

    private static String stem(String s) {
        return s.substring(0, s.lastIndexOf('.'));
    }

    void scan() {
        List<String> found = new ArrayList<>();
        File[] list = avatars.listFiles();
        if (list != null) for (File f : list) if (f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".vrm")) found.add(stem(f.getName()));
        found.sort(String.CASE_INSENSITIVE_ORDER);
        names = found;
        Map<String, File> files = new ConcurrentHashMap<>();
        clipCount = 0;
        clips(animations, "", files);
        File[] own = animations.listFiles();
        if (own != null) for (File d : own) if (d.isDirectory()) clips(d, d.getName().toLowerCase(Locale.ROOT) + "/", files);
        clipFiles = files;
        clips.clear();
        models.values().removeIf(v -> v instanceof String); // give files that failed another chance
        Log.line(found.size() + " avatars, " + clipCount + " animations");
    }

    private void clips(File dir, String prefix, Map<String, File> to) {
        File[] list = dir.listFiles();
        if (list == null) return;
        Arrays.sort(list);
        for (File f : list) {
            if (!f.isFile() || !f.getName().toLowerCase(Locale.ROOT).endsWith(".fbx")) continue;
            to.put(prefix + key(stem(f.getName())), f);
            // "Standing Idle.fbx" also counts as an idle, unless something is called just that.
            for (String word : stem(f.getName()).toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) to.putIfAbsent(prefix + "~" + word, f);
            clipCount++;
        }
    }

    /** "Melee Attack", "melee_attack" and "meleeAttack" are the same name. */
    static String key(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /** The model, or null while it loads or when it cannot be read. */
    VrmModel model(String name) {
        Object v = models.get(name);
        if (v instanceof VrmModel) return (VrmModel) v;
        if (v == null) {
            models.put(name, LOADING);
            worker.execute(() -> {
                try {
                    VrmModel m = VrmModel.load(new File(avatars, name + ".vrm"));
                    models.put(name, m);
                    Log.line("Loaded avatar " + name + ", " + m.height + " m");
                } catch (Throwable t) {
                    models.put(name, t instanceof OutOfMemoryError ? "Not enough memory" : t.getMessage() == null ? t.toString() : t.getMessage());
                    Log.error("Could not load avatar " + name, t);
                }
            });
        }
        return null;
    }

    /** For pictures of items, which should not have to wait for big files. */
    void later(Runnable r) {
        pictures.execute(r);
    }

    String problem(String name) {
        Object v = models.get(name);
        return v instanceof String ? (String) v : null;
    }

    boolean loading(String name) {
        return models.get(name) == LOADING;
    }

    /** The first of these animations the player supplied, preferring the avatar's own folder. */
    Clip clip(String avatar, String... wanted) {
        String own = avatar.toLowerCase(Locale.ROOT) + "/";
        for (int i = 0; i < wanted.length * 2; i++) {
            String w = i < wanted.length ? wanted[i] : "~" + wanted[i - wanted.length];
            File f = clipFiles.get(own + w);
            if (f == null) f = clipFiles.get(w);
            if (f == null) continue;
            Object v = clips.get(f);
            if (v instanceof Clip) return (Clip) v;
            if (v != null) continue;
            File file = f;
            clips.put(f, LOADING);
            worker.execute(() -> {
                try {
                    clips.put(file, MixamoFbx.load(file));
                } catch (Throwable t) {
                    clips.put(file, t.toString());
                    Log.error("Could not load animation " + file.getName(), t);
                }
            });
        }
        return null;
    }

    /** Loads everything the avatar could play, so that the first attack is not missed. */
    void preload(String avatar) {
        String own = avatar.toLowerCase(Locale.ROOT) + "/";
        for (String k : clipFiles.keySet()) if (!k.contains("~") && (!k.contains("/") || k.startsWith(own))) clip(avatar, k.substring(k.indexOf('/') + 1));
    }
}
