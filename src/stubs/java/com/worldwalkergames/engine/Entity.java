package com.worldwalkergames.engine;
public class Entity {
    public EID id;
    public EntitiesCollection parentCollection;
    public final java.util.List<Component> all = new java.util.ArrayList<>();
    public EID id() { return id; }
    public void add(Component c) { c.parent = this; all.add(c); }
    public Component anyComponent(Class c) { for (Component x : all) if (c.isInstance(x)) return x; return null; }
}
