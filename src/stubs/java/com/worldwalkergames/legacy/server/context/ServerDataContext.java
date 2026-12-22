package com.worldwalkergames.legacy.server.context;
public abstract class ServerDataContext {
    public static final ItemData ITEMS = new ItemData();
    public ItemData getItemData(com.worldwalkergames.engine.EntitiesCollection e) { return ITEMS; }
    public com.worldwalkergames.legacy.game.model.status.AspectIndex getAspectIndex() { return null; }
    public String figurePath(String s) { return "figures/" + s; }
    public com.badlogic.gdx.files.FileHandle getBestFile(String s) { return com.badlogic.gdx.Gdx.files.local(s); }
    public static class ItemData { public java.util.HashMap<String, ItemDTO> itemsById = new java.util.HashMap<>(); }
    public static class ItemDTO { public com.worldwalkergames.legacy.game.model.SkinLayer[] layers; }
}
