package vroidmyth;

import com.badlogic.gdx.utils.Array;
import com.worldwalkergames.engine.EntitiesCollection;
import com.worldwalkergames.engine.Entity;
import com.worldwalkergames.legacy.context.LegacyViewDependencies;
import com.worldwalkergames.legacy.game.campaign.model.CampaignTime;
import com.worldwalkergames.legacy.game.model.History;
import com.worldwalkergames.legacy.game.model.status.Stats;
import com.worldwalkergames.legacy.game.model.status.Status;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.WeakHashMap;

/**
 * Who a hero is. The game copies heroes for the character sheet, promotions and comics and gives each copy a new
 * random ID, so heroes are recognised by their full name together with traits from their birth that play does not change.
 */
final class Roster {
    static final class Person {
        /** Full name. */
        String name = "";
        /** What the settings are stored under; null until the player chooses something for this hero. */
        String key;
        final Map<String, String> traits = new TreeMap<>();
        /** The game's own IDs for the real hero, latest last. Only used to follow a hero through a change of name. */
        final List<String> ids = new ArrayList<>();
        /** The real hero, last seen. */
        private WeakReference<Entity> body = new WeakReference<>(null);

        /** Two heroes side by side in one campaign are two people, however alike. */
        boolean isSomeoneElse(Entity e) {
            Entity b = body.get();
            return b != null && b != e && b.parentCollection == e.parentCollection && !b.id.equals(e.id);
        }
    }

    private static final class Seen {
        Person person;
        long until;
    }

    private static final int KEPT_IDS = 12;
    private final Settings settings;
    private final List<Person> people = new ArrayList<>();
    private final Map<Entity, Seen> seen = new WeakHashMap<>();
    private final Map<String, Person> byId = new HashMap<>();

    Roster(Settings settings) {
        this.settings = settings;
        people.addAll(settings.people());
    }

    // ---- reading the game

    private static final String[] BIRTH = {"origin", "dote", "mote", "motivation"};

    /** Traits are extra certainty; if some cannot be read, the name and the others have to do. */
    private static Map<String, String> traits(Entity e) {
        Map<String, String> t = new TreeMap<>();
        try {
            nature(e, t);
        } catch (RuntimeException | LinkageError x) {
            Log.once("Some traits cannot be read: " + x);
        }
        try {
            birth(e, t);
        } catch (RuntimeException | LinkageError x) {
            Log.once("Hero histories cannot be read: " + x);
        }
        return t;
    }

    private static void nature(Entity e, Map<String, String> t) {
        Status s = Status.any(e);
        if (s != null) {
            if (s.hasAspect("male")) t.put("sex", "male");
            else if (s.hasAspect("female")) t.put("sex", "female");
            Stats[] all = {Stats.BOOKISH, Stats.COWARD, Stats.GOOFBALL, Stats.HEALER, Stats.HOTHEAD, Stats.LEADER, Stats.LONER, Stats.GREEDY, Stats.POET, Stats.ROMANTIC, Stats.SNARK};
            String[] names = {"bookish", "coward", "goofball", "healer", "hothead", "leader", "loner", "greedy", "poet", "romantic", "snark"};
            int first = -1, second = -1;
            float[] v = new float[all.length];
            for (int i = 0; i < all.length; i++) {
                v[i] = s.getStat(all[i]);
                if (first < 0 || v[i] > v[first]) {
                    second = first;
                    first = i;
                } else if (second < 0 || v[i] > v[second]) second = i;
            }
            if (v[second] > 0) t.put("nature", names[Math.min(first, second)] + "+" + names[Math.max(first, second)]);
        }
    }

    private static void birth(Entity e, Map<String, String> t) {
        History h = History.any(e);
        Array<?> entries = h == null ? null : (Array<?>) h.entries;
        for (int i = 0; entries != null && i < entries.size; i++) { // by index: the game may be looping over this list
            History.Entry x = (History.Entry) entries.get(i);
            if (x == null || x.id == null || x.id.contains("rosterCustomHistory")) continue;
            for (String b : BIRTH) if (x.id.startsWith(b) || x.id.endsWith(b)) t.putIfAbsent(b, x.id.replace('|', '/').replace('=', '-'));
        }
    }

