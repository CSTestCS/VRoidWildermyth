package com.worldwalkergames.legacy.game.model.status;
public class Status extends com.worldwalkergames.engine.Component {
    public String name;
    public final java.util.Set<String> has = new java.util.HashSet<>();
    public final java.util.Map<Stats, Float> stats = new java.util.HashMap<>();
    public boolean hasAspect(String a) { return has.contains(a); }
    public float getStat(Stats s) { return stats.getOrDefault(s, 0f); }
    public static Status any(com.worldwalkergames.engine.Entity e) { return (Status) e.anyComponent(Status.class); }
    public static Status any(com.worldwalkergames.engine.Component c) { return any(c.parent); }
    public static Status of(com.worldwalkergames.engine.Entity e) { return any(e); }
    public static Status of(com.worldwalkergames.engine.Component c) { return any(c); }
}
