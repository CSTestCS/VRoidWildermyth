package vroidmyth;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.utils.Array;
import com.worldwalkergames.engine.Entity;
import com.worldwalkergames.legacy.context.ClientDataContext;
import com.worldwalkergames.legacy.game.model.Attachments;
import com.worldwalkergames.legacy.game.model.Individual;
import com.worldwalkergames.legacy.game.model.SkinLayer;
import com.worldwalkergames.legacy.game.model.item.Item;
import com.worldwalkergames.legacy.render.puppet.PuppetRenderState;
import com.worldwalkergames.legacy.server.context.ServerDataContext;
import vroidmyth.engine.Avatar;
import vroidmyth.engine.Prop;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Puts the game's own pictures of a hero's weapon and off-hand item into the avatar's hands. */
final class Gear {
    /** One picture an item is made of. */
    private static final class Part {
        String image;
        float r = 1, g = 1, b = 1;
        /** The pixel, counted from the bottom left, that the game turns the picture about: the handle. */
        float ox = Float.NaN, oy;
    }

    private static final Map<String, Object> props = new ConcurrentHashMap<>();
    private static final Object LOADING = new Object();

    private Gear() {
    }

    private static boolean unavailable;

    /** Never fails: an avatar with empty hands is better than none. */
    static void dress(Avatar avatar, PuppetRenderState state) {
        if (unavailable) return;
        try {
            fill(avatar, state);
        } catch (RuntimeException | LinkageError e) {
            avatar.right = avatar.left = null;
            Log.once("Items cannot be shown: " + e);
            unavailable = e instanceof LinkageError; // this version of the game keeps them differently
        }
    }

    private static void fill(Avatar avatar, PuppetRenderState state) {
        Item main = null, off = null;
        ClientDataContext data = Mod.game == null ? null : Mod.game.dataContext;
        // The copy that is being drawn, not the hero: comics can take weapons away, sheathe them or hand out others.
        Attachments held = (Attachments) state.getAnySibling(Attachments.class);
        if (held != null && data != null && Mod.settings.items()) {
            main = ready(held, Attachments.SlotTypes.MAIN_HAND);
            off = ready(held, Attachments.SlotTypes.OFF_HAND);
            if (off != null && main != null && off.id() != null && off.id().equals(main.id())) off = null; // two-handed
        }
        Prop a = main == null ? null : prop(main, state, data), b = off == null ? null : prop(off, state, data);
        // Bows are held in the left hand and drawn with the right.
        boolean bow = main != null && "bow".equals(category(main));
        avatar.right = bow ? b : a;
        avatar.left = bow ? a : b;
    }

    private static Item ready(Attachments held, Attachments.SlotTypes slot) {
        Item i = held.itemBySlot(slot);
        return i == null || i.itemId == null || held.inactive != null && held.inactive.contains(i.id(), false) ? null : i;
    }

    private static String category(Item i) {
        return i.category == null ? "" : i.category.name();
    }

    private static Prop prop(Item item, PuppetRenderState state, ClientDataContext data) {
        List<Part> parts = parts(item, state, data);
        StringBuilder k = new StringBuilder(item.itemId);
        for (Part p : parts) k.append('|').append(p.image).append(' ').append(p.r).append(' ').append(p.g).append(' ').append(p.b);
        String key = k.toString();
        Object v = props.get(key);
        if (v instanceof Prop) return (Prop) v;
        if (v != null) return null;
        props.put(key, LOADING);
        String category = category(item), sub = item.subCategory == null ? "" : item.subCategory.name();
        Mod.library.later(() -> {
            try {
                props.put(key, load(item.itemId, category, sub, parts, data));
            } catch (Throwable t) {
                props.put(key, t.toString());
                Log.line("No picture for item " + item.itemId + " (" + category + " " + sub + "): " + t);
            }
        });
        return null;
    }

    /** The pictures the game itself uses for this item on this hero, from back to front. */
    private static List<Part> parts(Item item, PuppetRenderState state, ClientDataContext data) {
        List<SkinLayer> all = new ArrayList<>();
        Entity e = state.getParentEntity();
        ServerDataContext.ItemData index = data.getItemData(e.parentCollection);
        ServerDataContext.ItemDTO dto = index == null || index.itemsById == null ? null : (ServerDataContext.ItemDTO) index.itemsById.get(item.itemId);
        if (dto != null && dto.layers != null) for (SkinLayer l : dto.layers) if (l != null && l.name != null) all.add(l);
        all.sort((x, y) -> Float.compare(x.depth, y.depth));
        List<Part> out = new ArrayList<>();
        // An item can have alternatives, for example per hand; those in use are among the layers of the hero's own picture.
        Individual person = (Individual) state.getAnySibling(Individual.class);
        Array<?> drawn = person == null ? null : (Array<?>) person.layers;
        for (int i = 0; drawn != null && i < drawn.size; i++) {
            Individual.Layer d = (Individual.Layer) drawn.get(i);
            if (d == null || d.name == null) continue;
            for (SkinLayer l : all) {
                if (!d.name.equals(l.name) && !d.name.endsWith("/" + l.name)) continue;
                Part p = new Part();
                p.image = l.name;
                if (d.multiplyColor != null) {
                    p.r = d.multiplyColor.r;
                    p.g = d.multiplyColor.g;
                    p.b = d.multiplyColor.b;
                }
                if (d.origin != null) {
                    p.ox = d.origin.x;
                    p.oy = d.origin.y;
                }
                out.add(p);
                break;
            }
        }
        if (out.isEmpty()) for (SkinLayer l : all) {
            Part p = new Part();
            p.image = l.name;
            out.add(p);
        }
        return out;
    }

