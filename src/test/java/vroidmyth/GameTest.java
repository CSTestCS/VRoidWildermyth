package vroidmyth;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.PolygonSpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.Array;
import com.esotericsoftware.spine.*;
import com.esotericsoftware.spine.attachments.RegionAttachment;
import com.worldwalkergames.engine.*;
import com.worldwalkergames.legacy.context.LegacyShaders;
import com.worldwalkergames.legacy.context.LegacyViewDependencies;
import com.worldwalkergames.legacy.context.ClientDataContext;
import com.worldwalkergames.legacy.game.campaign.model.CampaignTime;
import com.worldwalkergames.legacy.game.campaign.model.Hero;
import com.worldwalkergames.legacy.game.mission.data.FigureAnimationState;
import com.worldwalkergames.legacy.game.mission.data.Script;
import com.worldwalkergames.legacy.game.model.*;
import com.worldwalkergames.legacy.game.model.item.Item;
import com.worldwalkergames.legacy.game.model.status.*;
import com.worldwalkergames.legacy.server.context.ServerDataContext;
import com.worldwalkergames.legacy.render.componentrenderers.EnvironmentRenderContext;
import com.worldwalkergames.legacy.render.componentrenderers.PuppetRenderer;
import com.worldwalkergames.legacy.render.puppet.*;
import com.worldwalkergames.legacy.render.spine.SpineRenderState;
import com.worldwalkergames.legacy.render.ui.PortraitRenderer;

import java.io.File;
import java.lang.reflect.Field;

/**
 * Runs the game's real skeleton, battlefield and portrait renderers with the hooks installed, on a made-up hero.
 * Run in a folder with VRoidAvatars/avatars/hero.vrm and VRoidAvatars/animations/{walk,attack}.fbx.
 */
public final class GameTest {
    static int failures;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok    " : "FAIL  ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception {
        Log.open(Mod.FOLDER);
        Patcher.apply(GameTest.class.getClassLoader());
        for (String[] t : Patcher.TARGETS) {
            String v;
            try {
                Class.forName(t[0].replace('/', '.'), false, GameTest.class.getClassLoader()).getDeclaredMethods();
                sun.misc.Unsafe.class.getName();
                v = "verified";
            } catch (LinkageError e) {
                v = "needs the full game to verify: " + e;
            }
            System.out.println("      " + t[0] + ": " + v);
        }
        Lwjgl3ApplicationConfiguration c = new Lwjgl3ApplicationConfiguration();
        c.setWindowedMode(1280, 720);
        c.disableAudio(true);
        c.setOpenGLEmulation(Lwjgl3ApplicationConfiguration.GLEmulation.GL30, 3, 2);
        new Lwjgl3Application(new App(), c);
    }

    static <T> T blank(Class<T> c) throws Exception {
        Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        return c.cast(((sun.misc.Unsafe) f.get(null)).allocateInstance(c));
    }

