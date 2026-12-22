package com.worldwalkergames.legacy.game.model;
import com.worldwalkergames.legacy.game.model.item.Item;
public class Attachments extends com.worldwalkergames.engine.Component {
    public com.badlogic.gdx.utils.Array<com.worldwalkergames.engine.EID> inactive = new com.badlogic.gdx.utils.Array<>();
    public final java.util.Map<SlotTypes, Item> slots = new java.util.HashMap<>();
    public Item itemBySlot(SlotTypes s) { return slots.get(s); }
    public static Attachments any(com.worldwalkergames.engine.Entity e) { return (Attachments) e.anyComponent(Attachments.class); }
    public static Attachments any(com.worldwalkergames.engine.Component c) { return any(c.parent); }
    public static Attachments of(com.worldwalkergames.engine.Entity e) { return any(e); }
    public static Attachments of(com.worldwalkergames.engine.Component c) { return any(c); }
    public enum SlotTypes { MAIN_HAND, OFF_HAND }
}
