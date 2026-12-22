package vroidmyth;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.g2d.PolygonSpriteBatch;
import com.esotericsoftware.spine.Skeleton;
import com.worldwalkergames.engine.EID;
import com.worldwalkergames.engine.EntitiesCollection;
import com.worldwalkergames.engine.Entity;
import com.worldwalkergames.legacy.context.LegacyViewDependencies;
import com.worldwalkergames.legacy.game.campaign.model.Hero;
import com.worldwalkergames.legacy.game.common.StoryQueue;
import com.worldwalkergames.legacy.game.model.Individual;
import com.worldwalkergames.legacy.render.puppet.PuppetInstance;
import com.worldwalkergames.legacy.render.puppet.PuppetRenderState;
import com.worldwalkergames.legacy.ui.LegacyUIRoot;
import vroidmyth.engine.VrmModel;

import java.io.File;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** The calls that Patcher adds to the game. None of them may ever throw into the game. */
public final class Mod {
    static final File FOLDER = folder();

    /** Next to the mod's jar, whatever folder the game was started from. */
    private static File folder() {
        try {
            File jar = new File(Mod.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (jar.isFile()) return new File(jar.getParentFile(), "VRoidAvatars");
        } catch (Exception e) {
            // fall through
        }
        return new File("VRoidAvatars").getAbsoluteFile();
    }
    static boolean ready;

    private static final class Binding {
        String key, entity;
        boolean hero, body;
        WeakReference<PuppetInstance> puppet;
        WeakReference<PuppetRenderState> state;
    }

    private static final Map<Skeleton, Binding> bindings = new WeakHashMap<>();
    /** Copies the game makes of a hero for comics, back to the hero. */
    private static final Map<String, String> copies = new LinkedHashMap<String, String>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> e) {
            return size() > 5000;
        }
    };
    private static final Map<String, Figure> figures = new HashMap<>();
    static Settings settings;
    static Library library;
    private static Menu menu;
    private static int errors;
    private static boolean broken;

    private Mod() {
    }

    private static boolean start() {
        if (settings == null) {
            settings = new Settings(new File(FOLDER, "settings.txt"));
            library = new Library(FOLDER);
        }
        return !broken;
    }

    private static void failed(String where, Throwable t) {
        if (errors++ < 20) Log.error(where, t);
        if (errors == 200) {
            broken = true;
            Log.line("Too many errors; avatars are off until the game restarts");
        }
    }

    private static String original(String id) {
        String o = copies.get(id);
        return o == null ? id : o;
    }

    /** After ClientEntityCloner.cloneEntity. */
    public static void cloned(Object clone, Object source) {
        try {
            String from = ((Entity) source).id.toString(), to = ((Entity) clone).id.toString();
            if (!from.equals(to)) copies.put(to, original(from));
        } catch (Throwable t) {
            failed("clone", t);
        }
    }

    /** After PuppetUtil.validateInstance: remembers whose skeleton this is. */
    public static void bind(Object instance, String key, Object renderState) {
        if (instance == null) return;
        try {
            PuppetInstance puppet = (PuppetInstance) instance;
            if (puppet.spine == null || puppet.spine.skeleton == null) return;
            Binding b = bindings.get(puppet.spine.skeleton);
            PuppetRenderState state = (PuppetRenderState) renderState;
            if (b == null) {
                b = new Binding();
                Entity e = state.getParentEntity();
                b.key = key;
                b.hero = e != null && state.getAnySibling(Hero.class) != null;
                b.entity = e == null || e.id == null ? "" : e.id.toString();
                b.puppet = new WeakReference<>(puppet);
                b.state = new WeakReference<>(state);
                bindings.put(puppet.spine.skeleton, b);
            }
            if (b.hero) {
                if (!copies.containsKey(b.entity)) sighted(state.getParentEntity());
                // Item previews are heroes with an invisible body: leave those as they are.
                Individual i = (Individual) state.getAnySibling(Individual.class);
                b.body = i != null && i.showBody;
            }
        } catch (Throwable t) {
            failed("bind", t);
        }
    }

    private static final class Cast {
        WeakReference<EntitiesCollection> all;
        long frame;
    }

    /** The groups of entities that heroes on screen belong to, latest first: the campaign, the current battle, a dialog. */
    private static final List<Cast> casts = new ArrayList<>();

    private static void sighted(Entity e) {
        if (e == null || e.parentCollection == null) return;
        long now = Gdx.graphics.getFrameId();
        for (int i = 0; i < casts.size(); i++) {
            Cast c = casts.get(i);
            if (c.all.get() != e.parentCollection) continue;
            c.frame = now;
            if (i > 0) {
                casts.remove(i);
                casts.add(0, c);
            }
            return;
        }
        Cast c = new Cast();
        c.all = new WeakReference<>(e.parentCollection);
        c.frame = now;
        casts.add(0, c);
        if (casts.size() > 8) casts.remove(8);
    }

    private static List<EntitiesCollection> onScreen() {
        List<EntitiesCollection> out = new ArrayList<>();
        for (Cast c : casts) {
            EntitiesCollection all = c.all.get();
            if (all != null && (out.isEmpty() || Gdx.graphics.getFrameId() - c.frame < 180)) out.add(all);
        }
        return out;
    }

    /** Before SkeletonMeshRenderer.draw; true when an avatar was drawn instead. */
    public static boolean draw(Object batch, Object skeleton) {
        if (broken) return false;
        Binding b = bindings.get(skeleton);
        if (b == null || !b.hero || !b.body) return false;
        try {
            if (!start() || !settings.enabled) return false;
            PuppetInstance puppet = b.puppet.get();
            PuppetRenderState state = b.state.get();
            String hero = original(b.entity), name = settings.avatar(hero);
            if (name == null || puppet == null || state == null) return false;
            VrmModel model = library.model(name);
            if (model == null) return false;
            String at = b.entity + "|" + b.key + "|" + System.identityHashCode(state); // survives the game rebuilding its puppet
            Figure f = figures.get(at);
            if (f == null || !f.shows(name, model)) {
                if (f != null) f.dispose();
                library.preload(name);
                figures.put(at, f = new Figure(name, model, library, "mission".equals(b.key)));
            }
            f.draw((PolygonSpriteBatch) batch, (Skeleton) skeleton, puppet, state, settings.size(hero), settings.head(hero));
            return true;
        } catch (Throwable t) {
            failed("draw", t);
            return false;
        }
    }

    /** At the end of every frame. */
    public static void frame(Object app) {
        if (broken) return;
        try {
            if (!start()) return;
            if (Gdx.input.isKeyJustPressed(settings.key("toggle", Input.Keys.HOME))) {
                settings.toggle();
                menu().say(settings.enabled ? "VRoid avatars on" : "VRoid avatars off");
            }
            if (Gdx.input.isKeyJustPressed(settings.key("menu", Input.Keys.INSERT))) menu().toggle();
            for (EntitiesCollection all : onScreen()) transformed(all);
            menu().draw(dependencies(app));
            long now = Gdx.graphics.getFrameId();
            for (Iterator<Figure> i = figures.values().iterator(); i.hasNext(); ) {
                Figure f = i.next();
                if (now - f.lastFrame > 300) {
                    f.dispose();
                    i.remove();
                }
            }
        } catch (Throwable t) {
            failed("frame", t);
        }
    }

    private static Menu menu() {
        if (menu == null) menu = new Menu();
        return menu;
    }

    private static Field uiField, dependenciesField;

    static LegacyViewDependencies dependencies(Object app) throws ReflectiveOperationException {
        if (uiField == null) {
            uiField = app.getClass().getDeclaredField("ui");
            uiField.setAccessible(true);
            dependenciesField = LegacyUIRoot.class.getDeclaredField("dependencies");
            dependenciesField.setAccessible(true);
        }
        Object ui = uiField.get(app);
        return ui == null ? null : (LegacyViewDependencies) dependenciesField.get(ui);
    }

    /** The game shows a temporary copy of a hero while a transformation story plays. */
    private static void transformed(EntitiesCollection all) {
        StoryQueue q = StoryQueue.any(all);
        if (q == null || q.realToCopyEID == null || q.realToCopyEID.isEmpty()) return;
        for (Map.Entry<EID, EID> e : q.realToCopyEID.entrySet())
            if (!e.getKey().equals(e.getValue())) copies.put(e.getValue().toString(), original(e.getKey().toString()));
    }

    static final class Person {
        String id, name;
    }

    static List<Person> heroes(LegacyViewDependencies d) {
        List<Person> out = new ArrayList<>();
        java.util.Set<String> listed = new java.util.HashSet<>();
        for (EntitiesCollection all : onScreen()) for (Hero h : Hero.all(all)) {
            Entity e = h.getParentEntity();
            if (e == null || e.id == null) continue;
            Person p = new Person();
            p.id = original(e.id.toString());
            if (!listed.add(p.id)) continue;
            try {
                p.name = d == null || d.gameStrings == null ? null : d.gameStrings.shortName(all, e);
            } catch (RuntimeException x) {
                p.name = null;
            }
            if (p.name == null || p.name.isEmpty()) p.name = "Hero " + p.id;
            out.add(p);
        }
        out.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        return out;
    }
}
