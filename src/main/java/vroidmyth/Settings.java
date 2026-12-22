package vroidmyth;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/** Which hero wears which avatar, kept in VRoidAvatars/settings.txt. */
final class Settings {
    private final File file;
    private final Properties p = new Properties();
    boolean enabled = true;
    /** Goes up with every change, so cached lookups know to refresh. */
    int version = 1;

    Settings(File file) {
        this.file = file;
        if (file.isFile()) try (InputStreamReader in = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (Exception e) {
            Log.error("Could not read settings.txt", e);
        }
        enabled = !"off".equals(p.getProperty("avatars"));
    }

    String avatar(String hero) {
        return p.getProperty("hero." + hero + ".avatar");
    }

    float size(String hero) {
        return number("hero." + hero + ".size", 1);
    }

    float head(String hero) {
        return number("hero." + hero + ".head", 1.15f); // heroes are drawn with larger heads than most avatars have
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

    void assign(String hero, String avatar) {
        if (avatar == null) p.remove("hero." + hero + ".avatar"); else p.setProperty("hero." + hero + ".avatar", avatar);
        save();
    }

    void resize(String hero, String what, float value) {
        p.setProperty("hero." + hero + "." + what, String.valueOf(Math.round(value * 100) / 100f));
        save();
    }

    void toggle() {
        enabled = !enabled;
        save();
    }

    private void save() {
        version++;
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
