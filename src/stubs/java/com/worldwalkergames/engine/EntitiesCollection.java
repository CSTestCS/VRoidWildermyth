package com.worldwalkergames.engine;
public class EntitiesCollection {
    public final java.util.List<Entity> list = new java.util.ArrayList<>();
    public Component anyComponent(Class c) { for (Entity e : list) { Component x = e.anyComponent(c); if (x != null) return x; } return null; }
}
