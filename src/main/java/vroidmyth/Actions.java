package vroidmyth;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Turns the game's action and expression names into animation file names and VRM expressions. */
final class Actions {
    private Actions() {
    }

    /** Animation names to look for, best first; empty when the action does not concern the whole body. */
    static String[] forScript(String id) {
        if (id == null) return new String[0];
        String s = Library.key(id.substring(id.lastIndexOf('.') + 1));
        String[] c = category(s);
        if (c.length == 0) return c;
        String[] out = new String[c.length + 1];
        out[0] = s;
        System.arraycopy(c, 0, out, 1, c.length);
        return out;
    }

    private static final String[] NONE = {};

    private static String[] category(String s) {
        // Glows, cursors and visibility are not body movements.
        if (s.endsWith("fx") || s.endsWith("burst") || s.contains("hover") || s.contains("suggestion") || s.contains("visible")
                || s.contains("hide") || s.contains("select") || s.endsWith("setup") || s.equals("activeidle") || s.equals("outoftimeidle")) return NONE;
        if (s.contains("dead") || s.contains("death")) return new String[]{"death", "dead", "die", "dying"};
        if (s.contains("melee")) return new String[]{"melee", "attack", "slash", "swing", "punch"};
        if (s.contains("ranged") || s.contains("shoot")) return new String[]{"ranged", "shoot", "shooting", "bow", "attack"};
        if (s.contains("magic") || s.contains("cast") || s.contains("spell")) return new String[]{"magic", "cast", "casting", "spell", "attack"};
        if (s.contains("slashed") || s.contains("projectilehit") || s.contains("injury") || s.contains("stress") || s.contains("attacked"))
            return new String[]{"hit", "hurt", "impact"};
        if (s.contains("block") || s.contains("cover")) return new String[]{"block", "blocking"};
        if (s.contains("dodge")) return new String[]{"dodge", "dodging"};
        if (s.contains("interact")) return new String[]{"interact", "interaction"};
        if (s.contains("step")) return new String[]{"walk", "walking", "run", "running"};
        if (s.contains("attack")) return new String[]{"attack"};
        return NONE;
    }

    static boolean loops(String[] names) {
        return names.length > 1 && names[1].equals("walk");
    }

    static boolean holds(String[] names) {
        return names.length > 1 && names[1].equals("death");
    }

    static int priority(String[] names) {
        return holds(names) ? 3 : loops(names) ? 1 : 2;
    }

    private static final Map<String, Object[]> FACES = new HashMap<>();

    static {
        FACES.put("happy", new Object[]{"relaxed", 1f});
        FACES.put("joy", new Object[]{"happy", 1f});
        FACES.put("joke", new Object[]{"happy", 0.8f});
        FACES.put("interested", new Object[]{"relaxed", 0.4f});
        FACES.put("scheming", new Object[]{"relaxed", 0.6f, "angry", 0.4f});
        FACES.put("grim", new Object[]{"angry", 0.45f});
        FACES.put("skeptical", new Object[]{"angry", 0.3f});
        FACES.put("dubious", new Object[]{"sad", 0.3f, "angry", 0.2f});
        FACES.put("angry", new Object[]{"angry", 0.85f});
        FACES.put("rage", new Object[]{"angry", 1f, "aa", 0.6f});
        FACES.put("sad", new Object[]{"sad", 1f});
        FACES.put("talk", new Object[]{"aa", 0.5f});
        FACES.put("open", new Object[]{"aa", 0.5f});
        FACES.put("surprised", new Object[]{"surprised", 1f});
        FACES.put("scared", new Object[]{"sad", 0.6f, "surprised", 0.5f});
        FACES.put("hit", new Object[]{"sad", 0.6f, "blink", 0.8f});
        FACES.put("dead", new Object[]{"blink", 1f});
    }

    /** "frame-happy" to "happy"; null for forms that are not expressions. */
    static String mood(String form) {
        return form != null && form.startsWith("frame-") ? form.substring(6).toLowerCase(Locale.ROOT) : null;
    }

    static Object[] face(String mood) {
        Object[] f = mood == null ? null : FACES.get(mood);
        return f == null ? new Object[0] : f;
    }
}
