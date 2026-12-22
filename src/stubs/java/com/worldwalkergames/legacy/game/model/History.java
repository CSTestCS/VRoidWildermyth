package com.worldwalkergames.legacy.game.model;
public class History extends com.worldwalkergames.engine.Component {
    public com.badlogic.gdx.utils.Array<Entry> entries = new com.badlogic.gdx.utils.Array<>();
    public static History any(com.worldwalkergames.engine.Entity e) { return (History) e.anyComponent(History.class); }
    public static History any(com.worldwalkergames.engine.Component c) { return any(c.parent); }
    public static History of(com.worldwalkergames.engine.Entity e) { return any(e); }
    public static History of(com.worldwalkergames.engine.Component c) { return any(c); }
    public static class Entry { public String id; }
}
