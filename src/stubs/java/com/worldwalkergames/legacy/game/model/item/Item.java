package com.worldwalkergames.legacy.game.model.item;
public class Item extends com.worldwalkergames.engine.Component {
    public String itemId;
    public ItemCategory category;
    public ItemSubCategory subCategory;
    public enum ItemCategory { sword, axe, mace, spear, bow, crossbow, staff, wand, dagger, offHand, offHandRelic }
    public enum ItemSubCategory { greatsword, twoHandedAxe, twoHandedMace, twoHandedSpear, rapier }
}
