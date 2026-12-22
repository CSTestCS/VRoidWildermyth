package com.worldwalkergames.legacy.game.campaign.model;
import com.worldwalkergames.engine.*;
public class Hero extends Component {
    public static Iterable<Hero> all(EntitiesCollection c) {
        java.util.List<Hero> out = new java.util.ArrayList<>();
        for (Entity e : c.list) { Hero h = (Hero) e.anyComponent(Hero.class); if (h != null) out.add(h); }
        return out;
    }
}
