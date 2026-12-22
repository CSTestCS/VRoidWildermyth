package vroidmyth;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/** Which hero wears which avatar, kept in VRoidAvatars/settings.txt. */
final class Settings {
    private final File file;
    private final Properties p = new Properties();
    boolean enabled = true;

    Settings(File file) {
        this.file = file;
        if (file.isFile()) try (InputStreamReader in = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (Exception e) {
            Log.error("Could not read settings.txt", e);
        }
        enabled = !"off".equals(p.getProperty("avatars"));
    }

    /** Everyone the player has chosen something for. */
    List<Roster.Person> people() {
        List<Roster.Person> out = new ArrayList<>();
        for (String k : p.stringPropertyNames()) {
            if (!k.startsWith("person.") || !k.endsWith(".name")) continue;
            Roster.Person q = new Roster.Person();
            q.key = k.substring(0, k.length() - 5);
            q.name = p.getProperty(k);
            for (String t : p.getProperty(q.key + ".traits", "").split("\\|")) {
                int eq = t.indexOf('=');
                if (eq > 0) q.traits.put(t.substring(0, eq), t.substring(eq + 1));
            }
            for (String id : p.getProperty(q.key + ".ids", "").split(" ")) if (!id.isEmpty()) q.ids.add(id);
            out.add(q);
        }
        return out;
    }

    private void write(Roster.Person q) {
        if (q.key == null) {
            int n = 1;
            while (p.containsKey("person." + n + ".name")) n++;
            q.key = "person." + n;
        }
        p.setProperty(q.key + ".name", q.name);
        StringBuilder t = new StringBuilder();
        for (Map.Entry<String, String> e : q.traits.entrySet()) t.append(t.length() == 0 ? "" : "|").append(e.getKey()).append('=').append(e.getValue());
        p.setProperty(q.key + ".traits", t.toString());
        p.setProperty(q.key + ".ids", String.join(" ", q.ids));
    }

    void store(Roster.Person q) {
        write(q);
        save();
    }

    /** Moves what version 1 stored for this ID over to the person. */
    boolean adopt(String id, Roster.Person q) {
        String old = "hero." + id;
        if (id.isEmpty() || !p.containsKey(old + ".avatar")) return false;
        write(q);
        for (String what : new String[]{".avatar", ".size", ".head"}) {
            Object v = p.remove(old + what);
            if (v != null) p.setProperty(q.key + what, (String) v);
        }
        save();
        return true;
    }

    String avatar(Roster.Person q) {
        return q.key == null ? null : p.getProperty(q.key + ".avatar");
    }

    float size(Roster.Person q) {
        return number(q.key + ".size", 1);
    }

    float head(Roster.Person q) {
        return number(q.key + ".head", 1.15f); // heroes are drawn with larger heads than most avatars have
    }

    boolean items() {
        return !"off".equals(p.getProperty("items"));
    }

    void toggleItems() {
        p.setProperty("items", items() ? "off" : "on");
        save();
    }

    int key(String name, int def) {
        int k = com.badlogic.gdx.Input.Keys.valueOf(p.getProperty("key." + name, com.badlogic.gdx.Input.Keys.toString(def)));
        return k < 0 ? def : k;
    }

    private float number(String key, float def) {
        try {
            return Math.max(0.5f, Math.min(2.5f, Float.parseFloat(p.getProperty(key, "" + def))));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    void assign(Roster.Person q, String avatar) {
        write(q);
        if (avatar == null) p.remove(q.key + ".avatar"); else p.setProperty(q.key + ".avatar", avatar);
        save();
    }

    void resize(Roster.Person q, String what, float value) {
        write(q);
        p.setProperty(q.key + "." + what, String.valueOf(Math.round(value * 100) / 100f));
        save();
    }

    void toggle() {
        enabled = !enabled;
        save();
    }

    private void save() {
        p.setProperty("avatars", enabled ? "on" : "off");
        p.setProperty("key.menu", com.badlogic.gdx.Input.Keys.toString(key("menu", com.badlogic.gdx.Input.Keys.INSERT)));
        p.setProperty("key.toggle", com.badlogic.gdx.Input.Keys.toString(key("toggle", com.badlogic.gdx.Input.Keys.HOME)));
        try (OutputStreamWriter out = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
            p.store(out, "VRoid Avatars for Wildermyth");
        } catch (Exception e) {
            Log.error("Could not save settings.txt", e);
        }
    }
}
