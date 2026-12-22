package com.worldwalkergames.engine;
/** Compile-time and test stand-in for the game's own class; never shipped. */
public class Component {
    public Entity parent;
    public Entity getParentEntity() { return parent; }
    public EID id() { return parent == null ? null : parent.id; }
    public Component getAnySibling(Class c) { return parent == null ? null : parent.anyComponent(c); }
    public Component getSibling(Class c) { return getAnySibling(c); }
    public void dispose() {}
}