    private static String name(Entity e, LegacyViewDependencies d) {
        String n = null;
        try {
            Status s = Status.any(e);
            if (s != null) n = s.name;
            if ((n == null || n.trim().isEmpty()) && d != null && d.gameStrings != null && e.parentCollection != null) n = d.gameStrings.bestName(e.parentCollection, e);
        } catch (RuntimeException x) {
            Log.once("No name for " + e.id + ": " + x);
        }
        return n == null ? "" : n.trim().replaceAll("\\s+", " ");
    }

    // ---- recognising

    private static int agree(Map<String, String> a, Map<String, String> b) {
        int n = 0;
        for (Map.Entry<String, String> e : a.entrySet()) if (e.getValue().equals(b.get(e.getKey()))) n++;
        return n;
    }

    private static int shared(Map<String, String> a, Map<String, String> b) {
        int n = 0;
        for (String k : a.keySet()) if (b.containsKey(k)) n++;
        return n;
    }

    /** At least half of what is known about both is the same, so one customised trait does not lose the hero. */
    private static boolean alike(Map<String, String> a, Map<String, String> b) {
        return agree(a, b) * 2 >= shared(a, b);
    }

    private Person match(Entity e, boolean real, String id, String name, Map<String, String> traits) {
        Person best = null;
        int score = -1;
        for (Person p : people) {
            if (name.isEmpty() || !p.name.equalsIgnoreCase(name) || !alike(p.traits, traits) || real && p.isSomeoneElse(e)) continue;
            int s = agree(p.traits, traits) * 4 + (p.ids.contains(id) ? 2 : 0) + (p.key != null ? 1 : 0);
            if (s > score) {
                score = s;
                best = p;
            }
        }
        if (best != null) return best;
        for (Person p : people) if (p.ids.contains(id) && alike(p.traits, traits)) return p; // renamed
        // A copy that is being renamed right now has neither the name nor the ID, only the traits.
        for (Person p : people) {
            if (real || traits.size() < 4 || !p.traits.equals(traits)) continue;
            if (best != null) return null;
            best = p;
        }
        return best;
    }

    /** The person behind this hero or copy of a hero. original is the ID it was copied from, or its own. */
    Person of(Entity e, String original, LegacyViewDependencies d, long frame) {
        Seen s = seen.get(e);
        if (s != null && frame < s.until) return s.person;
        String id = e.id == null ? "" : e.id.toString(), name = name(e, d);
        Map<String, String> traits = traits(e);
        // The real hero lives among the campaign's or battle's own entities; copies are kept apart from those.
        boolean real = e.parentCollection != null && CampaignTime.any(e.parentCollection) != null;
        Person p = original.equals(id) ? null : byId.get(original);
        if (p == null) p = match(e, real, id, name, traits);
        if (p == null) {
            p = new Person();
            p.name = name;
            p.traits.putAll(traits);
            people.add(p);
        }
        boolean changed = false;
        if (real && !id.isEmpty()) {
            byId.put(id, p);
            p.body = new WeakReference<>(e);
            if (!p.ids.contains(id)) {
                p.ids.add(id);
                if (p.ids.size() > KEPT_IDS) p.ids.remove(0);
                changed = true;
            }
            if (!name.isEmpty() && !name.equals(p.name)) {
                Log.line("\"" + p.name + "\" is now \"" + name + "\"");
                p.name = name;
                changed = true;
            }
            for (Map.Entry<String, String> t : traits.entrySet()) if (p.traits.putIfAbsent(t.getKey(), t.getValue()) == null) changed = true;
        }
        // Choices made with the first version of the mod were stored under the game's ID.
        if (p.key == null && settings.adopt(original, p)) changed = false;
        if (changed && p.key != null) settings.store(p);
        if (s == null) seen.put(e, s = new Seen());
        s.person = p;
        s.until = frame + 30; // look again now and then: names can change
        return p;
    }

    /** One entry per person, whatever number of copies the game has made. */
    static List<Person> distinct(Collection<Person> all) {
        List<Person> out = new ArrayList<>(new java.util.LinkedHashSet<>(all));
        out.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        return out;
    }

    /** What to call them in a list; namesakes are told apart. */
    static Map<Person, String> labels(List<Person> list) {
        Map<Person, String> out = new LinkedHashMap<>();
        Map<String, Integer> used = new HashMap<>();
        for (Person p : list) {
            String n = p.name.isEmpty() ? "Unnamed hero" : p.name;
            int k = used.merge(n.toLowerCase(java.util.Locale.ROOT), 1, Integer::sum);
            out.put(p, k == 1 ? n : n + " (" + k + ")");
        }
        return out;
    }
}