    static void set(Object o, Class<?> c, String name, Object v) throws Exception {
        Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) f.get(null);
        u.putObject(o, u.objectFieldOffset(c.getDeclaredField(name)), v);
    }

    static final class Shown {
        Entity entity = new Entity();
        Individual individual = new Individual();
        PuppetRenderState state = new PuppetRenderState();
        FigureAnimationState scripts;
        PuppetInstance puppet;
        String key;
    }

    static final class App extends ApplicationAdapter {
        PolygonSpriteBatch poly;
        EntitiesCollection cast;
        ShaderProgram shader;
        Texture body, head;
        PuppetRenderer battlefield;
        LegacyViewDependencies deps;
        Camera screen, field;
        int step;
        long began = System.currentTimeMillis();
        Shown a, b, clone, npc, walker, fallen;

        SkeletonData skeleton(float footRotation) {
            SkeletonData d = new SkeletonData();
            BoneData root = new BoneData(0, "root", null), foot = new BoneData(1, "bone", root), neck = new BoneData(2, "bone2", foot), top = new BoneData(3, "bone3", neck);
            foot.setRotation(footRotation);
            boolean up = footRotation == 90;
            neck.setPosition(up ? 300 : 0, up ? 0 : 300);
            neck.setRotation(-footRotation);
            top.setPosition(0, 40);
            d.getBones().addAll(root, foot, neck, top);
            RegionAttachment ba = region("body", body, 0, up ? -40 : 256 - 340), ha = region("head", head, 0, 60);
            SlotData bs = new SlotData(0, "body", neck), hs = new SlotData(1, "head", top);
            bs.setAttachmentName("body");
            hs.setAttachmentName("head");
            bs.setBlendMode(BlendMode.normal);
            hs.setBlendMode(BlendMode.normal);
            d.getSlots().addAll(bs, hs);
            Skin skin = new Skin("default");
            skin.addAttachment(0, "body", ba);
            skin.addAttachment(1, "head", ha);
            d.setDefaultSkin(skin);
            d.getAnimations().addAll(turn("idle", 0), turn("frame-happy", 0), turn("frame-rage", 0), turn("dead", 85));
            return d;
        }

        static Animation turn(String name, float angle) {
            Animation.RotateTimeline t = new Animation.RotateTimeline(1);
            t.setBoneIndex(1);
            t.setFrame(0, 0, angle);
            return new Animation(name, Array.with(t), 1);
        }

        static RegionAttachment region(String name, Texture t, float x, float y) {
            RegionAttachment r = new RegionAttachment(name);
            r.setRegion(new TextureRegion(t));
            r.setX(x);
            r.setY(y);
            r.setWidth(t.getWidth());
            r.setHeight(t.getHeight());
            r.updateOffset();
            return r;
        }

        Shown person(String id, String key, boolean hero, String form, float footRotation) {
            Shown s = new Shown();
            s.key = key;
            s.entity.id = new EID(id);
            s.entity.add(s.individual);
            s.entity.add(s.state);
            if (hero) s.entity.add(new Hero());
            s.state.version = 0;
            s.individual.facePosition.set(0.5f, 0.78f);
            SkeletonData d = skeleton(footRotation);
            Skeleton k = new Skeleton(d);
            AnimationState an = new AnimationState(new AnimationStateData(d));
            an.setAnimation(0, form, true);
            s.puppet = new PuppetInstance(new Vector2(1, 1), new SpineRenderState(k, an));
            s.puppet.spine.update(0);
            s.state.put(key, s.puppet);
            return s;
        }

        /** Name and traits, as the game would have given them. */
        static void born(Entity e, String name, String sex, String origin, String dote, Stats first, Stats second) {
            Status s = new Status();
            s.name = name;
            s.has.add(sex);
            s.stats.put(first, 60f);
            s.stats.put(second, 50f);
            e.add(s);
            History h = new History();
            for (String id : new String[]{origin, dote, "event_" + name}) {
                History.Entry x = new History.Entry();
                x.id = id;
                h.entries.add(x);
            }
            e.add(h);
        }

        static Item give(Entity e, Attachments.SlotTypes slot, String id, Item.ItemCategory c, Item.ItemSubCategory sub) {
            Attachments at = Attachments.any(e);
            if (at == null) e.add(at = new Attachments());
            Entity x = new Entity();
            x.id = new EID("item-" + id);
            Item i = new Item();
            i.itemId = id;
            i.category = c;
            i.subCategory = sub;
            x.add(i);
            at.slots.put(slot, i);
            return i;
        }

        /** Made-up item art: a line of rectangles x, y (from the top), width, height, colour. */
        static void art(String name, int w, int h, int... boxes) {
            Pixmap p = new Pixmap(w, h, Pixmap.Format.RGBA8888);
            for (int i = 0; i < boxes.length; i += 5) {
                p.setColor(boxes[i + 4]);
                p.fillRectangle(boxes[i], boxes[i + 1], boxes[i + 2], boxes[i + 3]);
            }
            FileHandle f = Gdx.files.local("figures/images/human/items/item_" + name + ".png");
            f.parent().mkdirs();
            PixmapIO.writePNG(f, p);
            SkinLayer l = new SkinLayer();
            l.name = "item_" + name;
            ServerDataContext.ItemDTO d = new ServerDataContext.ItemDTO();
            d.layers = new SkinLayer[]{l};
            ServerDataContext.ITEMS.itemsById.put(name, d);
        }

        /** What the character sheet does: a copy with a new random ID, in a group of its own, without telling anyone. */
        Shown sheet(Entity of, String id) {
            Shown s = person(id, "comic", true, "idle", 0);
            for (Component c : new Component[]{Status.any(of), History.any(of), Attachments.any(of)}) if (c != null) {
                Entity was = c.parent;
                s.entity.add(c);
                c.parent = was;
            }
            s.entity.parentCollection = new EntitiesCollection();
            s.entity.parentCollection.list.add(s.entity);
            return s;
        }

        static Roster.Person who(Shown s) throws Exception {
            java.lang.reflect.Method m = Mod.class.getDeclaredMethod("person", Entity.class);
            m.setAccessible(true);
            return (Roster.Person) m.invoke(null, s.entity);
        }

        void script(Shown s, String id) throws Exception {
            if (s.scripts == null) {
                s.scripts = blank(FigureAnimationState.class);
                set(s.scripts, FigureAnimationState.class, "scripts", new com.badlogic.gdx.utils.DelayedRemovalArray<Script>());
                s.entity.add(s.scripts);
            }
            Script x = new Script();
            x.id = id;
            ((Array<Script>) s.scripts.getScripts()).clear();
            ((Array<Script>) s.scripts.getScripts()).add(x);
        }

        @Override
        public void create() {
            try {
                setup();
            } catch (Throwable t) {
                t.printStackTrace(System.out);
                Runtime.getRuntime().halt(2);
            }
        }

        void setup() throws Exception {
            ShaderProgram.prependVertexCode = "#version 150\n#define attribute in\n#define varying out\n";
            ShaderProgram.prependFragmentCode = "#version 150\n#define varying in\n#define texture2D texture\n#define gl_FragColor o_color\nout vec4 o_color;\n";
            shader = new ShaderProgram("attribute vec4 a_position; attribute vec4 a_color; attribute vec2 a_texCoord0; uniform mat4 u_projTrans; uniform mat4 u_world; varying vec4 c; varying vec2 t;\n"
                    + "void main() { c = a_color; t = a_texCoord0; gl_Position = u_projTrans * u_world * a_position; }",
                    "varying vec4 c; varying vec2 t; uniform sampler2D u_texture; uniform mat4 u_colorFilter; uniform float u_gain;\n"
                            + "void main() { vec4 s = c * texture2D(u_texture, t); if (s.a < 0.01) discard; gl_FragColor = vec4((u_colorFilter * vec4(s.rgb, 1.0)).rgb, s.a); }");
            if (!shader.isCompiled()) throw new Exception(shader.getLog());
            ShaderProgram.pedantic = false;
            poly = new PolygonSpriteBatch(2000, shader);
            Pixmap p = new Pixmap(512, 512, Pixmap.Format.RGBA8888);
            p.setColor(0.3f, 0.5f, 0.9f, 1);
            p.fillRectangle(196, 172, 120, 340);
            body = new Texture(p);
            p = new Pixmap(192, 257, Pixmap.Format.RGBA8888);
            p.setColor(0.9f, 0.7f, 0.5f, 1);
            p.fillRectangle(46, 58, 100, 130);
            p.setColor(0, 0, 0, 1);
            p.fillRectangle(116, 110, 20, 14); // one eye, on the right: the way an unflipped hero looks
            head = new Texture(p);

            EnvironmentRenderContext env = blank(EnvironmentRenderContext.class);
            set(env, EnvironmentRenderContext.class, "polyBatch", poly);
            battlefield = blank(Battlefield.class);
            set(battlefield, PuppetRenderer.class, "renderContext", env);
            set(battlefield, PuppetRenderer.class, "colorFilter", new com.badlogic.gdx.math.Matrix4());
            set(battlefield, PuppetRenderer.class, "workingMatrix", new com.badlogic.gdx.math.Matrix4());
            set(battlefield, PuppetRenderer.class, "renderer", new SkeletonMeshRenderer());
            deps = blank(LegacyViewDependencies.class);
            deps.polyBatch = poly;
            deps.dataContext = blank(ClientDataContext.class);
            LegacyShaders ls = blank(LegacyShaders.class);
            set(ls, LegacyShaders.class, "fancyBatch", shader);
            deps.shaders = ls;
            cast = new EntitiesCollection(); // the root dependencies never hold it in the real game
            screen = new OrthographicCamera();
            ((OrthographicCamera) screen).setToOrtho(false, 1280, 720);
            PerspectiveCamera pc = new PerspectiveCamera(35, 1280, 720);
            pc.position.set(2.8f, 7.2f, -2.6f);
            pc.up.set(0, 0, -1);
            pc.near = 0.1f;
            pc.lookAt(2.8f, 0.5f, -1.1f);
            pc.update();
            field = pc;

            a = person("hero-a", "mission", true, "idle", 0);
            b = person("hero-a", "mission", true, "idle", 90);
            b.entity.id = new EID("hero-b");
            b.puppet.flipFigure = true;
            walker = person("hero-c", "mission", true, "idle", 0);
            script(walker, "figures.runStep");
            fallen = person("hero-d", "mission", true, "dead", 0);
            npc = person("npc", "mission", false, "idle", 0);
            clone = person("copy-of-a", "comic", true, "frame-happy", 0);
            Shown[] all = {a, b, walker, fallen, npc};
            for (int i = 0; i < all.length; i++) {
                all[i].puppet.position.set(i * 1.4f, 0, 0);
                all[i].puppet.tilt = 1;
                cast.list.add(all[i].entity);
                all[i].entity.parentCollection = cast;
            }
            Entity time = new Entity();
            time.add(new CampaignTime());
            cast.list.add(time);
            // Two of them share a first name, two a full name.
            born(a.entity, "Mira Ashwood", "female", "origin_forest", "dote_cats", Stats.POET, Stats.LONER);
            born(b.entity, "Mira Stone", "female", "origin_town", "dote_maps", Stats.LEADER, Stats.HOTHEAD);
            born(walker.entity, "Tobin Reed", "male", "origin_farm", "dote_songs", Stats.GOOFBALL, Stats.SNARK);
            born(fallen.entity, "Tobin Reed", "male", "origin_sea", "dote_knots", Stats.HEALER, Stats.COWARD);
            born(clone.entity, "Mira Ashwood", "female", "origin_forest", "dote_cats", Stats.POET, Stats.LONER);
            art("sword", 200, 600, 92, 30, 16, 470, 0xd8e0f0ff, 50, 480, 100, 16, 0xe0b040ff, 92, 496, 16, 80, 0x804020ff);
            art("shield", 300, 300, 40, 30, 220, 240, 0xb03030ff, 130, 60, 40, 180, 0xf0d060ff);
            art("staff", 160, 900, 72, 20, 16, 860, 0x905828ff, 50, 20, 60, 60, 0x40e0c0ff);
            art("axe", 260, 500, 100, 30, 16, 450, 0x805030ff, 116, 40, 100, 120, 0xd0d8e0ff);
            art("bow", 300, 700, 200, 250, 24, 200, 0x906030ff, 140, 100, 60, 150, 0x906030ff, 140, 450, 60, 150, 0x906030ff, 136, 100, 4, 500, 0xffffffff);
            give(a.entity, Attachments.SlotTypes.MAIN_HAND, "sword", Item.ItemCategory.sword, null);
            give(a.entity, Attachments.SlotTypes.OFF_HAND, "shield", Item.ItemCategory.offHand, null);
            give(b.entity, Attachments.SlotTypes.MAIN_HAND, "staff", Item.ItemCategory.staff, null);
            give(walker.entity, Attachments.SlotTypes.MAIN_HAND, "axe", Item.ItemCategory.axe, null);
            give(clone.entity, Attachments.SlotTypes.MAIN_HAND, "bow", Item.ItemCategory.bow, null);
            Mod.cloned(clone.entity, a.entity);
            // Settings from the first version, by the game's ID.
            Gdx.files.absolute(new File(Mod.FOLDER, "settings.txt").getPath()).writeString("hero.hero-a.avatar=hero\nhero.hero-a.size=1.1\n", false);
            Mod.frame(host(deps));
            for (Shown s : new Shown[]{a, b, walker, fallen}) if (s != a) Mod.settings.assign(who(s), "hero");
            check("choices from version 1 are kept", "hero".equals(Mod.settings.avatar(who(a))) && Mod.settings.size(who(a)) == 1.1f);
            identity();
        }

        vroidmyth.engine.Avatar dressed(Shown s) throws Exception {
            vroidmyth.engine.Avatar v = new vroidmyth.engine.Avatar(Mod.library.model("hero"));
            for (int i = 0; i < 100; i++) {
                Gear.dress(v, s.state);
                Thread.sleep(i < 5 ? 60 : 1);
            }
            return v;
        }

        void items() throws Exception {
            Attachments at = Attachments.any(a.entity);
            Item sword = at.itemBySlot(Attachments.SlotTypes.MAIN_HAND);
            vroidmyth.engine.Avatar v = dressed(a);
            check("weapon in the right hand, shield in the left", v.right != null && v.left != null && v.left.hold == vroidmyth.engine.Prop.Hold.SHIELD);
            v = dressed(clone);
            check("bow in the left hand", v.right == null && v.left != null);
            at.inactive.add(sword.id());
            v = dressed(a);
            check("sheathed weapon is not in the hand", v.right == null && v.left != null);
            at.inactive.clear();
            Item off = at.slots.put(Attachments.SlotTypes.OFF_HAND, sword);
            v = dressed(a);
            check("two-handed weapon appears once", v.right != null && v.left == null);
            at.slots.put(Attachments.SlotTypes.OFF_HAND, off);
            Mod.settings.toggleItems();
            v = dressed(a);
            check("items can be switched off", v.right == null && v.left == null);
            Mod.settings.toggleItems();
            Individual.Layer l = new Individual.Layer(); // as the game describes it: handle 60 pixels up, tinted red
            l.name = "item_sword";
            l.origin = new Vector2(100, 60);
            l.multiplyColor = new com.worldwalkergames.render.FColor(1, 0, 0, 1);
            a.individual.layers.add(l);
            v = dressed(a);
            check("the game's own handle position is used", v.right != null && Math.abs(v.right.gripY - 0.065f) < 0.01f);
            a.individual.layers.clear();
            Item odd = give(a.entity, Attachments.SlotTypes.MAIN_HAND, "missing", Item.ItemCategory.mace, null);
            v = dressed(a);
            check("item without a picture leaves the hand empty", v.right == null && v.left != null);
            at.slots.put(Attachments.SlotTypes.MAIN_HAND, sword);
        }

        void identity() throws Exception {
            Shown one = sheet(a.entity, "random-1"), two = sheet(a.entity, "random-2");
            check("character sheet's copy is the hero", who(one) == who(a) && who(two) == who(a));
            check("same first name, different hero", who(a) != who(b));
            check("same full name, different hero", who(walker) != who(fallen));
            check("copies of namesakes go to the right one", who(sheet(walker.entity, "random-3")) == who(walker) && who(sheet(fallen.entity, "random-4")) == who(fallen));
            // After a restart, in another campaign with other IDs.
            Settings later = new Settings(new File(Mod.FOLDER, "settings.txt"));
            Roster fresh = new Roster(later);
            Shown again = sheet(a.entity, "other-campaign-7");
            check("recognised after a restart under a new ID", "hero".equals(later.avatar(fresh.of(again.entity, "other-campaign-7", deps, 0))));
            // Renamed by the player: first only in the sheet's copy, then for real.
            Status.any(a.entity).name = "Mira Nightfall";
            check("copy being renamed is still the hero", fresh.of(sheet(a.entity, "random-5").entity, "random-5", deps, 0).name.equals("Mira Ashwood"));
            Roster.Person renamed = fresh.of(a.entity, "hero-a", deps, 0);
            check("rename is followed", "hero".equals(later.avatar(renamed)) && renamed.name.equals("Mira Nightfall"));
            Status.any(a.entity).name = "Mira Ashwood";
            fresh.of(a.entity, "hero-a", deps, 100);
            Status.any(b.entity).stats.put(Stats.ROMANTIC, 90f);
            Status.any(b.entity).stats.put(Stats.POET, 80f);
            check("one changed trait does not lose the hero", "hero".equals(later.avatar(new Roster(later).of(sheet(b.entity, "random-6").entity, "random-6", deps, 0))));
        }

        /** Something with the same fields as the game's main object. */
        static Object host(LegacyViewDependencies d) throws Exception {
            Host h = new Host();
            com.worldwalkergames.legacy.ui.LegacyUIRoot r = blank(com.worldwalkergames.legacy.ui.MainScreen.class);
            set(r, com.worldwalkergames.legacy.ui.LegacyUIRoot.class, "dependencies", d);
            h.ui = r;
            return h;
        }

        static final class Host {
            Object ui;
        }

        void scene(PortraitRenderer... extra) throws Exception {
            Gdx.gl.glClearColor(0.42f, 0.5f, 0.42f, 1);
            Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT | GL20.GL_DEPTH_BUFFER_BIT);
            for (Shown s : new Shown[]{a, b, walker, fallen, npc}) {
                PuppetUtil.validateInstance(null, s.key, s.state);
                s.puppet.spine.update(16);
                s.puppet.updateWorldTransform();
                ((Battlefield) battlefield).show(shader, s, field);
                s.puppet.spine.update(0);
            }
            comic(clone, "frame-happy", false, new Rectangle(40, 400, 300, 300));
            comic(clone, "frame-rage", true, new Rectangle(360, 400, 300, 300));
        }

        PortraitRenderer[] pr = new PortraitRenderer[2];

        void comic(Shown s, String form, boolean flip, Rectangle r) {
            int i = flip ? 1 : 0;
            if (pr[i] == null) {
                Shown own = flip ? person("hero-c", "comic", true, form, 0) : s;
                pr[i] = new PortraitRenderer(deps, Gdx.gl, own.state, "comic", screen);
                pr[i].form = form;
                pr[i].flip = flip;
            }
            pr[i].renderPortrait(new Vector2(0, 0.8f), 0.32f, r);
        }

        static Pixmap shot(String name) {
            Pixmap p = Pixmap.createFromFrameBuffer(0, 0, 1280, 720);
            PixmapIO.writePNG(new FileHandle(new File(name)), p, 6, true);
            return p;
        }

        static int differing(Pixmap a, Pixmap b, int x0, int y0, int x1, int y1) {
            int n = 0;
            for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) if (a.getPixel(x, y) != b.getPixel(x, y)) n++;
            return n;
        }

        Pixmap before, shown;
        int frames;
        Object host;
        float cost;

        @Override
        public void render() {
            try {
                if (host == null) host = host(deps);
                Mod.settings.enabled = step != 0 && step != 3;
                long t = System.nanoTime();
                scene();
                Gdx.gl.glFinish();
                cost += (System.nanoTime() - t) / 1e6f;
                frames++;
                int error = Gdx.gl.glGetError();
                if (error != 0) check("no OpenGL error, got " + error, false);
                if (step == 0 && frames == 5) {
                    before = shot("1-off.png");
                    next();
                } else if (step == 1 && (Mod.library.model("hero") == null || Mod.library.clip("hero", "walk", "walking") == null || Mod.library.clip("hero", "attack") == null)) {
                    frames = 0;
                    if (System.currentTimeMillis() - began > 40000) throw new Exception("avatar did not load");
                } else if (step == 1 && frames == 40) {
                    script(a, "figures.meleeAttack");
                } else if (step == 1 && frames == 75) {
                    shown = shot("2-on.png");
                    check("avatars drawn", differing(before, shown, 0, 0, 1280, 720) > 20000);
                    check("others left alone", differing(before, shown, 1000, 0, 1280, 390) == 0);
                    System.out.println("      " + cost / frames + " ms per frame on this machine's software OpenGL");
                    next();
                } else if (step == 2) {
                    items();
                    next();
                } else if (step == 3) {
                    check("switched off, the picture is exactly the game's own", differing(before, shot("3-off-again.png"), 0, 0, 1280, 720) == 0);
                    next();
                } else if (step == 4) {
                    a.individual.showBody = false;
                    clone.individual.showBody = false;
                    if (frames == 5) {
                        Pixmap p = shot("4-item-preview.png");
                        check("item previews left alone", differing(before, p, 40, 400, 340, 700) == 0);
                        a.individual.showBody = clone.individual.showBody = true;
                        java.lang.reflect.Method m = Mod.class.getDeclaredMethod("menu");
                        m.setAccessible(true);
                        ((Menu) m.invoke(null)).toggle();
                        Shown sheet = sheet(a.entity, "random-9");
                        PuppetUtil.validateInstance(null, "comic", sheet.state); // the character sheet is open
                        java.util.List<Roster.Person> list = Mod.heroes();
                        System.out.println("      menu: " + Roster.labels(list).values());
                        check("menu lists the four heroes once each, by full name", list.size() == 4 && Roster.labels(list).values().containsAll(java.util.Arrays.asList("Mira Ashwood", "Mira Stone", "Tobin Reed", "Tobin Reed (2)")));
                        check("menu takes the input", Gdx.input.getInputProcessor() instanceof Menu);
                        next();
                    }
                } else if (step == 5) {
                    Mod.settings.assign(who(b), null);
                    Mod.settings.assign(who(fallen), "broken");
                    if (frames == 30) {
                        Mod.frame(host);
                        shot("5-menu.png");
                        Gdx.input.getInputProcessor().keyDown(com.badlogic.gdx.Input.Keys.ESCAPE);
                        check("menu gives the input back", Gdx.input.getInputProcessor() == null);
                        next();
                    }
                } else if (step == 6) {
                    check("settings are remembered", "hero".equals(new Settings(new File(Mod.FOLDER, "settings.txt")).avatar(who(a))));
                    System.out.println(failures == 0 ? "PASS" : failures + " FAILED");
                    System.out.flush();
                    Runtime.getRuntime().halt(failures);
                }
                Mod.frame(host);
            } catch (Throwable t) {
                t.printStackTrace(System.out);
                Runtime.getRuntime().halt(2);
            }
        }

        void next() {
            step++;
            frames = 0;
            cost = 0;
        }
    }

    static class Battlefield extends PuppetRenderer {
        Battlefield() {
            super(null, null, null);
        }

        void show(ShaderProgram shader, Shown s, Camera camera) {
            renderSpinePuppet(Gdx.gl, shader, s.state, s.puppet, camera);
        }
    }
}