    private static Prop load(String id, String category, String sub, List<Part> parts, ClientDataContext data) {
        Pixmap sum = null;
        float grip = Float.NaN;
        for (Part p : parts) {
            FileHandle f = data.getBestFile(data.figurePath("images/human/items/" + p.image) + ".png");
            if (f == null || !f.exists()) continue;
            Pixmap one = new Pixmap(f);
            if (sum == null) {
                sum = new Pixmap(one.getWidth(), one.getHeight(), Pixmap.Format.RGBA8888);
                sum.setBlending(Pixmap.Blending.None);
                if (p.ox == p.ox) grip = p.oy;
            }
            over(sum, one, p);
            one.dispose();
        }
        if (sum == null) throw new IllegalStateException("no picture among " + parts.size() + " layers");
        int[] seen = rows(sum);
        float length = 0.5f, handle = 0.2f;
        Prop.Hold hold = Prop.Hold.STICK;
        String kind = sub.startsWith("twoHanded") || sub.equals("greatsword") || sub.equals("rapier") ? sub : category;
        switch (kind) {
            case "sword": length = 0.56f; handle = 0.1f; break;
            case "rapier": length = 0.6f; handle = 0.1f; break;
            case "greatsword": case "twoHandedSword": length = 0.82f; handle = 0.14f; break;
            case "dagger": length = 0.29f; handle = 0.17f; break;
            case "axe": length = 0.48f; break;
            case "mace": length = 0.46f; handle = 0.18f; break;
            case "twoHandedAxe": case "twoHandedMace": length = 0.8f; handle = 0.35f; break;
            case "spear": length = 1.05f; handle = 0.45f; hold = Prop.Hold.POLE; break;
            case "twoHandedSpear": length = 1.15f; handle = 0.45f; hold = Prop.Hold.POLE; break;
            case "staff": length = 0.98f; handle = 0.52f; hold = Prop.Hold.POLE; break;
            case "wand": length = 0.3f; handle = 0.17f; break;
            case "bow": length = 0.72f; handle = 0.5f; hold = Prop.Hold.POLE; break;
            case "crossbow": length = 0.46f; handle = 0.35f; hold = Prop.Hold.AIM; break;
            case "offHand": length = 0.36f; hold = Prop.Hold.SHIELD; break;
            case "offHandRelic": length = 0.2f; hold = Prop.Hold.PALM; break;
            default:
        }
        // Long thin things in the off hand, such as torches, go in the fist.
        if ((hold == Prop.Hold.SHIELD || hold == Prop.Hold.PALM) && seen[1] - seen[0] > 2.4f * (seen[3] - seen[2])) hold = Prop.Hold.STICK;
        if (grip == grip && !kind.equals("bow")) {
            // Where the artist put the hand, if that is a sensible place on the visible part.
            float g = (grip - (sum.getHeight() - 1 - seen[1])) / Math.max(1f, seen[1] - seen[0]), limit = hold == Prop.Hold.POLE ? 0.75f : 0.5f;
            if (g > 0.02f && g < limit) handle = g;
        }
        Prop made = new Prop(sum, hold, length, handle, kind.equals("bow"));
        Log.line("Item " + id + " (" + category + (sub.isEmpty() ? "" : " " + sub) + "): " + parts.size() + " layers, " + sum.getWidth() + "x" + sum.getHeight()
                + ", visible " + Arrays.toString(seen) + ", game's handle " + grip + ", used " + handle + ", " + hold);
        sum.dispose();
        return made;
    }

    private static void over(Pixmap to, Pixmap from, Part p) {
        int w = Math.min(to.getWidth(), from.getWidth()), h = Math.min(to.getHeight(), from.getHeight());
        int down = to.getHeight() - h, up = from.getHeight() - h; // both stand on their bottom edge
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int c = from.getPixel(x, up + y);
            float a = (c & 255) / 255f;
            if (a == 0) continue;
            int d = to.getPixel(x, down + y);
            float b = (d & 255) / 255f * (1 - a), o = a + b;
            int r = mix(c >>> 24, p.r, d >>> 24, a, b, o), g = mix(c >>> 16 & 255, p.g, d >>> 16 & 255, a, b, o), bl = mix(c >>> 8 & 255, p.b, d >>> 8 & 255, a, b, o);
            to.drawPixel(x, down + y, r << 24 | g << 16 | bl << 8 | Math.round(o * 255));
        }
    }

    private static int mix(int c, float tint, int d, float a, float b, float o) {
        return Math.max(0, Math.min(255, Math.round((c * tint * a + d * b) / o)));
    }

    /** First and last row, first and last column with something visible. */
    private static int[] rows(Pixmap p) {
        int[] s = {p.getHeight(), 0, p.getWidth(), 0};
        for (int y = 0; y < p.getHeight(); y++) for (int x = 0; x < p.getWidth(); x++) if ((p.getPixel(x, y) & 255) > 40) {
            s[0] = Math.min(s[0], y);
            s[1] = Math.max(s[1], y);
            s[2] = Math.min(s[2], x);
            s[3] = Math.max(s[3], x);
        }
        return s;
    }
}
